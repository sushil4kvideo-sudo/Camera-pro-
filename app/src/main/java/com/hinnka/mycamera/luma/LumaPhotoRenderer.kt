package com.hinnka.mycamera.luma

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import com.datarohit.luma.gl.ColorProfiles
import com.datarohit.luma.gl.EglCore
import com.datarohit.luma.gl.FrameShader
import com.datarohit.luma.gl.Lut3d
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Still-image adapter around Luma's upstream FrameShader/ColorProfiles implementation. */
object LumaPhotoRenderer {
    private const val TAG = "LumaPhotoRenderer"
    private const val MAX_STILL_PIXELS = 18_000_000L
    private val identityGeometry = floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)
    private val flipYTextureMatrix = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 1f, 0f, 1f,
    )

    fun applyIfEnabled(
        context: Context,
        source: Bitmap,
        stage: String = "still",
    ): Bitmap {
        val settings = LumaEngineSettings.read(context)
        if (!settings.photoEnabled) {
            Log.d(TAG, "LUMA_PHOTO skipped: stage=$stage reason=disabled")
            return source
        }
        if (source.isRecycled) {
            Log.w(TAG, "LUMA_PHOTO skipped: stage=$stage reason=source-recycled")
            return source
        }

        Log.i(
            TAG,
            "LUMA_PHOTO begin: stage=$stage size=${source.width}x${source.height} " +
                "look=${settings.look.name} lutMix=${settings.lutMix}",
        )
        val result = runCatching { apply(source, settings) }
            .onFailure {
                Log.e(TAG, "LUMA_PHOTO failed: stage=$stage; keeping the Camera Pro render", it)
            }
            .getOrDefault(source)
        if (result === source) {
            Log.w(TAG, "LUMA_PHOTO produced no replacement bitmap: stage=$stage")
        } else {
            Log.i(
                TAG,
                "LUMA_PHOTO applied: stage=$stage output=${result.width}x${result.height} " +
                    "look=${settings.look.name}",
            )
        }
        return result
    }

    @Synchronized
    private fun apply(source: Bitmap, settings: LumaEngineSettings): Bitmap {
        val pixelCount = source.width.toLong() * source.height.toLong()
        require(pixelCount in 1..MAX_STILL_PIXELS) {
            "Luma still pass skipped for ${source.width}x${source.height}; memory-safe limit is $MAX_STILL_PIXELS pixels"
        }
        val egl = EglCore()
        var surface: EGLSurface? = null
        var shader: FrameShader? = null
        val textures = IntArray(3)
        val framebuffer = IntArray(1)
        var uploadCopy: Bitmap? = null
        try {
            surface = egl.createPbuffer(16, 16)
            egl.makeCurrent(surface)
            val maxTexture = IntArray(1).also {
                GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0)
            }[0]
            require(source.width <= maxTexture && source.height <= maxTexture) {
                "Luma still ${source.width}x${source.height} exceeds GL_MAX_TEXTURE_SIZE=$maxTexture"
            }

            val input = if (source.config == Bitmap.Config.ARGB_8888) source else {
                source.copy(Bitmap.Config.ARGB_8888, false).also { uploadCopy = it }
            }
            shader = FrameShader(external = false)
            GLES30.glGenTextures(3, textures, 0)

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[0])
            setLinearClamp(GLES30.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, input, 0)

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[1])
            setLinearClamp(GLES30.GL_TEXTURE_2D)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                source.width, source.height, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glGenFramebuffers(1, framebuffer, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer[0])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, textures[1], 0,
            )
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
                "Luma still framebuffer is incomplete"
            }

            val lut: Lut3d = ColorProfiles.build(settings.look)
            uploadLut(textures[2], lut)
            GLES30.glViewport(0, 0, source.width, source.height)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            shader.draw(
                texture = textures[0],
                texMatrix = flipYTextureMatrix,
                geom = identityGeometry,
                outW = source.width,
                outH = source.height,
                p = settings.shadeParams(),
                lutTexture = textures[2],
                lutSize = lut.size,
                monitors = false,
                engine = settings.engineStage(),
            )

            val output = ByteBuffer.allocateDirect(source.width * source.height * 4)
                .order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(
                0, 0, source.width, source.height,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, output,
            )
            check(GLES30.glGetError() == GLES30.GL_NO_ERROR) { "Luma still GL readback failed" }
            output.rewind()
            return Bitmap.createBitmap(
                source.width,
                source.height,
                Bitmap.Config.ARGB_8888,
                false,
                source.colorSpace ?: android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB),
            ).also { it.copyPixelsFromBuffer(output) }
        } finally {
            uploadCopy?.takeIf { it !== source && !it.isRecycled }?.recycle()
            if (surface != null) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                if (framebuffer[0] != 0) GLES30.glDeleteFramebuffers(1, framebuffer, 0)
                if (textures.any { it != 0 }) GLES30.glDeleteTextures(3, textures, 0)
                shader?.release()
                egl.releaseSurface(surface)
            }
            egl.release()
        }
    }

    private fun uploadLut(textureId: Int, lut: Lut3d) {
        val bytes = ByteBuffer.allocateDirect(lut.data.size).order(ByteOrder.nativeOrder())
        lut.data.forEach { bytes.put((it * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()) }
        bytes.rewind()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, textureId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB8,
            lut.size, lut.size, lut.size, 0,
            GLES30.GL_RGB, GLES30.GL_UNSIGNED_BYTE, bytes,
        )
        setLinearClamp(GLES30.GL_TEXTURE_3D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun setLinearClamp(target: Int) {
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        if (target == GLES30.GL_TEXTURE_3D) {
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        }
    }
}
