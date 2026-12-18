package com.hinnka.mycamera.lut

import android.opengl.GLES30
import com.hinnka.mycamera.ml.SubjectMask
import com.hinnka.mycamera.ml.SubjectMaskRegion
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

internal data class SubjectMaskTextureBinding(
    val available: Boolean,
    val region: SubjectMaskRegion,
)

/** Latest-only subject-mask upload; all GL calls are confined to the owning context thread. */
internal class CinematicSubjectMaskTexture {
    private val pendingMask = AtomicReference<SubjectMask?>(null)
    private var uploadedMask: SubjectMask? = null
    private var textureId = 0
    private var textureWidth = 0
    private var textureHeight = 0
    private var pixelBuffer: ByteBuffer? = null

    fun setSubjectMask(mask: SubjectMask?) {
        pendingMask.set(mask)
    }

    fun bindAndUpload(textureUnit: Int): SubjectMaskTextureBinding {
        val nextMask = pendingMask.get()
        if (nextMask !== uploadedMask) {
            upload(nextMask)
            uploadedMask = nextMask
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + textureUnit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        return SubjectMaskTextureBinding(
            available = textureId != 0 && uploadedMask != null,
            region = uploadedMask?.region ?: SubjectMaskRegion.FULL,
        )
    }

    private fun upload(mask: SubjectMask?) {
        if (mask == null) {
            if (textureId != 0) GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
            textureWidth = 0
            textureHeight = 0
            pixelBuffer = null
            return
        }
        if (mask.width <= 0 || mask.height <= 0 ||
            mask.values.size.toLong() != mask.width.toLong() * mask.height.toLong()
        ) return

        if (textureId == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            textureId = ids[0]
        }
        if (textureId == 0) return

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val byteCount = mask.width * mask.height
        if (pixelBuffer == null || pixelBuffer?.capacity() != byteCount) {
            pixelBuffer = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        }
        val pixels = requireNotNull(pixelBuffer)
        pixels.clear()
        mask.values.forEach { value ->
            pixels.put((value.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
        }
        pixels.position(0)

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        if (textureWidth != mask.width || textureHeight != mask.height) {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8,
                mask.width, mask.height, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, pixels,
            )
            textureWidth = mask.width
            textureHeight = mask.height
        } else {
            GLES30.glTexSubImage2D(
                GLES30.GL_TEXTURE_2D, 0, 0, 0, mask.width, mask.height,
                GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, pixels,
            )
        }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun resetAfterContextLoss() {
        textureId = 0
        textureWidth = 0
        textureHeight = 0
        uploadedMask = null
        pixelBuffer = null
    }

    fun release() {
        if (textureId != 0) GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
        textureId = 0
        textureWidth = 0
        textureHeight = 0
        uploadedMask = null
        pixelBuffer = null
        pendingMask.set(null)
    }
}
