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
import com.hinnka.mycamera.utils.PLog
import java.util.ArrayDeque

/**
 * MGC's production image path: Camera2 HardwareBuffer -> EGLImage -> external texture -> mesh.
 *
 * Each frame owns a distinct source texture. The Camera2 image and EGLImage stay leased behind a
 * non-blocking GPU fence, then are released after sampling completes.
 */
internal class MgcEisHardwareBufferRenderer(private val tag: String) {
    data class Frame(
        val timestampNs: Long,
        val textureId: Int,
        val width: Int,
        val height: Int,
        /** True when this renderer retains the Camera2 image until its sampling fence signals. */
        val sourceImageDeferredClose: Boolean = false,
    )

    private data class PendingSourceLease(
        val display: android.opengl.EGLDisplay,
        val fence: EGLSync,
        val imageHandle: Long,
        val sourceTextureId: Int,
        val sourceImage: StabilizationImage,
    )

    private val pendingSourceLeases = ArrayDeque<PendingSourceLease>()

    private val mesh = MgcEisMesh()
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
    private var outputTextureId = 0
    private var outputFramebufferId = 0
    private var width = 0
    private var height = 0
    private var loggedImportFailure = false
    private var loggedZeroCopy = false

    /**
     * Attempts the zero-copy path. The source Image is transferred to a deferred lease only when
     * an EGL fence is successfully inserted; otherwise the caller retains ownership for fallback.
     */
    fun render(frame: StabilizationFrame): Frame? {
        reapCompletedSourceLeases()
        while (pendingSourceLeases.size >= MAX_PENDING_SOURCE_LEASES) {
            awaitAndReleaseOldestSourceLease()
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
        // Never rebind a texture still referenced by pending GPU work. Each in-flight fence
        // therefore owns a stable EGLImage + OES texture pair.
        val sourceTextureId = GlUtils.createOESTexture()
        if (sourceTextureId == 0) {
            GlesHardwareBufferImage.destroy(imageHandle)
            return null
        }
        var sourceSamplingStarted = false
        var sourceLeaseTransferred = false

        return try {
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
            sourceSamplingStarted = true
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES31.glMemoryBarrier(
                GLES31.GL_FRAMEBUFFER_BARRIER_BIT or GLES31.GL_TEXTURE_FETCH_BARRIER_BIT,
            )
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            if (!loggedZeroCopy) {
                loggedZeroCopy = true
                PLog.i(tag, "MGC HardwareBuffer EGLImage renderer active")
            }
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
            if (fence != EGL15.EGL_NO_SYNC) {
                pendingSourceLeases.addLast(
                    PendingSourceLease(
                        display = display,
                        fence = fence,
                        imageHandle = imageHandle,
                        sourceTextureId = sourceTextureId,
                        sourceImage = frame.image,
                    ),
                )
                sourceLeaseTransferred = true
                Frame(
                    frame.timestampNs,
                    outputTextureId,
                    width,
                    height,
                    sourceImageDeferredClose = true,
                )
            } else {
                // Compatibility fallback only when the EGL context cannot create a fence.
                GLES30.glFinish()
                sourceSamplingStarted = false
                Frame(frame.timestampNs, outputTextureId, width, height)
            }
        } catch (error: RuntimeException) {
            PLog.w(tag, "MGC EGLImage draw failed ts=${frame.timestampNs}: ${error.message}")
            null
        } finally {
            if (!sourceLeaseTransferred) {
                if (sourceSamplingStarted) runCatching { GLES30.glFinish() }
                GlesHardwareBufferImage.destroy(imageHandle)
                GLES30.glDeleteTextures(1, intArrayOf(sourceTextureId), 0)
            }
        }
    }

    /** Poll completed source fences without blocking the encoder render loop. */
    private fun reapCompletedSourceLeases() {
        while (pendingSourceLeases.isNotEmpty()) {
            val lease = pendingSourceLeases.peekFirst()
            val result = EGL15.eglClientWaitSync(
                lease.display,
                lease.fence,
                EGL15.EGL_SYNC_FLUSH_COMMANDS_BIT,
                0L,
            )
            when (result) {
                EGL15.EGL_CONDITION_SATISFIED -> releaseSourceLease(pendingSourceLeases.removeFirst())
                EGL15.EGL_TIMEOUT_EXPIRED -> return
                else -> {
                    PLog.w(tag, "MGC EGL fence poll failed result=$result; forcing GL completion")
                    runCatching { GLES30.glFinish() }
                    releaseAllSourceLeases()
                    return
                }
            }
        }
    }

    /** Bound outstanding ImageReader leases; wait only when the GPU is four frames behind. */
    private fun awaitAndReleaseOldestSourceLease() {
        val lease = pendingSourceLeases.peekFirst() ?: return
        val result = EGL15.eglClientWaitSync(
            lease.display,
            lease.fence,
            EGL15.EGL_SYNC_FLUSH_COMMANDS_BIT,
            EGL15.EGL_FOREVER,
        )
        if (result != EGL15.EGL_CONDITION_SATISFIED) {
            PLog.w(tag, "MGC EGL fence wait failed result=$result; forcing GL completion")
            runCatching { GLES30.glFinish() }
            releaseAllSourceLeases()
        } else {
            releaseSourceLease(pendingSourceLeases.removeFirst())
        }
    }

    private fun releaseSourceLease(lease: PendingSourceLease) {
        runCatching { EGL15.eglDestroySync(lease.display, lease.fence) }
        GlesHardwareBufferImage.destroy(lease.imageHandle)
        lease.sourceImage.close()
        GLES30.glDeleteTextures(1, intArrayOf(lease.sourceTextureId), 0)
    }

    private fun releaseAllSourceLeases() {
        while (pendingSourceLeases.isNotEmpty()) {
            releaseSourceLease(pendingSourceLeases.removeFirst())
        }
    }

    /** Context loss cancels the old GL work; retire its outstanding source buffer leases. */
    private fun closeSourceLeasesAfterContextLoss() {
        while (pendingSourceLeases.isNotEmpty()) {
            val lease = pendingSourceLeases.removeFirst()
            runCatching { EGL15.eglDestroySync(lease.display, lease.fence) }
            runCatching { GlesHardwareBufferImage.destroy(lease.imageHandle) }
            lease.sourceImage.close()
            runCatching {
                GLES30.glDeleteTextures(1, intArrayOf(lease.sourceTextureId), 0)
            }
        }
    }

    fun resetAfterContextLoss() {
        programId = 0
        positionLocation = -1
        textureCoordinateLocation = -1
        sourceSamplerLocation = -1
        closeSourceLeasesAfterContextLoss()
        outputTextureId = 0
        outputFramebufferId = 0
        width = 0
        height = 0
        mesh.resetAfterContextLoss()
    }

    fun release() {
        if (pendingSourceLeases.isNotEmpty()) {
            // Pay one teardown-only wait rather than blocking once on every frame.
            runCatching { GLES30.glFinish() }
            releaseAllSourceLeases()
        }
        if (outputTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(outputTextureId), 0)
        }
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
        outputTextureId = createTexture(requestedWidth, requestedHeight)
        if (outputTextureId == 0 || !createOutputTarget(outputTextureId)) {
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
        const val MAX_PENDING_SOURCE_LEASES = 4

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
