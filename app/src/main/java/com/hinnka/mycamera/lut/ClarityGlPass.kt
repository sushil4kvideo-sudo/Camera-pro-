package com.hinnka.mycamera.lut

import android.opengl.GLES30
import android.opengl.Matrix
import com.hinnka.mycamera.utils.PLog

/** Multi-scale luminance clarity pass for frames being written directly to the video encoder. */
internal class ClarityGlPass(private val logTag: String) {
    companion object {
        private const val LEVELS = 3
        private val VERTEX = """
            #version 300 es
            in vec4 aPosition;
            in vec2 aTexCoord;
            uniform mat4 uMVPMatrix;
            out vec2 vTexCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTexCoord = aTexCoord;
            }
        """.trimIndent()
        private val COPY_FRAGMENT = """
            #version 300 es
            precision highp float;
            in vec2 vTexCoord;
            uniform sampler2D uInputTexture;
            out vec4 fragColor;
            void main() { fragColor = texture(uInputTexture, vTexCoord); }
        """.trimIndent()
    }

    private var downsampleProgram = 0
    private var compositeProgram = 0
    private var copyProgram = 0
    private val textures = IntArray(LEVELS)
    private val framebuffers = IntArray(LEVELS)
    private val widths = IntArray(LEVELS)
    private val heights = IntArray(LEVELS)
    private var configuredWidth = 0
    private var configuredHeight = 0
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var lastFailureSize: String? = null

    fun prepare(width: Int, height: Int): Boolean =
        ensurePrograms() && ensureFramebuffers(width, height)

    /**
     * Render the clarity result into targetFramebufferId. A framebuffer of 0 means the encoder
     * surface. On a GL failure, copy the graded source unchanged so recording can continue.
     */
    fun renderToFramebuffer(
        sourceTextureId: Int,
        targetFramebufferId: Int,
        width: Int,
        height: Int,
        strength: Float,
        drawQuad: (Int) -> Unit,
    ): Boolean {
        if (sourceTextureId == 0 || width <= 0 || height <= 0) return false
        val rendered = if (prepare(width, height)) {
            render(sourceTextureId, targetFramebufferId, width, height, strength, drawQuad)
        } else {
            false
        }
        if (rendered) {
            lastFailureSize = null
            return true
        }
        val size = "${width}x${height}"
        if (lastFailureSize != size) {
            PLog.w(logTag, "Realtime Clarity unavailable at $size; keeping the graded frame unchanged")
            lastFailureSize = size
        }
        return copyToFramebuffer(sourceTextureId, targetFramebufferId, width, height, drawQuad)
    }

    private fun ensurePrograms(): Boolean {
        if (downsampleProgram != 0 && compositeProgram != 0 && copyProgram != 0) return true
        var vertex = 0
        var downsample = 0
        var composite = 0
        var copy = 0
        try {
            vertex = GlUtils.compileShader(GLES30.GL_VERTEX_SHADER, VERTEX)
            downsample = GlUtils.compileShader(GLES30.GL_FRAGMENT_SHADER, ClarityShaders.DOWNSAMPLE)
            composite = GlUtils.compileShader(GLES30.GL_FRAGMENT_SHADER, ClarityShaders.COMPOSITE)
            copy = GlUtils.compileShader(GLES30.GL_FRAGMENT_SHADER, COPY_FRAGMENT)
            if (vertex == 0 || downsample == 0 || composite == 0 || copy == 0) {
                PLog.e(logTag, "Failed to compile realtime Clarity shaders")
                return false
            }
            downsampleProgram = GlUtils.linkProgram(vertex, downsample)
            compositeProgram = GlUtils.linkProgram(vertex, composite)
            copyProgram = GlUtils.linkProgram(vertex, copy)
            if (downsampleProgram == 0 || compositeProgram == 0 || copyProgram == 0) {
                PLog.e(logTag, "Failed to link realtime Clarity shaders")
                releasePrograms()
                return false
            }
            return true
        } finally {
            if (vertex != 0) GLES30.glDeleteShader(vertex)
            if (downsample != 0) GLES30.glDeleteShader(downsample)
            if (composite != 0) GLES30.glDeleteShader(composite)
            if (copy != 0) GLES30.glDeleteShader(copy)
        }
    }

    private fun ensureFramebuffers(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        if (configuredWidth == width && configuredHeight == height &&
            textures.all { it != 0 } && framebuffers.all { it != 0 }
        ) return true

        val maxSize = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxSize, 0)
        if (width > maxSize[0] || height > maxSize[0]) {
            PLog.e(logTag, "Clarity target ${width}x$height exceeds GL_MAX_TEXTURE_SIZE=${maxSize[0]}")
            return false
        }

        releaseFramebuffers()
        var levelWidth = width
        var levelHeight = height
        for (level in 0 until LEVELS) {
            levelWidth = maxOf(1, (levelWidth + 1) / 2)
            levelHeight = maxOf(1, (levelHeight + 1) / 2)
            val target = createFramebuffer(levelWidth, levelHeight, "pyramid[$level]") ?: run {
                releaseFramebuffers()
                return false
            }
            textures[level] = target.first
            framebuffers[level] = target.second
            widths[level] = levelWidth
            heights[level] = levelHeight
        }
        configuredWidth = width
        configuredHeight = height
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return true
    }

    private fun createFramebuffer(width: Int, height: Int, label: String): Pair<Int, Int>? {
        val texture = IntArray(1)
        val framebuffer = IntArray(1)
        GLES30.glGenTextures(1, texture, 0)
        if (texture[0] == 0) return null
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture[0])
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA16F, width, height)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenFramebuffers(1, framebuffer, 0)
        if (framebuffer[0] == 0) {
            GLES30.glDeleteTextures(1, texture, 0)
            return null
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture[0], 0,
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        val error = GLES30.glGetError()
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE || error != GLES30.GL_NO_ERROR) {
            PLog.e(logTag, "Clarity $label framebuffer failed: status=$status glError=$error")
            GLES30.glDeleteFramebuffers(1, framebuffer, 0)
            GLES30.glDeleteTextures(1, texture, 0)
            return null
        }
        return texture[0] to framebuffer[0]
    }

    private fun render(
        sourceTextureId: Int,
        targetFramebufferId: Int,
        width: Int,
        height: Int,
        strength: Float,
        drawQuad: (Int) -> Unit,
    ): Boolean {
        val upstreamError = GLES30.glGetError()
        if (upstreamError != GLES30.GL_NO_ERROR) {
            PLog.e(logTag, "Clarity skipped after upstream GL error 0x${Integer.toHexString(upstreamError)}")
            return false
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        var inputTexture = sourceTextureId
        var inputWidth = width
        var inputHeight = height
        for (level in 0 until LEVELS) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffers[level])
            GLES30.glViewport(0, 0, widths[level], heights[level])
            GLES30.glUseProgram(downsampleProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTexture)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(downsampleProgram, "uInputTexture"), 0)
            GLES30.glUniform2f(
                GLES30.glGetUniformLocation(downsampleProgram, "uInputTexelSize"),
                1f / inputWidth.toFloat(), 1f / inputHeight.toFloat(),
            )
            GLES30.glUniform1i(
                GLES30.glGetUniformLocation(downsampleProgram, "uInputIsLuma"),
                if (level == 0) 0 else 1,
            )
            GLES30.glUniformMatrix4fv(
                GLES30.glGetUniformLocation(downsampleProgram, "uMVPMatrix"), 1, false, identity, 0,
            )
            drawQuad(downsampleProgram)
            val error = GLES30.glGetError()
            if (error != GLES30.GL_NO_ERROR) {
                PLog.e(logTag, "Clarity pyramid[$level] failed: glError=0x${Integer.toHexString(error)}")
                return false
            }
            inputTexture = textures[level]
            inputWidth = widths[level]
            inputHeight = heights[level]
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFramebufferId)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(compositeProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTextureId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProgram, "uInputTexture"), 0)
        val lumaSamplers = arrayOf("uFineLumaTexture", "uMediumLumaTexture", "uCoarseLumaTexture")
        for (level in 0 until LEVELS) {
            val unit = level + 1
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[level])
            GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProgram, lumaSamplers[level]), unit)
        }
        GLES30.glUniform1f(
            GLES30.glGetUniformLocation(compositeProgram, "uClarity"),
            strength.coerceIn(-1f, 1f),
        )
        GLES30.glUniformMatrix4fv(
            GLES30.glGetUniformLocation(compositeProgram, "uMVPMatrix"), 1, false, identity, 0,
        )
        drawQuad(compositeProgram)
        val error = GLES30.glGetError()
        clearBindings()
        if (error != GLES30.GL_NO_ERROR) {
            PLog.e(logTag, "Clarity composite failed: glError=0x${Integer.toHexString(error)}")
            return false
        }
        return true
    }

    private fun copyToFramebuffer(
        sourceTextureId: Int,
        targetFramebufferId: Int,
        width: Int,
        height: Int,
        drawQuad: (Int) -> Unit,
    ): Boolean {
        if (sourceTextureId == 0 || width <= 0 || height <= 0) return false
        if (copyProgram == 0 && !ensurePrograms() && copyProgram == 0) return false
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFramebufferId)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(copyProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTextureId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(copyProgram, "uInputTexture"), 0)
        GLES30.glUniformMatrix4fv(
            GLES30.glGetUniformLocation(copyProgram, "uMVPMatrix"), 1, false, identity, 0,
        )
        drawQuad(copyProgram)
        val error = GLES30.glGetError()
        clearBindings()
        if (error != GLES30.GL_NO_ERROR) {
            PLog.e(logTag, "Clarity fallback copy failed: glError=0x${Integer.toHexString(error)}")
            return false
        }
        return true
    }

    private fun clearBindings() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        for (unit in LEVELS downTo 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUseProgram(0)
    }

    private fun releaseFramebuffers() {
        for (level in 0 until LEVELS) {
            if (textures[level] != 0) GLES30.glDeleteTextures(1, intArrayOf(textures[level]), 0)
            if (framebuffers[level] != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffers[level]), 0)
            textures[level] = 0
            framebuffers[level] = 0
            widths[level] = 0
            heights[level] = 0
        }
        configuredWidth = 0
        configuredHeight = 0
    }

    private fun releasePrograms() {
        GlUtils.deleteProgram(downsampleProgram)
        GlUtils.deleteProgram(compositeProgram)
        GlUtils.deleteProgram(copyProgram)
        downsampleProgram = 0
        compositeProgram = 0
        copyProgram = 0
    }

    fun release() {
        clearBindings()
        releaseFramebuffers()
        releasePrograms()
    }
}
