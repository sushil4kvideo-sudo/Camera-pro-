package com.hinnka.mycamera.lut

import android.opengl.GLES30
import com.hinnka.mycamera.ml.RelativeDepthMap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Small single-channel relative-depth texture shared by the live preview and encoder shaders.
 * CPU inference publishes immutable maps; upload and texture ownership stay on the GL thread.
 */
internal class HumanVisionDepthTexture {
    private val pendingMap = AtomicReference<RelativeDepthMap?>(null)
    private var uploadedMap: RelativeDepthMap? = null
    private var textureId = 0
    private var textureWidth = 0
    private var textureHeight = 0

    fun setDepthMap(map: RelativeDepthMap?) {
        pendingMap.set(map)
    }

    fun bindAndUpload(textureUnit: Int): Boolean {
        val nextMap = pendingMap.get()
        if (nextMap !== uploadedMap) {
            upload(nextMap)
            uploadedMap = nextMap
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + textureUnit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        return textureId != 0
    }

    private fun upload(map: RelativeDepthMap?) {
        if (map == null) {
            if (textureId != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
                textureId = 0
            }
            textureWidth = 0
            textureHeight = 0
            return
        }
        if (map.width <= 0 || map.height <= 0 || map.values.size != map.width * map.height) return

        if (textureId == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            textureId = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        }

        val pixelBuffer = ByteBuffer.allocateDirect(map.values.size)
            .order(ByteOrder.nativeOrder())
        map.values.forEach { value ->
            val normalized = if (value.isFinite()) value.coerceIn(0f, 1f) else 0.5f
            pixelBuffer.put((normalized * 255f).roundToInt().toByte())
        }
        pixelBuffer.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        if (textureWidth != map.width || textureHeight != map.height) {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_R8,
                map.width,
                map.height,
                0,
                GLES30.GL_RED,
                GLES30.GL_UNSIGNED_BYTE,
                pixelBuffer,
            )
            textureWidth = map.width
            textureHeight = map.height
        } else {
            GLES30.glTexSubImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                0,
                0,
                map.width,
                map.height,
                GLES30.GL_RED,
                GLES30.GL_UNSIGNED_BYTE,
                pixelBuffer,
            )
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun resetAfterContextLoss() {
        textureId = 0
        textureWidth = 0
        textureHeight = 0
        uploadedMap = null
    }

    fun release() {
        if (textureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
        }
        textureId = 0
        textureWidth = 0
        textureHeight = 0
        uploadedMap = null
        pendingMap.set(null)
    }
}
