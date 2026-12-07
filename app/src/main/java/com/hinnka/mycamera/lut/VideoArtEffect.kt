package com.hinnka.mycamera.lut

/**
 * Video-only artistic looks. The persisted key lives in ColorRecipeParams so preview,
 * realtime encoding and gallery export all consume the same selection.
 */
enum class VideoArtEffect(
    val key: String,
    val title: String,
    val shaderValue: Int,
) {
    OFF("off", "Off", 0),
    VIVID_COLORS("vivid_colors", "Vivid colors", 1),
    BRIGHTEN_DARK_SCENES("brighten_dark_scenes", "Brighten dark scenes", 2),
    ASCII_ART("ascii_art", "ASCII art", 3),
    COMIC_BOOK("comic_book", "Comic book", 4),
    CRT_TV("crt_tv", "CRT TV", 5),
    NEON_EDGES("neon_edges", "Neon edges", 6),
    NIGHT_VISION("night_vision", "Night vision", 7),
    OLD_FILM("old_film", "Old film", 8),
    PENCIL_SKETCH("pencil_sketch", "Pencil sketch", 9),
    POP_ART("pop_art", "Pop art", 10),
    RAINBOW("rainbow", "Rainbow", 11),
    RETRO_HANDHELD("retro_handheld", "Retro handheld", 12),
    RETRO_PC("retro_pc", "Retro PC", 13),
    THERMAL_CAMERA("thermal_camera", "Thermal camera", 14),
    TILT_SHIFT("tilt_shift", "Tilt-shift (miniature)", 15),
    TINY_PLANET("tiny_planet", "Tiny planet", 16);

    companion object {
        fun fromKey(key: String?): VideoArtEffect =
            entries.firstOrNull { it.key == key } ?: OFF
    }
}

/**
 * Shared GLSL for the viewfinder, hardware recording renderer and Media3 export path.
 * Keeping one implementation prevents the selected effect from looking different in
 * the live preview and the encoded file.
 */
internal object VideoArtEffectShader {
    val GLSL = """
        const float VIDEO_ART_PI = 3.14159265359;

        float videoArtLuma(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        float videoArtHash(vec2 p) {
            return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
        }

        vec3 videoArtHsvToRgb(vec3 c) {
            vec3 p = abs(fract(c.xxx + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
            return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
        }

        vec2 transformVideoArtUv(vec2 uv, int effect) {
            if (effect == 3) {
                return (floor(uv * vec2(88.0, 54.0)) + 0.5) / vec2(88.0, 54.0);
            }
            if (effect == 12) {
                return (floor(uv * vec2(160.0, 144.0)) + 0.5) / vec2(160.0, 144.0);
            }
            if (effect == 13) {
                return (floor(uv * vec2(640.0, 400.0)) + 0.5) / vec2(640.0, 400.0);
            }
            if (effect == 16) {
                vec2 p = (uv - vec2(0.5)) * 2.0;
                p.x *= max(uAspectRatio, 0.1);
                float radius = length(p);
                float angle = atan(p.y, p.x);
                return vec2(fract(angle / (2.0 * VIDEO_ART_PI) + 0.5), 1.0 - radius);
            }
            return uv;
        }

        vec3 applyVideoArtEffect(vec3 source, vec2 uv, int effect, float timeSeconds) {
            if (effect == 0) return source;
            vec3 color = clamp(source, 0.0, 1.0);
            float luma = videoArtLuma(color);
            float edge = length(vec2(dFdx(luma), dFdy(luma)));

            // Vivid colors: selective saturation lift, with reduced boost on already vivid tones.
            if (effect == 1) {
                float saturation = max(max(color.r, color.g), color.b) -
                    min(min(color.r, color.g), color.b);
                float boost = 1.0 + 0.72 * (1.0 - saturation);
                return clamp(mix(vec3(luma), color, boost), 0.0, 1.0);
            }

            // Brighten dark scenes: lift shadows while protecting midtones and highlights.
            if (effect == 2) {
                float shadowMask = 1.0 - smoothstep(0.18, 0.82, luma);
                float lifted = pow(max(luma, 0.0), 0.68);
                return clamp(color + (lifted - luma) * shadowMask, 0.0, 1.0);
            }

            // ASCII art: luminance-selected glyph-like cells on a monochrome canvas.
            if (effect == 3) {
                vec2 grid = floor(uv * vec2(88.0, 54.0));
                vec2 glyph = fract(uv * vec2(88.0, 54.0));
                vec2 pixel = floor(glyph * vec2(5.0, 7.0));
                float seed = videoArtHash(grid);
                float strokes = step(0.48, fract(
                    pixel.x * 0.31 + pixel.y * 0.19 + seed * 3.7
                ));
                float glyphBody = step(0.08, glyph.x) * step(glyph.x, 0.92) *
                    step(0.06, glyph.y) * step(glyph.y, 0.94);
                float ink = glyphBody * strokes * smoothstep(0.05, 0.92, luma);
                float paper = 0.94 - ink * 0.82;
                return vec3(paper);
            }

            // Comic book: hard posterized tones plus halftone dots and dark contours.
            if (effect == 4) {
                vec3 poster = floor(color * 4.0 + 0.5) / 4.0;
                vec2 dotUv = fract(uv * vec2(118.0, 74.0)) - 0.5;
                float dots = 1.0 - smoothstep(0.08, 0.30, length(dotUv));
                float contour = smoothstep(0.035, 0.11, edge);
                poster *= mix(1.0, 0.66, dots * (1.0 - luma * 0.55));
                return clamp(mix(poster, vec3(0.025), contour * 0.85), 0.0, 1.0);
            }

            // CRT TV: phosphor scanlines, subtle RGB triads and a curved-screen vignette.
            if (effect == 5) {
                float scan = 0.84 + 0.16 * sin(uv.y * 720.0 * VIDEO_ART_PI);
                float triad = mod(floor(uv.x * 900.0), 3.0);
                vec3 mask = triad < 1.0 ? vec3(1.0, 0.88, 0.88) :
                    (triad < 2.0 ? vec3(0.88, 1.0, 0.88) : vec3(0.88, 0.88, 1.0));
                float curve = 1.0 - 0.22 * pow(length((uv - 0.5) * vec2(1.0, 0.82)), 2.0);
                return clamp(color * mask * scan * curve * 1.12, 0.0, 1.0);
            }

            // Neon edges: dark background with electric cyan/magenta edge illumination.
            if (effect == 6) {
                float edgeMask = smoothstep(0.012, 0.085, edge);
                vec3 neon = mix(vec3(0.02, 0.92, 1.0), vec3(1.0, 0.06, 0.68),
                    smoothstep(0.15, 0.85, luma + edge));
                float faintFill = luma * 0.055;
                return clamp(vec3(faintFill) + neon * edgeMask * 1.35, 0.0, 1.0);
            }

            // Night vision: green phosphor response, boosted shadow visibility and grain.
            if (effect == 7) {
                float gain = pow(max(luma, 0.0), 0.62);
                float grain = (videoArtHash(floor(uv * vec2(700.0, 420.0)) +
                    floor(timeSeconds * 18.0)) - 0.5) * 0.08;
                float vignette = 1.0 - 0.45 * smoothstep(0.28, 0.78,
                    length((uv - 0.5) * vec2(1.0, 0.9)));
                return clamp(vec3(0.08, 0.88, 0.24) * (gain + grain) * vignette, 0.0, 1.0);
            }

            // Old film: warm faded dye, visible grain and occasional vertical scratches.
            if (effect == 8) {
                vec3 sepia = vec3(
                    dot(color, vec3(0.393, 0.769, 0.189)),
                    dot(color, vec3(0.349, 0.686, 0.168)),
                    dot(color, vec3(0.272, 0.534, 0.131))
                );
                float grain = (videoArtHash(floor(uv * vec2(820.0, 460.0)) +
                    floor(timeSeconds * 12.0)) - 0.5) * 0.10;
                float scratch = step(0.996, videoArtHash(vec2(floor(uv.x * 140.0), 7.0)));
                return clamp(mix(color, sepia, 0.74) * 0.88 + grain - scratch * 0.24, 0.0, 1.0);
            }

            // Pencil sketch: paper white, graphite contours and fine diagonal hatching.
            if (effect == 9) {
                float contour = clamp(edge * 8.5, 0.0, 1.0);
                float hatch = step(0.56, fract((uv.x + uv.y) * 210.0));
                float graphite = clamp(1.0 - contour * 1.45 - hatch * (1.0 - luma) * 0.34, 0.0, 1.0);
                return vec3(mix(0.96, graphite, 0.92));
            }

            // Pop art: bold four-tone palette with complementary channel remapping.
            if (effect == 10) {
                vec3 palette = vec3(
                    smoothstep(0.08, 0.72, color.g),
                    smoothstep(0.12, 0.78, color.b),
                    smoothstep(0.10, 0.80, color.r)
                );
                palette = floor(palette * 3.0 + 0.5) / 3.0;
                return clamp(palette * vec3(1.05, 0.96, 1.12), 0.0, 1.0);
            }

            // Rainbow: hue follows vertical position while scene luminance remains readable.
            if (effect == 11) {
                float hue = fract(0.02 + (1.0 - uv.y) * 0.82 + timeSeconds * 0.015);
                vec3 rainbow = videoArtHsvToRgb(vec3(hue, 0.88, max(0.32, luma)));
                return clamp(mix(color, rainbow, 0.82), 0.0, 1.0);
            }

            // Retro handheld: low-resolution pixel grid and a restrained 16-bit palette.
            if (effect == 12) {
                vec2 pixel = floor(uv * vec2(160.0, 144.0));
                float grid = 0.94 + 0.06 * step(0.5, fract(pixel.x * 0.5 + pixel.y * 0.5));
                vec3 palette = floor(color * vec3(5.0, 6.0, 5.0) + 0.5) / vec3(5.0, 6.0, 5.0);
                return clamp(palette * vec3(0.86, 1.04, 0.82) * grid, 0.0, 1.0);
            }

            // Retro PC: green monochrome phosphor, scan rows and terminal-like contrast.
            if (effect == 13) {
                float phosphor = pow(max(luma, 0.0), 0.78);
                float rows = 0.90 + 0.10 * sin(uv.y * 560.0 * VIDEO_ART_PI);
                float columns = 0.96 + 0.04 * sin(uv.x * 640.0 * VIDEO_ART_PI);
                return clamp(vec3(0.10, 1.0, 0.30) * phosphor * rows * columns * 1.18, 0.0, 1.0);
            }

            // Thermal camera: false-color heat map, from cold blue through hot yellow/white.
            if (effect == 14) {
                float heat = clamp(luma * 1.12, 0.0, 1.0);
                vec3 cold = vec3(0.02, 0.03, 0.42);
                vec3 blue = vec3(0.30, 0.05, 0.72);
                vec3 red = vec3(0.95, 0.08, 0.10);
                vec3 yellow = vec3(1.0, 0.82, 0.05);
                vec3 white = vec3(1.0, 0.98, 0.82);
                vec3 mapped = mix(cold, blue, smoothstep(0.0, 0.30, heat));
                mapped = mix(mapped, red, smoothstep(0.28, 0.56, heat));
                mapped = mix(mapped, yellow, smoothstep(0.53, 0.78, heat));
                mapped = mix(mapped, white, smoothstep(0.78, 0.98, heat));
                return mapped;
            }

            // Tilt-shift miniature: selective center-band focus with exaggerated toy-like color.
            if (effect == 15) {
                float focus = 1.0 - smoothstep(0.10, 0.36, abs(uv.y - 0.5));
                float saturation = max(max(color.r, color.g), color.b) -
                    min(min(color.r, color.g), color.b);
                vec3 vivid = clamp(mix(vec3(luma), color, 1.0 + focus * 0.8), 0.0, 1.0);
                vec3 muted = mix(vivid, vec3(luma), (1.0 - focus) * 0.28);
                return clamp((muted - 0.5) * (1.0 + focus * 0.22) + 0.5, 0.0, 1.0);
            }

            // Tiny planet: equirectangular panorama wrapped around a circular planet.
            if (effect == 16) {
                float radius = length((uv - 0.5) * 2.0);
                if (radius > 1.0) return vec3(0.0);
                float rim = smoothstep(0.98, 0.84, radius);
                return clamp(color * rim, 0.0, 1.0);
            }

            return color;
        }
    """.trimIndent()
}
