package com.hinnka.mycamera.luma

import android.content.Context
import com.datarohit.luma.gl.ColorLook
import com.datarohit.luma.gl.EngineStage
import com.datarohit.luma.gl.ShadeParams

/** Persisted Camera Pro controls backed by Luma's upstream FrameShader and colour-profile code. */
data class LumaEngineSettings(
    val photoEnabled: Boolean = false,
    val videoEnabled: Boolean = false,
    val look: ColorLook = ColorLook.NATURAL,
    val lutMix: Float = 0.65f,
    val exposureEv: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 1f,
    val sharpening: Float = 0.18f,
    val grain: Float = 0.004f,
) {
    fun shadeParams() = ShadeParams(
        lutMix = lutMix.coerceIn(0f, 1f),
        warmth = warmth.coerceIn(-1f, 1f),
        tint = tint.coerceIn(-1f, 1f),
        saturation = saturation.coerceIn(0f, 2f),
        exposure = exposureEv.coerceIn(-2f, 2f),
    )

    fun engineStage(seed: Float = 0f) = EngineStage(
        tone = 0,
        inputLog = false,
        grain = grain.coerceIn(0f, 0.04f),
        seed = seed,
        sharpen = sharpening.coerceIn(0f, 1f),
    )

    companion object {
        private const val PREFS = "luma_engine_settings"

        fun read(context: Context): LumaEngineSettings {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val defaults = LumaEngineSettings()
            val lookName = prefs.getString("look", defaults.look.name)
            return LumaEngineSettings(
                photoEnabled = prefs.getBoolean("photo_enabled", defaults.photoEnabled),
                videoEnabled = prefs.getBoolean("video_enabled", defaults.videoEnabled),
                look = ColorLook.entries.firstOrNull { it.name == lookName } ?: defaults.look,
                lutMix = prefs.getFloat("lut_mix", defaults.lutMix).coerceIn(0f, 1f),
                exposureEv = prefs.getFloat("exposure_ev", defaults.exposureEv).coerceIn(-2f, 2f),
                warmth = prefs.getFloat("warmth", defaults.warmth).coerceIn(-1f, 1f),
                tint = prefs.getFloat("tint", defaults.tint).coerceIn(-1f, 1f),
                saturation = prefs.getFloat("saturation", defaults.saturation).coerceIn(0f, 2f),
                sharpening = prefs.getFloat("sharpening", defaults.sharpening).coerceIn(0f, 1f),
                grain = prefs.getFloat("grain", defaults.grain).coerceIn(0f, 0.04f),
            )
        }

        fun update(
            context: Context,
            transform: (LumaEngineSettings) -> LumaEngineSettings,
        ): LumaEngineSettings {
            val next = transform(read(context))
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("photo_enabled", next.photoEnabled)
                .putBoolean("video_enabled", next.videoEnabled)
                .putString("look", next.look.name)
                .putFloat("lut_mix", next.lutMix.coerceIn(0f, 1f))
                .putFloat("exposure_ev", next.exposureEv.coerceIn(-2f, 2f))
                .putFloat("warmth", next.warmth.coerceIn(-1f, 1f))
                .putFloat("tint", next.tint.coerceIn(-1f, 1f))
                .putFloat("saturation", next.saturation.coerceIn(0f, 2f))
                .putFloat("sharpening", next.sharpening.coerceIn(0f, 1f))
                .putFloat("grain", next.grain.coerceIn(0f, 0.04f))
                .apply()
            return next
        }
    }
}
