package com.hinnka.mycamera.lut

import com.hinnka.mycamera.model.ColorRecipeParams
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoArtEffectShaderActivationTest {

    @Test
    fun offEffectDoesNotInjectTheLargeArtShaderIntoCameraPreview() {
        val variant = PreviewColorShaderVariant.forPass(
            textureSource = PreviewColorTextureSource.TEXTURE_2D,
            params = ColorRecipeParams(videoArtEffect = "off"),
            lutConfig = null,
            lutEnabled = false,
            videoLogEnabled = false,
        )

        assertFalse(variant.includeVideoArtEffects)
        val shader = PreviewColorShader.source(variant)
        assertFalse(shader.contains("float videoArtHash"))
        assertFalse(shader.contains("vec3 applyVideoArtEffect"))
        assertFalse(shader.contains("transformVideoArtUv(uvCoord"))
    }

    @Test
    fun selectedVideoEffectInjectsTheArtShader() {
        val variant = PreviewColorShaderVariant.forPass(
            textureSource = PreviewColorTextureSource.TEXTURE_2D,
            params = ColorRecipeParams(videoArtEffect = "crt_tv"),
            lutConfig = null,
            lutEnabled = false,
            videoLogEnabled = false,
        )

        assertTrue(variant.includeVideoArtEffects)
        val shader = PreviewColorShader.source(variant)
        assertTrue(shader.contains("float videoArtHash"))
        assertTrue(shader.contains("vec3 applyVideoArtEffect"))
        assertTrue(shader.contains("transformVideoArtUv(uvCoord"))
    }

    @Test
    fun edgeBasedLooksUseDenoisedLuminanceAndCleanPencilShading() {
        val variant = PreviewColorShaderVariant.forPass(
            textureSource = PreviewColorTextureSource.TEXTURE_2D,
            params = ColorRecipeParams(videoArtEffect = "pencil_sketch"),
            lutConfig = null,
            lutEnabled = false,
            videoLogEnabled = false,
        )

        val shader = PreviewColorShader.source(variant)
        assertTrue(shader.contains("float videoArtDenoisedLuma"))
        assertTrue(shader.contains("analysisLuma = videoArtDenoisedLuma(uv)"))
        assertTrue(shader.contains("float shadowTone = pow"))
        assertFalse(shader.contains("float hatch = step"))
    }

    @Test
    fun unknownPersistedEffectKeyFallsBackToOff() {
        val variant = PreviewColorShaderVariant.forPass(
            textureSource = PreviewColorTextureSource.TEXTURE_2D,
            params = ColorRecipeParams(videoArtEffect = "old_unknown_key"),
            lutConfig = null,
            lutEnabled = false,
            videoLogEnabled = false,
        )

        assertFalse(variant.includeVideoArtEffects)
    }
}
