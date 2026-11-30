package com.hinnka.mycamera.video

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Range
import android.util.Size
import com.hinnka.mycamera.camera.readMetadataOrNull
import com.hinnka.mycamera.utils.PLog
import kotlin.math.abs

object VideoCapabilitiesResolver {

    private const val TAG = "VideoCapabilitiesResolver"
    private const val VIDEO_PREVIEW_SHORT_EDGE = 1080
    private const val VIDEO_PREVIEW_ASPECT_TOLERANCE = 0.01f
    private const val TARGET_8_3_MP_INPUT_PIXELS = 8_300_000L
    private const val MIN_8_3_MP_INPUT_PIXELS = 7_500_000L
    private const val MAX_8_3_MP_INPUT_PIXELS = 9_000_000L
    private const val TARGET_12_MP_INPUT_PIXELS = 12_000_000L
    private const val MIN_12_MP_INPUT_PIXELS = 9_000_000L
    private const val MAX_12_MP_INPUT_PIXELS = 13_000_000L

    fun resolve(
        characteristics: CameraCharacteristics,
        requestedConfig: VideoConfig,
        algorithmicStabilizationSupported: Boolean = false,
    ): VideoCapabilitySnapshot {
        val availableCodecs = resolveAvailableCodecs()
        val resolvedCodec = requestedConfig.codec.takeIf { it in availableCodecs }
            ?: availableCodecs.firstOrNull()
            ?: VideoCodec.H264

        // Resolve from one metadata snapshot. Session caches are cleared while reopening,
        // which must not turn a supported user selection into an unsupported capability.
        val availableTonemapModes = characteristics.get(
            CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
        ) ?: intArrayOf()
        val availableVideoStabilizationModes = characteristics.get(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        ) ?: intArrayOf()
        val availableOpticalStabilizationModes = characteristics.get(
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
        ) ?: intArrayOf()
        val isFlashSupported = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false
        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val previewOutputSizes = streamConfigMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        val yuvOutputSizes = streamConfigMap?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        // Dedicated recording uses a SurfaceTexture input, including full-sensor sizes
        // that may not be advertised for MediaRecorder.
        val advertisedRecordingSizes = resolveRecordingOutputSizes(characteristics)
        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val openGateAspect = resolveOpenGatePortraitAspectRatio(activeArray, sensorOrientation)
        val targetPortraitAspect = requestedConfig.aspectRatio.getPortraitAspectRatio(openGateAspect)
        // UHD retains a native 4K-class / ~8.3 MP source. Lower output presets resolve
        // their own smallest native SurfaceTexture input below, avoiding needless 8 MP
        // ISP + GPU work for 1080p / QHD / 3K recordings.
        val fixedCameraInputSize = findPreferred8MpInputSize(previewOutputSizes, activeArray)
            ?: findBestOutputSize(
                previewOutputSizes,
                VideoResolutionPreset.UHD_2160P,
                requestedConfig.aspectRatio,
                openGateAspect,
            )
            ?: previewOutputSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        // Position Lock uses a dedicated YUV source. Prefer one high-detail ~12 MP
        // stream for every preset when the sensor exposes it. Otherwise resolve a native
        // YUV input independently for each output preset. Requiring a 4K-sized YUV stream
        // for every preset incorrectly rejects ultra-wide sensors that expose native FHD
        // YUV but no 4K YUV output.
        val preferredEnhancedStabilizationInputSize =
            findPreferred12MpInputSize(yuvOutputSizes, activeArray)
        val threeKOutputSize = if (requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE) {
            null
        } else {
            VideoResolutionPreset.THREE_K.resolveOutputSize(targetPortraitAspect)
        }
        // 3K is offered only when the camera's real SurfaceTexture stream can be
        // center-cropped to 3072x1728 (or the equivalent selected aspect ratio)
        // without enlarging either dimension. This excludes "3K" made from 1080p.
        val nativeThreeKSources = threeKOutputSize?.let { targetSize ->
            previewOutputSizes.filter { canProduceOutputWithoutUpscaling(it, targetSize) }
        }.orEmpty()
        val supportsThreeKEncoder = threeKOutputSize?.let { targetSize ->
            supportsEncoderOutputSize(resolvedCodec.mimeType, targetSize)
        } ?: false
        val qhdOutputSize = if (requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE) {
            null
        } else {
            VideoResolutionPreset.QHD_1440P.resolveOutputSize(targetPortraitAspect)
        }
        val nativeQhdSources = qhdOutputSize?.let { targetSize ->
            previewOutputSizes.filter { canProduceOutputWithoutUpscaling(it, targetSize) }
        }.orEmpty()
        val supportsQhdEncoder = qhdOutputSize?.let { targetSize ->
            supportsEncoderOutputSize(resolvedCodec.mimeType, targetSize)
        } ?: false

        // Some front/ultra-wide sensors expose an ~8 MP 4:3 SurfaceTexture stream
        // but do not advertise a 3840x2160 MediaRecorder stream. The app records
        // through its SurfaceTexture + GL renderer, so use that sensor stream as
        // the source and let the renderer crop/scale to the selected output.
        val hasNativeUhdRecorderSize = advertisedRecordingSizes.any {
            maxOf(it.width, it.height) >= VideoResolutionPreset.UHD_2160P.longEdge
        }
        val hasEightMpFourThreeSource = previewOutputSizes.any(::isEightMpFourThreeSource)
        // Open Gate keeps the largest full-sensor SurfaceTexture as its camera input.
        // Check both supported video codecs for a matching encoder canvas: the currently
        // selected codec may expose a smaller maximum size even when the other hardware
        // encoder can encode the full sensor stream. VideoRecorder selects the matching
        // codec explicitly and falls back only if configuration fails on this device.
        // An explicitly selected APV encoder must never be replaced by H.264/HEVC.
        // For the legacy codecs retain the existing compatible-codec fallback behavior.
        val openGateEncoderMimeTypes = if (resolvedCodec == VideoCodec.APV) {
            listOf(resolvedCodec.mimeType)
        } else {
            availableCodecs.filterNot { it == VideoCodec.APV }.map { it.mimeType }
                .ifEmpty { listOf(resolvedCodec.mimeType) }
        }
        val openGateEncoderOutputSizes = if (requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE) {
            previewOutputSizes
                .map { Size(minOf(it.width, it.height), maxOf(it.width, it.height)) }
                .distinct()
                .filter { size ->
                    openGateEncoderMimeTypes.any { mime -> supportsEncoderOutputSize(mime, size) }
                }
        } else {
            emptyList()
        }

        val recordingOutputSizes = when {
            requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE -> openGateEncoderOutputSizes
            !hasNativeUhdRecorderSize && hasEightMpFourThreeSource -> previewOutputSizes
            nativeThreeKSources.isNotEmpty() || nativeQhdSources.isNotEmpty() ->
                (advertisedRecordingSizes + nativeThreeKSources + nativeQhdSources).distinct()
            else -> advertisedRecordingSizes
        }

        val availableResolutions = VideoResolutionPreset.entries
            .filter { preset ->
                (preset != VideoResolutionPreset.THREE_K || supportsThreeKEncoder) &&
                    (preset != VideoResolutionPreset.QHD_1440P || supportsQhdEncoder) &&
                    findBestOutputSize(recordingOutputSizes, preset, requestedConfig.aspectRatio, openGateAspect) != null &&
                    fixedCameraInputSize?.let { inputSize ->
                        when (preset) {
                            VideoResolutionPreset.THREE_K, VideoResolutionPreset.QHD_1440P ->
                                canProduceOutputWithoutUpscaling(
                                    inputSize,
                                    preset.resolveOutputSize(targetPortraitAspect),
                                )
                            VideoResolutionPreset.UHD_2160P ->
                                supportsUhdOutputFromCameraInput(inputSize.width, inputSize.height)
                            else -> maxOf(inputSize.width, inputSize.height) >= preset.longEdge
                        }
                    } == true
            }

        val recordingSizesByResolution = availableResolutions.mapNotNull { preset ->
            findBestOutputSize(recordingOutputSizes, preset, requestedConfig.aspectRatio, openGateAspect)
                ?.let { preset to it }
        }.toMap()
        // Use the smallest native sensor stream that can feed each output without
        // upscaling. UHD keeps its dedicated 8.3 MP-class source; Open Gate keeps the
        // largest full-sensor source. This avoids paying 4K input bandwidth at 1080p/2K/3K.
        val cameraInputSizesByResolution = availableResolutions.mapNotNull { preset ->
            val inputSize = when {
                requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE ||
                    preset == VideoResolutionPreset.UHD_2160P -> fixedCameraInputSize
                else -> findPreferredInputSizeForPreset(
                    outputSizes = previewOutputSizes,
                    preset = preset,
                    targetAspect = targetPortraitAspect,
                ) ?: fixedCameraInputSize
            }
            inputSize?.let { preset to it }
        }.toMap()
        val enhancedStabilizationInputSizesByResolution = availableResolutions.mapNotNull { preset ->
            val presetOutputSize = preset.resolveOutputSize(targetPortraitAspect)
            // EIS+ consumes a YUV ImageReader stream, not the SurfaceTexture stream selected
            // above. Resolve that YUV output independently so a single 12 MP stream is not
            // forced onto 1080p/QHD/3K when a smaller native stream can sustain the target FPS.
            val nativeInput = findPreferredEnhancedYuvInputSize(
                outputSizes = yuvOutputSizes,
                preset = preset,
                targetAspect = targetPortraitAspect,
                outputSize = presetOutputSize,
                targetFps = requestedConfig.fps.fps,
                streamConfigMap = streamConfigMap,
            )
            val fallbackInput = preferredEnhancedStabilizationInputSize
                ?: findBestOutputSize(
                    yuvOutputSizes,
                    preset,
                    requestedConfig.aspectRatio,
                    openGateAspect,
                )?.takeIf { source ->
                    supportsEnhancedStabilizationInputForResolution(
                        sourceWidth = source.width,
                        sourceHeight = source.height,
                        preset = preset,
                        outputWidth = presetOutputSize.width,
                        outputHeight = presetOutputSize.height,
                    )
                }
            (nativeInput ?: fallbackInput)?.let { preset to it }
        }.toMap()
        PLog.i(
            TAG,
            "MGC YUV inputs by resolution: candidates=$yuvOutputSizes, " +
                "preferred12MP=$preferredEnhancedStabilizationInputSize, " +
                "selected=$enhancedStabilizationInputSizesByResolution",
        )

        val resolvedResolution = requestedConfig.resolution.takeIf { availableResolutions.contains(it) }
            ?: VideoResolutionPreset.FHD_1080P.takeIf { it in availableResolutions }
            ?: availableResolutions.firstOrNull()
            ?: VideoResolutionPreset.FHD_1080P

        val recordingSize = recordingSizesByResolution[resolvedResolution]
            ?: resolvedResolution.resolveOutputSize(
                requestedConfig.aspectRatio.getPortraitAspectRatio(openGateAspect)
            )

        val fallbackPreviewSize = findFixedPreviewOutputSize(
            outputSizes = previewOutputSizes,
            aspectRatio = requestedConfig.aspectRatio,
            openGatePortraitAspectRatio = openGateAspect
        ) ?: VideoResolutionPreset.FHD_1080P.resolveOutputSize(
            requestedConfig.aspectRatio.getPortraitAspectRatio(openGateAspect)
        )
        val cameraInputSize = cameraInputSizesByResolution[resolvedResolution]
            ?: fixedCameraInputSize
            ?: fallbackPreviewSize
        val inputMegapixels = cameraInputSize.width.toLong() *
            cameraInputSize.height.toLong() / 1_000_000f
        PLog.i(
            TAG,
            "Camera video input=${cameraInputSize.width}x${cameraInputSize.height} " +
                "(${"%.2f".format(java.util.Locale.US, inputMegapixels)} MP), " +
                "near8.3MP=${isNear8MpInputSize(cameraInputSize.width, cameraInputSize.height)}, " +
                "resolution=${resolvedResolution.displayName}",
        )
        if (resolvedResolution == VideoResolutionPreset.UHD_2160P &&
            !isNear8MpInputSize(cameraInputSize.width, cameraInputSize.height)
        ) {
            PLog.w(TAG, "UHD is using a compatible non-8.3 MP SurfaceTexture fallback")
        }
        if (requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE) {
            val sourceCandidates = previewOutputSizes
                .sortedByDescending { it.width.toLong() * it.height.toLong() }
                .take(8)
            val encoderCandidates = openGateEncoderOutputSizes
                .sortedByDescending { it.width.toLong() * it.height.toLong() }
                .take(8)
            PLog.i(
                TAG,
                "Open Gate stream selection: activeArray=$activeArray, sensorOrientation=$sensorOrientation, " +
                    "aspect=$openGateAspect, cameraInput=${cameraInputSize.width}x${cameraInputSize.height}, " +
                    "encoderCanvas=${recordingSize.width}x${recordingSize.height}, " +
                    "sourceCandidates=$sourceCandidates, encoderCandidates=$encoderCandidates"
            )
        }
        // Keep the viewfinder on a bounded preview stream instead of attaching a second
        // high-resolution output to Camera2. The recorder SurfaceTexture is resolution-aware;
        // the UI preview avoids duplicating the high-resolution sensor/ISP workload.
        val previewSize = fallbackPreviewSize
        PLog.i(
            TAG,
            "Video stream split: cameraInput=${cameraInputSize.width}x${cameraInputSize.height}, " +
                "viewfinder=${previewSize.width}x${previewSize.height}, " +
                "encoder=${recordingSize.width}x${recordingSize.height}",
        )

        val availableFpsByResolution = cameraInputSizesByResolution.mapValues { (_, inputSize) ->
            resolveAvailableFps(
                characteristics = characteristics,
                cameraInputSize = inputSize,
                // The real Camera2 session also includes the bounded viewfinder output.
                previewSize = previewSize
            )
        }
        PLog.i(
            TAG,
            "Per-resolution video inputs/FPS: inputs=$cameraInputSizesByResolution, " +
                "fps=${availableFpsByResolution.mapValues { (_, presets) -> presets.map { it.fps } }}",
        )
        val availableFps = availableFpsByResolution[resolvedResolution]
            .orEmpty()
            .ifEmpty {
                resolveAvailableFps(
                    characteristics = characteristics,
                    cameraInputSize = cameraInputSize,
                    previewSize = previewSize
                )
            }
        val resolvedFps = requestedConfig.fps.takeIf { availableFps.contains(it) }
            ?: availableFps.firstOrNull()
            ?: VideoFpsPreset.FPS_30

        val enhancedCameraInputSize =
            enhancedStabilizationInputSizesByResolution[resolvedResolution]
        val enhancedStabilizationAvailable = algorithmicStabilizationSupported &&
            enhancedCameraInputSize != null

        /*PLog.d(
            TAG,
            "Resolved video capabilities: resolution=${resolvedResolution.displayName}, " +
                "recording=${recordingSize.width}x${recordingSize.height}, " +
                "cameraInput=${cameraInputSize.width}x${cameraInputSize.height}, " +
                "preview=${previewSize.width}x${previewSize.height}, " +
                "fps=${availableFps.map { it.fps }}"
        )*/

        val linearTonemapSupported = availableTonemapModes.contains(CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE) ||
            availableTonemapModes.contains(CaptureRequest.TONEMAP_MODE_GAMMA_VALUE)
        // HLG is generated by the recording renderer and does not require the
        // Camera2 custom tone-map modes used by the vendor Log curves.
        // OFF is the normal camera path; the other choices expose the supported profiles.
        // Natural and HLG10 use OppoCam's ISP curves; Apple Log keeps Photon's log renderer.
        val availableLogProfiles = VideoLogProfile.SELECTABLE_PROFILES
        val resolvedLogProfile = requestedConfig.logProfile.takeIf { availableLogProfiles.contains(it) }
            ?: VideoLogProfile.OFF

        val availableStabilizationModes = mutableListOf(VideoStabilizationMode.OFF)
        if (resolvedFps != VideoFpsPreset.FPS_120) {
            if (supportsElectronicStabilization(availableVideoStabilizationModes)) {
                availableStabilizationModes.add(VideoStabilizationMode.EIS)
            }
            if (availableOpticalStabilizationModes.contains(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                availableStabilizationModes.add(VideoStabilizationMode.OIS)
            }
            if (enhancedStabilizationAvailable) {
                availableStabilizationModes.add(VideoStabilizationMode.ENHANCED)
            }
        }
        
        val resolvedStabilizationMode = if (availableStabilizationModes.contains(requestedConfig.stabilizationMode)) {
            requestedConfig.stabilizationMode
        } else {
            if (availableStabilizationModes.contains(VideoStabilizationMode.OIS)) VideoStabilizationMode.OIS
            else if (availableStabilizationModes.contains(VideoStabilizationMode.EIS)) VideoStabilizationMode.EIS
            else VideoStabilizationMode.OFF
        }

        return VideoCapabilitySnapshot(
            config = requestedConfig.copy(
                codec = resolvedCodec,
                resolution = resolvedResolution,
                fps = resolvedFps,
                logProfile = resolvedLogProfile,
                bitrate = requestedConfig.bitrate,
                stabilizationMode = resolvedStabilizationMode,
                torchEnabled = requestedConfig.torchEnabled && isFlashSupported
            ),
            capabilities = VideoCapabilities(
                availableResolutions = if (requestedConfig.aspectRatio == VideoAspectRatio.OPEN_GATE) {
                    emptyList()
                } else {
                    availableResolutions
                },
                availableFps = availableFps,
                availableAspectRatios = VideoAspectRatio.entries.toList(),
                availableLogProfiles = availableLogProfiles,
                availableBitrates = VideoBitratePreset.entries.toList(),
                cameraInputSizesByResolution = cameraInputSizesByResolution,
                enhancedStabilizationInputSizesByResolution =
                    enhancedStabilizationInputSizesByResolution,
                recordingSizesByResolution = recordingSizesByResolution,
                openGatePortraitAspectRatio = openGateAspect,
                availableStabilizationModes = availableStabilizationModes,
                supportsTorch = isFlashSupported,
                linearTonemapSupported = linearTonemapSupported,
                availableFpsByResolution = availableFpsByResolution,
                availableCodecs = availableCodecs
            ),
            previewSize = previewSize,
            recordingSize = recordingSize
        )
    }

    private fun supportsElectronicStabilization(availableVideoStabilizationModes: IntArray): Boolean {
        return availableVideoStabilizationModes.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) ||
            supportsPreviewStabilization(availableVideoStabilizationModes)
    }

    private fun supportsPreviewStabilization(availableVideoStabilizationModes: IntArray): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            availableVideoStabilizationModes.contains(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
            )
    }

    private fun findPreferred8MpInputSize(
        outputSizes: List<Size>,
        activeArray: android.graphics.Rect?,
    ): Size? {
        val targetAspect = activeArray
            ?.takeIf { it.width() > 0 && it.height() > 0 }
            ?.let { minOf(it.width(), it.height()).toFloat() / maxOf(it.width(), it.height()) }

        return outputSizes
            .filter { size ->
                if (size.width <= 0 || size.height <= 0) return@filter false
                val pixels = size.width.toLong() * size.height.toLong()
                pixels in MIN_8_3_MP_INPUT_PIXELS..MAX_8_3_MP_INPUT_PIXELS &&
                    supportsUhdOutputFromCameraInput(size.width, size.height)
            }
            .minWithOrNull(
                compareBy<Size> {
                    kotlin.math.abs(
                        (it.width.toLong() * it.height.toLong()).toFloat() - TARGET_8_3_MP_INPUT_PIXELS.toFloat()
                    )
                }.thenBy { size ->
                    targetAspect?.let { aspect ->
                        abs(getPortraitAspectRatio(size) - aspect)
                    } ?: 0f
                }
            )
    }


    /**
     * Select the lowest-bandwidth native SurfaceTexture stream that can feed a preset's
     * encoded canvas without upscaling. Prefer a matching aspect ratio, then the smallest
     * pixel count, to reduce sensor/ISP/GPU work on lower-resolution recordings.
     */
    private fun findPreferredInputSizeForPreset(
        outputSizes: List<Size>,
        preset: VideoResolutionPreset,
        targetAspect: Float,
    ): Size? {
        val targetSize = preset.resolveOutputSize(targetAspect)
        val candidates = outputSizes.filter { source ->
            source.width > 0 && source.height > 0 &&
                canProduceOutputWithoutUpscaling(source, targetSize)
        }
        return candidates.minWithOrNull(
            compareBy<Size> { it.width.toLong() * it.height.toLong() }
                .thenBy { abs(getPortraitAspectRatio(it) - targetAspect) }
                .thenByDescending { minOf(it.width, it.height) }
        )
    }

    private data class YuvInputCandidate(
        val size: Size,
        val minFrameDurationNs: Long,
    )

    /**
     * Selects the smallest no-upscale YUV stream whose advertised frame duration can
     * sustain the requested cadence. This uses YUV_420_888 timing, not the separate
     * SurfaceTexture timing used by the normal recording path.
     */
    private fun findPreferredEnhancedYuvInputSize(
        outputSizes: List<Size>,
        preset: VideoResolutionPreset,
        targetAspect: Float,
        outputSize: Size,
        targetFps: Int,
        streamConfigMap: android.hardware.camera2.params.StreamConfigurationMap?,
    ): Size? {
        if (streamConfigMap == null || targetFps <= 0) return null
        val candidates = outputSizes
            .distinctBy { it.width to it.height }
            .filter { source ->
                source.width > 0 && source.height > 0 &&
                    supportsEnhancedStabilizationInputForResolution(
                        sourceWidth = source.width,
                        sourceHeight = source.height,
                        preset = preset,
                        outputWidth = outputSize.width,
                        outputHeight = outputSize.height,
                    ) &&
                    canProduceOutputWithoutUpscaling(source, outputSize)
            }
            .map { source ->
                val durationNs = runCatching {
                    streamConfigMap.getOutputMinFrameDuration(ImageFormat.YUV_420_888, source)
                }.getOrDefault(0L).coerceAtLeast(0L)
                YuvInputCandidate(source, durationNs)
            }
        if (candidates.isEmpty()) return null

        val knownCadenceQualified = candidates.filter {
            it.minFrameDurationNs > 0L &&
                supportsRequestedFps(it.minFrameDurationNs, targetFps)
        }
        val cadenceUnknown = candidates.filter { it.minFrameDurationNs == 0L }
        val selectionPool = when {
            knownCadenceQualified.isNotEmpty() -> knownCadenceQualified
            cadenceUnknown.isNotEmpty() -> cadenceUnknown
            else -> {
                // No native YUV output reports the requested cadence. Keep EIS+ available,
                // but choose the fastest advertised source and expose the limitation in logs.
                val fastestDuration = candidates.minOf { it.minFrameDurationNs }
                candidates.filter { it.minFrameDurationNs == fastestDuration }
            }
        }
        val selected = selectionPool.minWithOrNull(
            compareBy<YuvInputCandidate> { it.size.width.toLong() * it.size.height.toLong() }
                .thenBy { kotlin.math.abs(getPortraitAspectRatio(it.size) - targetAspect) }
        ) ?: return null
        val targetIntervalNs = 1_000_000_000L / targetFps
        val cadenceStatus = when {
            selected.minFrameDurationNs == 0L -> "UNKNOWN"
            selected in knownCadenceQualified -> "SUPPORTED"
            else -> "SLOWER_THAN_REQUESTED"
        }
        PLog.i(
            TAG,
            "EIS+ YUV source: preset=" + preset.displayName +
                ", selected=" + selected.size +
                ", minFrameDurationNs=" + selected.minFrameDurationNs +
                ", targetFps=" + targetFps +
                ", targetIntervalNs=" + targetIntervalNs +
                ", cadenceStatus=" + cadenceStatus +
                ", candidates=" + candidates.joinToString {
                    it.size.toString() + ":" + it.minFrameDurationNs + "ns"
                },
        )
        return selected.size
    }

    internal fun supportsRequestedFps(minFrameDurationNs: Long, requestedFps: Int): Boolean {
        if (minFrameDurationNs <= 0L || requestedFps <= 0) return true
        return minFrameDurationNs <= 1_000_000_000L / requestedFps
    }

    /**
     * Position Lock's enhanced-stabilization path uses a dedicated high-detail YUV
     * source. Keep its 12 MP selection independent from the normal-video 8.3 MP
     * SurfaceTexture input so the recording bandwidth reduction does not lower EIS detail.
     */
    private fun findPreferred12MpInputSize(
        outputSizes: List<Size>,
        activeArray: android.graphics.Rect?,
    ): Size? {
        val targetAspect = activeArray
            ?.takeIf { it.width() > 0 && it.height() > 0 }
            ?.let { minOf(it.width(), it.height()).toFloat() / maxOf(it.width(), it.height()) }

        return outputSizes
            .filter { size ->
                if (size.width <= 0 || size.height <= 0) return@filter false
                val pixels = size.width.toLong() * size.height.toLong()
                pixels in MIN_12_MP_INPUT_PIXELS..MAX_12_MP_INPUT_PIXELS &&
                    maxOf(size.width, size.height) >= VideoResolutionPreset.UHD_2160P.longEdge
            }
            .minWithOrNull(
                compareBy<Size> {
                    abs(
                        (it.width.toLong() * it.height.toLong()).toFloat() -
                            TARGET_12_MP_INPUT_PIXELS.toFloat()
                    )
                }.thenBy { size ->
                    targetAspect?.let { aspect ->
                        abs(getPortraitAspectRatio(size) - aspect)
                    } ?: 0f
                }
            )
    }

    private fun findBestOutputSize(
        outputSizes: List<Size>,
        preset: VideoResolutionPreset,
        aspectRatio: VideoAspectRatio,
        openGatePortraitAspectRatio: Float
    ): Size? {
        if (outputSizes.isEmpty()) return null

        val targetAspect = aspectRatio.getPortraitAspectRatio(openGatePortraitAspectRatio)
        if (aspectRatio == VideoAspectRatio.OPEN_GATE) {
            // Ignore the saved resolution preset. Prefer the largest full-sensor
            // stream, allowing the same aspect tolerance as the preview selection.
            val aspectMatchedSizes = outputSizes.filter {
                abs(getPortraitAspectRatio(it) - targetAspect) <= VIDEO_PREVIEW_ASPECT_TOLERANCE
            }
            return if (aspectMatchedSizes.isNotEmpty()) {
                aspectMatchedSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
            } else {
                outputSizes.minWithOrNull(
                    compareBy<Size> { abs(getPortraitAspectRatio(it) - targetAspect) }
                        .thenByDescending { it.width.toLong() * it.height.toLong() }
                )
            }
        }
        val nativeSize = outputSizes
            .filter {
                maxOf(it.width, it.height) >= preset.longEdge &&
                    (preset != VideoResolutionPreset.THREE_K && preset != VideoResolutionPreset.QHD_1440P ||
                        canProduceOutputWithoutUpscaling(it, preset.resolveOutputSize(targetAspect)))
            }
            .sortedWith(
                compareBy<Size> { abs(getPortraitAspectRatio(it) - targetAspect) }
                    .thenBy { abs(maxOf(it.width, it.height) - preset.longEdge) }
                    .thenByDescending { it.width.toLong() * it.height.toLong() }
            )
            .firstOrNull()
        if (nativeSize != null) return nativeSize

        // 3K may use a different native sensor aspect ratio (for example 4:3),
        // but only when center-cropping that source still leaves enough pixels for
        // the exact 3K encoder canvas. No lower-resolution source is upscaled.
        if (preset == VideoResolutionPreset.THREE_K || preset == VideoResolutionPreset.QHD_1440P) {
            val targetSize = preset.resolveOutputSize(targetAspect)
            return outputSizes
                .filter { canProduceOutputWithoutUpscaling(it, targetSize) }
                .minByOrNull { it.width.toLong() * it.height.toLong() }
        }

        // UHD is an encoded output preset, not a requirement that the sensor itself
        // produce 8.3 MP. If the camera exposes a genuine ~8 MP 4:3 source, allow it
        // and crop/scale in RealtimeVideoRenderer to the 4K 16:9 (or portrait 9:16)
        // encoder surface. Do not offer this fallback for smaller sensors.
        if (preset == VideoResolutionPreset.UHD_2160P) {
            return outputSizes
                .filter(::isEightMpFourThreeSource)
                .maxByOrNull { it.width.toLong() * it.height.toLong() }
        }
        return null
    }

    private fun canProduceOutputWithoutUpscaling(sourceSize: Size, outputSize: Size): Boolean =
        canProduceOutputWithoutUpscaling(
            sourceWidth = sourceSize.width,
            sourceHeight = sourceSize.height,
            outputWidth = outputSize.width,
            outputHeight = outputSize.height,
        )

    /**
     * Pure dimension-only variant so JVM unit tests can exercise crop eligibility
     * without constructing android.util.Size framework objects.
     */
    private fun canProduceOutputWithoutUpscaling(
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
    ): Boolean {
        if (sourceWidth <= 0 || sourceHeight <= 0 ||
            outputWidth <= 0 || outputHeight <= 0
        ) return false

        val sourceShort = minOf(sourceWidth, sourceHeight).toFloat()
        val sourceLong = maxOf(sourceWidth, sourceHeight).toFloat()
        val outputShort = minOf(outputWidth, outputHeight)
        val outputLong = maxOf(outputWidth, outputHeight)
        val targetAspect = outputShort.toFloat() / outputLong
        val sourceAspect = sourceShort / sourceLong

        // Match the renderer's center-crop geometry, then verify both resulting
        // source dimensions are at least as large as the requested encoded frame.
        val croppedShort = if (sourceAspect >= targetAspect) {
            sourceLong * targetAspect
        } else {
            sourceShort
        }
        val croppedLong = if (sourceAspect >= targetAspect) {
            sourceLong
        } else {
            sourceShort / targetAspect
        }
        return croppedShort + 0.5f >= outputShort &&
            croppedLong + 0.5f >= outputLong
    }

    private fun resolveAvailableCodecs(): List<VideoCodec> {
        val codecInfos = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        }.getOrDefault(emptyArray())

        return VideoCodec.entries.filter { codec ->
            codecInfos.any { codecInfo ->
                if (!codecInfo.isEncoder || codecInfo.isAlias) return@any false
                val encoderType = codecInfo.supportedTypes.firstOrNull {
                    it.equals(codec.mimeType, ignoreCase = true)
                } ?: return@any false
                runCatching {
                    codecInfo.getCapabilitiesForType(encoderType).colorFormats.contains(
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    )
                }.getOrDefault(false)
            }
        }
    }

    private fun supportsEncoderOutputSize(codecMime: String, size: Size): Boolean {
        val codecInfos = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        }.getOrDefault(emptyArray())

        return codecInfos.any { codecInfo ->
            if (!codecInfo.isEncoder || codecInfo.isAlias) return@any false
            val encoderType = codecInfo.supportedTypes.firstOrNull {
                it.equals(codecMime, ignoreCase = true)
            } ?: return@any false
            runCatching {
                val capabilities = codecInfo.getCapabilitiesForType(encoderType)
                capabilities.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) &&
                    capabilities.videoCapabilities.isSizeSupported(size.width, size.height)
            }.getOrDefault(false)
        }
    }

    internal fun isNear8MpInputSize(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val pixels = width.toLong() * height.toLong()
        return pixels in MIN_8_3_MP_INPUT_PIXELS..MAX_8_3_MP_INPUT_PIXELS &&
            supportsUhdOutputFromCameraInput(width, height)
    }

    /**
     * Keep the menu's UHD input gate aligned with findBestOutputSize(): 4K output may
     * use a genuine 8 MP 4:3 source even when its longest sensor-stream edge is < 3840.
     */
    internal fun supportsUhdOutputFromCameraInput(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        return maxOf(width, height) >= VideoResolutionPreset.UHD_2160P.longEdge ||
            isEightMpFourThreeDimensions(width, height)
    }

    /**
     * Keep enhanced-stabilization YUV eligibility consistent with the normal video
     * input gate. UHD is an encoder output: a genuine ~8 MP 4:3 sensor source is an
     * accepted fallback even though a 16:9 center crop needs modest upscaling.
     * Lower presets retain the strict no-upscaling check to protect detail.
     */
    internal fun supportsEnhancedStabilizationInputForResolution(
        sourceWidth: Int,
        sourceHeight: Int,
        preset: VideoResolutionPreset,
        outputWidth: Int,
        outputHeight: Int,
    ): Boolean {
        if (sourceWidth <= 0 || sourceHeight <= 0 || outputWidth <= 0 || outputHeight <= 0) {
            return false
        }
        return if (preset == VideoResolutionPreset.UHD_2160P) {
            supportsUhdOutputFromCameraInput(sourceWidth, sourceHeight)
        } else {
            canProduceOutputWithoutUpscaling(
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
            )
        }
    }

    private fun isEightMpFourThreeSource(size: Size): Boolean =
        isEightMpFourThreeDimensions(size.width, size.height)

    private fun isEightMpFourThreeDimensions(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val pixels = width.toLong() * height.toLong()
        val aspect = minOf(width, height).toFloat() / maxOf(width, height).toFloat()
        return pixels >= 7_500_000L &&
            pixels < 12_000_000L &&
            abs(aspect - (3f / 4f)) <= 0.04f
    }

    private fun findFixedPreviewOutputSize(
        outputSizes: List<Size>,
        aspectRatio: VideoAspectRatio,
        openGatePortraitAspectRatio: Float
    ): Size? {
        val validSizes = outputSizes
            .filter { it.width > 0 && it.height > 0 }
            .distinctBy { it.width to it.height }
        if (validSizes.isEmpty()) return null

        val targetAspect = aspectRatio.getPortraitAspectRatio(openGatePortraitAspectRatio)
        val aspectMatchedSizes = validSizes.filter {
            abs(getPortraitAspectRatio(it) - targetAspect) <= VIDEO_PREVIEW_ASPECT_TOLERANCE
        }
        val candidates = aspectMatchedSizes.ifEmpty { validSizes }
        val sizesWithinLimit = candidates.filter {
            minOf(it.width, it.height) <= VIDEO_PREVIEW_SHORT_EDGE
        }

        return if (sizesWithinLimit.isNotEmpty()) {
            sizesWithinLimit.sortedWith(
                compareByDescending<Size> { minOf(it.width, it.height) }
                    .thenBy { abs(getPortraitAspectRatio(it) - targetAspect) }
                    .thenByDescending { it.width.toLong() * it.height.toLong() }
            ).first()
        } else {
            candidates.sortedWith(
                compareBy<Size> { minOf(it.width, it.height) }
                    .thenBy { abs(getPortraitAspectRatio(it) - targetAspect) }
                    .thenBy { it.width.toLong() * it.height.toLong() }
            ).first()
        }
    }

    private fun resolveAvailableFps(
        characteristics: CameraCharacteristics,
        cameraInputSize: Size,
        previewSize: Size
    ): List<VideoFpsPreset> {
        val outputRanges = characteristics.readMetadataOrNull(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            .orEmpty()
        val minFrameDurationNs = resolveMinFrameDurationNs(characteristics, cameraInputSize, previewSize)
        val maxFpsByDuration = if (minFrameDurationNs > 0) {
            (1_000_000_000.0 / minFrameDurationNs.toDouble()).toInt()
        } else {
            Int.MAX_VALUE
        }

        // 120 fps is exposed only through Camera2 constrained-high-speed sessions.
        // The regular AE range and regular stream-duration checks are not sufficient.
        val highSpeed120Supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            maxOf(cameraInputSize.width, cameraInputSize.height) == VideoResolutionPreset.FHD_1080P.longEdge &&
            minOf(cameraInputSize.width, cameraInputSize.height) == VideoResolutionPreset.FHD_1080P.shortEdge &&
            runCatching {
                val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?: return@runCatching false
                val highSpeedSize = map.highSpeedVideoSizes?.any { it == cameraInputSize } == true
                highSpeedSize && map.getHighSpeedVideoFpsRangesFor(cameraInputSize).any { range ->
                    range.lower <= 120 && range.upper >= 120
                }
            }.getOrDefault(false)

        val standardPresets = VideoFpsPreset.entries.filter { it != VideoFpsPreset.FPS_120 }
        val strictAvailableFps = standardPresets.filter { preset ->
            preset.fps <= maxFpsByDuration && outputRanges.any { range ->
                supportsFps(range, preset.fps)
            }
        }

        // Never advertise a frame rate that the selected sensor stream's minimum
        // frame duration and Camera2 AE ranges do not both support.
        val standardAvailableFps = strictAvailableFps
            .distinctBy { it.fps }
            .sortedBy { it.fps }
        if (standardAvailableFps.isEmpty()) {
            PLog.w(
                TAG,
                "No validated standard FPS for input=${cameraInputSize.width}x${cameraInputSize.height}; " +
                    "minFrameDurationNs=$minFrameDurationNs, maxFpsByDuration=$maxFpsByDuration, " +
                    "aeRanges=${outputRanges.joinToString()}",
            )
        }

        return if (highSpeed120Supported) {
            (standardAvailableFps + VideoFpsPreset.FPS_120).distinctBy { it.fps }.sortedBy { it.fps }
        } else {
            standardAvailableFps
        }
    }

    private fun supportsFps(range: Range<Int>, fps: Int): Boolean {
        return range.upper >= fps && range.lower <= fps
    }

    private fun resolveRecordingOutputSizes(characteristics: CameraCharacteristics): List<Size> {
        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        return try {
            streamConfigMap?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        } catch (e: Exception) {
            PLog.w(TAG, "Failed to query MediaRecorder output sizes: ${e.message}")
            emptyList()
        }.ifEmpty {
            streamConfigMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        }
    }

    private fun resolveMinFrameDurationNs(
        characteristics: CameraCharacteristics,
        cameraInputSize: Size,
        previewSize: Size
    ): Long {
        val streamConfigMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        if (streamConfigMap == null) return 0L

        val cameraInputDurationNs = queryMinFrameDurationNs(
            streamConfigMap = streamConfigMap,
            outputClass = SurfaceTexture::class.java,
            outputSize = cameraInputSize,
            label = "recording SurfaceTexture"
        )
        val previewDurationNs = queryMinFrameDurationNs(
            streamConfigMap = streamConfigMap,
            outputClass = SurfaceTexture::class.java,
            outputSize = previewSize,
            label = "preview SurfaceTexture"
        )
        return maxOf(cameraInputDurationNs, previewDurationNs)
    }

    private fun <T> queryMinFrameDurationNs(
        streamConfigMap: android.hardware.camera2.params.StreamConfigurationMap,
        outputClass: Class<T>,
        outputSize: Size,
        label: String
    ): Long {
        return try {
            streamConfigMap.getOutputMinFrameDuration(outputClass, outputSize)
        } catch (e: Exception) {
            PLog.w(TAG, "Failed to query $label min frame duration for $outputSize: ${e.message}")
            0L
        }
    }

    private fun getPortraitAspectRatio(size: Size): Float {
        val width = minOf(size.width, size.height).coerceAtLeast(1)
        val height = maxOf(size.width, size.height).coerceAtLeast(1)
        return width.toFloat() / height.toFloat()
    }
}
