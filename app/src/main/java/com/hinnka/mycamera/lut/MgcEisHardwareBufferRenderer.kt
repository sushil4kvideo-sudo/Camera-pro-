package com.hinnka.mycamera.lut

import android.media.Image
import android.opengl.EGL14
import android.opengl.EGL15
import android.opengl.EGLSync
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLES31
import com.hinnka.mycamera.processor.GlesHardwareBufferImage
import com.hinnka.mycamera.stabilization.POSITION_LOCK_CROP_ZOOM
import com.hinnka.mycamera.stabilization.STABILIZATION_ROW_COUNT
import com.hinnka.mycamera.stabilization.StabilizationFrame
import com.hinnka.mycamera.stabilization.StabilizationImage
import java.util.ArrayDeque
import com.hinnka.mycamera.utils.PLog

/**
 * MGC's production image path: Camera2 HardwareBuffer -> EGLImage -> external texture -> mesh.
 *
 * The source Image remains leased until an EGL fence confirms that the GPU has finished sampling
 * its HardwareBuffer. Fence polling is non-blocking during normal operation; only a bounded
 * in-flight queue applies back-pressure when the GPU falls behind. A null result leaves the image
 * available for the explicit CPU YUV fallback.
 */
internal class MgcEisHardwareBufferRenderer(private val tag: String) {
    data class Frame(val timestampNs: Long, val textureId: Int, val width: Int, val height: Int)

    private val mesh = MgcEisMesh()

    private data class PendingSourceRelease(
        val fence: EGLSync,
        val imageHandle: Long,
        val image: StabilizationImage,
        val submittedAtNs: Long,
    )

    private companion object {
        // Keep the Camera2 ImageReader leases bounded while allowing CPU submission to overlap
        // GPU sampling across several frames.
        const val MAX_PENDING_SOURCE_FRAMES = 4
    }

    private val pendingSourceReleases = ArrayDeque<PendingSourceRelease>()
    private var diagnosticFenceCompletedFrames = 0L
    private var diagnosticFenceCompletionTotalNs = 0L
    private var diagnosticFenceCompletionMaxNs = 0L
    private var diagnosticFenceCapacityWaits = 0L
    private var diagnosticFenceCapacityWaitTotalNs = 0L
    private var diagnosticFenceCapacityWaitMaxNs = 0L
    private var diagnosticPendingSourceFramesMax = 0
    // Preserve the active mode's crop even if an individual timestamp loses pose coverage.
    private fun droppedFrameHomographies(positionLock: Boolean): FloatArray =
        FloatArray(STABILIZATION_ROW_COUNT * 9).also { values ->
            val h22 = if (positionLock) 1f / POSITION_LOCK_CROP_ZOOM else 0.9f
            repeat(STABILIZATION_ROW_COUNT) { row ->
                val offset = row * 9
                values[offset] = 1f
                values[offset + 4] = 1f
                values[offset + 8] = h22
            }
        }

    private var programId = 0
    private var positionLocation = -1
    private var textureCoordinateLocation = -1
    private var sourceSamplerLocation = -1
    private var sourceTextureId = 0
    private var outputTextureId = 0
    private var outputFramebufferId = 0
    private var width = 0
    private var height = 0
    private var loggedImportFailure = false
    private var loggedZeroCopy = false

    /**
     * Imports and warps one timestamp-matched HardwareBuffer. The EGLImage and Image lease are
     * retained after the draw is queued; a later non-blocking fence poll releases them only after
     * the GPU has completed source sampling.
     */
    fun render(frame: StabilizationFrame): Frame? {
        reapCompletedSourceFrames()
        if (pendingSourceReleases.size >= MAX_PENDING_SOURCE_FRAMES) {
            waitForOldestSourceFrame()
        }

        val width = frame.image.width
        val height = frame.image.height
        if (width <= 0 || height <= 0) return null
        val source = frame.image.image
        val hardwareBuffer = try {
            source.hardwareBuffer
        } catch (error: IllegalStateException) {
            PLog.w(tag, "MGC cannot access HardwareBuffer ts=${frame.timestampNs}: ${error.message}")
            return null
        } ?: return null
        if (!ensure(width, height)) return null

        val imageHandle = GlesHardwareBufferImage.create(hardwareBuffer)
        if (imageHandle == 0L) {
            if (!loggedImportFailure) {
                loggedImportFailure = true
                PLog.w(tag, "MGC EGLImage import unavailable; using CPU YUV fallback")
            }
            return null
        }

        var ownershipTransferred = false
        var drawSubmitted = false
        try {
            if (!GlesHardwareBufferImage.bind(imageHandle, sourceTextureId)) {
                PLog.w(tag, "MGC EGLImage bind failed ts=${frame.timestampNs}")
                return null
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outputFramebufferId)
            GLES30.glViewport(0, 0, source.width, source.height)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(programId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, sourceTextureId)
            GLES30.glUniform1i(sourceSamplerLocation, 0)
            mesh.draw(
                positionLocation = positionLocation,
                textureCoordinateLocation = textureCoordinateLocation,
                rowHomographies = frame.transform?.rowHomographies ?: droppedFrameHomographies(frame.positionLock),
            )
            drawSubmitted = true
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES31.glMemoryBarrier(
                GLES31.GL_FRAMEBUFFER_BARRIER_BIT or GLES31.GL_TEXTURE_FETCH_BARRIER_BIT,
            )
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

            val display = EGL14.eglGetCurrentDisplay()
            val fence = if (display != EGL14.EGL_NO_DISPLAY) {
                EGL15.eglCreateSync(
                    display,
                    EGL15.EGL_SYNC_FENCE,
                    longArrayOf(EGL14.EGL_NONE.toLong()),
                    0,
                )
            } else {
                EGL15.EGL_NO_SYNC
            }

            if (fence == EGL15.EGL_NO_SYNC) {
                // Rare driver fallback: finish sampling before releasing the camera-owned buffer.
                GLES30.glFinish()
                GlesHardwareBufferImage.destroy(imageHandle)
                frame.image.close()
                ownershipTransferred = true
            } else {
                GLES30.glFlush()
                pendingSourceReleases.addLast(
                    PendingSourceRelease(
                        fence = fence,
                        imageHandle = imageHandle,
                        image = frame.image,
                        submittedAtNs = System.nanoTime(),
                    )
                )
                diagnosticPendingSourceFramesMax = maxOf(
                    diagnosticPendingSourceFramesMax,
                    pendingSourceReleases.size,
                )
                ownershipTransferred = true
            }

            if (!loggedZeroCopy) {
                loggedZeroCopy = true
                PLog.i(tag, "MGC HardwareBuffer EGLImage renderer active (async fence handoff)")
            }
            return Frame(frame.timestampNs, outputTextureId, width, height)
        } catch (error: RuntimeException) {
            PLog.w(tag, "MGC EGLImage draw failed ts=${frame.timestampNs}: ${error.message}")
            return null
        } finally {
            if (!ownershipTransferred) {
                // If any GL work was submitted before an error, complete it before the caller
                // attempts the CPU YUV fallback using the same Camera2 Image.
                if (drawSubmitted) runCatching { GLES30.glFinish() }
                GlesHardwareBufferImage.destroy(imageHandle)
            }
        }
    }

    /** Poll completed source fences without stalling the normal render path. */
    private fun reapCompletedSourceFrames() {
        val display = EGL14.eglGetCurrentDisplay()
        if (display == EGL14.EGL_NO_DISPLAY) return
        while (pendingSourceReleases.isNotEmpty()) {
            val pending = pendingSourceReleases.peekFirst()
            val result = EGL15.eglClientWaitSync(display, pending.fence, 0, 0L)
            if (result == EGL15.EGL_ALREADY_SIGNALED ||
                result == EGL15.EGL_CONDITION_SATISFIED
            ) {
                releasePendingSourceFrame(display, pending)
                continue
            }
            if (result == EGL15.EGL_TIMEOUT_EXPIRED) return

            PLog.w(tag, "MGC source fence poll failed result=$result; forcing GL completion")
            runCatching { GLES30.glFinish() }
            drainPendingSourceFrames(display)
            return
        }
    }

    /**
     * Apply back-pressure only when the bounded lease queue is full. This is the exceptional
     * slow-GPU path; normal frames are submitted without waiting for source sampling to finish.
     */
    private fun waitForOldestSourceFrame() {
        val display = EGL14.eglGetCurrentDisplay()
        if (display == EGL14.EGL_NO_DISPLAY || pendingSourceReleases.isEmpty()) return
        val pending = pendingSourceReleases.peekFirst()
        val waitStartNs = System.nanoTime()
        val result = EGL15.eglClientWaitSync(
            display,
            pending.fence,
            EGL15.EGL_SYNC_FLUSH_COMMANDS_BIT,
            EGL15.EGL_FOREVER,
        )
        val waitNs = (System.nanoTime() - waitStartNs).coerceAtLeast(0L)
        diagnosticFenceCapacityWaits += 1L
        diagnosticFenceCapacityWaitTotalNs += waitNs
        diagnosticFenceCapacityWaitMaxNs = maxOf(diagnosticFenceCapacityWaitMaxNs, waitNs)
        if (result == EGL15.EGL_ALREADY_SIGNALED ||
            result == EGL15.EGL_CONDITION_SATISFIED
        ) {
            releasePendingSourceFrame(display, pending)
            reapCompletedSourceFrames()
        } else {
            PLog.w(tag, "MGC source fence wait failed result=$result; forcing GL completion")
            runCatching { GLES30.glFinish() }
            drainPendingSourceFrames(display)
        }
    }

    private fun releasePendingSourceFrame(
        display: android.opengl.EGLDisplay,
        pending: PendingSourceRelease,
    ) {
        if (pendingSourceReleases.peekFirst() === pending) {
            pendingSourceReleases.removeFirst()
        } else {
            pendingSourceReleases.remove(pending)
        }
        runCatching { EGL15.eglDestroySync(display, pending.fence) }
        runCatching { GlesHardwareBufferImage.destroy(pending.imageHandle) }
        pending.image.close()
        val completionNs = (System.nanoTime() - pending.submittedAtNs).coerceAtLeast(0L)
        diagnosticFenceCompletedFrames += 1L
        diagnosticFenceCompletionTotalNs += completionNs
        diagnosticFenceCompletionMaxNs = maxOf(diagnosticFenceCompletionMaxNs, completionNs)
    }

    private fun drainPendingSourceFrames(display: android.opengl.EGLDisplay) {
        // Callers first complete the GL queue with glFinish(), so each remaining fence is now
        // signaled and can use the same accounting/release path as a normally reaped frame.
        while (pendingSourceReleases.isNotEmpty()) {
            releasePendingSourceFrame(display, pendingSourceReleases.peekFirst())
        }
    }

    fun diagnosticsSnapshot(): String {
        // Stop-time only: finish any final source reads so the report includes every fence and
        // every retained Image lease. The per-frame path remains non-blocking.
        if (pendingSourceReleases.isNotEmpty()) {
            runCatching { GLES30.glFinish() }
            val display = EGL14.eglGetCurrentDisplay()
            if (display != EGL14.EGL_NO_DISPLAY) {
                drainPendingSourceFrames(display)
            }
        }
        val completionAverageMs = if (diagnosticFenceCompletedFrames == 0L) 0.0 else
            diagnosticFenceCompletionTotalNs.toDouble() /
                diagnosticFenceCompletedFrames / 1_000_000.0
        val waitAverageMs = if (diagnosticFenceCapacityWaits == 0L) 0.0 else
            diagnosticFenceCapacityWaitTotalNs.toDouble() /
                diagnosticFenceCapacityWaits / 1_000_000.0
        return listOf(
            "sourceFenceCompletedFrames=$diagnosticFenceCompletedFrames",
            "sourceFenceCompletionAverageMs=${String.format(java.util.Locale.US, "%.3f", completionAverageMs)}",
            "sourceFenceCompletionMaxMs=${String.format(java.util.Locale.US, "%.3f", diagnosticFenceCompletionMaxNs / 1_000_000.0)}",
            "sourceFenceCapacityWaits=$diagnosticFenceCapacityWaits",
            "sourceFenceCapacityWaitAverageMs=${String.format(java.util.Locale.US, "%.3f", waitAverageMs)}",
            "sourceFenceCapacityWaitMaxMs=${String.format(java.util.Locale.US, "%.3f", diagnosticFenceCapacityWaitMaxNs / 1_000_000.0)}",
            "pendingSourceFramesMax=$diagnosticPendingSourceFramesMax",
            "pendingSourceFramesAtStop=${pendingSourceReleases.size}",
        ).joinToString(",")
    }

    fun resetAfterContextLoss() {
        // A lost EGL context can no longer sample these HardwareBuffers. Release their Image
        // leases and native EGLImage references so a context recreation cannot strand ImageReader
        // slots. EGLSync destruction is best-effort because the old display may already be lost.
        val display = EGL14.eglGetCurrentDisplay()
        while (pendingSourceReleases.isNotEmpty()) {
            val pending = pendingSourceReleases.removeFirst()
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching { EGL15.eglDestroySync(display, pending.fence) }
            }
            runCatching { GlesHardwareBufferImage.destroy(pending.imageHandle) }
            pending.image.close()
        }
        programId = 0
        positionLocation = -1
        textureCoordinateLocation = -1
        sourceSamplerLocation = -1
        sourceTextureId = 0
        outputTextureId = 0
        outputFramebufferId = 0
        width = 0
        height = 0
        mesh.resetAfterContextLoss()
    }

    fun release() {
        if (pendingSourceReleases.isNotEmpty()) {
            runCatching { GLES30.glFinish() }
            val display = EGL14.eglGetCurrentDisplay()
            if (display != EGL14.EGL_NO_DISPLAY) {
                drainPendingSourceFrames(display)
            } else {
                while (pendingSourceReleases.isNotEmpty()) {
                    val pending = pendingSourceReleases.removeFirst()
                    runCatching { GlesHardwareBufferImage.destroy(pending.imageHandle) }
                    pending.image.close()
                }
            }
        }
        val textures = intArrayOf(sourceTextureId, outputTextureId)
            .filter { it != 0 }
            .toIntArray()
        if (textures.isNotEmpty()) GLES30.glDeleteTextures(textures.size, textures, 0)
        if (outputFramebufferId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(outputFramebufferId), 0)
        }
        if (programId != 0) GLES30.glDeleteProgram(programId)
        mesh.release()
        resetAfterContextLoss()
    }

    private fun ensure(requestedWidth: Int, requestedHeight: Int): Boolean {
        if (programId != 0 && width == requestedWidth && height == requestedHeight) return true
        release()
        val vertexShader = GlUtils.compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = GlUtils.compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GlUtils.linkProgram(vertexShader, fragmentShader)
        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)
        if (programId == 0) return false
        positionLocation = GLES30.glGetAttribLocation(programId, "aPosition")
        textureCoordinateLocation = GLES30.glGetAttribLocation(programId, "aTexCoord")
        sourceSamplerLocation = GLES30.glGetUniformLocation(programId, "uCameraTexture")
        mesh.initialize()
        sourceTextureId = GlUtils.createOESTexture()
        outputTextureId = createTexture(requestedWidth, requestedHeight)
        if (sourceTextureId == 0 || outputTextureId == 0 ||
            !createOutputTarget(outputTextureId)
        ) {
            release()
            return false
        }
        width = requestedWidth
        height = requestedHeight
        return true
    }

    private fun createTexture(textureWidth: Int, textureHeight: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            textureWidth,
            textureHeight,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    private fun createOutputTarget(textureId: Int): Boolean {
        val framebuffers = IntArray(1)
        GLES30.glGenFramebuffers(1, framebuffers, 0)
        outputFramebufferId = framebuffers[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, outputFramebufferId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            textureId,
            0,
        )
        val complete = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) ==
            GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (!complete) PLog.e(tag, "Cannot allocate MGC HardwareBuffer output ${width}x$height")
        return complete
    }

    private companion object {
        val VERTEX_SHADER = """
            #version 300 es
            in vec4 aPosition;
            in vec2 aTexCoord;
            out vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """.trimIndent()

        val FRAGMENT_SHADER = """
            #version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            uniform samplerExternalOES uCameraTexture;
            in vec2 vTexCoord;
            out vec4 fragColor;
            void main() {
                fragColor = texture(uCameraTexture, vTexCoord);
            }
        """.trimIndent()
    }
}
