package com.hinnka.mycamera.video

/**
 * Shared, allocation-free settings read directly by the preview and encoder GL threads.
 * The depth texture itself is published through the existing thread-safe depth-map path.
 */
enum class CinematicMode {
    OFF,
    LITE,
    AI,
}

enum class CinematicBlurStyle(val displayName: String, val shaderId: Int) {
    NORMAL("Normal", 0),
    SWIRLY("Swirly", 1),
    ANAMORPHIC("Anamorphic", 2),
    POLYGON("Polygon", 3),
    CAT_EYE("Cat's Eye", 4),
}

object CinematicVideoState {
    @Volatile var mode: CinematicMode = CinematicMode.OFF
    @Volatile var aperture: Float = 8f
    @Volatile var edgeSoftness: Float = 1f
    @Volatile var blurStyle: CinematicBlurStyle = CinematicBlurStyle.NORMAL
    @Volatile var focusX: Float = 0.5f
    @Volatile var focusY: Float = 0.5f

    val isEnabled: Boolean
        get() = mode != CinematicMode.OFF

    val blurStrength: Float
        get() = if (mode == CinematicMode.LITE) 0.55f else 1f
}
