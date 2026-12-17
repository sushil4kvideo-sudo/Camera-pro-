package com.hinnka.mycamera.lut

internal object PreviewColorShader {
    fun source(variant: PreviewColorShaderVariant): String {
        val extension = if (variant.textureSource == PreviewColorTextureSource.EXTERNAL_OES) {
            "#extension GL_OES_EGL_image_external_essl3 : require\n"
        } else {
            ""
        }
        val sampler = if (variant.textureSource == PreviewColorTextureSource.EXTERNAL_OES) {
            "samplerExternalOES"
        } else {
            "sampler2D"
        }
        val needsOklab = variant.includeOklchDensity || variant.includeLchMixer
        val needsClassifiers = variant.includeLchMixer || variant.includeLutMask
        val needsLogInput = variant.includeVideoLog ||
            variant.includeExtendedLutCurves
        return """
            #version 300 es
            ${extension}
            precision highp float;
            precision highp int;
            precision highp sampler2D;
            precision highp sampler3D;

            in vec2 vTexCoord;
            in vec2 vRawCoord;
            in vec2 vOutputCoord;
            out vec4 fragColor;

            uniform highp $sampler uCameraTexture;
            uniform mediump sampler3D uLutTexture;

            uniform float uLutSize;
            uniform float uLutIntensity;
            uniform bool uLutEnabled;
            uniform int uLutMaskType;
            uniform int uLutCurve;
            uniform int uLutColorSpace;
            uniform bool uVideoLogEnabled;
            uniform bool uLumoEnabled;
            uniform bool uHumanVisionDepthEnabled;
            uniform float uHumanVisionDepthIntensity;
            uniform sampler2D uHumanVisionDepthTexture;
            uniform bool uHumanVisionDepthMapAvailable;
            uniform sampler2D uCinematicSubjectMaskTexture;
            uniform bool uCinematicSubjectMaskAvailable;
            uniform bool uCinematicBokehEnabled;
            uniform float uCinematicAperture;
            uniform float uCinematicEdgeSoftness;
            uniform int uCinematicBlurStyle;
            uniform vec2 uCinematicFocusPoint;
            uniform float uCinematicBlurStrength;
            uniform int uVideoLogCurve;
            uniform int uVideoColorSpace;

            uniform bool uColorRecipeEnabled;
            uniform mat4 uSTMatrix;
            uniform float uExposure;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uFade;
            uniform float uVibrance;
            uniform float uHighlights;
            uniform float uShadows;
            ${if (variant.includeSharpening) "uniform float uSharpening;" else ""}
            ${if (variant.includePreLogFilmGrain) """
            uniform float uFilmGrain;
            uniform float uFilmGrainSeed;
            uniform float uFilmGrainPixelScale;
            """ else ""}
            uniform float uVignette;
            uniform float uWashedOutRecovery;
            uniform float uFlash;
            uniform float uBleachBypass;
            uniform float uChromaticAberration;
            uniform float uNoise;
            uniform float uNoiseSeed;
            uniform float uLowRes;
            uniform float uAspectRatio;
            uniform vec3 uGradingHues;
            uniform vec3 uGradingAmounts;
            uniform vec3 uGradingLuminances;
            uniform float uGradingBalance;
            uniform float uGradingBlending;
            uniform mat3 uPrimaryCalibrationMatrix;
            uniform vec2 uTexelSize;
            uniform sampler2D uCurveTexture;
            uniform bool uCurveEnabled;
            ${if (variant.includeSpatialRecipeEffects) """
            uniform sampler2D uSoftLightTexture;
            uniform float uSoftLight;
            """ else ""}
            ${if (variant.includeJpegInputToneCurve) """
            uniform highp sampler2D uJpegInputToneCurveTexture;
            uniform int uJpegInputToneCurveSize;
            """ else ""}

            const vec3 W = vec3(0.2126, 0.7152, 0.0722);
            const float PI = 3.14159265359;

            ${PreviewColorShaderModules.COLOR_TRANSFER_CORE}
            ${if (needsLogInput) LogInputGl.GLSL else ""}
            ${PreviewColorShaderModules.EXPOSURE}
            ${ContrastShader.GLSL}
            ${DirectFlashShader.GLSL}
            ${ThreeWayColorGradingShader.GLSL}
            ${PreviewColorShaderModules.SANITIZE}
            ${BasicToneLutShader.GLSL}

            ${if (variant.includeJpegInputToneCurve) """
            float sampleJpegInputToneCurve(float value) {
                int lastIndex = max(uJpegInputToneCurveSize - 1, 1);
                float position = clamp(value, 0.0, 1.0) * float(lastIndex);
                int lowerIndex = clamp(int(floor(position)), 0, lastIndex);
                int upperIndex = min(lowerIndex + 1, lastIndex);
                float amount = position - float(lowerIndex);
                float lower = texelFetch(
                    uJpegInputToneCurveTexture,
                    ivec2(lowerIndex, 0),
                    0
                ).r;
                float upper = texelFetch(
                    uJpegInputToneCurveTexture,
                    ivec2(upperIndex, 0),
                    0
                ).r;
                return mix(lower, upper, amount);
            }

            vec3 applyJpegInputToneCurve(vec3 color) {
                return vec3(
                    sampleJpegInputToneCurve(color.r),
                    sampleJpegInputToneCurve(color.g),
                    sampleJpegInputToneCurve(color.b)
                );
            }
            """ else ""}

            float getLuma(vec3 color) {
                return dot(color, W);
            }

            ${PreviewShadowsHighlightsShader.GLSL}

            ${if (needsOklab) PreviewColorShaderModules.OKLAB else ""}
            ${if (needsClassifiers) PreviewColorShaderModules.LCH_CLASSIFIERS else ""}
            ${if (variant.includeOklchDensity) PreviewColorShaderModules.OKLCH_DENSITY else PreviewColorShaderModules.OKLCH_DENSITY_STUB}
            ${if (variant.includeLchMixer) PreviewColorShaderModules.LCH_MIXER else PreviewColorShaderModules.LCH_MIXER_STUB}
            ${if (variant.includeLutMask) PreviewColorShaderModules.LUT_MASK else PreviewColorShaderModules.LUT_MASK_STUB}
            ${if (variant.includeExtendedLutCurves) PreviewColorShaderModules.EXTENDED_LUT_CURVES else PreviewColorShaderModules.SIMPLE_LUT_CURVES}
            ${if (variant.includePreLogFilmGrain) FilmGrainShaders.FUNCTIONS else ""}

            ${PreviewColorShaderModules.PRIMARY_CALIBRATION}
            ${PreviewColorShaderModules.LUT_COLOR_SPACE}

            ${if (variant.includeEnginePreview) RawEnginePreviewGl.SAMPLING_GLSL else ""}
            vec4 samplePreviewSource(vec2 uv) {
                vec4 sampled = texture(uCameraTexture, uv);
                ${if (variant.includeEnginePreview) "sampled.rgb = sampleEnginePreview(sampled.rgb);" else ""}
                return sampled;
            }

            // Depth-guided bokeh is applied before the colour recipe so defocused pixels
            // receive the same LUT, Log and grading as the centre pixel.
            vec3 applyCinematicBokeh(vec3 centerColor, vec2 uv) {
                if (!uCinematicBokehEnabled || !uHumanVisionDepthMapAvailable) return centerColor;

                vec2 depthUv = vec2(clamp(uv.x, 0.0, 1.0), 1.0 - clamp(uv.y, 0.0, 1.0));
                vec2 focusUv = vec2(clamp(uCinematicFocusPoint.x, 0.0, 1.0),
                                    1.0 - clamp(uCinematicFocusPoint.y, 0.0, 1.0));
                float focusDepth = texture(uHumanVisionDepthTexture, focusUv).r;
                float centerDepth = texture(uHumanVisionDepthTexture, depthUv).r;
                float depthSeparation = abs(centerDepth - focusDepth);

                // Segmentation supplies the person boundary; depth controls gradual background defocus.
                float focusSubjectCoverage = uCinematicSubjectMaskAvailable
                    ? texture(uCinematicSubjectMaskTexture, focusUv).r
                    : 0.0;
                float centerSubjectCoverage = uCinematicSubjectMaskAvailable
                    ? texture(uCinematicSubjectMaskTexture, depthUv).r
                    : 0.0;
                float focusedPerson = uCinematicSubjectMaskAvailable
                    ? smoothstep(0.28, 0.76, focusSubjectCoverage)
                    : 0.0;
                float protectFocusedPerson = focusedPerson *
                    smoothstep(0.22, 0.76, centerSubjectCoverage);

                float apertureBlur = 1.0 - smoothstep(1.4, 16.0, clamp(uCinematicAperture, 1.4, 16.0));
                float feather = mix(0.018, 0.115, clamp(uCinematicEdgeSoftness, 0.0, 1.0));
                float defocus = smoothstep(0.018 - feather * 0.35, 0.055 + feather, depthSeparation);
                float blurAmount = clamp(
                    apertureBlur * defocus * uCinematicBlurStrength * (1.0 - protectFocusedPerson),
                    0.0,
                    1.0
                );
                if (blurAmount < 0.015) return centerColor;

                vec2 texel = max(uTexelSize, vec2(1.0 / 8192.0));
                vec2 baseRadius = texel * (1.0 + 22.0 * blurAmount);
                vec2 minUv = texel * 0.5;
                vec2 maxUv = vec2(1.0) - minUv;
                float edgeScale = 1.0 - 0.28 * smoothstep(0.22, 0.76, length(uv - vec2(0.5)));
                vec3 accumulated = centerColor;
                float totalWeight = 1.0;

                for (int tap = 0; tap < 8; ++tap) {
                    // Lite mode uses four cardinal taps; AI mode uses the full eight-tap kernel.
                    if (uCinematicBlurStrength < 0.8 && tap >= 4) break;
                    float angle = 6.28318530718 * (float(tap) / 8.0);
                    vec2 direction = vec2(cos(angle), sin(angle));

                    if (uCinematicBlurStyle == 1) {
                        float swirlAngle = angle + blurAmount * 3.0 * float(tap) / 7.0;
                        direction = vec2(cos(swirlAngle), sin(swirlAngle));
                    } else if (uCinematicBlurStyle == 2) {
                        direction *= vec2(1.65, 0.58);
                    } else if (uCinematicBlurStyle == 3) {
                        direction *= 0.84 + 0.16 * cos(6.0 * angle);
                    } else if (uCinematicBlurStyle == 4) {
                        direction *= edgeScale;
                        direction.x *= 1.12;
                    }

                    vec2 sampleUv = clamp(uv + direction * baseRadius, minUv, maxUv);
                    float sampleDepth = texture(
                        uHumanVisionDepthTexture,
                        vec2(sampleUv.x, 1.0 - sampleUv.y)
                    ).r;
                    float sampleSeparation = abs(sampleDepth - focusDepth);

                    // Do not pull focused-person pixels into background blur taps (hair/shoulders).
                    float depthWeight = smoothstep(
                        max(0.0, depthSeparation - 0.12),
                        max(0.015, depthSeparation + 0.025),
                        sampleSeparation
                    );
                    vec2 sampleMaskUv = vec2(sampleUv.x, 1.0 - sampleUv.y);
                    float sampleSubjectCoverage = uCinematicSubjectMaskAvailable
                        ? texture(uCinematicSubjectMaskTexture, sampleMaskUv).r
                        : 0.0;
                    float protectSubjectSample = focusedPerson *
                        smoothstep(0.22, 0.72, sampleSubjectCoverage);
                    float weight = max(0.0, depthWeight * (1.0 - protectSubjectSample)) *
                        (1.0 - 0.025 * float(tap));
                    if (weight > 0.0001) {
                        accumulated += samplePreviewSource(sampleUv).rgb * weight;
                        totalWeight += weight;
                    }
                }

                vec3 blurred = accumulated / max(totalWeight, 0.0001);
                return mix(centerColor, blurred, blurAmount);
            }

            // Human Vision Depth Engine: real-time, multi-scale monocular depth cues.
            // This is not a metric depth map. It combines fine/coarse edge agreement,
            // chroma boundaries and local texture statistics from the current YUV-derived frame.
            // Only chroma is shaped; the output Rec.709 luma of each pixel is preserved exactly.
            vec3 applyHumanVisionDepth(vec3 displayColor, vec2 uv) {
                vec3 base = clamp(displayColor, 0.0, 1.0);
                float baseY = getLuma(base);
                vec3 baseChroma = base - vec3(baseY);

                vec2 pixel = max(uTexelSize, vec2(1.0 / 8192.0));
                vec2 fineStep = pixel * 1.35;
                vec2 coarseStep = pixel * 3.75;
                vec2 minUv = pixel * 0.5;
                vec2 maxUv = vec2(1.0) - minUv;

                vec3 fineL = samplePreviewSource(clamp(uv - vec2(fineStep.x, 0.0), minUv, maxUv)).rgb;
                vec3 fineR = samplePreviewSource(clamp(uv + vec2(fineStep.x, 0.0), minUv, maxUv)).rgb;
                vec3 fineU = samplePreviewSource(clamp(uv + vec2(0.0, fineStep.y), minUv, maxUv)).rgb;
                vec3 fineD = samplePreviewSource(clamp(uv - vec2(0.0, fineStep.y), minUv, maxUv)).rgb;

                vec3 coarseL = samplePreviewSource(clamp(uv - vec2(coarseStep.x, 0.0), minUv, maxUv)).rgb;
                vec3 coarseR = samplePreviewSource(clamp(uv + vec2(coarseStep.x, 0.0), minUv, maxUv)).rgb;
                vec3 coarseU = samplePreviewSource(clamp(uv + vec2(0.0, coarseStep.y), minUv, maxUv)).rgb;
                vec3 coarseD = samplePreviewSource(clamp(uv - vec2(0.0, coarseStep.y), minUv, maxUv)).rgb;

                float fineGX = getLuma(fineR) - getLuma(fineL);
                float fineGY = getLuma(fineU) - getLuma(fineD);
                float coarseGX = getLuma(coarseR) - getLuma(coarseL);
                float coarseGY = getLuma(coarseU) - getLuma(coarseD);
                float fineEdge = length(vec2(fineGX, fineGY));
                float coarseEdge = length(vec2(coarseGX, coarseGY));

                float fineVariation = (
                    abs(getLuma(fineL) - baseY) +
                    abs(getLuma(fineR) - baseY) +
                    abs(getLuma(fineU) - baseY) +
                    abs(getLuma(fineD) - baseY)
                ) * 0.25;
                float coarseVariation = (
                    abs(getLuma(coarseL) - baseY) +
                    abs(getLuma(coarseR) - baseY) +
                    abs(getLuma(coarseU) - baseY) +
                    abs(getLuma(coarseD) - baseY)
                ) * 0.25;

                vec3 coarseAverage = (coarseL + coarseR + coarseU + coarseD) * 0.25;
                vec3 coarseChroma = coarseAverage - vec3(getLuma(coarseAverage));
                float chromaBoundary = length(baseChroma - coarseChroma);

                float surfaceDetailMask = smoothstep(0.004, 0.048, fineVariation) *
                    (1.0 - smoothstep(0.11, 0.24, fineVariation));
                float colourBoundaryMask = smoothstep(0.007, 0.070, chromaBoundary);
                float midtoneMask = smoothstep(0.035, 0.19, baseY) *
                    (1.0 - smoothstep(0.82, 0.97, baseY));

                // Low-frequency, low-detail regions get a very small atmospheric colour
                // recession cue. It does not blur the frame or alter its luminance.
                float distantFieldMask =
                    (1.0 - smoothstep(0.010, 0.050, fineVariation)) *
                    (1.0 - smoothstep(0.008, 0.042, coarseEdge)) *
                    (1.0 - colourBoundaryMask * 0.55);

                // Texture-based foreground fallback; avoid raw edge/chroma-boundary boosts
                // because they can produce coloured outlines around high-contrast objects.
                float nearStructure = clamp(
                    surfaceDetailMask * 0.68,
                    0.0,
                    1.0
                );

                // Optional Depth Anything V2 relative-depth guidance. The map is generated
                // from the same EIS-aligned preview image at low cadence and temporally
                // filtered before upload. It augments, rather than replaces, image-space cues.
                float aiNearField = 0.0;
                if (uHumanVisionDepthMapAvailable) {
                    vec2 depthUv = vec2(uv.x, 1.0 - uv.y);
                    float centerDepth = texture(uHumanVisionDepthTexture, depthUv).r;
                    aiNearField = smoothstep(0.20, 0.82, centerDepth);
                    // Blend AI foreground confidence with local texture; don't boost depth-map
                    // gradients, which can create bright/dark coloured outlines at object edges.
                    nearStructure = clamp(
                        nearStructure * 0.58 + aiNearField * 0.42,
                        0.0,
                        1.0
                    );
                    distantFieldMask *= 1.0 - aiNearField * 0.58;
                }

                // A restrained skin guard retains natural faces without suppressing the
                // depth effect. The user intensity control scales the chroma-only treatment.
                float skinWarmth = smoothstep(0.018, 0.105, base.r - base.g);
                float skinHueBand = smoothstep(-0.015, 0.105, base.g - base.b);
                float skinBrightnessGuard = 1.0 - smoothstep(0.76, 0.94, max(base.r, max(base.g, base.b)));
                float skinProtection = clamp(skinWarmth * skinHueBand * skinBrightnessGuard, 0.0, 1.0);

                // Make the effect decisively visible: foreground structure keeps more chroma,
                // while low-detail distant regions get atmospheric chroma compression.
                // No RGB/luma tone curve is used; exposure, contrast, black and white levels
                // remain untouched at every pixel.
                // Keep foreground/background separation visible without requiring the
                // optional AI model. AI depth reinforces the same image-space cue.
                float chromaExpansion = 0.24 * nearStructure * midtoneMask;
                float atmosphericRecession = 0.18 * distantFieldMask * midtoneMask;
                float requestedScale = 1.0 + uHumanVisionDepthIntensity *
                    (chromaExpansion - atmosphericRecession);
                requestedScale = mix(requestedScale, 1.0, skinProtection * 0.28);

                // Bound the chroma expansion before adding a zero-luma warm/cool depth axis.
                float scaleLimit = 1000.0;
                if (baseChroma.r > 0.00001) scaleLimit = min(scaleLimit, (1.0 - baseY) / baseChroma.r);
                else if (baseChroma.r < -0.00001) scaleLimit = min(scaleLimit, baseY / -baseChroma.r);
                if (baseChroma.g > 0.00001) scaleLimit = min(scaleLimit, (1.0 - baseY) / baseChroma.g);
                else if (baseChroma.g < -0.00001) scaleLimit = min(scaleLimit, baseY / -baseChroma.g);
                if (baseChroma.b > 0.00001) scaleLimit = min(scaleLimit, (1.0 - baseY) / baseChroma.b);
                else if (baseChroma.b < -0.00001) scaleLimit = min(scaleLimit, baseY / -baseChroma.b);

                float safeScale = requestedScale <= 1.0
                    ? requestedScale
                    : min(requestedScale, max(1.0, scaleLimit));
                vec3 enhancedChroma = baseChroma * safeScale;

                // The axis is orthogonal to Rec.709 luma (dot(axis, W) ~= 0).
                // Near detail shifts slightly warm; low-detail distant regions shift cool.
                vec3 zeroLumaDepthAxis = vec3(0.18, -0.04594, -0.075);
                float depthHueCue = uHumanVisionDepthIntensity * midtoneMask *
                    (nearStructure * 0.14 - distantFieldMask * 0.10);
                depthHueCue = mix(depthHueCue, 0.0, skinProtection * 0.45);
                enhancedChroma += zeroLumaDepthAxis * depthHueCue;

                // Gamut-limit the combined chroma vector without clipping RGB or changing Y.
                float gamutScale = 1000.0;
                if (enhancedChroma.r > 0.00001) gamutScale = min(gamutScale, (1.0 - baseY) / enhancedChroma.r);
                else if (enhancedChroma.r < -0.00001) gamutScale = min(gamutScale, baseY / -enhancedChroma.r);
                if (enhancedChroma.g > 0.00001) gamutScale = min(gamutScale, (1.0 - baseY) / enhancedChroma.g);
                else if (enhancedChroma.g < -0.00001) gamutScale = min(gamutScale, baseY / -enhancedChroma.g);
                if (enhancedChroma.b > 0.00001) gamutScale = min(gamutScale, (1.0 - baseY) / enhancedChroma.b);
                else if (enhancedChroma.b < -0.00001) gamutScale = min(gamutScale, baseY / -enhancedChroma.b);
                return vec3(baseY) + enhancedChroma * min(1.0, gamutScale);
            }

            // LUMO: restrained SDR highlight shoulder, shadow-detail lift and hue-preserving chroma management.
            // It cannot reconstruct sensor-clipped data that was never captured.
            vec3 applyLumoNatural(vec3 srgbColor) {
                vec3 linearColor = srgbToLinear(max(srgbColor, vec3(0.0)));
                float luminance = max(dot(linearColor, W), 0.00001);
                float shadowMask = 1.0 - smoothstep(0.018, 0.34, luminance);
                float highlightMask = smoothstep(0.58, 1.0, luminance);
                float mappedY = clamp(luminance + 0.020 * shadowMask - 0.075 * highlightMask * highlightMask, 0.0, 1.0);
                vec3 chroma = (linearColor - vec3(luminance)) * (1.0 + 0.025 * (1.0 - smoothstep(0.10, 0.62, luminance)) - 0.10 * highlightMask);
                float positivePeak = max(max(chroma.r, chroma.g), chroma.b);
                float negativePeak = min(min(chroma.r, chroma.g), chroma.b);
                float gamutScale = 1.0;
                if (positivePeak > 0.00001) gamutScale = min(gamutScale, (1.0 - mappedY) / positivePeak);
                if (negativePeak < -0.00001) gamutScale = min(gamutScale, mappedY / -negativePeak);
                vec3 gamutSafe = vec3(mappedY) + chroma * clamp(gamutScale, 0.0, 1.0);
                return clamp(linearToSrgb(max(gamutSafe, vec3(0.0))), 0.0, 1.0);
            }

            void main() {
                vec2 rcCoord = vRawCoord;
                // The vertex stage already applies crop and the SurfaceTexture transform.
                // Only effects that change raw coordinates need a fragment-stage transform.
                vec2 uvCoord = vTexCoord;
                if (uLowRes > 0.005) {
                    float blocksX = mix(512.0, 32.0, uLowRes);
                    vec2 gridSize = vec2(1.0 / blocksX, 1.0 / (blocksX / uAspectRatio));
                    vec2 gridRC = floor(rcCoord / gridSize) * gridSize + gridSize * 0.5;
                    vec2 gridUV = (uSTMatrix * vec4(gridRC, 0.0, 1.0)).xy;
                    uvCoord = mix(uvCoord, gridUV, 0.95);
                    rcCoord = mix(rcCoord, gridRC, 0.95);
                }


                ${if (variant.includeChromaticAberration) """
                vec4 color;
                {
                    vec2 center = vec2(0.5);
                    vec2 dir = rcCoord - center;
                    float dist = length(dir);
                    float offset = pow(dist, 1.5) * uChromaticAberration * 0.08;
                    vec2 rCoord = (uSTMatrix * vec4(rcCoord + dir * offset, 0.0, 1.0)).xy;
                    vec2 bCoord = (uSTMatrix * vec4(rcCoord - dir * offset, 0.0, 1.0)).xy;
                    float r = samplePreviewSource(rCoord).r;
                    vec4 centerSample = samplePreviewSource(uvCoord);
                    float g = centerSample.g;
                    float b = samplePreviewSource(bCoord).b;
                    float a = centerSample.a;
                    color = vec4(r, g, b, a);
                }
                """ else "vec4 color = samplePreviewSource(uvCoord);"}

                color.rgb = applyCinematicBokeh(color.rgb, uvCoord);

                ${if (variant.includeJpegInputToneCurve) """
                color.rgb = applyJpegInputToneCurve(color.rgb);
                color.rgb = sanitizeColor(color.rgb);
                """ else ""}

                if (${if (variant.includeColorRecipe) "uColorRecipeEnabled" else "false"}) {
                    if (abs(uExposure) > 0.001) {
                        color.rgb = applyExposureInLinearSpace(color.rgb, uExposure);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    color.rgb = applyPreviewShadowsHighlights(color.rgb);
                    color.rgb = sanitizeColor(color.rgb);

                    float luma = getLuma(color.rgb);

                    color.rgb = applyContrastSCurve(color.rgb, uContrast);
                    color.rgb = sanitizeColor(color.rgb);

                    color.rgb = applyBasicToneLut(color.rgb);
                    color.rgb = sanitizeColor(color.rgb);

                    color.r += uTemperature * 0.1;
                    color.b -= uTemperature * 0.1;
                    color.g -= uTint * 0.05;
                    color.rgb = sanitizeColor(color.rgb);

                    if (abs(uSaturation - 1.0) > 0.001) {
                        luma = dot(color.rgb, W);
                        color.rgb = mix(vec3(luma), color.rgb, uSaturation);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    if (abs(uVibrance) > 0.001) {
                        color.rgb = applyOklchDensity(color.rgb, uVibrance);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    color.rgb = applyPrimaryCalibration(color.rgb);
                    color.rgb = sanitizeColor(color.rgb);

                    color.rgb = applyLchColorMixer(color.rgb);
                    color.rgb = sanitizeColor(color.rgb);

                    color.rgb = applyThreeWayColorGrading(
                        color.rgb,
                        uGradingHues,
                        uGradingAmounts,
                        uGradingLuminances,
                        uGradingBalance,
                        uGradingBlending,
                        W
                    );
                    color.rgb = sanitizeColor(color.rgb);

                    if (uFade > 0.001) {
                        float fadeAmount = uFade * 0.3;
                        color.rgb = mix(color.rgb, vec3(0.5), fadeAmount) + fadeAmount * 0.1;
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    if (uBleachBypass > 0.001) {
                        luma = dot(color.rgb, W);
                        vec3 desaturated = mix(color.rgb, vec3(luma), 0.6);
                        desaturated = (desaturated - 0.5) * 1.3 + 0.5;
                        desaturated.r *= 0.95;
                        desaturated.g *= 1.02;
                        desaturated.b *= 1.05;
                        color.rgb = mix(color.rgb, desaturated, uBleachBypass);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    if (uFlash > 0.001) {
                        color.rgb = applyDirectFlash(color.rgb, vTexCoord, uAspectRatio, uFlash);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    if (abs(uVignette) > 0.001) {
                        float dist = distance(vTexCoord, vec2(0.5));
                        float vignetteMask = smoothstep(0.8, 0.3, dist);
                        if (uVignette < 0.0) {
                            color.rgb *= mix(0.01, 1.0, vignetteMask) * abs(uVignette) + (1.0 + uVignette);
                        } else {
                            color.rgb = mix(color.rgb, vec3(1.0), (1.0 - vignetteMask) * uVignette);
                        }
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    if (uNoise > 0.001) {
                        vec2 seedOffset = vec2(fract(uNoiseSeed * 1.234), fract(uNoiseSeed * 3.456));
                        vec2 noiseCoord = uvCoord * 800.0 + seedOffset * 100.0;
                        float lumNoise = fract(sin(dot(noiseCoord, vec2(12.9898, 78.233))) * 43758.5453);
                        lumNoise = (lumNoise - 0.5) * 2.0;
                        float colorNoiseR = fract(sin(dot(noiseCoord + vec2(1.1, 2.2), vec2(39.346, 11.135))) * 43758.5453);
                        float colorNoiseG = fract(sin(dot(noiseCoord + vec2(3.3, 4.4), vec2(73.156, 52.235))) * 43758.5453);
                        float colorNoiseB = fract(sin(dot(noiseCoord + vec2(5.5, 6.6), vec2(27.423, 83.136))) * 43758.5453);
                        vec3 colorNoise = (vec3(colorNoiseR, colorNoiseG, colorNoiseB) - 0.5) * 2.0;
                        luma = dot(color.rgb, W);
                        float noiseMask = mix(0.5, 1.0, 1.0 - abs(luma - 0.5) * 1.5);
                        vec3 finalNoise = mix(vec3(lumNoise), mix(vec3(lumNoise), colorNoise, 0.7), 0.8);
                        color.rgb += finalNoise * uNoise * max(0.0, noiseMask);
                        color.rgb = sanitizeColor(color.rgb);
                    }

                    color.rgb = sanitizeColor(color.rgb);
                }

                if (uCurveEnabled) {
                    vec3 clamped = clamp(color.rgb, 0.0, 1.0);
                    float r = texture(uCurveTexture, vec2(clamped.r, 0.5)).r;
                    float g = texture(uCurveTexture, vec2(clamped.g, 0.5)).g;
                    float b = texture(uCurveTexture, vec2(clamped.b, 0.5)).b;
                    color.rgb = sanitizeColor(vec3(r, g, b));
                }


                ${if (variant.includePreLogFilmGrain) """
                if (uFilmGrain > 0.001) {
                    color.rgb = applyDensityFilmGrain(
                        color.rgb,
                        gl_FragCoord.xy,
                        uFilmGrain,
                        uFilmGrainSeed,
                        uFilmGrainPixelScale
                    );
                    color.rgb = sanitizeColor(color.rgb);
                }
                """ else ""}

                ${if (variant.includeVideoLog) """
                if (uVideoLogEnabled) {
                    vec3 linearColor = srgbToLinear(max(color.rgb, vec3(0.0)));
                    // HLG is a display-referred HDR transfer (BT.2100), not a camera Log
                    // curve. Do not apply the ACR3 normalization used by the custom Log modes.
                    if (uVideoLogCurve != 7) {
                        linearColor = prepareLogLinearInput(linearColor);
                    }
                    vec3 outputColorSpace = applyLutColorSpace(linearColor, uVideoColorSpace);
                    color.rgb = sanitizeColor(applyLutCurve(outputColorSpace, uVideoLogCurve));
                }
                """ else ""}

                if (uLutEnabled && uLutIntensity > 0.0) {
                    vec3 lutInColor;
                    float effectiveLutIntensity = uLutIntensity;
                    if (uVideoLogEnabled) {
                        lutInColor = color.rgb;
                    } else {
                        vec3 linearRGB = srgbToLinear(max(color.rgb, vec3(0.0)));
                        effectiveLutIntensity *= lutMaskWeight(uLutMaskType, linearRGB);
                        ${if (needsLogInput) "linearRGB = prepareLutLinearInput(linearRGB, uLutCurve);" else ""}
                        vec3 colorSpaceRGB = applyLutColorSpace(linearRGB, uLutColorSpace);
                        lutInColor = applyLutCurve(colorSpaceRGB, uLutCurve);
                    }
                    float scale = (uLutSize - 1.0) / uLutSize;
                    float offset = 1.0 / (2.0 * uLutSize);
                    vec3 lutCoord = lutInColor * scale + offset;
                    vec4 lutColor = texture(uLutTexture, lutCoord);
                    // 保留大于 1.0 的混合权重，沿 LUT 色差外推以支持最高 200% 强度。
                    color.rgb = mix(color.rgb, lutColor.rgb, effectiveLutIntensity);
                    color.rgb = sanitizeColor(color.rgb);
                }

                // Keep washed-out recovery independent of contrast/exposure controls and LUT mode.
                // This final chroma pass is also active when recovery is the only adjustment.
                if (uWashedOutRecovery > 0.001) {
                    vec3 recoveryBase = clamp(color.rgb, 0.0, 1.0);
                    float recoveryLuma = getLuma(recoveryBase);
                    float recoveryMask = smoothstep(0.28, 0.62, recoveryLuma) *
                        (1.0 - smoothstep(0.86, 0.98, recoveryLuma));
                    vec3 recoveryDelta = recoveryBase - vec3(recoveryLuma);
                    float scaleLimit = 1000.0;
                    if (recoveryDelta.r > 0.00001) scaleLimit = min(scaleLimit, (1.0 - recoveryLuma) / recoveryDelta.r);
                    else if (recoveryDelta.r < -0.00001) scaleLimit = min(scaleLimit, recoveryLuma / -recoveryDelta.r);
                    if (recoveryDelta.g > 0.00001) scaleLimit = min(scaleLimit, (1.0 - recoveryLuma) / recoveryDelta.g);
                    else if (recoveryDelta.g < -0.00001) scaleLimit = min(scaleLimit, recoveryLuma / -recoveryDelta.g);
                    if (recoveryDelta.b > 0.00001) scaleLimit = min(scaleLimit, (1.0 - recoveryLuma) / recoveryDelta.b);
                    else if (recoveryDelta.b < -0.00001) scaleLimit = min(scaleLimit, recoveryLuma / -recoveryDelta.b);
                    float requestedScale = 1.0 + uWashedOutRecovery * 2.25 * recoveryMask;
                    float chromaScale = min(requestedScale, max(1.0, scaleLimit));
                    color.rgb = sanitizeColor(vec3(recoveryLuma) + recoveryDelta * chromaScale);
                }

                ${if (variant.includeSpatialRecipeEffects) """
                if (uSoftLight > 0.0) {
                    vec3 softBlur = texture(uSoftLightTexture, uvCoord).rgb;
                    vec3 screen = vec3(1.0) - (vec3(1.0) - color.rgb) * (vec3(1.0) - softBlur);
                    vec3 softGlow = mix(color.rgb, screen, 0.42);
                    color.rgb = mix(color.rgb, softGlow, uSoftLight * 0.75);
                    float softLuma = dot(softBlur, W);
                    color.rgb += vec3(softLuma) * (uSoftLight * 0.025);
                    color.rgb = (color.rgb - 0.5) * (1.0 - uSoftLight * 0.05) + 0.5;
                    color.rgb = sanitizeColor(color.rgb);
                }
                """ else ""}

                ${if (variant.includeSharpening) """
                // 锐度是色彩配方的最终 sRGB 空间操作。邻域只用于提取亮度细节，
                // 调整量直接叠加到完成曲线、LUT 与空间效果后的 sRGB 结果。
                if (uColorRecipeEnabled && abs(uSharpening) > 0.0001) {
                    vec2 rawDx = vec2(uTexelSize.x, 0.0);
                    vec2 rawDy = vec2(0.0, uTexelSize.y);
                    float centerLuma = getLuma(samplePreviewSource(uvCoord).rgb);
                    float neighborLuma = 0.0;
                    neighborLuma += getLuma(samplePreviewSource(
                        (uSTMatrix * vec4(rcCoord - rawDx, 0.0, 1.0)).xy
                    ).rgb);
                    neighborLuma += getLuma(samplePreviewSource(
                        (uSTMatrix * vec4(rcCoord + rawDx, 0.0, 1.0)).xy
                    ).rgb);
                    neighborLuma += getLuma(samplePreviewSource(
                        (uSTMatrix * vec4(rcCoord - rawDy, 0.0, 1.0)).xy
                    ).rgb);
                    neighborLuma += getLuma(samplePreviewSource(
                        (uSTMatrix * vec4(rcCoord + rawDy, 0.0, 1.0)).xy
                    ).rgb);
                    float delta = centerLuma - neighborLuma * 0.25;
                    float detail = sign(delta) * max(abs(delta) - 0.005, 0.0);
                    float sharpeningStrength = uSharpening > 0.0
                        ? uSharpening * 2.0
                        : uSharpening;
                    color.rgb = sanitizeColor(color.rgb + vec3(detail * sharpeningStrength));
                }
                """ else ""}

                vec3 outputColor = clamp(sanitizeColor(color.rgb), 0.0, 1.0);
                if (uHumanVisionDepthEnabled && !uVideoLogEnabled) {
                    outputColor = applyHumanVisionDepth(
                        outputColor,
                        uvCoord
                    );
                }
                if (uLumoEnabled && !uVideoLogEnabled) {
                    outputColor = applyLumoNatural(outputColor);
                }
                fragColor = vec4(outputColor, color.a);
            }
        """.trimIndent().trimStart()
    }

}
