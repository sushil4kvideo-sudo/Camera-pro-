package com.hinnka.mycamera.ui.camera

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.os.Environment
import android.widget.Toast
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.view.TextureView
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.paint
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.styropyr0.prismal.PrismalBackdrop
import com.styropyr0.prismal.components.PrismalSegmentedControl
import com.styropyr0.prismal.sources.prismalGlassLayer
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import com.hinnka.mycamera.ui.theme.AccentColor
import com.hinnka.mycamera.preview.EyeFocusPreviewFrame
import com.hinnka.mycamera.preview.PreviewSubjectTrackingProcessor
import com.hinnka.mycamera.ui.theme.accentContentColor
import com.hinnka.mycamera.MyCameraApplication
import com.hinnka.mycamera.lut.CinematicPerformanceMonitor
import com.hinnka.mycamera.BuildConfig
import com.hinnka.mycamera.R
import com.hinnka.mycamera.camera.AiSubjectTrackingController
import com.hinnka.mycamera.ml.DepthModelDownloadState
import com.hinnka.mycamera.ml.DepthModelManager
import com.hinnka.mycamera.ml.SharedDepthEstimator
import com.hinnka.mycamera.ml.SharedSubjectMaskEstimator
import com.hinnka.mycamera.ml.SharedHairSegmenter
import com.hinnka.mycamera.ml.mergeCinematicSubjectMasks
import com.hinnka.mycamera.ml.TemporalSubjectMaskFilter
import com.hinnka.mycamera.ml.resolveCinematicFocusDepth
import com.hinnka.mycamera.ml.TemporalRelativeDepthFilter
import com.hinnka.mycamera.camera.AspectRatio
import com.hinnka.mycamera.camera.ZoomCropGeometry
import com.hinnka.mycamera.camera.CameraState
import com.hinnka.mycamera.camera.FocusPointSource
import com.hinnka.mycamera.camera.MeteringMode
import com.hinnka.mycamera.camera.GyroPanMode
import com.hinnka.mycamera.camera.POSITION_LOCK_ULTRA_WIDE_DIAGNOSTIC_TAG
import com.hinnka.mycamera.stabilization.POSITION_LOCK_CROP_ZOOM
import com.hinnka.mycamera.stabilization.PositionLockSensorCropBounds
import com.hinnka.mycamera.camera.GyroPanPresetController
import com.hinnka.mycamera.camera.PhotoCaptureProgress
import com.hinnka.mycamera.camera.TopOffPanPreset
import com.hinnka.mycamera.camera.TopOffPanWaypoint
import com.hinnka.mycamera.data.CaptureButtonStyle
import com.hinnka.mycamera.data.DevelopAnimationStyle
import com.hinnka.mycamera.model.CameraPreset
import com.hinnka.mycamera.model.ColorRecipeParams
import com.hinnka.mycamera.model.LutSelectorMode
import com.hinnka.mycamera.raw.SpectralFilmSelection
import com.hinnka.mycamera.ui.components.*
import com.hinnka.mycamera.utils.OrientationObserver
import com.hinnka.mycamera.utils.PhotoCaptureCrashLogger
import com.hinnka.mycamera.utils.PLog
import com.hinnka.mycamera.viewmodel.CameraViewModel
import com.hinnka.mycamera.viewmodel.GalleryViewModel
import com.hinnka.mycamera.video.CaptureMode
import com.hinnka.mycamera.video.DualCaptureLayout
import com.hinnka.mycamera.video.DualCaptureSource
import com.hinnka.mycamera.video.DualVideoAspectRatio
import com.hinnka.mycamera.video.VideoAspectRatio
import com.hinnka.mycamera.video.VideoFpsPreset
import com.hinnka.mycamera.video.VideoLogProfile
import com.hinnka.mycamera.video.VideoResolutionPreset
import com.hinnka.mycamera.video.VideoStabilizationMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.File
import kotlin.math.*
import com.hinnka.mycamera.ui.icons.AppIcons

/**
 * 主相机界面
 */
enum class ActivePanel {
    NONE,
    SETTINGS,
    FILTERS,
    EDIT,
    PRESETS
}

private enum class CameraShootingMode {
    PROFESSIONAL,
    CINEMATIC,
    VIDEO,
    PHOTO
}

private const val PreviewTransitionRevealDurationMillis = 800
private const val RawCaptureTapDebounceMillis = 1000L
private const val DefaultShutterSpeedNs = 1_000_000_000f / 60f
private const val DefaultIso = 100f

private data class CinematicPerformanceSnapshot(
    val depthFps: Float = 0f,
    val segmentationFps: Float = 0f,
    val hairFps: Float = 0f,
    val combinedAiFps: Float = 0f,
    val depthLatencyMs: Long = 0L,
    val segmentationLatencyMs: Long = 0L,
    val hairLatencyMs: Long = 0L,
    val gpuRenderAverageMs: Float? = null,
    val gpuRenderP95Ms: Float? = null,
    val eglSwapAverageMs: Float? = null,
    val encoderOutputFps: Float = 0f,
    val gpuTimerAvailable: Boolean = false,
    val guideResolution: String = "—",
    val modelStatus: String = "Waiting",
    val scheduleOverruns: Int = 0,
)
private const val DefaultAwbTemperature = 5000f
private const val DefaultFocusDistance = 0f
private val CameraTopBarBaseTopPadding = 32.dp
private val CameraTopBarBaseHeight = 80.dp
private val VideoTopBarBaseHeight = 80.dp
private val VideoTopBarLoweredOffset = 36.dp
private val VideoViewfinderAdditionalOffset = 20.dp
private val VideoViewfinderVerticalOffset = 3.dp + VideoViewfinderAdditionalOffset
private val XpanViewfinderInnerBorder = 4.dp
private val XpanSideControlReservedWidth = 56.dp

private fun formatVirtualApertureFStop(aperture: Float): String {
    val rounded = aperture.roundToInt()
    return if (aperture == rounded.toFloat()) rounded.toString() else aperture.toString()
}

@Composable
private fun cameraTopSafePadding(): Dp {
    val density = LocalDensity.current
    val topInset = with(density) {
        maxOf(
            WindowInsets.statusBars.getTop(this).toDp(),
            WindowInsets.displayCutout.getTop(this).toDp()
        )
    }
    return (topInset - CameraTopBarBaseTopPadding).coerceAtLeast(0.dp)
}

private fun Bitmap.copyForCaptureAnimation(): Bitmap? {
    if (isRecycled) return null
    val copyConfig = if (config == Bitmap.Config.HARDWARE) {
        Bitmap.Config.ARGB_8888
    } else {
        config ?: Bitmap.Config.ARGB_8888
    }
    return copy(copyConfig, false) ?: copy(Bitmap.Config.ARGB_8888, false)
}

private fun Bitmap.recycleIfAlive() {
    if (!isRecycled) {
        recycle()
    }
}

@Composable
private fun PanelDismissPreviewOverlay(
    bounds: Rect?,
    parentBounds: Rect?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bounds = bounds ?: return
    if (bounds.width <= 0f || bounds.height <= 0f) return

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val density = LocalDensity.current
    val parentLeft = parentBounds?.left ?: 0f
    val parentTop = parentBounds?.top ?: 0f
    val width = with(density) { bounds.width.toDp() }
    val height = with(density) { bounds.height.toDp() }

    Box(
        modifier = modifier
            .offset {
                IntOffset(
                    x = (bounds.left - parentLeft).roundToInt(),
                    y = (bounds.top - parentTop).roundToInt()
                )
            }
            .size(width = width, height = height)
            .pointerInput(Unit) {
                detectTapGestures {
                    currentOnDismiss()
                }
            }
    )
}

private fun CameraParameter.defaultResetValue(): Float {
    return when (this) {
        CameraParameter.EXPOSURE_COMPENSATION -> 0f
        CameraParameter.SHUTTER_SPEED -> DefaultShutterSpeedNs
        CameraParameter.ISO -> DefaultIso
        CameraParameter.FOCUS -> DefaultFocusDistance
        CameraParameter.WHITE_BALANCE -> DefaultAwbTemperature
    }
}

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    galleryViewModel: GalleryViewModel,
    onGalleryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onFilterManagementClick: (String?) -> Unit,
    onFrameManagementClick: () -> Unit,
    onToolboxClick: () -> Unit,
    onPresetEditClick: (String?) -> Unit,
    onPresetManagementClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsState()
    var showPositionLockUltraWideDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showCinematicAIDiagnostics by rememberSaveable { mutableStateOf(false) }
    var aiSubjectTrackingEnabled by rememberSaveable { mutableStateOf(false) }
    val aiSubjectPanController = remember {
        AiSubjectTrackingController(
            deadZone = 0.025f,
            proportionalGain = 0.22f,
            smoothingAlpha = 0.62f,
            maxStepPerDetection = 0.055f,
        )
    }
    var aiSubjectTarget by remember {
        mutableStateOf<PreviewSubjectTrackingProcessor.Target?>(null)
    }
    var aiDetectedObjects by remember {
        mutableStateOf<List<PreviewSubjectTrackingProcessor.Target>>(emptyList())
    }
    // Keep detection lazy: no model creation or warm-up is done during camera startup.
    val subjectTrackingProcessor = remember(context, aiSubjectTrackingEnabled) {
        if (aiSubjectTrackingEnabled) PreviewSubjectTrackingProcessor(context.applicationContext)
        else null
    }
    DisposableEffect(subjectTrackingProcessor) {
        onDispose { subjectTrackingProcessor?.close() }
    }
    var aiTrackingLastPanAtMs by remember { mutableLongStateOf(0L) }
    var aiTrackingOwnsTopOffZoom by remember { mutableStateOf(false) }
    var aiTrackingChangedTopOffFactor by remember { mutableStateOf(false) }
    var aiTrackingPreviousTopOffFactor by remember { mutableFloatStateOf(Float.NaN) }
    var aiTrackingShouldRestoreTopOffPan by remember { mutableStateOf(false) }
    var aiTrackingPreviousTopOffPanX by remember { mutableFloatStateOf(0f) }
    var aiTrackingPreviousTopOffPanY by remember { mutableFloatStateOf(0f) }
    var aiTrackingOriginalZoom by remember { mutableFloatStateOf(Float.NaN) }
    var aiTrackingAssistZoom by remember { mutableFloatStateOf(Float.NaN) }
    val pendingPhotoCrashReport by PhotoCaptureCrashLogger.pendingCrashReport.collectAsState()
    pendingPhotoCrashReport?.let { report ->
        PhotoCaptureCrashDialog(
            report = report,
            onDismiss = { PhotoCaptureCrashLogger.dismissPendingReport() },
        )
    }
    if (showPositionLockUltraWideDiagnostics) {
        LogViewerDialog(
            onDismiss = { showPositionLockUltraWideDiagnostics = false },
            filterTag = POSITION_LOCK_ULTRA_WIDE_DIAGNOSTIC_TAG,
        )
    }
    if (showCinematicAIDiagnostics) {
        LogViewerDialog(
            onDismiss = { showCinematicAIDiagnostics = false },
            filterTag = "CinematicAI",
            title = "Cinematic AI diagnostics",
        )
    }
    var dualCaptureEnabled by remember { mutableStateOf(false) }
    val spatialVideoEnabled by viewModel.spatialVideoEnabled.collectAsState()
    val normalVideoUltraWideInstantSwitchActive by
        viewModel.normalVideoUltraWideInstantSwitchActive.collectAsState()
    val normalVideoUltraWideInstantSwitchReady by
        viewModel.normalVideoUltraWideInstantSwitchReady.collectAsState()
    val photoInstantSwitchEnabled by viewModel.photoInstantSwitchEnabled.collectAsState()
    val spatialVideoVirtualTelephotoEnabled by viewModel.spatialVideoVirtualTelephotoEnabled.collectAsState()
    val topOffZoomEnabled by viewModel.topOffZoomEnabled.collectAsState()
    val topOffPositionLockActive by viewModel.topOffPositionLockActive.collectAsState()
    val topOffZoomFactor by viewModel.topOffZoomFactor.collectAsState()
    val positionLockCropZoom by viewModel.positionLockCropZoom.collectAsState()
    val positionLockPreviewTransitionCropZoom by
        viewModel.positionLockPreviewTransitionCropZoom.collectAsState()
    val positionLockPreviewTransitionReleaseAfterTimestampNs by
        viewModel.positionLockPreviewTransitionReleaseAfterTimestampNs.collectAsState()
    val positionLockPreviewTransitionApplyAfterTimestampNs by
        viewModel.positionLockPreviewTransitionApplyAfterTimestampNs.collectAsState()
    val topOffZoomLockedRatio by viewModel.topOffZoomLockedRatio.collectAsState()
    val topOffZoomPanX by viewModel.topOffZoomPanX.collectAsState()
    val topOffZoomPanY by viewModel.topOffZoomPanY.collectAsState()
    val topOffZoomRollDegrees by viewModel.topOffZoomRollDegrees.collectAsState()
    var positionLockSensorCropBounds by remember { mutableStateOf<PositionLockSensorCropBounds?>(null) }
    val spatialVideoShowUltraWidePreview by viewModel.spatialVideoShowUltraWidePreview.collectAsState()
    val spatialVideoPreviewStreamSize by viewModel.spatialVideoPreviewStreamSize.collectAsState()
    val spatialVideoPreviewSensorOrientation by
        viewModel.spatialVideoPreviewSensorOrientationDegrees.collectAsState()

    LaunchedEffect(topOffPositionLockActive, state.captureMode) {
        if (!topOffPositionLockActive || state.captureMode != CaptureMode.VIDEO) {
            positionLockSensorCropBounds = null
        }
    }

    LaunchedEffect(state.captureMode) {
        if (state.captureMode != CaptureMode.VIDEO && dualCaptureEnabled) {
            dualCaptureEnabled = false
            viewModel.setDualCaptureEnabled(false)
        }
        if (state.captureMode != CaptureMode.VIDEO && spatialVideoEnabled) {
            viewModel.setSpatialVideoEnabled(false)
        }
        if (state.captureMode != CaptureMode.VIDEO && aiSubjectTrackingEnabled) {
            aiSubjectTrackingEnabled = false
            aiSubjectTarget = null
            subjectTrackingProcessor?.resetTracking()
        }
    }

    val uiStyle by viewModel.uiStyle.collectAsState()
    val isCameraInitialized by viewModel.isInitialized.collectAsState()
    val latestPhoto by galleryViewModel.latestPhoto.collectAsState()
    val showLevelIndicator by viewModel.showLevelIndicator.collectAsState(initial = false)
    val focusPeakingEnabled by viewModel.focusPeakingEnabled.collectAsState(initial = true)
    val eyeFocusEnabled by viewModel.eyeFocusEnabled.collectAsState()
    val keepScreenOn by viewModel.keepScreenOn.collectAsState(initial = false)
    val cameraMenuBlurRadius by viewModel.cameraMenuBlurRadius.collectAsState()
    val cameraMenuTransparency by viewModel.cameraMenuTransparency.collectAsState()
    val currentLutId by viewModel.currentLutId.collectAsState()
    val lutSwipeState = rememberLutSwipeState()
    val currentRecipeParams by viewModel.currentRecipeParams.collectAsState()
    val currentVideoRecipeParams by viewModel.currentVideoRecipeParams.collectAsState()
    val videoHdrEnabled by viewModel.videoHdrEnabled.collectAsState()
    val humanVisionDepthModelFlow = remember(context) { DepthModelManager.observe(context) }
    val humanVisionDepthModelState by humanVisionDepthModelFlow.collectAsState()
    val humanVisionAiDepthReady = humanVisionDepthModelState is DepthModelDownloadState.Ready
    val autoVideoHdrEnabled by viewModel.autoVideoHdrEnabled.collectAsState()
    val timeAwareAwbEnabled by viewModel.timeAwareAwbEnabled.collectAsState()
    val lutSelectorMode by viewModel.lutSelectorMode.collectAsState()
    val activePresetId by viewModel.activePresetId.collectAsState()
    val activePresetModified by viewModel.isActivePresetModified.collectAsState()
    val customPresets by viewModel.customPresets.collectAsState()
    val currentBaselineRecipeParams by viewModel.currentBaselineRecipeParams.collectAsState()
    val categoryOrder by viewModel.categoryOrder.collectAsState(emptyList())
    val useRaw by viewModel.useRaw.collectAsState()
    val oppoPhotoSettings by viewModel.oppoPhotoSettings.collectAsState()
    val useJpgMax by viewModel.useJpgMax.collectAsState()
    val useMultipleExposure by viewModel.useMultipleExposure.collectAsState()
    val useRawMax by viewModel.useRawMax.collectAsState()
    val ultraHdrEnabled by viewModel.ultraHdrGainMapEnabled.collectAsState()
    val useLivePhoto by viewModel.useLivePhoto.collectAsState()
    val enableDevelopAnimation by viewModel.enableDevelopAnimation.collectAsState()
    val developAnimationStyle by viewModel.developAnimationStyle.collectAsState()
    val phantomMode by viewModel.phantomMode.collectAsState()
    val topSheetAspectRatios by viewModel.topSheetAspectRatios.collectAsState()
    val videoCodec = state.videoConfig.codec
    val videoAudioInputOptions by viewModel.videoAudioInputOptions.collectAsState()
    val phantomPipPreview by viewModel.phantomPipPreview.collectAsState()
    var dualCaptureLayout by remember { mutableStateOf(DualCaptureLayout.PICTURE_IN_PICTURE) }
    var dualCaptureLayoutMenuExpanded by remember { mutableStateOf(false) }
    var dualCaptureDragOffset by remember { mutableStateOf(Offset.Zero) }
    val dualCaptureStreamSize by viewModel.dualCaptureStreamSize.collectAsState()
    val dualCaptureSource by viewModel.dualCaptureSource.collectAsState()
    val dualCaptureSensorOrientationDegrees by viewModel.dualCaptureSensorOrientationDegrees.collectAsState()
    val latestDualCaptureStreamSize = rememberUpdatedState(dualCaptureStreamSize)
    val latestDualCaptureSensorOrientation = rememberUpdatedState(dualCaptureSensorOrientationDegrees)
    val latestDualCaptureSource = rememberUpdatedState(dualCaptureSource)
    val latestSpatialVideoPreviewSize = rememberUpdatedState(spatialVideoPreviewStreamSize)
    val latestSpatialVideoPreviewOrientation = rememberUpdatedState(spatialVideoPreviewSensorOrientation)
    val rawDcpId by viewModel.rawDcpId.collectAsState()
    val rawDcpIdsByLens by viewModel.rawDcpIdsByLens.collectAsState()
    val rawHncsFilmCurveMode by viewModel.rawHncsFilmCurveMode.collectAsState()
    val rawColorEngine by viewModel.rawRenderingEngine.collectAsState()
    val rawToneMappingParameters by viewModel.rawToneMappingParameters.collectAsState()
    val rawSpectralFilmStock by viewModel.rawSpectralFilmStock.collectAsState()
    val rawSpectralFilmSelection by viewModel.rawSpectralFilmSelection.collectAsState()
    val rawSpectralFilmPrint by viewModel.rawSpectralFilmPrint.collectAsState()
    val multipleExposureState = viewModel.multipleExposureState
    val canStartShutterAnimation by viewModel.canStartShutterAnimation.collectAsState()
    val currentCaptureModeForEffects by rememberUpdatedState(state.captureMode)
    val activeRecipeParams = if (state.captureMode == CaptureMode.VIDEO) {
        currentVideoRecipeParams ?: currentRecipeParams
    } else {
        currentRecipeParams
    }
    var previewRecipeParamsOverride by remember(currentLutId, activePresetId, state.captureMode) {
        mutableStateOf<ColorRecipeParams?>(null)
    }
    val effectiveRecipeParams = viewModel.getMergedRecipeParams(
        previewRecipeParamsOverride ?: activeRecipeParams,
        forVideo = state.captureMode == CaptureMode.VIDEO
    )
    var pendingCaptureAnimationBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var captureAnimationJob by remember { mutableStateOf<Job?>(null) }
    var cameraScreenBounds by remember { mutableStateOf<Rect?>(null) }
    var previewBounds by remember { mutableStateOf<Rect?>(null) }
    var previewGlBounds by remember { mutableStateOf<Rect?>(null) }
    var settingsGlassBounds by remember { mutableStateOf<Rect?>(null) }
    var videoSettingsGlassBounds by remember { mutableStateOf<Rect?>(null) }
    var videoEditGlassBounds by remember { mutableStateOf<Rect?>(null) }
    var videoEditPillBounds by remember { mutableStateOf<Rect?>(null) }
    var cameraGLSurfaceView by remember { mutableStateOf<CameraGLSurfaceView?>(null) }
    var humanVisionDepthEnabled by rememberSaveable { mutableStateOf(false) }
    var cinematicModeActive by rememberSaveable { mutableStateOf(false) }
    var cinematicAperture by rememberSaveable { mutableFloatStateOf(2.8f) }
    var cinematicPerformance by remember { mutableStateOf(CinematicPerformanceSnapshot()) }

    LaunchedEffect(
        humanVisionDepthEnabled,
        cameraGLSurfaceView,
        state.captureMode,
        cinematicModeActive,
    ) {
        val enabled = humanVisionDepthEnabled &&
            state.captureMode == CaptureMode.VIDEO &&
            !cinematicModeActive
        // HVDE remains independent; Cinematic uses the same depth input for bokeh.
        viewModel.setHumanVisionDepthEnabled(enabled, 1f)
        if (!enabled && !cinematicModeActive) viewModel.setHumanVisionDepthMap(null)
    }

    // Depth Anything V2 inference runs on its own single-threaded estimator dispatcher.
    // Capture small EIS-aligned guide frames sparsely; never run inference on Camera2 or GL.
    // The temporally filtered map is shared by preview and encoder rendering.
    LaunchedEffect(
        humanVisionDepthEnabled,
        cinematicModeActive,
        cameraGLSurfaceView,
        state.captureMode,
        humanVisionAiDepthReady,
    ) {
        val glView = cameraGLSurfaceView
        if (!humanVisionDepthEnabled ||
            cinematicModeActive ||
            state.captureMode != CaptureMode.VIDEO ||
            !humanVisionAiDepthReady ||
            glView == null
        ) {
            if (!cinematicModeActive) viewModel.setHumanVisionDepthMap(null)
            return@LaunchedEffect
        }

        val temporalFilter = TemporalRelativeDepthFilter()
        while (isActive) {
            val frame = suspendCancellableCoroutine<Bitmap?> { continuation ->
                glView.captureOriginalPreviewFrame(384) { bitmap ->
                    if (continuation.isActive) {
                        continuation.resume(bitmap)
                    } else if (bitmap != null && !bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
            if (frame != null) {
                try {
                    val depthMap = SharedDepthEstimator.estimateDepth(context, frame)
                    if (depthMap != null && isActive) {
                        viewModel.setHumanVisionDepthMap(temporalFilter.update(depthMap))
                    }
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
            delay(850L)
        }
    }


    // Cinematic uses the existing Camera2/GL preview and the existing MediaCodec
    // renderer. Only one frame is captured and inferred at a time; slow inference
    // therefore drops intermediate preview frames instead of building a stale queue.
    LaunchedEffect(cinematicModeActive, cameraGLSurfaceView, state.captureMode) {
        val glView = cameraGLSurfaceView
        if (!cinematicModeActive || state.captureMode != CaptureMode.VIDEO || glView == null) {
            viewModel.setCinematicBokehEnabled(false, cinematicAperture)
            viewModel.setCinematicSubjectMask(null)
            if (!humanVisionDepthEnabled) viewModel.setHumanVisionDepthMap(null)
            return@LaunchedEffect
        }

        viewModel.setCinematicBokehEnabled(true, cinematicAperture)
        val depthInitializationFailure = runCatching {
            SharedDepthEstimator.prewarm(context)
        }.exceptionOrNull()
        val segmentationInitializationFailure = if (depthInitializationFailure == null) {
            runCatching { SharedSubjectMaskEstimator.prewarm(context) }.exceptionOrNull()
        } else {
            null
        }
        val modelsReady = depthInitializationFailure == null &&
            segmentationInitializationFailure == null

        // Hair refinement is independent: keep the main portrait blur usable if this
        // optional specialist model cannot initialize on a particular device.
        val hairInitializationFailure = runCatching {
            SharedHairSegmenter.prewarm(context)
        }.exceptionOrNull()
        val hairModelReady = hairInitializationFailure == null
        if (hairInitializationFailure != null) {
            PLog.w(
                "CinematicAI",
                "Optional hair refinement is unavailable; continuing without hair detail",
                hairInitializationFailure,
            )
        }
        if (!modelsReady) {
            viewModel.setCinematicBokehEnabled(false, cinematicAperture)
            viewModel.setCinematicSubjectMask(null)
            val failedModel = if (depthInitializationFailure != null) "Depth" else "U²-NetP"
            val initializationFailure = requireNotNull(
                depthInitializationFailure ?: segmentationInitializationFailure
            )
            val failureDetail = initializationFailure.message
                ?.replace('\n', ' ')
                ?.take(140)
                ?: initializationFailure.javaClass.simpleName
            PLog.e(
                "CinematicAI",
                "$failedModel model initialization failed: $failureDetail",
                initializationFailure,
            )
            cinematicPerformance = CinematicPerformanceSnapshot(
                modelStatus = "$failedModel init failed: $failureDetail",
            )
            // Open the in-app log viewer after the error is stored so Copy log includes
            // the full exception chain, tensor metadata and stack trace.
            showCinematicAIDiagnostics = true
            return@LaunchedEffect
        }

        cinematicPerformance = CinematicPerformanceSnapshot(modelStatus = "Depth ready; segmentation starting")
        val depthFilter = TemporalRelativeDepthFilter()
        val maskFilter = TemporalSubjectMaskFilter()
        var metricWindowStartedAt = SystemClock.elapsedRealtime()
        var depthRunCount = 0
        var segmentationRunCount = 0
        var hairRunCount = 0
        var combinedUpdateCount = 0
        var scheduleOverruns = 0
        var latestDepthLatencyMs = 0L
        var latestSegmentationLatencyMs = 0L
        var latestHairLatencyMs = 0L
        var latestGuideResolution = "—"
        var latestModelStatus = "Models ready"
        var cinematicFailureDiagnosticsOpened = false
        fun reportCinematicFailure(message: String, error: Throwable? = null) {
            if (cinematicFailureDiagnosticsOpened) return
            cinematicFailureDiagnosticsOpened = true
            PLog.e("CinematicAI", message, error)
            showCinematicAIDiagnostics = true
        }
        while (isActive) {
            val frameStartedAtMs = SystemClock.elapsedRealtime()
            val frame = suspendCancellableCoroutine<Bitmap?> { continuation ->
                glView.captureOriginalPreviewFrame(720) { bitmap ->
                    if (continuation.isActive) {
                        continuation.resume(bitmap)
                    } else if (bitmap != null && !bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
            if (frame != null) {
                try {
                    latestGuideResolution = "${frame.width}×${frame.height}"
                    val depthStartedAt = SystemClock.elapsedRealtime()
                    val depthMap = SharedDepthEstimator.estimateDepth(context, frame)
                    latestDepthLatencyMs = SystemClock.elapsedRealtime() - depthStartedAt
                    depthRunCount += 1
                    if (depthMap != null && isActive) {
                        val segmentationStartedAt = SystemClock.elapsedRealtime()
                        val subjectMask = SharedSubjectMaskEstimator.estimateMask(context, frame, depthMap)
                        latestSegmentationLatencyMs = SystemClock.elapsedRealtime() - segmentationStartedAt
                        segmentationRunCount += 1
                        val hairStartedAt = SystemClock.elapsedRealtime()
                        val hairMask = if (hairModelReady) {
                            SharedHairSegmenter.estimateHairMask(
                                context = context,
                                inputBitmap = frame,
                                cameraTimestampMs = SystemClock.elapsedRealtime(),
                            )
                        } else {
                            null
                        }
                        latestHairLatencyMs = SystemClock.elapsedRealtime() - hairStartedAt
                        if (hairMask != null) hairRunCount += 1
                        if (subjectMask != null && isActive) {
                            combinedUpdateCount += 1
                            val stableDepth = depthFilter.update(depthMap)
                            val combinedMask = mergeCinematicSubjectMasks(subjectMask, hairMask)
                            val motionGuide = TemporalSubjectMaskFilter.createMotionGuide(frame)
                            val stableMask = maskFilter.update(
                                current = combinedMask,
                                currentLuma = motionGuide.luminance,
                                lumaWidth = motionGuide.width,
                                lumaHeight = motionGuide.height,
                            )
                            val foregroundCoverage = stableMask.values.count { it >= 0.5f }
                                .toFloat() / stableMask.values.size.coerceAtLeast(1)
                            val foregroundCoveragePercent = (foregroundCoverage * 100f).toInt()
                            latestModelStatus = if (hairMask != null) {
                                "Depth + U²-NetP + hair ready · subject ${foregroundCoveragePercent}%"
                            } else {
                                "Depth + U²-NetP ready · subject ${foregroundCoveragePercent}%"
                            }
                            if (foregroundCoverage < 0.01f || foregroundCoverage > 0.95f) {
                                PLog.w(
                                    "CinematicAI",
                                    "Subject mask coverage looks unusable: " +
                                        "foreground=${foregroundCoveragePercent}% " +
                                        "mask=${stableMask.width}x${stableMask.height} " +
                                        "depth=${stableDepth.width}x${stableDepth.height}",
                                )
                            }
                            viewModel.setHumanVisionDepthMap(stableDepth)
                            viewModel.setCinematicSubjectMask(stableMask)
                            viewModel.setCinematicFocusDepth(
                                resolveCinematicFocusDepth(stableDepth, stableMask)
                            )
                        } else {
                            // A missing mask must never turn into a full-frame blur.
                            latestModelStatus = "Segmentation output unavailable"
                            viewModel.setCinematicSubjectMask(null)
                            reportCinematicFailure(
                                "U²-NetP returned no usable subject mask during Cinematic video inference."
                            )
                        }
                    } else {
                        latestModelStatus = "Depth output unavailable"
                        viewModel.setCinematicSubjectMask(null)
                        reportCinematicFailure(
                            "Depth estimator returned no depth map during Cinematic video inference."
                        )
                    }
                } catch (error: Exception) {
                    latestModelStatus = "AI inference error"
                    viewModel.setCinematicSubjectMask(null)
                    reportCinematicFailure("Cinematic AI frame inference failed.", error)
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
            val elapsedMs = SystemClock.elapsedRealtime() - frameStartedAtMs
            if (elapsedMs > 50L) scheduleOverruns += 1
            val now = SystemClock.elapsedRealtime()
            val metricWindowMs = now - metricWindowStartedAt
            if (metricWindowMs >= 1_000L) {
                val rateScale = 1_000f / metricWindowMs.toFloat()
                val renderMetrics = CinematicPerformanceMonitor.snapshot()
                cinematicPerformance = CinematicPerformanceSnapshot(
                    depthFps = depthRunCount * rateScale,
                    segmentationFps = segmentationRunCount * rateScale,
                    hairFps = hairRunCount * rateScale,
                    combinedAiFps = combinedUpdateCount * rateScale,
                    depthLatencyMs = latestDepthLatencyMs,
                    segmentationLatencyMs = latestSegmentationLatencyMs,
                    hairLatencyMs = latestHairLatencyMs,
                    gpuRenderAverageMs = renderMetrics.gpuRenderAverageMs,
                    gpuRenderP95Ms = renderMetrics.gpuRenderP95Ms,
                    eglSwapAverageMs = renderMetrics.eglSwapAverageMs,
                    encoderOutputFps = renderMetrics.encoderOutputFps,
                    gpuTimerAvailable = renderMetrics.gpuTimerAvailable,
                    guideResolution = latestGuideResolution,
                    modelStatus = latestModelStatus,
                    scheduleOverruns = scheduleOverruns,
                )
                metricWindowStartedAt = now
                depthRunCount = 0
                segmentationRunCount = 0
                hairRunCount = 0
                combinedUpdateCount = 0
                scheduleOverruns = 0
            }
            delay((50L - elapsedMs).coerceAtLeast(0L))
        }
    }

    LaunchedEffect(cinematicModeActive, cinematicAperture, state.captureMode) {
        viewModel.setCinematicBokehEnabled(
            enabled = cinematicModeActive && state.captureMode == CaptureMode.VIDEO,
            aperture = cinematicAperture,
        )
    }

    var joystickTopOffPanX by remember { mutableFloatStateOf(topOffZoomPanX) }
    var joystickTopOffPanY by remember { mutableFloatStateOf(topOffZoomPanY) }
    LaunchedEffect(topOffZoomPanX, topOffZoomPanY) {
        joystickTopOffPanX = topOffZoomPanX
        joystickTopOffPanY = topOffZoomPanY
    }
    var viewfinderAreaBounds by remember { mutableStateOf<Rect?>(null) }
    var zoomBarBounds by remember { mutableStateOf<Rect?>(null) }
    var filterButtonBounds by remember { mutableStateOf<Rect?>(null) }
    var captureButtonBounds by remember { mutableStateOf<Rect?>(null) }
    var parameterRulerBounds by remember { mutableStateOf<Rect?>(null) }
    var galleryThumbnailBounds by remember { mutableStateOf<Rect?>(null) }
    var captureAnimationSnapshot by remember { mutableStateOf<CaptureAnimationSnapshot?>(null) }
    val zoomStopAnimationProgress = remember { Animatable(0f) }
    var zoomStopAnimationJob by remember { mutableStateOf<Job?>(null) }
    var normalVideoUltraWidePreviewVisible by remember { mutableStateOf(false) }
    var normalVideoUltraWidePreviewScaleTarget by remember { mutableFloatStateOf(Float.NaN) }
    var normalVideoUltraWidePreviewScaleFrame by remember { mutableFloatStateOf(Float.NaN) }
    var previewTransitionActive by remember { mutableStateOf(false) }
    var previewTransitionRevealing by remember { mutableStateOf(false) }
    var previewTransitionToken by remember { mutableIntStateOf(0) }
    var previewTransitionAwaitingResume by remember { mutableStateOf(false) }
    var previewTransitionSawPause by remember { mutableStateOf(false) }
    var rawCaptureTapLocked by remember { mutableStateOf(false) }
    fun discardTransientLookEdits() {
        previewRecipeParamsOverride = null
    }

    LaunchedEffect(activeRecipeParams) {
        if (previewRecipeParamsOverride?.isSameAs(activeRecipeParams) == true) {
            previewRecipeParamsOverride = null
        }
    }

    // Surface may become ready while persisted camera settings are still being restored.
    // Retain the exact instance and open only after initialization has completed.
    var previewSurfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var isCameraPrepared by remember { mutableStateOf(false) }

    LaunchedEffect(isCameraInitialized) {
        isCameraPrepared = isCameraInitialized && viewModel.prepareCamera()
    }

    LaunchedEffect(
        cameraGLSurfaceView,
        topOffZoomEnabled,
        topOffZoomLockedRatio,
        topOffZoomFactor,
        topOffZoomPanX,
        topOffZoomPanY,
        topOffZoomRollDegrees,
        topOffPositionLockActive,
        state.zoomRatio,
        state.currentCameraId,
        state.captureMode,
        normalVideoUltraWideInstantSwitchActive,
        spatialVideoEnabled,
        dualCaptureEnabled,
    ) {
        val glView = cameraGLSurfaceView ?: return@LaunchedEffect
        val selectedCameraInfo = state.getCurrentCameraInfo()
        val isSelectedUltraWide = selectedCameraInfo?.let { camera ->
            camera.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                camera.intrinsicZoomRatio.isFinite() &&
                camera.intrinsicZoomRatio in 0.2f..0.85f
        } == true
        val normalUltraWideTextureIsVisible =
            normalVideoUltraWideInstantSwitchActive && isSelectedUltraWide
        val active = topOffZoomEnabled &&
            state.captureMode == CaptureMode.VIDEO &&
            (state.zoomRatio >= 1f || isSelectedUltraWide) &&
            !spatialVideoEnabled && !dualCaptureEnabled && !topOffPositionLockActive
        val lockedZoom = if (isSelectedUltraWide) {
            topOffZoomFactor.coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO)
        } else {
            topOffZoomLockedRatio.takeIf { it.isFinite() && it >= 1f }
                ?: (state.zoomRatio.coerceAtLeast(1f) * topOffZoomFactor)
        }
        // Instant-switch ultra-wide is rendered by the dedicated TextureView overlay.
        // Do not crop the hidden primary GL stream while that overlay is selected.
        val cropMainGlPreview = active && !normalUltraWideTextureIsVisible
        glView.setTopOffZoomCrop(
            enabled = cropMainGlPreview,
            zoomRatio = if (cropMainGlPreview) lockedZoom else 1f,
            panX = if (cropMainGlPreview) topOffZoomPanX else 0f,
            panY = if (cropMainGlPreview) topOffZoomPanY else 0f,
            rollDegrees = if (cropMainGlPreview) topOffZoomRollDegrees else 0f,
        )
    }

    LaunchedEffect(
        isCameraInitialized,
        isCameraPrepared,
        previewSurfaceTexture,
    ) {
        val surfaceTexture = previewSurfaceTexture ?: return@LaunchedEffect
        if (!isCameraInitialized || !isCameraPrepared) return@LaunchedEffect
        viewModel.openCamera(surfaceTexture)
    }

    // UI State
    var activePanel by remember { mutableStateOf(ActivePanel.NONE) }
    var videoSettingsPanelOpen by remember { mutableStateOf(false) }
    var lumoEnabled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(lumoEnabled, cameraGLSurfaceView, state.captureMode) {
        viewModel.setLumoEnabled(lumoEnabled && state.captureMode == CaptureMode.VIDEO)
    }
    var videoEditOpenedFromModePill by remember { mutableStateOf(false) }

    LaunchedEffect(
        state.captureMode,
        state.videoRecordingState.isRecording,
        state.videoRecordingState.isProcessing,
        activePanel,
    ) {
        if (state.captureMode != CaptureMode.VIDEO ||
            state.videoRecordingState.isRecording ||
            state.videoRecordingState.isProcessing ||
            activePanel != ActivePanel.NONE
        ) {
            videoSettingsPanelOpen = false
        }
    }

    // Blur the visible menu area in the existing camera GL output. Coordinates from
    // Compose and the GLSurfaceView share the same root-pixel space.
    val glassDensity = LocalDensity.current
    LaunchedEffect(
        cameraGLSurfaceView,
        activePanel,
        state.captureMode,
        settingsGlassBounds,
        videoSettingsGlassBounds,
        videoEditGlassBounds,
        videoSettingsPanelOpen,
        previewGlBounds,
        cameraMenuBlurRadius,
    ) {
        val glView = cameraGLSurfaceView ?: return@LaunchedEffect
        val preview = previewGlBounds
        val isVideoEditOpen = activePanel == ActivePanel.EDIT && state.captureMode == CaptureMode.VIDEO
        val panel = when {
            activePanel == ActivePanel.SETTINGS -> settingsGlassBounds
            isVideoEditOpen -> videoEditGlassBounds
            videoSettingsPanelOpen -> videoSettingsGlassBounds
            else -> null
        }
        if ((activePanel != ActivePanel.SETTINGS && !isVideoEditOpen && !videoSettingsPanelOpen) || preview == null || panel == null ||
            preview.width <= 0f || preview.height <= 0f || cameraMenuBlurRadius <= 0f
        ) {
            glView.setQuickMenuGlassEffect(enabled = false)
            return@LaunchedEffect
        }

        val left = maxOf(preview.left, panel.left)
        val top = maxOf(preview.top, panel.top)
        val right = minOf(preview.right, panel.right)
        val bottom = minOf(preview.bottom, panel.bottom)
        if (right <= left || bottom <= top) {
            glView.setQuickMenuGlassEffect(enabled = false)
            return@LaunchedEffect
        }

        val leftPx = (left - preview.left).coerceIn(0f, preview.width)
        val rightPx = (right - preview.left).coerceIn(0f, preview.width)
        val bottomPx = (preview.height - (bottom - preview.top)).coerceIn(0f, preview.height)
        val topPx = (preview.height - (top - preview.top)).coerceIn(0f, preview.height)
        val blurRadiusPx = (cameraMenuBlurRadius.coerceIn(0f, 50f) * 2.2f).coerceIn(0f, 160f)
        val cornerRadiusPx = with(glassDensity) { 30.dp.toPx() }

        glView.setQuickMenuGlassEffect(
            enabled = true,
            leftPx = leftPx,
            bottomPx = bottomPx,
            rightPx = rightPx,
            topPx = topPx,
            blurRadiusPx = blurRadiusPx,
            cornerRadiusPx = cornerRadiusPx,
        )
    }

    var selectedParameter by remember { mutableStateOf(CameraParameter.EXPOSURE_COMPENSATION) }
    var showParameterRuler by remember(state.captureMode, state.useRaw) { mutableStateOf(false) }
    val isXpan = state.aspectRatio == AspectRatio.XPAN
    val burstCapturingCount = viewModel.burstImageCount

    var isGhostPermissionFlowActive by remember { mutableStateOf(false) }
    val activity = remember(context) { context.findActivity() }

    val ghostLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { _ ->
            // Results are handled via the ON_RESUME lifecycle effect to avoid self-reference issues
        }
    )

    val dcpImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.importRawDcps(uris) { _, _ -> }
            }
        }
    )

    // 当打开滤镜面板时，生成预览图
    LaunchedEffect(activePanel) {
        if (activePanel == ActivePanel.FILTERS) {
            viewModel.generateThumbnail()
        }
    }

    LaunchedEffect(state.useRaw, state.captureMode) {
        if (!state.useRaw || state.captureMode != CaptureMode.PHOTO) {
            rawCaptureTapLocked = false
        }
    }

    // 从后台返回时检查并恢复相机，刷新最新照片
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.checkAndRecoverCamera()
        viewModel.refreshLocationOnResume()
        galleryViewModel.refreshLatestPhoto()

        // Handle automated ghost mode permission sequence
        if (isGhostPermissionFlowActive) {
            val hasOverlay = Settings.canDrawOverlays(context)
            val hasFiles = Environment.isExternalStorageManager()

            if (hasOverlay && !hasFiles) {
                // Overlay granted, now request files
                ghostLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        ("package:${context.packageName}").toUri()
                    )
                )
            } else if (hasOverlay) {
                // All permissions granted
                isGhostPermissionFlowActive = false
                if (!phantomMode) {
                    viewModel.togglePhantomMode()
                }
            } else {
                // If overlay is still missing after returning, user might have cancelled
                // We stop the automatic flow to avoid getting stuck
                isGhostPermissionFlowActive = false
            }
        }

        viewModel.updateLut()
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingCaptureAnimationBitmap?.recycleIfAlive()
            pendingCaptureAnimationBitmap = null
            captureAnimationJob?.cancel()
        }
    }

    LaunchedEffect(enableDevelopAnimation, state.captureMode) {
        if (!enableDevelopAnimation || state.captureMode != CaptureMode.PHOTO) {
            pendingCaptureAnimationBitmap?.recycleIfAlive()
            pendingCaptureAnimationBitmap = null
            captureAnimationJob?.cancel()
            captureAnimationSnapshot = null
        }
    }

    // 监听照片保存完成事件，立即刷新缩略图
    LaunchedEffect(Unit) {
        viewModel.imageSavedEvent.collect {
            galleryViewModel.refreshLatestPhoto()
            MyCameraApplication.updateWidgets(context)
        }
    }

    // 显影在拍摄请求完成时开始，不等待图像处理或保存。
    LaunchedEffect(Unit) {
        viewModel.captureCompletedEvent.collect { metadata ->
            if (!enableDevelopAnimation || currentCaptureModeForEffects != CaptureMode.PHOTO) {
                pendingCaptureAnimationBitmap?.recycleIfAlive()
                pendingCaptureAnimationBitmap = null
                captureAnimationSnapshot = null
                return@collect
            }
            val rootOffset = cameraScreenBounds?.topLeft ?: androidx.compose.ui.geometry.Offset.Zero
            val sourceBounds = previewBounds?.translate(-rootOffset)
            val targetBounds = galleryThumbnailBounds?.translate(-rootOffset)
            val animationStyle = developAnimationStyle

            fun startCaptureAnimation(bitmap: Bitmap) {
                if (sourceBounds == null || targetBounds == null || !scope.isActive ||
                    !enableDevelopAnimation || currentCaptureModeForEffects != CaptureMode.PHOTO
                ) {
                    bitmap.recycleIfAlive()
                    return
                }
                captureAnimationJob?.cancel()
                captureAnimationJob = scope.launch {
                    var processedBitmap: Bitmap? = null
                    try {
                        processedBitmap = if (animationStyle == DevelopAnimationStyle.INSTANT_PRINT) {
                            viewModel.renderCaptureAnimationFrame(bitmap, metadata)
                        } else {
                            viewModel.applyLut(bitmap)
                        }
                        processedBitmap.copyForCaptureAnimation()?.let {
                            captureAnimationSnapshot = CaptureAnimationSnapshot(
                                bitmap = it.asImageBitmap(),
                                sourceBounds = sourceBounds,
                                targetBounds = targetBounds,
                                style = animationStyle
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        com.hinnka.mycamera.utils.PLog.e("CaptureAnimation", "Failed to prepare capture animation", e)
                    } finally {
                        processedBitmap?.recycleIfAlive()
                        if (processedBitmap !== bitmap) bitmap.recycleIfAlive()
                    }
                }
            }

            pendingCaptureAnimationBitmap?.let(::startCaptureAnimation)
                ?: viewModel.glSurfaceView?.capturePreviewFrame(::startCaptureAnimation)
            pendingCaptureAnimationBitmap = null
        }
    }

    val previewSize = state.currentPreviewSize
    val previewAspectRatio = state.getPreviewAspectRatio()
    val previewTransitionCoverFractionState = animateFloatAsState(
        targetValue = when {
            previewTransitionActive && !previewTransitionRevealing -> 1f
            previewTransitionActive -> 0f
            else -> 0f
        },
        animationSpec = if (previewTransitionActive && !previewTransitionRevealing) {
            snap()
        } else {
            tween(
                durationMillis = PreviewTransitionRevealDurationMillis,
                easing = FastOutSlowInEasing
            )
        },
        label = "previewTransitionCoverFraction"
    )
    val previewTransitionCoverFraction = previewTransitionCoverFractionState.value

    fun runPreviewTransition(onSwitch: () -> Unit) {
        previewTransitionActive = true
        previewTransitionRevealing = false
        previewTransitionToken += 1
        previewTransitionAwaitingResume = true
        previewTransitionSawPause = false
        scope.launch {
            withFrameNanos { }
            onSwitch()
        }
    }

    fun cancelPreviewTransition() {
        previewTransitionActive = false
        previewTransitionRevealing = false
        previewTransitionAwaitingResume = false
        previewTransitionSawPause = false
    }

    fun setZoomWithPreviewTransition(targetZoom: Float) {
        if (topOffPositionLockActive ||
            viewModel.isVideoLensLocked() ||
            viewModel.isCurrentLensCustomZoomRatioStop(targetZoom)
        ) {
            viewModel.setZoomRatio(targetZoom)
            return
        }
        val currentCamera = state.getCurrentCameraInfo()
        val camera = viewModel.findOptimalLens(
            targetZoom,
            state.availableCameras,
            currentCamera?.cameraId ?: "0"
        )
        if (camera != null && camera.cameraId != currentCamera?.cameraId) {
            viewModel.switchToLensAndSetZoomRatio(camera.cameraId, targetZoom)
        } else {
            viewModel.setZoomRatio(targetZoom)
        }
    }

    LaunchedEffect(normalVideoUltraWideInstantSwitchActive, state.captureMode) {
        if (!normalVideoUltraWideInstantSwitchActive ||
            (state.captureMode != CaptureMode.VIDEO && state.captureMode != CaptureMode.PHOTO)
        ) {
            normalVideoUltraWidePreviewVisible = false
            normalVideoUltraWidePreviewScaleTarget = Float.NaN
            normalVideoUltraWidePreviewScaleFrame = Float.NaN
        }
    }

    suspend fun runZoomStopAnimation(
        startZoom: Float,
        targetZoom: Float,
        onZoomFrame: (Float) -> Unit = {},
    ) {
        if (!startZoom.isFinite() || startZoom <= 0f ||
            !targetZoom.isFinite() || targetZoom <= 0f
        ) {
            viewModel.setZoomRatio(targetZoom)
            onZoomFrame(viewModel.zoomRatioByMain.takeIf { it.isFinite() && it > 0f } ?: targetZoom)
            return
        }
        zoomStopAnimationProgress.snapTo(0f)
        zoomStopAnimationProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = ZoomStopAnimationDurationMillis,
                easing = ZoomStopAnimationEasing
            )
        ) {
            val nextZoom = interpolateZoomRatio(startZoom, targetZoom, value)
            viewModel.setZoomRatio(nextZoom)
            val appliedZoom = viewModel.zoomRatioByMain
                .takeIf { it.isFinite() && it > 0f } ?: nextZoom
            onZoomFrame(appliedZoom)
        }
        viewModel.setZoomRatio(targetZoom)
        onZoomFrame(
            viewModel.zoomRatioByMain.takeIf { it.isFinite() && it > 0f } ?: targetZoom
        )
    }

    fun animateZoomStopTo(targetZoom: Float, requestedCameraId: String? = null) {
        val currentCamera = state.getCurrentCameraInfo()
        val startZoom = viewModel.zoomRatioByMain
            .takeIf { it.isFinite() && it > 0f }
            ?: state.zoomRatio.coerceAtLeast(0.01f)
        val videoLensLocked = topOffPositionLockActive || viewModel.isVideoLensLocked()
        val targetCamera = if (videoLensLocked) {
            null
        } else if (requestedCameraId != null) {
            state.availableCameras.firstOrNull { it.cameraId == requestedCameraId }
        } else {
            viewModel.findOptimalLens(
                targetZoom,
                state.availableCameras,
                currentCamera?.cameraId ?: "0"
            )
        }
        val shouldSwitchLens = targetCamera != null &&
            targetCamera.cameraId != currentCamera?.cameraId

        zoomStopAnimationJob?.cancel()

        val currentIntrinsic = currentCamera?.intrinsicZoomRatio
        val targetIntrinsic = targetCamera?.intrinsicZoomRatio
        val currentIsUltraWide = currentIntrinsic?.let { it.isFinite() && it in 0.2f..0.85f } == true
        val currentIsMain = currentIntrinsic?.let { it.isFinite() && abs(it - 1f) <= 0.15f } == true
        val targetIsUltraWide = targetIntrinsic?.let { it.isFinite() && it in 0.2f..0.85f } == true
        val targetIsMain = targetIntrinsic?.let { it.isFinite() && abs(it - 1f) <= 0.15f } == true
        val normalInstantPairHandoff = normalVideoUltraWideInstantSwitchActive &&
            !spatialVideoEnabled &&
            (state.captureMode == CaptureMode.VIDEO || state.captureMode == CaptureMode.PHOTO) &&
            shouldSwitchLens &&
            targetCamera != null &&
            viewModel.canSwitchLensWithoutReopen(targetCamera.cameraId)
        val ultraWideIntrinsic = state.availableCameras.asSequence()
            .filter {
                it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                    it.intrinsicZoomRatio.isFinite() &&
                    it.intrinsicZoomRatio in 0.2f..0.85f
            }
            .minByOrNull {
                abs(it.intrinsicZoomRatio - NormalVideoUltraWideHandoffZoomRatio)
            }
            ?.intrinsicZoomRatio

        // Main -> ultra-wide: promote the already-running wide preview and animate its
        // scale. No alpha cross-fade is used, so the two live camera images never blend.
        if (normalInstantPairHandoff && currentIsMain && targetIsUltraWide && targetCamera != null &&
            startZoom <= 1.05f &&
            shouldUseNormalVideoUltraWideHandoffAnimation(
                currentLensIntrinsicZoomRatio = currentIntrinsic,
                targetLensIntrinsicZoomRatio = targetIntrinsic,
                targetZoomRatio = targetZoom,
            )
        ) {
            normalVideoUltraWidePreviewVisible = true
            normalVideoUltraWidePreviewScaleTarget =
                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, targetZoom)
            viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, targetZoom)
            return
        }

        // Zoomed-in rear lens -> ultra-wide: hand off when the outgoing lens reaches
        // its minimum usable field of view. The standby ultra-wide feed is already visible
        // and scaled to that same field of view, so the source change is visually continuous.
        if (normalInstantPairHandoff && !currentIsUltraWide && targetIsUltraWide &&
            targetCamera != null &&
            shouldUseNormalVideoUltraWideReverseZoomHandoff(
                currentLensIntrinsicZoomRatio = currentIntrinsic,
                targetLensIntrinsicZoomRatio = targetIntrinsic,
                startZoomRatio = startZoom,
                targetZoomRatio = targetZoom,
            )
        ) {
            val initialWideScale =
                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, startZoom)
            val handoffZoom = normalVideoUltraWideReverseHandoffZoomRatio(
                currentLensDisplayIntrinsicZoomRatio = currentCamera?.displayIntrinsicZoomRatio,
                currentLensMinimumDeviceZoomRatio = currentCamera?.minZoom,
                startZoomRatio = startZoom,
                targetZoomRatio = targetZoom,
            ) ?: targetZoom
            normalVideoUltraWidePreviewVisible = true
            normalVideoUltraWidePreviewScaleTarget = initialWideScale
            normalVideoUltraWidePreviewScaleFrame = initialWideScale
            zoomStopAnimationJob = scope.launch {
                // Let the live standby feed cover the primary preview before the animation.
                withFrameNanos { }
                zoomStopAnimationProgress.snapTo(0f)
                var lensHandedOff = false
                zoomStopAnimationProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = resolveZoomStopAnimationDurationMillis(startZoom, targetZoom),
                        easing = ZoomStopAnimationEasing,
                    ),
                ) {
                    val nextZoom = interpolateZoomRatio(startZoom, targetZoom, value)
                    if (!lensHandedOff && nextZoom <= handoffZoom) {
                        viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, handoffZoom)
                        lensHandedOff = true
                    }
                    // The same ultra-wide TextureView remains on screen across the handoff.
                    // Continue changing its crop scale so the remaining zoom-out is continuous.
                    normalVideoUltraWidePreviewScaleFrame =
                        normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, nextZoom)
                    viewModel.setZoomRatio(nextZoom)
                }
                if (!lensHandedOff) {
                    viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, targetZoom)
                }
                viewModel.setZoomRatio(targetZoom)
                val finalWideScale =
                    normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, targetZoom)
                normalVideoUltraWidePreviewScaleTarget = finalWideScale
                normalVideoUltraWidePreviewScaleFrame = finalWideScale
            }
            return
        }

        // Ultra-wide -> main at 1x keeps the wide frame opaque while its field of view
        // scales to 1x, then reveals the primary preview. This preserves the working
        // 400 ms movement without the old overlapping fade.
        if (normalInstantPairHandoff && currentIsUltraWide && targetIsMain && targetCamera != null &&
            targetZoom <= 1.05f &&
            shouldUseNormalVideoUltraWideHandoffAnimation(
                currentLensIntrinsicZoomRatio = currentIntrinsic,
                targetLensIntrinsicZoomRatio = targetIntrinsic,
                targetZoomRatio = targetZoom,
            )
        ) {
            normalVideoUltraWidePreviewVisible = true
            normalVideoUltraWidePreviewScaleTarget =
                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, targetZoom)
            viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, targetZoom)
            zoomStopAnimationJob = scope.launch {
                delay(ZoomStopAnimationDurationMillis.toLong())
                val latestCamera = viewModel.state.value.getCurrentCameraInfo()
                val latestIsUltraWide = latestCamera?.intrinsicZoomRatio
                    ?.let { it.isFinite() && it in 0.2f..0.85f } == true
                if (!latestIsUltraWide) {
                    normalVideoUltraWidePreviewVisible = false
                    normalVideoUltraWidePreviewScaleTarget = Float.NaN
                }
            }
            return
        }

        // Ultra-wide -> main/telephoto 2x/3x: keep one 400 ms zoom timeline.
        // Reveal the destination stream as soon as it can reproduce the current field of view.
        // Keeping the wide overlay until the animation ends shows a second, wide-sensor crop
        // at the final 2x/3x value before abruptly revealing the destination lens.
        if (normalInstantPairHandoff && currentIsUltraWide &&
            targetCamera != null &&
            shouldUseNormalVideoUltraWideExtendedZoomHandoff(
                currentLensIntrinsicZoomRatio = currentIntrinsic,
                targetLensIntrinsicZoomRatio = targetIntrinsic,
                targetZoomRatio = targetZoom,
            )
        ) {
            val targetLensBaseZoom = targetCamera.displayIntrinsicZoomRatio
                .takeIf { it.isFinite() && it > 0f }
                ?: targetIntrinsic?.takeIf { it.isFinite() && it > 0f }
                ?: 1f
            val maxStandbyPreviewZoom = (ultraWideIntrinsic
                ?.takeIf { it.isFinite() && it in 0.2f..0.85f }
                ?: NormalVideoUltraWideHandoffZoomRatio) * 8f
            val handoffZoom = targetLensBaseZoom.coerceAtMost(maxStandbyPreviewZoom)
            normalVideoUltraWidePreviewVisible = true
            normalVideoUltraWidePreviewScaleTarget =
                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, startZoom)
            normalVideoUltraWidePreviewScaleFrame =
                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, startZoom)
            zoomStopAnimationJob = scope.launch {
                if (startZoom >= handoffZoom) {
                    // The destination can already provide the current field of view.
                    viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, startZoom)
                    normalVideoUltraWidePreviewVisible = false
                    normalVideoUltraWidePreviewScaleTarget = Float.NaN
                    normalVideoUltraWidePreviewScaleFrame = Float.NaN
                    runZoomStopAnimation(startZoom, targetZoom)
                } else {
                    zoomStopAnimationProgress.snapTo(0f)
                    var lensHandedOff = false
                    zoomStopAnimationProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = resolveZoomStopAnimationDurationMillis(startZoom, targetZoom),
                            easing = ZoomStopAnimationEasing,
                        ),
                    ) {
                        val nextZoom = interpolateZoomRatio(startZoom, targetZoom, value)
                        if (!lensHandedOff && nextZoom >= handoffZoom) {
                            // Both streams have the same field of view at this exact zoom.
                            // Change the recording/preview source here, not at the animation end.
                            viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, handoffZoom)
                            lensHandedOff = true
                            normalVideoUltraWidePreviewVisible = false
                            normalVideoUltraWidePreviewScaleTarget = Float.NaN
                            normalVideoUltraWidePreviewScaleFrame = Float.NaN
                        } else if (!lensHandedOff) {
                            normalVideoUltraWidePreviewScaleFrame =
                                normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsic, nextZoom)
                        }
                        viewModel.setZoomRatio(nextZoom)
                    }
                    if (!lensHandedOff) {
                        viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, handoffZoom)
                        normalVideoUltraWidePreviewVisible = false
                        normalVideoUltraWidePreviewScaleTarget = Float.NaN
                        normalVideoUltraWidePreviewScaleFrame = Float.NaN
                    }
                    viewModel.setZoomRatio(targetZoom)
                }
            }
            return
        }

        // The normal-video instant-switch path has both sensors streaming already.
        // Swap the selected source immediately and animate only the visible standby
        // preview in Compose; do not run the regular Camera2 zoom animation here,
        // because it changes the hidden primary stream rather than the visible preview.
        if (
            normalVideoUltraWideInstantSwitchActive &&
            state.captureMode == CaptureMode.VIDEO &&
            shouldSwitchLens &&
            targetCamera != null &&
            shouldUseNormalVideoUltraWideHandoffAnimation(
                currentLensIntrinsicZoomRatio = currentCamera?.intrinsicZoomRatio,
                targetLensIntrinsicZoomRatio = targetCamera.intrinsicZoomRatio,
                targetZoomRatio = targetZoom
            )
        ) {
            viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, targetZoom)
            return
        }

        if (abs(targetZoom - startZoom) <= 0.001f) {
            if (shouldSwitchLens) {
                viewModel.switchToLensAndSetZoomRatio(targetCamera!!.cameraId, targetZoom)
            } else {
                viewModel.setZoomRatio(targetZoom)
            }
            return
        }

        zoomStopAnimationJob = scope.launch {
            if (shouldSwitchLens && targetCamera != null) {
                val targetIntrinsic = targetCamera.displayIntrinsicZoomRatio
                    .takeIf { it > 0f } ?: 1f
                val targetLensStartZoom = startZoom / targetIntrinsic
                val canRepresentCurrentZoom = targetLensStartZoom >= targetCamera.minZoom &&
                    targetLensStartZoom <= targetCamera.maxZoom

                if (canRepresentCurrentZoom) {
                    // Open the destination lens at the current field of view, then animate
                    // the remaining zoom on that lens.
                    viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, startZoom)
                    runZoomStopAnimation(startZoom, targetZoom)
                } else {
                    // Keep the current lens active while it can provide a valid continuous
                    // zoom path; perform the physical lens handoff at the end of the motion.
                    val currentIntrinsic = currentCamera?.displayIntrinsicZoomRatio
                        ?.takeIf { it > 0f } ?: 1f
                    val minReachableZoom = (currentCamera?.minZoom ?: 1f) * currentIntrinsic
                    val maxReachableZoom = (currentCamera?.maxZoom ?: 10f) * currentIntrinsic
                    val currentLensTarget = targetZoom.coerceIn(minReachableZoom, maxReachableZoom)
                    runZoomStopAnimation(startZoom, currentLensTarget)
                    viewModel.switchToLensAndSetZoomRatio(targetCamera.cameraId, targetZoom)
                }
            } else {
                runZoomStopAnimation(startZoom, targetZoom)
            }
        }
    }

    fun switchToLensWithPreviewTransition(cameraId: String) {
        if (cameraId == state.getCurrentCameraInfo()?.cameraId) return
        val targetCamera = state.availableCameras.firstOrNull { it.cameraId == cameraId } ?: return
        val targetZoom = targetCamera.displayIntrinsicZoomRatio.takeIf { it > 0f }
            ?: targetCamera.intrinsicZoomRatio.takeIf { it > 0f }
            ?: 1f

        val currentCamera = state.getCurrentCameraInfo()
        val currentIsUltraWide = currentCamera?.intrinsicZoomRatio
            ?.let { it.isFinite() && it in 0.2f..0.85f } == true
        val targetIsUltraWide = targetCamera.intrinsicZoomRatio
            .let { it.isFinite() && it in 0.2f..0.85f }
        val photoInstantPairReady =
            state.captureMode == CaptureMode.PHOTO &&
                photoInstantSwitchEnabled &&
                normalVideoUltraWideInstantSwitchActive &&
                normalVideoUltraWideInstantSwitchReady &&
                targetCamera.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                viewModel.canSwitchLensWithoutReopen(cameraId)

        if (photoInstantPairReady) {
            if (targetIsUltraWide) {
                val wideIntrinsic = state.availableCameras.asSequence()
                    .filter {
                        it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                            it.intrinsicZoomRatio.isFinite() &&
                            it.intrinsicZoomRatio in 0.2f..0.85f
                    }
                    .minByOrNull { abs(it.intrinsicZoomRatio - NormalVideoUltraWideHandoffZoomRatio) }
                    ?.intrinsicZoomRatio
                // Promote the already-streaming standby feed directly into the main
                // viewfinder. No inset/thumbnail or cross-fade preview is rendered.
                normalVideoUltraWidePreviewVisible = true
                normalVideoUltraWidePreviewScaleTarget =
                    normalVideoUltraWideHandoffPreviewScale(wideIntrinsic, targetZoom)
                normalVideoUltraWidePreviewScaleFrame = Float.NaN
            } else if (currentIsUltraWide) {
                // The main logical-camera feed is already warm behind the hidden wide
                // TextureView; return to it immediately and hide the standby surface.
                normalVideoUltraWidePreviewVisible = false
                normalVideoUltraWidePreviewScaleTarget = Float.NaN
                normalVideoUltraWidePreviewScaleFrame = Float.NaN
            }
            viewModel.switchToLensAndSetZoomRatio(cameraId, targetZoom)
            return
        }

        animateZoomStopTo(
            targetZoom = targetZoom,
            requestedCameraId = cameraId.takeUnless { viewModel.isVideoLensLocked() }
        )
    }

    fun switchCameraWithPreviewTransition() {
        // Switch cameras immediately without the black preview-cover reveal.
        viewModel.switchCamera()
    }

    fun setShootingModeImmediately(mode: CameraShootingMode) {
        if (mode == CameraShootingMode.PROFESSIONAL && !state.isRawSupported) return
        cinematicModeActive = mode == CameraShootingMode.CINEMATIC

        val targetCaptureMode = when (mode) {
            CameraShootingMode.PROFESSIONAL,
            CameraShootingMode.PHOTO -> CaptureMode.PHOTO
            CameraShootingMode.CINEMATIC,
            CameraShootingMode.VIDEO -> CaptureMode.VIDEO
        }
        val targetUseRaw = when (mode) {
            CameraShootingMode.PROFESSIONAL -> true
            CameraShootingMode.PHOTO -> false
            CameraShootingMode.CINEMATIC,
            CameraShootingMode.VIDEO -> null
        }
        if (
            targetCaptureMode == state.captureMode &&
            (targetUseRaw == null || targetUseRaw == state.useRaw)
        ) {
            return
        }

        // Keep the camera preview visible during the required capture-mode restart.
        // The preview-cover animation is reserved for aspect-ratio and preset changes.
        if (targetCaptureMode == CaptureMode.VIDEO && state.aspectRatio == AspectRatio.XPAN) {
            viewModel.setAspectRatio(AspectRatio.RATIO_4_3)
        }
        viewModel.setShootingMode(targetCaptureMode, targetUseRaw)
    }

    fun presetTargetAspectRatio(preset: CameraPreset?): AspectRatio {
        return try {
            AspectRatio.valueOf(preset?.aspectRatio ?: AspectRatio.RATIO_4_3.name)
        } catch (_: Exception) {
            AspectRatio.RATIO_4_3
        }
    }

    fun presetRequiresPreviewTransition(preset: CameraPreset?): Boolean {
        if (state.captureMode == CaptureMode.VIDEO) return false
        val targetAspectRatio = presetTargetAspectRatio(preset)
        return targetAspectRatio != state.aspectRatio
    }

    LaunchedEffect(previewTransitionToken, state.isPreviewActive, previewTransitionAwaitingResume) {
        if (!previewTransitionAwaitingResume) return@LaunchedEffect

        if (!state.isPreviewActive) {
            previewTransitionSawPause = true
            return@LaunchedEffect
        }

        if (previewTransitionSawPause) {
            delay(80)
            previewTransitionRevealing = true
            delay(220)
            previewTransitionActive = false
            previewTransitionAwaitingResume = false
            previewTransitionSawPause = false
        }
    }

    val shouldKeepScreenOn = keepScreenOn || state.videoRecordingState.isRecording

    DisposableEffect(activity, shouldKeepScreenOn) {
        if (shouldKeepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(previewTransitionToken) {
        if (previewTransitionToken == 0) return@LaunchedEffect
        delay(700)
        if (previewTransitionAwaitingResume) {
            previewTransitionRevealing = true
            delay(220)
            previewTransitionActive = false
            previewTransitionAwaitingResume = false
            previewTransitionSawPause = false
        }
    }

    var showGhostPermissionDialog by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel.showGhostPermissions) {
        if (viewModel.showGhostPermissions) {
            showGhostPermissionDialog = true
            viewModel.showGhostPermissions = false
        }
    }

    if (viewModel.showPaymentDialog) {
        PaymentDialog(
            onDismiss = { viewModel.showPaymentDialog = false },
            onPurchase = {
                if (activity != null) {
                    viewModel.purchase(activity)
                }
                viewModel.showPaymentDialog = false
            }
        )
    }

    if (viewModel.showEnhancedStabilizationUnavailableDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissEnhancedStabilizationUnavailableDialog,
            title = {
                Text(
                    text = stringResource(R.string.eis_plus_unavailable_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.eis_plus_unavailable_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissEnhancedStabilizationUnavailableDialog) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    if (showGhostPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showGhostPermissionDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.ghost_mode_dialog_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.ghost_mode_dialog_description),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.ghost_mode_permissions_required),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ghost_mode_overlay_permission),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.ghost_mode_file_permission),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showGhostPermissionDialog = false
                        isGhostPermissionFlowActive = true
                        if (!Settings.canDrawOverlays(context)) {
                            ghostLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    ("package:${context.packageName}").toUri()
                                )
                            )
                        } else if (!Environment.isExternalStorageManager()) {
                            ghostLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    ("package:${context.packageName}").toUri()
                                )
                            )
                        } else {
                            isGhostPermissionFlowActive = false
                            viewModel.togglePhantomMode()
                        }
                    }
                ) {
                    Text(stringResource(R.string.ghost_mode_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showGhostPermissionDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                cameraScreenBounds = coordinates.boundsInRoot()
            }
    ) {

        val backgroundPainter = rememberBackgroundPainter(viewModel)
        val modeSwitcherBackdrop = rememberPrismalGlassLayer()

        val isVideoMode = state.captureMode == CaptureMode.VIDEO
        val isPhotoStyleMode = state.captureMode != CaptureMode.VIDEO
        val topOffZoomAvailable = remember(
            state.currentCameraId,
            state.captureMode,
            normalVideoUltraWideInstantSwitchActive,
            spatialVideoEnabled,
            dualCaptureEnabled,
        ) {
            viewModel.isTopOffZoomAvailable()
        }
        val topOffZoomJoystickSupported = isVideoMode &&
            topOffZoomEnabled &&
            topOffZoomAvailable &&
            !spatialVideoEnabled &&
            !dualCaptureEnabled
        val zoomJoystickSupported =
            !state.useRaw &&
                (state.captureMode == CaptureMode.PHOTO || state.captureMode == CaptureMode.VIDEO) &&
                state.zoomRatio > 2f &&
                state.getCurrentCameraInfo()?.supportsFreeformZoomPan == true
        val canShowZoomJoystick = activePanel == ActivePanel.NONE &&
            (zoomJoystickSupported || topOffZoomJoystickSupported)
        val aiSubjectTrackingActive = aiSubjectTrackingEnabled &&
            isVideoMode && state.isPreviewActive && !state.isCapturing
        val aiSubjectFreeformPanSupported = !state.useRaw &&
            isVideoMode &&
            state.zoomRatio > 1.001f &&
            state.getCurrentCameraInfo()?.supportsFreeformZoomPan == true
        val aiSubjectAutoPanMode = when {
            topOffZoomJoystickSupported -> 1
            aiSubjectFreeformPanSupported -> 2
            else -> 0
        }

        // Restore only crop/zoom settings that AI changed itself. When tracking is
        // disabled while recording, cleanup waits until the encoder has stopped.
        LaunchedEffect(
            aiSubjectTrackingEnabled,
            state.videoRecordingState.isRecording,
            state.videoRecordingState.isProcessing,
            state.captureMode,
        ) {
            val shouldStopTracking = !aiSubjectTrackingEnabled ||
                state.captureMode != CaptureMode.VIDEO
            val cameraIdle = !state.videoRecordingState.isRecording &&
                !state.videoRecordingState.isProcessing
            if (shouldStopTracking && cameraIdle) {
                if (aiTrackingShouldRestoreTopOffPan) {
                    viewModel.setTopOffZoomPan(
                        aiTrackingPreviousTopOffPanX,
                        aiTrackingPreviousTopOffPanY,
                    )
                    aiTrackingShouldRestoreTopOffPan = false
                }
                if (aiTrackingOwnsTopOffZoom) {
                    viewModel.setTopOffZoomEnabled(false)
                    aiTrackingOwnsTopOffZoom = false
                }
                if (aiTrackingChangedTopOffFactor &&
                    aiTrackingPreviousTopOffFactor.isFinite()
                ) {
                    viewModel.setTopOffZoomFactor(aiTrackingPreviousTopOffFactor)
                    aiTrackingChangedTopOffFactor = false
                    aiTrackingPreviousTopOffFactor = Float.NaN
                }
                if (aiTrackingOriginalZoom.isFinite() && aiTrackingAssistZoom.isFinite() &&
                    kotlin.math.abs(state.zoomRatio - aiTrackingAssistZoom) <= 0.18f
                ) {
                    viewModel.setZoomRatio(aiTrackingOriginalZoom)
                }
                aiTrackingOriginalZoom = Float.NaN
                aiTrackingAssistZoom = Float.NaN
            }
        }

        LaunchedEffect(subjectTrackingProcessor, aiSubjectTrackingActive) {
            if (!aiSubjectTrackingActive) {
                aiSubjectTarget = null
                aiDetectedObjects = emptyList()
                subjectTrackingProcessor?.resetTracking()
                aiSubjectPanController.reset()
                aiTrackingLastPanAtMs = 0L
            }
        }

        SideEffect {
            subjectTrackingProcessor?.onTargetChanged = { target ->
                aiSubjectTarget = target
                if (target != null && aiSubjectTrackingActive && aiSubjectAutoPanMode != 0) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - aiTrackingLastPanAtMs >= 50L) {
                        val currentPanX = if (aiSubjectAutoPanMode == 1) topOffZoomPanX else state.zoomPanX
                        val currentPanY = if (aiSubjectAutoPanMode == 1) topOffZoomPanY else state.zoomPanY
                        val update = aiSubjectPanController.update(
                            subjectCenterX = target.centerX,
                            subjectCenterY = target.centerY,
                            currentPanX = currentPanX,
                            currentPanY = currentPanY,
                        )
                        aiTrackingLastPanAtMs = now
                        if (update.changed) {
                            if (aiSubjectAutoPanMode == 1) {
                                viewModel.setTopOffZoomPan(update.panX, update.panY)
                            } else {
                                viewModel.panZoomBy(
                                    update.panX - currentPanX,
                                    update.panY - currentPanY,
                                )
                            }
                        }
                    }
                }
            }
            subjectTrackingProcessor?.onDetectionsChanged = { detections ->
                if (aiSubjectTrackingActive) aiDetectedObjects = detections
            }
        }

        LaunchedEffect(zoomJoystickSupported) {
            if (!zoomJoystickSupported) {
                viewModel.resetZoomPan()
            }
        }
        val onParameterClick: (CameraParameter) -> Unit = { parameter ->
            val wasSelected = selectedParameter == parameter
            selectedParameter = parameter
            showParameterRuler = !wasSelected || !showParameterRuler
        }
        LaunchedEffect(showParameterRuler) {
            if (!showParameterRuler) {
                parameterRulerBounds = null
            }
        }
        val isOpenGateVideo =
            isVideoMode && state.videoConfig.aspectRatio == VideoAspectRatio.OPEN_GATE

        val density = LocalDensity.current

        val width = with(density) { constraints.maxWidth.toDp() }
        val height = with(density) { constraints.maxHeight.toDp() }
        val topSafePadding = cameraTopSafePadding()
        val topBarOffset = 0.dp
        val topBarBaseHeight = if (isVideoMode) {
            VideoTopBarBaseHeight
        } else {
            CameraTopBarBaseHeight
        }
        val topBarHeight = topBarBaseHeight + topSafePadding
        val topBarBottom = topBarHeight + topBarOffset - 4.dp
        val navigationBarHeight = with(density) {
            WindowInsets.navigationBars.getBottom(this).toDp()
        }
        val contentHeight = (height - navigationBarHeight).coerceAtLeast(0.dp)
        // In video mode, stop the preview at the shutter's lower edge. The mode
        // selector remains below it instead of being covered by the viewfinder.
        val videoViewfinderBottom = (
            contentHeight - (CameraControlsLayoutDefaults.ModeAreaHeight -
                CameraControlsLayoutDefaults.VerticalOffset)
        ).coerceAtLeast(0.dp)
        val viewfinderFramePadding = if (isXpan) XpanViewfinderInnerBorder * 2 else 0.dp
        val sideControlSpace = if (isXpan) XpanSideControlReservedWidth else 0.dp
        val maxCardWidth = (width - sideControlSpace * 2)
            .coerceAtLeast(viewfinderFramePadding)
        // Open Gate is a full-sensor capture mode: present its viewfinder with the same
        // placement and available area as Photo mode. Standard video ratios remain bottom
        // anchored to the video controls.
        val usesPhotoStyleViewfinder = !isVideoMode || isOpenGateVideo
        val maxCardHeight = when {
            isXpan -> (contentHeight - topBarBottom - CameraControlsLayoutDefaults.XpanViewfinderClearance)
                .coerceAtLeast(viewfinderFramePadding)
            !usesPhotoStyleViewfinder -> videoViewfinderBottom
            else -> contentHeight
        }
        val maxViewfinderContentWidth = (maxCardWidth - viewfinderFramePadding)
            .coerceAtLeast(0.dp)
        val maxViewfinderContentHeight = (maxCardHeight - viewfinderFramePadding)
            .coerceAtLeast(0.dp)
        // A portrait 21:9 recording frame is taller than the usable phone viewport.
        // Keep the preview edge-to-edge and let the GL renderer center-crop the live
        // sensor image to the visible screen area; the encoder still writes true 21:9.
        val fillsVideoViewfinderWidth = isVideoMode && !isOpenGateVideo
        val viewfinderContentWidth = if (fillsVideoViewfinderWidth) {
            maxViewfinderContentWidth
        } else {
            minOf(
                maxViewfinderContentWidth,
                maxViewfinderContentHeight * previewAspectRatio
            )
        }
        val viewfinderContentHeight = if (fillsVideoViewfinderWidth) {
            minOf(maxViewfinderContentHeight, viewfinderContentWidth / previewAspectRatio)
        } else {
            viewfinderContentWidth / previewAspectRatio
        }
        val cardWidth = viewfinderContentWidth + viewfinderFramePadding
        val cardHeight = viewfinderContentHeight + viewfinderFramePadding
        val xpanSideWidth = ((width - cardWidth) / 2).coerceAtLeast(0.dp)
        val placeViewfinderBelowTopBar = contentHeight - cardHeight >= topBarBottom
        // Balance small previews between the toolbar and collapsed controls. Reserving both
        // bars first prevents the downward shift from pushing parameters back into the image.
        val extraViewfinderTopSpacing = if (isXpan) {
            0.dp
        } else {
            ((contentHeight - topBarBottom - cardHeight -
                CameraControlsLayoutDefaults.CollapsedControlsHeight) / 2).coerceAtLeast(0.dp)
        }
        val viewfinderTop = if (!usesPhotoStyleViewfinder) {
            // Standard video frames stay anchored to the shutter bottom.
            (videoViewfinderBottom - cardHeight).coerceAtLeast(0.dp)
        } else {
            // Photo and Open Gate share the same balanced, photo-style placement.
            (if (placeViewfinderBelowTopBar) {
                topBarBottom + extraViewfinderTopSpacing
            } else {
                ((contentHeight - cardHeight) / 2).coerceAtLeast(0.dp)
            }) + CameraControlsLayoutDefaults.VerticalOffset
        }
        // Keep the video top bar at the exact position it occupies in the 9:16 layout,
        // independent of the selected recording ratio and the viewfinder's top edge.
        val nineSixteenViewfinderHeight = minOf(
            videoViewfinderBottom,
            maxViewfinderContentWidth / (9f / 16f)
        )
        val videoTopBarAnchorTop = (videoViewfinderBottom - nineSixteenViewfinderHeight)
            .coerceAtLeast(0.dp)
        val viewfinderTopOverlayPadding = if (!usesPhotoStyleViewfinder) {
            0.dp
        } else {
            (topBarBottom - viewfinderTop).coerceAtLeast(0.dp)
        }
        // Photo/video mode changes use the final viewfinder geometry immediately.
        // No intermediate bounds or sensor-crop interpolation is applied.
        val animatedViewfinderHeight = cardHeight
        val animatedViewfinderTop = viewfinderTop

        val topBar = @Composable {
            CameraTopBar(
                captureMode = state.captureMode,
                isRecording = state.videoRecordingState.isRecording,
                recordingElapsedMs = state.videoRecordingState.elapsedMs,
                isCinematicMode = cinematicModeActive,
                cinematicAperture = cinematicAperture,
                onCinematicApertureChange = { cinematicAperture = it },
                flashMode = state.flashMode,
                onFlashToggle = {
                    viewModel.toggleFlash()
                },
                useLivePhoto = useLivePhoto,
                onLivePhotoToggle = { viewModel.setUseLivePhoto(!state.useLivePhoto) },
                useRaw = useRaw && state.isRawSupported,
                rawSupported = state.isRawSupported,
                onRawToggle = { viewModel.toggleRaw() },
                videoConfig = state.videoConfig,
                videoCapabilities = state.videoCapabilities,
                onVideoTorchToggle = { viewModel.setVideoTorchEnabled(!state.videoConfig.torchEnabled) },
                onVideoResolutionClick = {
                    if (state.videoConfig.aspectRatio != VideoAspectRatio.OPEN_GATE) {
                        videoSettingsPanelOpen = !videoSettingsPanelOpen
                    }
                },
                onVideoFpsClick = {
                    videoSettingsPanelOpen = !videoSettingsPanelOpen
                },
                videoHdrEnabled = videoHdrEnabled,
                videoHdrAutoEnabled = autoVideoHdrEnabled,
                onVideoHdrToggle = {
                    viewModel.setVideoHdrEnabled(!videoHdrEnabled)
                },
                onSettingsClick = {
                    activePanel = if (activePanel == ActivePanel.SETTINGS) ActivePanel.NONE else ActivePanel.SETTINGS
                },
                modifier = Modifier
                    .padding(top = topSafePadding)
                    .offset(y = topBarOffset)
            )
        }

        val zoomBar = @Composable {
            if (activePanel == ActivePanel.NONE && !isXpan) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(
                            if (!topOffZoomEnabled && (isVideoMode || topOffPositionLockActive)) {
                                CameraControlsLayoutDefaults.ZoomBarHeight + 37.dp
                            } else CameraControlsLayoutDefaults.ZoomBarHeight
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ZoomControlBar(
                        viewModel = viewModel,
                        zoomRatio = viewModel.zoomRatioByMain,
                        availableCameras = state.availableCameras,
                        currentCameraId = state.getCurrentCameraInfo()?.cameraId ?: "0",
                        onZoomChange = { animateZoomStopTo(it) },
                        onPreviewZoomChange = viewModel::setZoomRatio,
                        onZoomStopClick = { animateZoomStopTo(it) },
                        onLensSwitch = { lensId -> switchToLensWithPreviewTransition(lensId) },
                        enabled = true,
                        allowLensSwitch = !topOffPositionLockActive,
                        modifier = Modifier
                            .weight(1f)
                            .align(Alignment.Bottom)
                            .onGloballyPositioned { coordinates ->
                                zoomBarBounds = coordinates.boundsInRoot()
                            }
                    )

                    if (!topOffZoomEnabled) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isVideoMode || topOffPositionLockActive) {
                        val canTogglePositionLock = canTogglePositionLockDuringRecording(
                            isProcessing = state.videoRecordingState.isProcessing,
                        )
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    if (topOffPositionLockActive) AccentColor
                                    else Color.White.copy(alpha = 0.14f),
                                    CircleShape,
                                )
                                .border(
                                    1.dp,
                                    if (topOffPositionLockActive) AccentColor
                                    else Color.White.copy(alpha = 0.55f),
                                    CircleShape,
                                )
                                .clickable(
                                    enabled = canTogglePositionLock,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (topOffPositionLockActive) {
                                        viewModel.setTopOffPositionLockActive(
                                            false,
                                            displayZoomRatio = viewModel.zoomRatioByMain,
                                        )
                                    } else {
                                        val selectedCamera = state.getCurrentCameraInfo()
                                        val requestedSensorZoom = selectedCamera?.let {
                                            it.intrinsicZoomRatio * state.zoomRatio
                                        } ?: viewModel.zoomRatioByMain
                                        val selectedPhysicalIntrinsic = selectedCamera?.physicalCameras
                                            ?.minByOrNull {
                                                kotlin.math.abs(it.intrinsicZoomRatio - requestedSensorZoom)
                                            }
                                            ?.intrinsicZoomRatio
                                            ?.takeIf { it.isFinite() && it > 0f }
                                            ?: selectedCamera?.displayIntrinsicZoomRatio
                                                ?.takeIf { it.isFinite() && it > 0f }
                                                ?: 1f
                                        val cropZoom = if (
                                            topOffZoomEnabled && topOffZoomLockedRatio.isFinite()
                                        ) {
                                            topOffZoomLockedRatio
                                        } else {
                                            viewModel.zoomRatioByMain / selectedPhysicalIntrinsic
                                        }
                                        val started = viewModel.setTopOffPositionLockActive(
                                            true,
                                            cropZoom.takeIf { it.isFinite() }?.coerceIn(1f, 10f) ?: 1f,
                                            displayZoomRatio = viewModel.zoomRatioByMain,
                                        )
                                        if (!started) {
                                            val selectedUltraWide = selectedCamera?.let {
                                                it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                                    (it.lensType == com.hinnka.mycamera.camera.LensType.BACK_ULTRA_WIDE ||
                                                        (it.intrinsicZoomRatio.isFinite() &&
                                                            it.intrinsicZoomRatio in 0.2f..0.85f))
                                            } == true
                                            if (selectedUltraWide) {
                                                showPositionLockUltraWideDiagnostics = true
                                            }
                                            Toast.makeText(
                                                context,
                                                "Position Lock is not supported by the selected camera or video mode.",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val positionLockDescription = if (topOffPositionLockActive) {
                                "Disable Position Lock"
                            } else {
                                "Enable Position Lock"
                            }
                            Canvas(
                                modifier = Modifier
                                    .size(17.dp)
                                    .semantics { contentDescription = positionLockDescription },
                            ) {
                                val iconColor = if (topOffPositionLockActive) Color.Black else Color.White
                                val strokeWidth = 1.45.dp.toPx()
                                val inset = size.minDimension * 0.08f
                                val arm = size.minDimension * 0.22f
                                val right = size.width - inset
                                val bottom = size.height - inset
                                // Four crisp corner brackets keep the subject centered.
                                drawLine(iconColor, Offset(inset, inset + arm), Offset(inset, inset), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(inset, inset), Offset(inset + arm, inset), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(right - arm, inset), Offset(right, inset), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(right, inset), Offset(right, inset + arm), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(inset, bottom - arm), Offset(inset, bottom), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(inset, bottom), Offset(inset + arm, bottom), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(right - arm, bottom), Offset(right, bottom), strokeWidth, StrokeCap.Round)
                                drawLine(iconColor, Offset(right, bottom - arm), Offset(right, bottom), strokeWidth, StrokeCap.Round)
                                drawCircle(
                                    color = iconColor,
                                    radius = size.minDimension * 0.19f,
                                    style = Stroke(width = strokeWidth),
                                )
                                drawCircle(iconColor, radius = size.minDimension * 0.045f)

                                // Small lock badge communicates that this is a framing lock,
                                // not a subject-tracking toggle.
                                val badgeWidth = size.width * 0.34f
                                val badgeHeight = size.height * 0.30f
                                val badgeLeft = size.width - badgeWidth - size.width * 0.015f
                                val badgeTop = size.height - badgeHeight - size.height * 0.015f
                                val badgeStroke = strokeWidth * 0.9f
                                drawArc(
                                    color = iconColor,
                                    startAngle = 180f,
                                    sweepAngle = 180f,
                                    useCenter = false,
                                    topLeft = Offset(
                                        badgeLeft + badgeWidth * 0.22f,
                                        badgeTop - badgeHeight * 0.32f,
                                    ),
                                    size = ComposeSize(badgeWidth * 0.56f, badgeHeight * 0.72f),
                                    style = Stroke(width = badgeStroke, cap = StrokeCap.Round),
                                )
                                drawRoundRect(
                                    color = iconColor,
                                    topLeft = Offset(badgeLeft, badgeTop),
                                    size = ComposeSize(badgeWidth, badgeHeight),
                                    cornerRadius = CornerRadius(badgeWidth * 0.16f),
                                    style = Stroke(width = badgeStroke),
                                )
                                drawCircle(
                                    color = iconColor,
                                    radius = badgeStroke * 0.75f,
                                    center = Offset(
                                        badgeLeft + badgeWidth * 0.5f,
                                        badgeTop + badgeHeight * 0.42f,
                                    ),
                                )
                            }
                            }
                        }
                    }
                    }
                }
            } else {
                SideEffect {
                    zoomBarBounds = null
                }
            }
        }


        val zoomBarWithDualCaptureLayout = @Composable {
            if (dualCaptureEnabled && isVideoMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        zoomBar()
                    }
                    Box {
                        IconButton(
                            onClick = { dualCaptureLayoutMenuExpanded = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Text(
                                text = "▤",
                                color = Color.White,
                                fontSize = 19.sp,
                            )
                        }
                        DropdownMenu(
                            expanded = dualCaptureLayoutMenuExpanded,
                            onDismissRequest = { dualCaptureLayoutMenuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.dual_capture_layout_picture_in_picture)) },
                                onClick = {
                                    dualCaptureLayout = DualCaptureLayout.PICTURE_IN_PICTURE
                                    dualCaptureDragOffset = Offset.Zero
                                    viewModel.setDualCaptureLayout(dualCaptureLayout)
                                    viewModel.setDualCapturePosition(0.66f, 0.05f)
                                    dualCaptureLayoutMenuExpanded = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.dual_capture_layout_top_bottom)) },
                                onClick = {
                                    dualCaptureLayout = DualCaptureLayout.TOP_BOTTOM
                                    viewModel.setDualCaptureLayout(dualCaptureLayout)
                                    dualCaptureLayoutMenuExpanded = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.dual_capture_layout_side_by_side)) },
                                onClick = {
                                    dualCaptureLayout = DualCaptureLayout.SIDE_BY_SIDE
                                    viewModel.setDualCaptureLayout(dualCaptureLayout)
                                    dualCaptureLayoutMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            } else {
                zoomBar()
            }
        }

        val parameterRuler = @Composable { rulerModifier: Modifier ->
            val whiteBalanceCurrentValue = if (
                state.awbMode == android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO
            ) {
                state.actualAwbTemperature?.toFloat() ?: state.awbTemperature.toFloat()
            } else {
                state.awbTemperature.toFloat()
            }
            ParameterRuler(
                parameter = selectedParameter,
                currentValue = when (selectedParameter) {
                    CameraParameter.EXPOSURE_COMPENSATION -> state.exposureCompensation * state.getExposureCompensationStep()
                    CameraParameter.SHUTTER_SPEED -> state.shutterSpeed.toFloat()
                    CameraParameter.ISO -> state.iso.toFloat()
                    CameraParameter.FOCUS -> state.focusDistance
                    CameraParameter.WHITE_BALANCE -> whiteBalanceCurrentValue
                },
                minValue = when (selectedParameter) {
                    CameraParameter.EXPOSURE_COMPENSATION -> state.getExposureCompensationRange().lower * state.getExposureCompensationStep()
                    CameraParameter.SHUTTER_SPEED -> state.getManualShutterSpeedRange().lower.toFloat()
                    CameraParameter.ISO -> state.getIsoRange().lower.toFloat()
                    CameraParameter.FOCUS -> 0f
                    CameraParameter.WHITE_BALANCE -> state.awbTemperatureMin.toFloat()
                },
                maxValue = when (selectedParameter) {
                    CameraParameter.EXPOSURE_COMPENSATION -> state.getExposureCompensationRange().upper * state.getExposureCompensationStep()
                    CameraParameter.SHUTTER_SPEED -> state.getManualShutterSpeedRange().upper.toFloat()
                    CameraParameter.ISO -> state.getIsoRange().upper.toFloat()
                    CameraParameter.FOCUS -> state.minimumFocusDistance
                    CameraParameter.WHITE_BALANCE -> state.awbTemperatureMax.toFloat()
                },
                isAdjustable = when (selectedParameter) {
                    CameraParameter.EXPOSURE_COMPENSATION -> state.isAutoExposure
                    CameraParameter.SHUTTER_SPEED, CameraParameter.ISO -> true
                    CameraParameter.FOCUS -> state.minimumFocusDistance > 0f
                    CameraParameter.WHITE_BALANCE -> state.canAdjustWhiteBalance
                },
                isAutoMode = when (selectedParameter) {
                    CameraParameter.SHUTTER_SPEED -> state.isShutterSpeedAuto
                    CameraParameter.ISO -> state.isIsoAuto
                    CameraParameter.FOCUS -> state.isAutoFocus
                    CameraParameter.WHITE_BALANCE ->
                        state.awbMode == android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO
                    CameraParameter.EXPOSURE_COMPENSATION -> false
                },
                showAutoButton = when (selectedParameter) {
                    CameraParameter.SHUTTER_SPEED, CameraParameter.ISO, CameraParameter.WHITE_BALANCE, CameraParameter.FOCUS -> true
                    else -> false
                },
                isAutoModeToggleEnabled = when (selectedParameter) {
                    CameraParameter.WHITE_BALANCE -> state.canAdjustWhiteBalance
                    CameraParameter.FOCUS -> state.minimumFocusDistance > 0f
                    else -> true
                },
                valueStep = state.getExposureCompensationStep(),
                resetValue = selectedParameter.defaultResetValue(),
                showHyperfocalButton = selectedParameter == CameraParameter.FOCUS && state.minimumFocusDistance > 0f,
                hyperfocalEnabled = state.isHyperfocalFocusEnabled,
                hyperfocalDistanceMeters = state.hyperfocalDistanceMeters,
                onHyperfocalToggle = { enabled ->
                    viewModel.setHyperfocalFocusEnabled(enabled)
                },
                onValueChange = { value ->
                    when (selectedParameter) {
                        CameraParameter.EXPOSURE_COMPENSATION -> viewModel.setExposureCompensation((value / state.getExposureCompensationStep()).roundToInt())
                        CameraParameter.SHUTTER_SPEED -> viewModel.setShutterSpeed(value.toLong())
                        CameraParameter.ISO -> viewModel.setIso(value.toInt())
                        CameraParameter.FOCUS -> viewModel.setFocusDistance(value)
                        CameraParameter.WHITE_BALANCE -> viewModel.setAwbTemperature(value.toInt())
                    }
                },
                onAutoModeToggle = {
                    when (selectedParameter) {
                        CameraParameter.SHUTTER_SPEED -> viewModel.setShutterSpeedAuto(!state.isShutterSpeedAuto)
                        CameraParameter.ISO -> viewModel.setIsoAuto(!state.isIsoAuto)
                        CameraParameter.WHITE_BALANCE -> {
                            if (state.canAdjustWhiteBalance) {
                                if (state.awbMode == android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO) {
                                    viewModel.setAwbMode(android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_OFF)
                                } else {
                                    viewModel.setAwbMode(android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO)
                                }
                            }
                        }

                        CameraParameter.FOCUS -> viewModel.setAutoFocus(!state.isAutoFocus)
                        else -> {}
                    }
                },
                modifier = rulerModifier,
            )
        }

        val parameterBar = @Composable {
                activeParameter: CameraParameter?,
                onParameterClick: (CameraParameter) -> Unit ->
            CameraParameterBar(
                state = state,
                selectedParameter = activeParameter,
                onParameterClick = onParameterClick
            )
        }

        val viewfinder = @Composable {
            Card(
                modifier = Modifier
                    // Keep the live GL surface at its final aspect ratio during mode changes.
                    // animateContentSize() resizes its SurfaceView buffer through intermediate
                    // heights while the Camera2 session is paused, visibly stretching the last frame.
                    .width(cardWidth)
                    .height(cardHeight),
                shape = RoundedCornerShape(if (isXpan) XpanViewfinderInnerBorder else 0.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Black)
            ) {
                Box(
                    modifier = Modifier
                        .padding(if (isXpan) XpanViewfinderInnerBorder else 0.dp)
                        .fillMaxSize()
                        .background(Color.Black)
                        .onGloballyPositioned { coordinates ->
                            previewBounds = coordinates.boundsInRoot()
                        }
                        .pointerInput(state.availableCameras) {
                            val switchThreshold = max(size.width * 0.25f, 96.dp.toPx())
                            val flingVelocity = 900.dp.toPx()
                            val minFlingDistance = 48.dp.toPx()
                            val touchSlop = viewConfiguration.touchSlop
                            val longPressTimeout = viewConfiguration.longPressTimeoutMillis

                            awaitEachGesture {
                                var gestureStartedInPreviewControl: Boolean? = null
                                var childConsumedDrag = false
                                var swipeStart: Offset? = null
                                var swipeDownTime = 0L
                                var swipeDecided = false
                                var swipeTracking = false
                                val velocityTracker = VelocityTracker()

                                fun cancelSwipe() {
                                    if (swipeTracking) lutSwipeState.cancel()
                                    swipeTracking = false
                                    swipeDecided = true
                                }

                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (gestureStartedInPreviewControl == null) {
                                        val firstPressedChange =
                                            event.changes.firstOrNull { it.pressed }
                                        val currentPreviewBounds = previewBounds
                                        gestureStartedInPreviewControl =
                                            if (firstPressedChange != null && currentPreviewBounds != null) {
                                                val positionInRoot =
                                                    currentPreviewBounds.topLeft + firstPressedChange.position
                                                zoomBarBounds?.contains(positionInRoot) == true ||
                                                    parameterRulerBounds?.contains(positionInRoot) == true
                                            } else {
                                                false
                                            }
                                    }

                                    if (gestureStartedInPreviewControl == true) {
                                        if (event.changes.all { !it.pressed }) {
                                            viewModel.isZooming = false
                                            break
                                        }
                                        continue
                                    }

                                    if (event.changes.size >= 2) {
                                        // Pinch-to-zoom takes priority over LUT switching.
                                        childConsumedDrag = true
                                        cancelSwipe()
                                        viewModel.isZooming = true
                                        val zoom = event.calculateZoom()
                                        if (zoom != 1f) {
                                            val nextZoom =
                                                (viewModel.zoomRatioByMain * zoom).coerceIn(
                                                    viewModel.globalMinZoom,
                                                    viewModel.globalMaxZoom
                                                )
                                            setZoomWithPreviewTransition(nextZoom)
                                        }
                                        event.changes.forEach { it.consume() }
                                    } else if (event.changes.size == 1) {
                                        val change = event.changes[0]
                                        if (change.isConsumed && change.position != change.previousPosition) {
                                            childConsumedDrag = true
                                            cancelSwipe()
                                        }

                                        if (change.pressed && !childConsumedDrag) {
                                            val startPosition = swipeStart ?: change.position.also {
                                                swipeStart = it
                                                swipeDownTime = change.uptimeMillis
                                                velocityTracker.resetTracking()
                                            }
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                                            val dx = change.position.x - startPosition.x
                                            val dy = change.position.y - startPosition.y

                                            if (!swipeDecided &&
                                                (abs(dx) > touchSlop || abs(dy) > touchSlop)
                                            ) {
                                                swipeDecided = true
                                                val availableLuts = viewModel.selectableLutList
                                                val currentIndex =
                                                    availableLuts.indexOfFirst { it.id == currentLutId }
                                                val previousLut = availableLuts.getOrNull(
                                                    if (currentIndex <= 0) availableLuts.lastIndex
                                                    else currentIndex - 1
                                                )
                                                val nextLut = availableLuts.getOrNull(
                                                    if (currentIndex < 0 || currentIndex >= availableLuts.lastIndex) {
                                                        0
                                                    } else {
                                                        currentIndex + 1
                                                    }
                                                )
                                                val horizontal = abs(dx) > abs(dy) * 1.5f
                                                val afterLongPress =
                                                    change.uptimeMillis - swipeDownTime >= longPressTimeout

                                                if (
                                                    horizontal &&
                                                    !afterLongPress &&
                                                    nextLut != null &&
                                                    nextLut.id != currentLutId
                                                ) {
                                                    swipeTracking = true
                                                    lutSwipeState.begin(
                                                        width = size.width,
                                                        threshold = switchThreshold,
                                                        previousName = previousLut?.getName(),
                                                        nextName = nextLut.getName(),
                                                    )
                                                }
                                            }

                                            if (swipeTracking) {
                                                // Consume the drag so it cannot trigger focus or long-press actions.
                                                change.consume()
                                                lutSwipeState.drag(sign(dx) * max(abs(dx) - touchSlop, 0f))
                                            }
                                        } else if (!change.pressed && swipeTracking) {
                                            change.consume()
                                            val direction = lutSwipeState.release(
                                                velocityX = velocityTracker.calculateVelocity().x,
                                                flingVelocity = flingVelocity,
                                                minFlingDistance = minFlingDistance,
                                            )
                                            swipeTracking = false
                                            val selectedLut = when {
                                                direction > 0 -> viewModel.switchToPreviousLut()
                                                direction < 0 -> viewModel.switchToNextLut()
                                                else -> null
                                            }
                                            if (selectedLut != null) {
                                                lutSwipeState.commit(direction, selectedLut.getName())
                                            } else {
                                                lutSwipeState.cancel()
                                            }
                                        }
                                    }

                                    if (event.changes.all { !it.pressed }) {
                                        cancelSwipe()
                                        viewModel.isZooming = false
                                        break
                                    }
                                }
                            }
                        },
                ) {
                    val activeCameraInfo = state.getCurrentCameraInfo()
                    // Special Video's primary CameraDevice remains the 1x sensor while the
                    // secondary TextureView is promoted to full screen for 0.5x. Keep GL
                    // calibration bound to that real primary sensor instead of changing its
                    // camera identity every time the displayed lens is switched.
                    val previewCameraInfo = if (
                        spatialVideoEnabled || normalVideoUltraWideInstantSwitchActive
                    ) {
                        state.availableCameras.asSequence()
                            .filter {
                                it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                    it.intrinsicZoomRatio.isFinite() &&
                                    abs(it.intrinsicZoomRatio - 1f) <= 0.15f
                            }
                            .minByOrNull { abs(it.intrinsicZoomRatio - 1f) }
                            ?: activeCameraInfo
                    } else {
                        activeCameraInfo
                    }
                    val previewCameraId = previewCameraInfo?.cameraId ?: state.currentCameraId
                    val calibrationOffset by viewModel.getCameraOrientationOffset(previewCameraId)
                        .collectAsState(initial = 0)
                    val eyeFocusActive = eyeFocusEnabled &&
                        viewModel.isEyeFocusRuntimeAvailable &&
                        state.isAutoFocus &&
                        !state.isHyperfocalFocusEnabled &&
                        (state.focusPoint == null || state.focusPointSource == FocusPointSource.EYE)
                    val portraitMaskActive = state.captureMode == CaptureMode.PHOTO &&
                        state.useRaw &&
                        state.isRawSupported

                    // 相机准备完成后再创建 Surface，首次只打开最终选中的镜头。
                    if (isCameraPrepared) {
                        CameraPreviewGL(
                            aspectRatio = previewAspectRatio,
                            previewSize = previewSize,
                            captureSize = state.currentCaptureSize,
                            captureMode = state.captureMode,
                            cameraId = previewCameraInfo?.cameraId ?: state.currentCameraId,
                            sensorOrientation = previewCameraInfo?.sensorOrientation ?: 0,
                            lensFacing = if (previewCameraInfo?.lensFacing == CameraCharacteristics.LENS_FACING_FRONT) 0 else 1,
                            calibrationOffset = calibrationOffset,
                            baselineLut = viewModel.currentBaselineLutConfig,
                            currentLut = viewModel.currentLutConfig,
                            enginePreviewPlan = viewModel.currentEnginePreviewPlan,
                            baselineColorRecipeParams = currentBaselineRecipeParams,
                            colorRecipeParams = effectiveRecipeParams,
                            focusPoint = state.focusPoint,
                            exposureCompensation = state.exposureCompensation,
                            exposureCompensationRange = state.getExposureCompensationRange().let { it.lower..it.upper },
                            isExposureAdjustmentEnabled = state.isAutoExposure,
                            onExposureCompensationChange = viewModel::setExposureCompensation,
                            meteringPoint = state.meteringPoint,
                            canMoveMeteringPoint = state.supportsPointMetering &&
                                !state.isCapturing && activePanel == ActivePanel.NONE,
                            onMeteringPointMove = viewModel::moveMeteringPoint,
                            onFocusPointMove = viewModel::moveFocusPoint,
                            onMeteringPointMerge = viewModel::mergeMeteringPoint,
                            focusPointSource = state.focusPointSource,
                            isFocusLocked = state.isFocusLocked,
                            isFocusing = state.isFocusing,
                            focusSuccess = state.focusSuccess,
                            meteringMode = state.effectiveMeteringMode,
                            // Exposure control and highlight detection must sample the camera scene,
                            // not a creative LUT or grading pass that can change measured luminance.
                            meteringFromSceneFrame = (state.autoHdrEnabled &&
                                state.captureMode == CaptureMode.PHOTO && !state.useRaw) ||
                                (autoVideoHdrEnabled && state.captureMode == CaptureMode.VIDEO) ||
                                (!state.isAutoExposure && (state.isIsoAuto || state.isShutterSpeedAuto)) ||
                                state.meteringMode == MeteringMode.HIGHLIGHT_PRIORITY ||
                                state.meteringMode == MeteringMode.ADAPTIVE_BALANCED_PRO ||
                                state.sceneAdaptiveExposureEnabled,
                            onSurfaceTextureReady = { surfaceTexture ->
                                previewSurfaceTexture = surfaceTexture
                            },
                            onSurfaceDestroyed = { surfaceTexture ->
                                previewGlBounds = null
                                cameraGLSurfaceView = null
                                if (previewSurfaceTexture === surfaceTexture) {
                                    previewSurfaceTexture = null
                                }
                                viewModel.closeCamera(surfaceTexture)
                            },
                            onTap = { x, y, w, h ->
                                if (activePanel != ActivePanel.NONE) {
                                    activePanel = ActivePanel.NONE
                                } else {
                                    // While AI tracking is active, a preview tap locks that
                                    // visual region. Autofocus remains available on the same tap.
                                    if (aiSubjectTrackingActive && w > 0 && h > 0) {
                                        subjectTrackingProcessor?.selectTargetAt(
                                            normalizedX = x / w.toFloat(),
                                            normalizedY = y / h.toFloat(),
                                        )
                                    }
                                    // A fresh tap always replaces the previous AF point and
                                    // clears any long-press AE/AF lock in the same Camera2 request.
                                    viewModel.focusOnPoint(x, y, w, h)
                                }
                            },
                            onLongPress = { x, y, w, h ->
                                if (activePanel != ActivePanel.NONE) {
                                    activePanel = ActivePanel.NONE
                                } else {
                                    viewModel.lockFocusOnPoint(x, y, w, h)
                                }
                            },
                            onHistogramUpdated = { viewModel.handleHistogramUpdate(it) },
                            onMeteringUpdated = { w, l, means, highlights ->
                                viewModel.handleMeteringUpdate(w, l, means, highlights)
                            },
                            onHighlightPointUpdated = { hx, hy ->
                                viewModel.handleHighlightPointUpdate(
                                    hx,
                                    hy
                                )
                            },
                            onEyeFocusInputAvailable = if (
                                eyeFocusActive || portraitMaskActive || aiSubjectTrackingActive || timeAwareAwbEnabled
                            ) {
                                { frame ->
                                    if (timeAwareAwbEnabled) {
                                        val awbCopy = runCatching {
                                            frame.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        }.getOrNull()
                                        if (awbCopy != null) {
                                            viewModel.handleTimeAwareAwbInputUpdate(awbCopy)
                                        }
                                    }
                                    if (aiSubjectTrackingActive) {
                                        val trackingCopy = runCatching {
                                            frame.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        }.getOrNull()
                                        if (trackingCopy != null) {
                                            subjectTrackingProcessor?.processFrame(
                                                EyeFocusPreviewFrame(
                                                    bitmap = trackingCopy,
                                                    sampleStartedAtNanos = frame.sampleStartedAtNanos,
                                                    captureDurationNanos = frame.captureDurationNanos,
                                                )
                                            )
                                        }
                                    }
                                    viewModel.handleEyeFocusInputUpdate(frame)
                                }
                            } else {
                                null
                            },
                            subjectTrackingTarget = if (aiSubjectTrackingActive) aiSubjectTarget else null,
                            subjectTrackingDetections = if (aiSubjectTrackingActive) aiDetectedObjects else emptyList(),
                            onFirstPreviewFrame = viewModel::onFirstPreviewFrame,
                            onGLSurfaceViewReady = {
                                viewModel.attachCameraGLSurfaceView(it)
                                cameraGLSurfaceView = it
                            },
                            onPreviewBoundsChanged = { previewGlBounds = it },
                            onPositionLockSensorCropUpdated = { positionLockSensorCropBounds = it },
                            livePhotoRecorder = viewModel.livePhotoRecorder,
                            videoLogProfile = state.videoConfig.logProfile,
                            isEyeFocusBusy = viewModel.isEyeFocusBusy,
                            timeAwareAwbOnly = timeAwareAwbEnabled &&
                                !eyeFocusActive && !portraitMaskActive && !aiSubjectTrackingActive,
                            isAutoFocus = state.isAutoFocus,
                            focusPeakingEnabled = focusPeakingEnabled && !state.isHyperfocalFocusEnabled,
                            stabilizationCoordinator = viewModel.realtimeStabilizationCoordinator,
                            stabilizationInputSize = if (
                                state.captureMode == CaptureMode.VIDEO &&
                                (state.videoConfig.stabilizationMode == VideoStabilizationMode.ENHANCED ||
                                    topOffPositionLockActive)
                            ) {
                                state.videoCapabilities
                                    .enhancedStabilizationInputSizesByResolution[
                                        state.videoConfig.resolution
                                    ] ?: previewSize
                            } else {
                                previewSize
                            },
                            photoPreviewStabilizationEnabled =
                                state.photoPreviewStabilizationEnabled,
                            videoPreviewStabilizationEnabled =
                                state.videoConfig.stabilizationMode ==
                                    VideoStabilizationMode.ENHANCED,
                            videoPreviewPositionLockEnabled = topOffPositionLockActive,
                            videoPreviewPositionLockZoom = positionLockCropZoom,
                            videoPreviewPositionLockTransitionCropZoom =
                                positionLockPreviewTransitionCropZoom,
                            videoPreviewPositionLockTransitionReleaseAfterTimestampNs =
                                positionLockPreviewTransitionReleaseAfterTimestampNs,
                            videoPreviewPositionLockTransitionApplyAfterTimestampNs =
                                positionLockPreviewTransitionApplyAfterTimestampNs,
                            onPositionLockPreviewTransitionFrameApplied =
                                viewModel::completePositionLockPreviewTransition,
                            videoPreviewStabilizationStrength =
                                state.videoConfig.enhancedStabilizationStrength,
                            videoPreviewStabilizationLookahead =
                                state.videoConfig.enhancedStabilizationLookahead,
                            modifier = Modifier
                                .fillMaxSize()
                                .offset(
                                    y = if (isVideoMode && !isOpenGateVideo) 3.dp else 0.dp
                                )
                        )
                    }



                    if (
                        (state.captureMode == CaptureMode.VIDEO || state.captureMode == CaptureMode.PHOTO) &&
                        (spatialVideoEnabled || normalVideoUltraWideInstantSwitchActive)
                    ) {
                        val specialPreviewShape = RoundedCornerShape(12.dp)
                        val selectedZoomRatio = activeCameraInfo?.intrinsicZoomRatio ?: 1f
                        val isSpatialVideoUltraWideSelected =
                            activeCameraInfo?.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                selectedZoomRatio.isFinite() &&
                                selectedZoomRatio in 0.2f..0.85f
                        val showUltraWideInset =
                            state.captureMode == CaptureMode.VIDEO &&
                                spatialVideoEnabled && spatialVideoShowUltraWidePreview &&
                                !isSpatialVideoUltraWideSelected
                        val showUltraWideFullScreen = isSpatialVideoUltraWideSelected
                        val normalVideoUltraWideHandoffPreviewActive =
                            normalVideoUltraWideInstantSwitchActive && !spatialVideoEnabled
                        val normalVideoUltraWidePreviewScaleDefault = remember(state.availableCameras) {
                            val ultraWideIntrinsicZoom = state.availableCameras.asSequence()
                                .filter {
                                    it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                        it.intrinsicZoomRatio.isFinite() &&
                                        it.intrinsicZoomRatio in 0.2f..0.85f
                                }
                                .minByOrNull {
                                    abs(it.intrinsicZoomRatio - NormalVideoUltraWideHandoffZoomRatio)
                                }
                                ?.intrinsicZoomRatio
                            normalVideoUltraWideHandoffPreviewScale(ultraWideIntrinsicZoom)
                        }
                        // The selected ultra-wide feed is the actual viewfinder source.
                        // Do not gate it on the animated-handoff flag: direct lens switches can
                        // update Camera2/encoder selection without entering that animation path.
                        val normalVideoUltraWidePreviewAlpha =
                            if (
                                shouldShowNormalVideoUltraWidePreview(
                                    isUltraWideSelected = showUltraWideFullScreen,
                                    handoffPreviewVisible = normalVideoUltraWideHandoffPreviewActive &&
                                        normalVideoUltraWidePreviewVisible,
                                )
                            ) 1f else 0f
                        val applyTopOffCropToUltraWideTexture =
                            normalVideoUltraWideHandoffPreviewActive &&
                                showUltraWideFullScreen &&
                                topOffZoomEnabled &&
                                topOffZoomAvailable
                        val ultraWideTopOffCropScale = if (applyTopOffCropToUltraWideTexture) {
                            topOffZoomFactor.coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO)
                        } else {
                            1f
                        }
                        val ultraWideTopOffPanTranslation =
                            ZoomCropGeometry.displayPanTranslationFraction(
                                zoomRatio = ultraWideTopOffCropScale,
                                panX = topOffZoomPanX,
                                panY = topOffZoomPanY,
                            )
                        val normalVideoUltraWidePreviewScaleAnimated by animateFloatAsState(
                            targetValue = normalVideoUltraWidePreviewScaleTarget
                                .takeIf { it.isFinite() && it > 0f }
                                ?: normalVideoUltraWidePreviewScaleDefault,
                            animationSpec = if (normalVideoUltraWideHandoffPreviewActive) {
                                tween(
                                    durationMillis = ZoomStopAnimationDurationMillis,
                                    easing = ZoomStopAnimationEasing
                                )
                            } else {
                                snap()
                            },
                            label = "normalVideoUltraWidePreviewScale"
                        )
                        val normalVideoUltraWidePreviewScale =
                            normalVideoUltraWidePreviewScaleFrame
                                .takeIf { it.isFinite() && it > 0f }
                                ?: normalVideoUltraWidePreviewScaleAnimated
                        val previewModifier = when {
                            showUltraWideFullScreen -> Modifier.fillMaxSize()
                            showUltraWideInset -> Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 12.dp, bottom = 104.dp)
                                .size(width = 112.dp, height = 150.dp)
                            // Normal Video keeps the standby TextureView full-size and transparent
                            // on 1x so the 0.6x/1x handoff can animate without recreating its surface.
                            normalVideoUltraWideHandoffPreviewActive -> Modifier.fillMaxSize()
                            // Keep the TextureView and its SurfaceTexture alive while hidden.
                            // This lets the standby camera keep producing frames before a tap.
                            // A tiny non-zero view keeps SurfaceTexture attached without
                            // placing an invisible full-screen AndroidView over the camera UI.
                            else -> Modifier
                                .align(Alignment.TopStart)
                                .size(1.dp)
                        }
                        Box(
                            modifier = previewModifier
                                .graphicsLayer {
                                    val handoffScale = if (normalVideoUltraWideHandoffPreviewActive) {
                                        normalVideoUltraWidePreviewScale
                                    } else {
                                        1f
                                    }
                                    alpha = if (normalVideoUltraWideHandoffPreviewActive) {
                                        normalVideoUltraWidePreviewAlpha
                                    } else {
                                        if (showUltraWideFullScreen || showUltraWideInset) 1f else 0f
                                    }
                                    val wideRollDegrees = if (applyTopOffCropToUltraWideTexture) {
                                        topOffZoomRollDegrees
                                    } else {
                                        0f
                                    }
                                    val rollRadians = Math.toRadians(wideRollDegrees.toDouble())
                                    val aspect = (size.width / size.height.coerceAtLeast(1f))
                                        .coerceIn(0.1f, 10f)
                                    val cosine = kotlin.math.cos(rollRadians)
                                    val sine = kotlin.math.sin(rollRadians)
                                    val rollCoverScale = maxOf(
                                        kotlin.math.abs(cosine) + kotlin.math.abs(sine) / aspect,
                                        kotlin.math.abs(sine) * aspect + kotlin.math.abs(cosine),
                                    ).toFloat()
                                    scaleX = handoffScale * ultraWideTopOffCropScale * rollCoverScale
                                    scaleY = handoffScale * ultraWideTopOffCropScale * rollCoverScale
                                    rotationZ = wideRollDegrees
                                    translationX = ultraWideTopOffPanTranslation.xFraction *
                                        size.width * handoffScale
                                    translationY = ultraWideTopOffPanTranslation.yFraction *
                                        size.height * handoffScale
                                }
                                .then(
                                    if (showUltraWideInset) Modifier
                                        .clip(specialPreviewShape)
                                        .border(1.dp, Color.White.copy(alpha = 0.85f), specialPreviewShape)
                                    else Modifier.clipToBounds()
                                )
                                .background(Color.Black)
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { viewContext ->
                                    TextureView(viewContext).apply {
                                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                            override fun onSurfaceTextureAvailable(
                                                surface: SurfaceTexture,
                                                width: Int,
                                                height: Int,
                                            ) {
                                                viewModel.setSpatialVideoPreviewSurfaceTexture(surface)
                                                this@apply.post {
                                                    updateDualCaptureTextureTransform(
                                                        latestSpatialVideoPreviewSize.value,
                                                        latestSpatialVideoPreviewOrientation.value,
                                                    )
                                                }
                                            }

                                            override fun onSurfaceTextureSizeChanged(
                                                surface: SurfaceTexture,
                                                width: Int,
                                                height: Int,
                                            ) {
                                                this@apply.post {
                                                    updateDualCaptureTextureTransform(
                                                        latestSpatialVideoPreviewSize.value,
                                                        latestSpatialVideoPreviewOrientation.value,
                                                    )
                                                }
                                                viewModel.setSpatialVideoPreviewSurfaceTexture(surface)
                                            }

                                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                                viewModel.setSpatialVideoPreviewSurfaceTexture(null)
                                                return true
                                            }

                                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                                                viewModel.notifyPhotoInstantSwitchPreviewFrameReceived()
                                            }
                                        }
                                    }
                                },
                                update = { textureView ->
                                    textureView.updateDualCaptureTextureTransform(
                                        spatialVideoPreviewStreamSize,
                                        spatialVideoPreviewSensorOrientation,
                                    )
                                },
                            )
                            if (showUltraWideInset) {
                                Text(
                                    text = "0.5x",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (state.captureMode == CaptureMode.VIDEO) {
                        state.videoConfig.dualAspectRatio?.let { secondaryRatio ->
                            DualAspectPreviewOverlay(
                                ratio = secondaryRatio,
                                isRecording = state.videoRecordingState.isRecording,
                                modifier = Modifier.fillMaxSize().padding(top = topSafePadding + 58.dp, bottom = 116.dp)
                            )
                        }
                    }

                    if (state.captureMode == CaptureMode.VIDEO && dualCaptureEnabled) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val insetPadding = 12.dp
                            // VideoTopBar's 30 dp icon pill is centered in its 40 dp row,
                            // which sits 13 dp below the safe-area top: its bottom edge is
                            // 48 dp below that inset. Keep the PiP preview exactly 5 dp below it.
                            val pipTopPadding = topSafePadding + 53.dp
                            val dualInsetAspectRatio = 3f / 4f
                            val availablePipHeight = (maxHeight - pipTopPadding - insetPadding).coerceAtLeast(1.dp)
                            val insetWidth = minOf(maxWidth * 0.33f, availablePipHeight * dualInsetAspectRatio)
                            val insetHeight = insetWidth / dualInsetAspectRatio
                            val insetOuterWidth = insetWidth + insetPadding * 2
                            val insetOuterHeight = pipTopPadding + insetHeight + insetPadding
                            val density = LocalDensity.current
                            val pipModifier = Modifier
                                .padding(
                                    top = pipTopPadding,
                                    start = insetPadding,
                                    end = insetPadding,
                                    bottom = insetPadding,
                                )
                                .width(insetWidth)
                                .aspectRatio(dualInsetAspectRatio)
                                .align(Alignment.TopEnd)
                                .offset {
                                    IntOffset(
                                        dualCaptureDragOffset.x.roundToInt(),
                                        dualCaptureDragOffset.y.roundToInt(),
                                    )
                                }
                                .pointerInput(dualCaptureLayout, maxWidth, maxHeight) {
                                    if (dualCaptureLayout == DualCaptureLayout.PICTURE_IN_PICTURE) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val maxX = -(maxWidth.toPx() - insetOuterWidth.toPx()).coerceAtLeast(0f)
                                            val maxY = (maxHeight.toPx() - insetOuterHeight.toPx()).coerceAtLeast(0f)
                                            val next = Offset(
                                                (dualCaptureDragOffset.x + dragAmount.x).coerceIn(maxX, 0f),
                                                (dualCaptureDragOffset.y + dragAmount.y).coerceIn(0f, maxY),
                                            )
                                            dualCaptureDragOffset = next
                                            val normalizedX = (maxWidth.toPx() - insetWidth.toPx() -
                                                insetPadding.toPx() + next.x) /
                                                maxWidth.toPx().coerceAtLeast(1f)
                                            val normalizedY = (pipTopPadding.toPx() + next.y) /
                                                maxHeight.toPx().coerceAtLeast(1f)
                                            val normalizedWidth = insetWidth.toPx() /
                                                maxWidth.toPx().coerceAtLeast(1f)
                                            viewModel.setDualCapturePosition(normalizedX, normalizedY, normalizedWidth)
                                        }
                                    }
                                }
                            LaunchedEffect(dualCaptureEnabled, dualCaptureLayout, maxWidth, maxHeight, insetWidth, pipTopPadding) {
                                if (dualCaptureEnabled &&
                                    dualCaptureLayout == DualCaptureLayout.PICTURE_IN_PICTURE &&
                                    !state.videoRecordingState.isRecording &&
                                    !state.videoRecordingState.isProcessing
                                ) {
                                    val normalizedX = with(density) {
                                        (maxWidth - insetWidth - insetPadding).toPx() /
                                            maxWidth.toPx().coerceAtLeast(1f)
                                    }
                                    val normalizedY = with(density) {
                                        pipTopPadding.toPx() / maxHeight.toPx().coerceAtLeast(1f)
                                    }
                                    val normalizedWidth = with(density) {
                                        insetWidth.toPx() / maxWidth.toPx().coerceAtLeast(1f)
                                    }
                                    viewModel.setDualCapturePosition(normalizedX, normalizedY, normalizedWidth)
                                }
                            }

                            val frontPreviewModifier = when (dualCaptureLayout) {
                                DualCaptureLayout.PICTURE_IN_PICTURE -> pipModifier
                                DualCaptureLayout.TOP_BOTTOM -> Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.5f)
                                DualCaptureLayout.SIDE_BY_SIDE -> Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxWidth(0.5f)
                                    .fillMaxHeight()
                            }
                            val pipShape = RoundedCornerShape(
                                if (dualCaptureLayout == DualCaptureLayout.PICTURE_IN_PICTURE) 16.dp else 0.dp
                            )
                            Box(
                                modifier = frontPreviewModifier
                                    .clip(pipShape)
                                    .border(
                                        width = if (dualCaptureLayout == DualCaptureLayout.PICTURE_IN_PICTURE) 1.dp else 0.dp,
                                        color = Color.White.copy(alpha = 0.85f),
                                        shape = pipShape,
                                    ),
                            ) {
                                AndroidView(
                                    modifier = Modifier.fillMaxSize(),
                                    factory = { context ->
                                        TextureView(context).apply {
                                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                                override fun onSurfaceTextureAvailable(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int,
                                                ) {
                                                    viewModel.setDualCapturePreviewSurfaceTexture(surface)
                                                    this@apply.post {
                                                        updateDualCaptureTextureTransform(
                                                            latestDualCaptureStreamSize.value,
                                                            latestDualCaptureSensorOrientation.value,
                                                        )
                                                    }
                                                }

                                                override fun onSurfaceTextureSizeChanged(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int,
                                                ) {
                                                    this@apply.post {
                                                        updateDualCaptureTextureTransform(
                                                            latestDualCaptureStreamSize.value,
                                                            latestDualCaptureSensorOrientation.value,
                                                        )
                                                    }
                                                    viewModel.setDualCapturePreviewSurfaceTexture(surface)
                                                }

                                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                                    viewModel.setDualCapturePreviewSurfaceTexture(null)
                                                    return true
                                                }

                                                // The TextureView is reused when Dual Capture switches between
                                                // front and ultra-wide cameras. A one-shot boolean leaves the
                                                // previous producer transform active for the next camera.
                                                // Re-apply only when the source, stream geometry, sensor
                                                // orientation, or producer transform actually changes.
                                                private var lastProducerTransformSignature: Long? = null

                                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                                                    val streamSize = latestDualCaptureStreamSize.value
                                                    val sensorOrientation =
                                                        latestDualCaptureSensorOrientation.value
                                                    val source = latestDualCaptureSource.value
                                                    val producerMatrix = FloatArray(16)
                                                    if (runCatching {
                                                            surface.getTransformMatrix(producerMatrix)
                                                        }.isFailure
                                                    ) {
                                                        return
                                                    }

                                                    var signature =
                                                        if (source == DualCaptureSource.FRONT) 1L else 2L
                                                    signature = signature * 31L + (streamSize?.width ?: 0)
                                                    signature = signature * 31L + (streamSize?.height ?: 0)
                                                    signature = signature * 31L + sensorOrientation
                                                    signature = signature * 31L + producerMatrix[0].toBits()
                                                    signature = signature * 31L + producerMatrix[1].toBits()
                                                    signature = signature * 31L + producerMatrix[4].toBits()
                                                    signature = signature * 31L + producerMatrix[5].toBits()

                                                    if (lastProducerTransformSignature != signature) {
                                                        lastProducerTransformSignature = signature
                                                        updateDualCaptureTextureTransform(
                                                            streamSize,
                                                            sensorOrientation,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    update = { textureView ->
                                        textureView.updateDualCaptureTextureTransform(
                                            dualCaptureStreamSize,
                                            dualCaptureSensorOrientationDegrees,
                                        )

                                    },
                                )
                                IconButton(
                                    onClick = {
                                        if (state.videoRecordingState.isRecording ||
                                            state.videoRecordingState.isProcessing
                                        ) {
                                            android.widget.Toast.makeText(
                                                context,
                                                context.getString(R.string.dual_capture_stop_recording_to_change),
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            val nextSource = if (dualCaptureSource == DualCaptureSource.FRONT) {
                                                DualCaptureSource.ULTRA_WIDE
                                            } else {
                                                DualCaptureSource.FRONT
                                            }
                                            if (!viewModel.isDualCaptureSourceSupported(nextSource)) {
                                                android.widget.Toast.makeText(
                                                    context,
                                                    if (nextSource == DualCaptureSource.FRONT) {
                                                        "Front camera is not available with this rear camera."
                                                    } else {
                                                        "Rear ultra-wide is not available with this camera."
                                                    },
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            } else {
                                                dualCaptureDragOffset = Offset.Zero
                                                viewModel.setDualCaptureSource(nextSource)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(8.dp)
                                        .size(40.dp)
                                        .background(
                                            Color.Black.copy(alpha = 0.58f),
                                            CircleShape,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Cameraswitch,
                                        contentDescription = if (dualCaptureSource == DualCaptureSource.FRONT) {
                                            "Switch inset to rear ultra-wide camera"
                                        } else {
                                            "Switch inset to front camera"
                                        },
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = if (previewTransitionActive || previewTransitionCoverFractionState.value > 0.001f) 1f else 0f
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.5f)
                                .align(Alignment.TopCenter)
                                .graphicsLayer {
                                    translationY = -size.height * (1f - previewTransitionCoverFractionState.value)
                                }
                                .background(Color.Black)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.5f)
                                .align(Alignment.BottomCenter)
                                .graphicsLayer {
                                    translationY = size.height * (1f - previewTransitionCoverFractionState.value)
                                }
                                .background(Color.Black)
                        )
                    }


                    val showLivePhotoIndicator =
                        state.captureMode == CaptureMode.PHOTO && useLivePhoto
                    val showVirtualApertureIndicator =
                        state.captureMode != CaptureMode.VIDEO &&
                            state.isVirtualApertureEnabled
                    if (showLivePhotoIndicator || showVirtualApertureIndicator) {
                        Column(
                            modifier = Modifier
                                .padding(
                                    top = viewfinderTopOverlayPadding + 8.dp,
                                    end = 12.dp
                                )
                                .align(Alignment.TopEnd),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (showLivePhotoIndicator) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.8f),
                                    shape = CircleShape
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_live_photo),
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier
                                            .padding(4.dp)
                                            .size(18.dp)
                                    )
                                }
                            }
                            if (showVirtualApertureIndicator) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.virtual_aperture_viewfinder_hint,
                                            formatVirtualApertureFStop(state.virtualAperture)
                                        ),
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = TextStyle(shadow = ViewfinderTextShadow),
                                        modifier = Modifier.padding(
                                            horizontal = 6.dp,
                                            vertical = 3.dp
                                        )
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        multipleExposureState.previewBitmap?.let { previewBitmap ->
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .autoRotate(matchParentSize = true),
                                alpha = 0.45f,
                                contentScale = ContentScale.Crop
                            )
                        }

                        // 实时直方图 (Overlaid on preview if enabled)
                        if (isPhotoStyleMode && state.histogram != null && viewModel.showHistogram) {
                            HistogramView(
                                histogram = state.histogram,
                                modifier = Modifier
                                    .padding(
                                        start = 8.dp,
                                        top = viewfinderTopOverlayPadding + 8.dp
                                    )
                                    .size(80.dp, 40.dp)
                                    .align(Alignment.TopStart)
                                    .autoRotate(dx = -20.dp, dy = 20.dp),
                            )
                        }

                        // 网格线覆盖
                        if (state.showGrid) {
                            GridOverlay(
                                aspectRatio = previewAspectRatio,
                                style = state.gridStyle,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // 水平仪覆盖
                        if (showLevelIndicator) {
                            LevelIndicatorOverlay(
                                aspectRatio = previewAspectRatio,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // 倒计时覆盖
                        if (state.countdownValue > 0) {
                            CountdownOverlay(
                                countdownValue = state.countdownValue,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        if (state.burstCapturing && burstCapturingCount > 0) {
                            BurstCaptureOverlay(
                                count = burstCapturingCount,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = viewfinderTopOverlayPadding)
                            )
                        }

                        if (useMultipleExposure && state.captureMode == CaptureMode.PHOTO) {
                            MultipleExposureOverlay(
                                state = multipleExposureState,
                                onFinish = { viewModel.finishMultipleExposureSession() },
                                onUndo = { viewModel.undoLastMultipleExposureFrame() },
                                onCancel = { viewModel.cancelMultipleExposureSession() },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = viewfinderTopOverlayPadding)
                            )
                        }

                    }

                    if (isXpan) {
                        CornerOverlay(
                            modifier = Modifier.fillMaxSize(),
                            radius = XpanViewfinderInnerBorder,
                            color = Color.Black
                        )
                    }

                    LutSwipeIndicator(state = lutSwipeState)

                    if (
                        state.captureMode == CaptureMode.PHOTO &&
                        photoInstantSwitchEnabled &&
                        normalVideoUltraWideInstantSwitchActive &&
                        normalVideoUltraWideInstantSwitchReady &&
                        !isXpan
                    ) {
                        val selectedCameraForPhotoSwitches = activeCameraInfo
                        val selectedIsFront =
                            selectedCameraForPhotoSwitches?.lensFacing == CameraCharacteristics.LENS_FACING_FRONT
                        val selectedIsUltraWide = selectedCameraForPhotoSwitches?.let { selected ->
                            selected.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                selected.intrinsicZoomRatio.isFinite() &&
                                selected.intrinsicZoomRatio in 0.2f..0.85f
                        } == true
                        val photoUltraWideCamera = remember(state.availableCameras) {
                            state.availableCameras.asSequence()
                                .filter {
                                    it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                        it.intrinsicZoomRatio.isFinite() &&
                                        it.intrinsicZoomRatio in 0.2f..0.85f
                                }
                                .minByOrNull { kotlin.math.abs(it.intrinsicZoomRatio - 0.5f) }
                        }
                        val photoMainCamera = remember(state.availableCameras) {
                            state.availableCameras.asSequence()
                                .filter {
                                    it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                                        it.intrinsicZoomRatio.isFinite()
                                }
                                .minByOrNull { kotlin.math.abs(it.intrinsicZoomRatio - 1f) }
                        }
                        val photoFrontCamera = remember(state.availableCameras) {
                            state.availableCameras.firstOrNull {
                                it.lensFacing == CameraCharacteristics.LENS_FACING_FRONT
                            }
                        }
                        val ultraWideSwitchLabel = photoUltraWideCamera
                            ?.takeIf { !selectedIsFront && !selectedIsUltraWide }
                            ?.let {
                                "${String.format(java.util.Locale.US, "%.1f", it.intrinsicZoomRatio)}× UW"
                            }

                        PhotoInstantSwitchOverlay(
                            ultraWideLabel = ultraWideSwitchLabel,
                            showFront = !selectedIsFront && photoFrontCamera != null,
                            showMain = (selectedIsFront || selectedIsUltraWide) && photoMainCamera != null,
                            mainLabel = if (selectedIsFront) "REAR" else "1× MAIN",
                            instantSwitchReady = normalVideoUltraWideInstantSwitchReady && !selectedIsFront,
                            onUltraWideClick = {
                                photoUltraWideCamera?.let { switchToLensWithPreviewTransition(it.cameraId) }
                            },
                            onFrontClick = {
                                photoFrontCamera?.let { viewModel.switchToLens(it.cameraId) }
                            },
                            onMainClick = {
                                photoMainCamera?.let { switchToLensWithPreviewTransition(it.cameraId) }
                            },
                        )
                    }
                }
            }

            if (isXpan) {
                // Center both side bars in the space above the capture controls, which
                // overlap the lower part of the XPAN viewfinder.
                val sideControlsBottom = minOf(
                    viewfinderTop + cardHeight,
                    contentHeight - CameraControlsLayoutDefaults.CaptureAreaHeight -
                        CameraControlsLayoutDefaults.CaptureClearance +
                        CameraControlsLayoutDefaults.VerticalOffset
                )
                val sideControlsHeight = (sideControlsBottom - viewfinderTop)
                    .coerceIn(0.dp, cardHeight)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(cardHeight)
                        .padding(bottom = cardHeight - sideControlsHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(xpanSideWidth),
                        contentAlignment = Alignment.Center
                    ) {
                        ZoomControlBarVerticel(
                            viewModel = viewModel,
                            zoomRatio = viewModel.zoomRatioByMain,
                            availableCameras = state.availableCameras,
                            currentCameraId = state.getCurrentCameraInfo()?.cameraId ?: "0",
                            onZoomChange = { animateZoomStopTo(it) },
                            onPreviewZoomChange = viewModel::setZoomRatio,
                            onZoomStopClick = { animateZoomStopTo(it) },
                            onLensSwitch = { lensId -> switchToLensWithPreviewTransition(lensId) },
                            onFilterClick = {
                                if (isVideoMode) {
                                    // Open the regular LUT selector; its Edit action opens adjustments.
                                    activePanel = if (activePanel == ActivePanel.FILTERS) {
                                        ActivePanel.NONE
                                    } else {
                                        ActivePanel.FILTERS
                                    }
                                } else {
                                    if (activePanel == ActivePanel.EDIT) {
                                        previewRecipeParamsOverride = null
                                        activePanel = ActivePanel.NONE
                                    } else {
                                        videoEditOpenedFromModePill = false
                                        activePanel = ActivePanel.EDIT
                                    }
                                }
                            },
                            onFilterButtonBoundsChanged = { bounds ->
                                filterButtonBounds = bounds
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(xpanSideWidth),
                        contentAlignment = Alignment.Center
                    ) {
                        // Manual parameter controls are intentionally hidden in the camera UI.
                    }
                }
            }
        }


        val controls = @Composable { modifier: Modifier ->
            Controls(
                state = state,
                uiStyle = uiStyle,
                viewModel = viewModel,
                galleryViewModel = galleryViewModel,
                latestPhoto = latestPhoto,
                useMultipleExposure = useMultipleExposure,
                multipleExposureState = multipleExposureState,
                fastShutterEnabled = oppoPhotoSettings.fastShutterEnabled,
                onGalleryThumbnailBoundsChanged = { bounds ->
                    galleryThumbnailBounds = bounds
                },
                onCaptureButtonBoundsChanged = { bounds ->
                    captureButtonBounds = bounds
                },
                onSwitchCameraClick = ::switchCameraWithPreviewTransition,
                onCaptureModeSelected = ::setShootingModeImmediately,
                isCinematicMode = cinematicModeActive,
                modeSwitchEnabled = !previewTransitionActive,
                modeSwitcherBackdrop = modeSwitcherBackdrop,
                onVideoEditSwipeUp = {
                    if (state.captureMode == CaptureMode.VIDEO &&
                        !state.videoRecordingState.isRecording &&
                        !state.videoRecordingState.isProcessing &&
                        activePanel == ActivePanel.NONE
                    ) {
                        videoEditOpenedFromModePill = true
                        activePanel = ActivePanel.EDIT
                    }
                },
                onVideoPillBoundsChanged = { bounds -> videoEditPillBounds = bounds },
                onCaptureTap = {
                    val shouldDebounceRawCapture =
                        state.useRaw && state.captureMode == CaptureMode.PHOTO
                    if (shouldDebounceRawCapture) {
                        if (rawCaptureTapLocked) {
                            return@Controls
                        }
                        rawCaptureTapLocked = true
                        scope.launch {
                            delay(RawCaptureTapDebounceMillis)
                            rawCaptureTapLocked = false
                        }
                    }

                    if (enableDevelopAnimation && state.captureMode == CaptureMode.PHOTO) {
                        viewModel.glSurfaceView?.capturePreviewFrame(maxLongEdge = 1440) { bitmap ->
                            if (scope.isActive && enableDevelopAnimation &&
                                currentCaptureModeForEffects == CaptureMode.PHOTO
                            ) {
                                pendingCaptureAnimationBitmap?.recycleIfAlive()
                                pendingCaptureAnimationBitmap = bitmap
                            } else {
                                bitmap.recycleIfAlive()
                            }
                        }
                    }
                    viewModel.capture()
                },
                onGalleryClick = {
                    onGalleryClick()
                },
                showTrackingPad = topOffZoomEnabled && isVideoMode && topOffZoomAvailable &&
                    !spatialVideoEnabled && !dualCaptureEnabled,
                showTopOffPanPresetControls = topOffZoomEnabled && isVideoMode && topOffZoomAvailable &&
                    !spatialVideoEnabled && !dualCaptureEnabled,
                showTopOffZoomRunButton = topOffZoomEnabled && isVideoMode && topOffZoomAvailable &&
                    !spatialVideoEnabled && !dualCaptureEnabled,
                aiSubjectTrackingEnabled = aiSubjectTrackingEnabled,
                onAiSubjectTrackingToggle = {
                    if (!aiSubjectTrackingEnabled) {
                        val recordingActive = state.videoRecordingState.isRecording ||
                            state.videoRecordingState.isProcessing
                        val cameraInfo = state.getCurrentCameraInfo()
                        if (topOffZoomEnabled) {
                            aiTrackingPreviousTopOffPanX = topOffZoomPanX
                            aiTrackingPreviousTopOffPanY = topOffZoomPanY
                            aiTrackingShouldRestoreTopOffPan = true
                            if (topOffZoomFactor < 3f && !recordingActive) {
                                aiTrackingPreviousTopOffFactor = topOffZoomFactor
                                aiTrackingChangedTopOffFactor = true
                                viewModel.setTopOffZoomFactor(3f)
                            }
                        } else if (topOffZoomAvailable && !recordingActive) {
                            aiTrackingPreviousTopOffPanX = topOffZoomPanX
                            aiTrackingPreviousTopOffPanY = topOffZoomPanY
                            aiTrackingShouldRestoreTopOffPan = true
                            aiTrackingPreviousTopOffFactor = topOffZoomFactor
                            aiTrackingChangedTopOffFactor = true
                            viewModel.setTopOffZoomFactor(maxOf(3f, topOffZoomFactor))
                            aiTrackingOwnsTopOffZoom = true
                            viewModel.setTopOffZoomEnabled(true)
                        } else if (
                            !topOffZoomEnabled &&
                            !state.useRaw &&
                            cameraInfo?.supportsFreeformZoomPan == true &&
                            state.zoomRatio <= 3f
                        ) {
                            aiTrackingOriginalZoom = state.zoomRatio
                            aiTrackingAssistZoom = maxOf(3.1f, state.zoomRatio)
                            viewModel.setZoomRatio(aiTrackingAssistZoom)
                        }
                        aiSubjectTrackingEnabled = true
                    } else {
                        aiSubjectTrackingEnabled = false
                    }
                    aiSubjectTarget = null
                    aiDetectedObjects = emptyList()
                    aiTrackingLastPanAtMs = 0L
                    subjectTrackingProcessor?.resetTracking()
                    aiSubjectPanController.reset()
                },
                onTrackingPadPan = if (topOffZoomJoystickSupported) {
                    { deltaX, deltaY ->
                        val nextPanX = (joystickTopOffPanX + deltaX).coerceIn(-1f, 1f)
                        val nextPanY = (joystickTopOffPanY + deltaY).coerceIn(-1f, 1f)
                        joystickTopOffPanX = nextPanX
                        joystickTopOffPanY = nextPanY
                        viewModel.setTopOffZoomPan(nextPanX, nextPanY)
                    }
                } else {
                    viewModel::panZoomBy
                },
                onGyroPanUpdate = { panX, panY, rollDegrees ->
                    // Push the preview correction straight to GL from the sensor callback.
                    // Waiting for StateFlow -> Compose recomposition -> LaunchedEffect adds
                    // avoidable frame latency to a closed-loop position stabilizer.
                    val selectedCameraInfo = state.getCurrentCameraInfo()
                    val isSelectedUltraWide = selectedCameraInfo?.let { camera ->
                        camera.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                            camera.intrinsicZoomRatio.isFinite() &&
                            camera.intrinsicZoomRatio in 0.2f..0.85f
                    } == true
                    val normalUltraWideTextureIsVisible =
                        normalVideoUltraWideInstantSwitchActive && isSelectedUltraWide
                    val cropActive = topOffZoomEnabled &&
                        state.captureMode == CaptureMode.VIDEO &&
                        (state.zoomRatio >= 1f || isSelectedUltraWide) &&
                        !spatialVideoEnabled && !dualCaptureEnabled &&
                        !normalUltraWideTextureIsVisible
                    val lockedZoom = if (isSelectedUltraWide) {
                        topOffZoomFactor.coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO)
                    } else {
                        topOffZoomLockedRatio.takeIf { it.isFinite() && it >= 1f }
                            ?: (state.zoomRatio.coerceAtLeast(1f) * topOffZoomFactor)
                    }
                    cameraGLSurfaceView?.setTopOffZoomCrop(
                        enabled = cropActive,
                        zoomRatio = if (cropActive) lockedZoom else 1f,
                        panX = if (cropActive) panX else 0f,
                        panY = if (cropActive) panY else 0f,
                        rollDegrees = if (cropActive) rollDegrees else 0f,
                    )
                    // The ViewModel keeps Compose state and the recording renderer in sync.
                    viewModel.setTopOffGyroPanCorrection(panX, panY, rollDegrees)
                },
                onShowPositionLockUltraWideDiagnostics = {
                    showPositionLockUltraWideDiagnostics = true
                },
                sideControlInset = if (isXpan) {
                    (xpanSideWidth - CameraControlsLayoutDefaults.SideButtonSize) / 2
                } else {
                    null
                },
                modifier = modifier
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Capture only the camera scene behind the bottom controls. The segmented
            // selector stays outside this layer so its glass lens cannot sample itself.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .prismalGlassLayer(modeSwitcherBackdrop)
                    .paint(backgroundPainter, contentScale = ContentScale.Crop)
                    .navigationBarsPadding(),
            ) {
                // The viewfinder is always the bottom layer. Its selected aspect ratio is fitted
                // to the full available area before camera controls are overlaid.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(animatedViewfinderHeight)
                        .align(Alignment.TopCenter)
                        .offset(y = animatedViewfinderTop + (if (!usesPhotoStyleViewfinder) VideoViewfinderVerticalOffset else 0.dp))
                        .clipToBounds()
                        .onGloballyPositioned { coordinates ->
                            viewfinderAreaBounds = coordinates.boundsInRoot()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .requiredSize(cardWidth, cardHeight)
                    ) {
                        viewfinder()

                    }
                    if (uiStyle == "OPPO" && activePanel == ActivePanel.NONE && !isXpan) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .height(
                                    if (!topOffZoomEnabled && (isVideoMode || topOffPositionLockActive)) {
                                        CameraControlsLayoutDefaults.ZoomBarHeight + 37.dp
                                    } else CameraControlsLayoutDefaults.ZoomBarHeight
                                )
                                .offset(y = -VideoViewfinderAdditionalOffset),
                            contentAlignment = Alignment.Center
                        ) {
                            zoomBarWithDualCaptureLayout()
                        }
                    }
                }
    
                if (!isVideoMode && activePanel != ActivePanel.SETTINGS) topBar()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                CameraBottomControlsLayout(
                    viewfinderBottom = viewfinderTop + cardHeight,
                    modifier = Modifier.fillMaxSize(),
                    zoomBar = {
                        // Panel visibility changes the zoom content, not the space used to
                        // position the parameter row beneath it. XPAN has no horizontal bar.
                        if (uiStyle != "OPPO" || isXpan) {
                            Box(
                                modifier = if (isXpan) Modifier else Modifier
                                    .fillMaxWidth()
                                    .height(
                                        if (!topOffZoomEnabled && (isVideoMode || topOffPositionLockActive)) {
                                            CameraControlsLayoutDefaults.ZoomBarHeight + 37.dp
                                        } else CameraControlsLayoutDefaults.ZoomBarHeight
                                    )
                            ) {
                                zoomBarWithDualCaptureLayout()
                            }
                        } else {
                            Spacer(modifier = Modifier.height(0.dp))
                        }
                    },
                    // Hide the manual controls (EV/Tv/ISO/AF/AWB and their value ruler)
                    // in both Photo and Video modes without changing capture functionality.
                    parameterRuler = {},
                    parameterBar = {},
                    captureControls = {
                        // The video-edit glass panel occupies the lower camera area.
                        // Remove the complete shutter/gallery/mode-switcher cluster while it is open.
                        if (activePanel != ActivePanel.EDIT || !isVideoMode) {
                            controls(Modifier.fillMaxWidth())
                        }
                    }
                )
            }

            // The toolbar is a screen-level overlay, not a child of the ratio-sized
            // viewfinder. Its anchor is calculated from the 9:16 layout and never moves
            // when the selected video aspect ratio changes.
            if (isVideoMode && activePanel != ActivePanel.SETTINGS) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .offset(y = videoTopBarAnchorTop + 10.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    topBar()
                }
            }
        }

        if (BuildConfig.DEBUG && cinematicModeActive) {
            val runtime = Runtime.getRuntime()
            val usedHeapMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
            val recordingResolution = state.videoConfig.resolution.name
                .replace("UHD_2160P", "4K")
                .replace("FHD_1080P", "1080p")
                .replace("HD_720P", "720p")
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 8.dp, top = 154.dp)
                    .background(Color(0xD9000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("CINEMATIC AI DEBUG", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Depth ${String.format(java.util.Locale.US, "%.1f", cinematicPerformance.depthFps)} fps · Seg ${String.format(java.util.Locale.US, "%.1f", cinematicPerformance.segmentationFps)} fps",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(
                        "AI ${String.format(java.util.Locale.US, "%.1f", cinematicPerformance.combinedAiFps)} fps · ${cinematicPerformance.guideResolution}",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(
                        "Depth ${cinematicPerformance.depthLatencyMs} ms · U²-NetP ${cinematicPerformance.segmentationLatencyMs} ms · Hair ${cinematicPerformance.hairLatencyMs} ms",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(
                        "Hair ${String.format(java.util.Locale.US, "%.1f", cinematicPerformance.hairFps)} fps · Out $recordingResolution · Heap ${usedHeapMb} MB",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(
                        "GPU ${cinematicPerformance.gpuRenderAverageMs?.let { String.format(java.util.Locale.US, "%.2f", it) + " ms" } ?: "N/A"}" +
                            " · P95 ${cinematicPerformance.gpuRenderP95Ms?.let { String.format(java.util.Locale.US, "%.2f", it) + " ms" } ?: "N/A"}" +
                            " · EGL swap ${cinematicPerformance.eglSwapAverageMs?.let { String.format(java.util.Locale.US, "%.2f", it) + " ms" } ?: "N/A"}",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(
                        "Encoder PTS ${String.format(java.util.Locale.US, "%.1f", cinematicPerformance.encoderOutputFps)} fps · Overruns ${cinematicPerformance.scheduleOverruns}",
                        color = Color.White, fontSize = 10.sp
                    )
                    Text(cinematicPerformance.modelStatus, color = AccentColor, fontSize = 10.sp)
                    Text(
                        when {
                            !state.videoRecordingState.isRecording -> "GPU and encoder timing appears while recording"
                            cinematicPerformance.gpuTimerAvailable -> "GPU timer query active"
                            else -> "GPU timer query unavailable on this EGL driver"
                        },
                        color = Color.White.copy(alpha = 0.72f), fontSize = 9.sp
                    )
                }
            }
        }

        if (isVideoMode && videoSettingsPanelOpen &&
            !state.videoRecordingState.isRecording &&
            !state.videoRecordingState.isProcessing &&
            activePanel == ActivePanel.NONE
        ) {
            FloatingVideoSettingsPanel(
                isOpen = true,
                videoConfig = state.videoConfig,
                videoCapabilities = state.videoCapabilities,
                onResolutionSelected = viewModel::setVideoResolution,
                onFpsSelected = viewModel::setVideoFps,
                virtualTelephotoEnabled = spatialVideoVirtualTelephotoEnabled,
                onVirtualTelephotoEnabledChange = viewModel::setSpatialVideoVirtualTelephotoEnabled,
                topOffZoomAvailable = topOffZoomAvailable,
                topOffZoomEnabled = topOffZoomEnabled,
                topOffZoomFactor = topOffZoomFactor,
                onTopOffZoomEnabledChange = viewModel::setTopOffZoomEnabled,
                onTopOffZoomFactorChange = viewModel::setTopOffZoomFactor,
                onDismiss = { videoSettingsPanelOpen = false },
                glassTransparency = cameraMenuTransparency,
                glassBlurStrength = cameraMenuBlurRadius,
                onGlassBoundsChanged = { videoSettingsGlassBounds = it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    // Keep the floating selector below the video top-bar controls.
                    .padding(top = 112.dp)
            )
        } else {
            SideEffect { videoSettingsGlassBounds = null }
        }

        val panelDismissBounds = if (isXpan) {
            viewfinderAreaBounds ?: previewBounds
        } else {
            previewBounds
        }

        if (activePanel != ActivePanel.NONE) {
            PanelDismissPreviewOverlay(
                bounds = panelDismissBounds,
                parentBounds = cameraScreenBounds,
                onDismiss = { activePanel = ActivePanel.NONE }
            )
        }

        // TopSheet for settings
        CameraTopSheet(
            visible = activePanel == ActivePanel.SETTINGS,
            glassTransparency = cameraMenuTransparency,
            glassBlurStrength = cameraMenuBlurRadius,
            onGlassBoundsChanged = { settingsGlassBounds = it },
            captureMode = state.captureMode,
            aspectRatio = state.aspectRatio,
            topSheetAspectRatios = topSheetAspectRatios,
            onAspectRatioChange = { runPreviewTransition { viewModel.setAspectRatio(it) } },
            videoAspectRatio = state.videoConfig.aspectRatio,
            onVideoAspectRatioChange = { runPreviewTransition { viewModel.setVideoAspectRatio(it) } },
            dualVideoAspectRatio = state.videoConfig.dualAspectRatio,
            onDualVideoAspectToggle = {
                if (state.videoRecordingState.isRecording || state.videoRecordingState.isProcessing) {
                    android.widget.Toast.makeText(context, "Stop recording before changing Dual Aspect.", android.widget.Toast.LENGTH_SHORT).show()
                } else if (state.videoConfig.dualAspectRatio == null && (spatialVideoEnabled || dualCaptureEnabled)) {
                    android.widget.Toast.makeText(
                        context,
                        "Turn off Special Video and Dual Capture before enabling Dual Aspect.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    viewModel.setDualVideoAspectRatio(
                        if (state.videoConfig.dualAspectRatio == null)
                            DualVideoAspectRatio.defaultFor(state.videoConfig.aspectRatio)
                        else null
                    )
                }
            },
            onDualVideoAspectRatioChange = viewModel::setDualVideoAspectRatio,
            videoLogProfile = state.videoConfig.logProfile,
            availableVideoLogProfiles = state.videoCapabilities.availableLogProfiles,
            onVideoLogProfileChange = { viewModel.setVideoLogProfile(it) },
            videoBitrate = state.videoConfig.bitrate,
            onVideoBitrateChange = { viewModel.setVideoBitrate(it) },
            useLivePhoto = useLivePhoto,
            onLivePhotoToggle = { viewModel.setUseLivePhoto(!useLivePhoto) },
            timerSeconds = state.timerSeconds,
            onTimerToggle = viewModel::toggleTimer,
            onPhotoFilterClick = { activePanel = ActivePanel.FILTERS },
            onPhotoDepthClick = {
                android.widget.Toast.makeText(
                    context,
                    "Depth map is generated with Refocus captures",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            },
            videoTorchEnabled = state.videoConfig.torchEnabled,
            onVideoTorchToggle = {
                viewModel.setVideoTorchEnabled(!state.videoConfig.torchEnabled)
            },
            videoHdrEnabled = videoHdrEnabled,
            onVideoHdrToggle = { viewModel.setVideoHdrEnabled(!videoHdrEnabled) },
            lumoEnabled = lumoEnabled,
            onLumoToggle = { lumoEnabled = !lumoEnabled },
            humanVisionDepthEnabled = humanVisionDepthEnabled,
            onHumanVisionDepthToggle = { humanVisionDepthEnabled = !humanVisionDepthEnabled },
            videoStabilizationMode = state.videoConfig.stabilizationMode,
            videoActionModeAvailable =
                state.videoCapabilities.availableStabilizationModes.contains(VideoStabilizationMode.ENHANCED) &&
                    !state.videoRecordingState.isRecording &&
                    !state.videoRecordingState.isProcessing,
            onVideoStabilizationModeChange = viewModel::setVideoStabilizationMode,
            spatialVideoEnabled = spatialVideoEnabled,
            spatialVideoSupported = true,
            onVideoSpatialVideoClick = {
                if (state.videoRecordingState.isRecording || state.videoRecordingState.isProcessing) {
                    android.widget.Toast.makeText(
                        context,
                        "Stop recording before changing Special Video.",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else if (!spatialVideoEnabled && state.videoConfig.dualAspectRatio != null) {
                    android.widget.Toast.makeText(
                        context,
                        "Turn off Dual Aspect before enabling Special Video.",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    viewModel.setSpatialVideoEnabled(!spatialVideoEnabled)
                }
            },
            onVideoDualCaptureClick = {
                if (state.videoRecordingState.isRecording || state.videoRecordingState.isProcessing) {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.dual_capture_stop_recording_to_change),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else if (!dualCaptureEnabled && state.videoConfig.dualAspectRatio != null) {
                    android.widget.Toast.makeText(
                        context,
                        "Turn off Dual Aspect before enabling Dual Capture.",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else if (!dualCaptureEnabled && !viewModel.isDualCaptureSupported()) {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.dual_capture_not_supported),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                } else {
                    dualCaptureEnabled = !dualCaptureEnabled
                    dualCaptureDragOffset = Offset.Zero
                    viewModel.setDualCaptureEnabled(dualCaptureEnabled)
                }
            },
            onVideoEditClick = {
                videoEditOpenedFromModePill = false
                activePanel = ActivePanel.EDIT
            },
            videoCodec = state.videoConfig.codec,
            availableVideoCodecs = state.videoCapabilities.availableCodecs,
            apvQuality = state.videoConfig.apvQuality,
            onApvQualityChange = viewModel::setVideoApvQuality,
            onVideoCodecChange = { viewModel.setVideoCodec(it) },
            videoAudioInputId = state.videoConfig.audioInputId,
            videoAudioInputOptions = videoAudioInputOptions,
            onVideoAudioInputChange = { viewModel.setVideoAudioInputId(it) },
            useRaw = useRaw && state.isRawSupported,
            isRawSupported = state.isRawSupported,
            rawDcpId = rawDcpId,
            rawDcpIdsByLens = rawDcpIdsByLens,
            rawDcpLensOptions = rawDcpLensOptions(state.availableCameras),
            availableDcps = viewModel.availableDcps,
            rawHncsFilmCurveMode = rawHncsFilmCurveMode,
            rawRenderingEngine = rawColorEngine,
            rawToneMappingParameters = rawToneMappingParameters,
            rawSpectralFilmSelection = rawSpectralFilmSelection ?: SpectralFilmSelection(rawSpectralFilmStock ?: "kodak_portra_400"),
            rawSpectralFilmPrint = rawSpectralFilmPrint ?: "kodak_portra_endura",
            ultraHdrEnabled = ultraHdrEnabled,
            onUltraHdrToggle = viewModel::setUltraHdrGainMapEnabled,
            photoPreviewStabilizationEnabled =
                state.photoPreviewStabilizationEnabled,
            photoPreviewStabilizationAvailable =
                viewModel.realtimeStabilizationCoordinator.isCurrentCameraSupported,
            onPhotoPreviewStabilizationChange =
                viewModel::setPhotoPreviewStabilizationEnabled,
            onRawDcpChange = { viewModel.setRawDcpId(it) },
            onRawDcpIdsByLensChange = { viewModel.setRawDcpIdsByLens(it) },
            onRawHncsFilmCurveModeChange = { viewModel.setRawHncsFilmCurveMode(it) },
            onImportRawDcp = { dcpImportLauncher.launch(arrayOf("*/*")) },
            onDeleteRawDcp = { dcp ->
                viewModel.deleteRawDcp(dcp.id) { success ->
                    android.widget.Toast.makeText(
                        context,
                        if (success) R.string.raw_dcp_delete_success else R.string.raw_dcp_delete_failed,
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onRawColorEngineChange = { viewModel.setRawColorEngine(it) },
            onRawToneMappingParametersChange = { viewModel.setRawToneMappingParameters(it) },
            onRawSpectralFilmSelectionChange = { viewModel.setRawSpectralFilmSelection(it) },
            onRawSpectralFilmPrintChange = { viewModel.setRawSpectralFilmPrint(it) },
            meteringMode = state.meteringMode,
            onMeteringModeChange = { viewModel.setMeteringMode(it) },
            onFilterManageClick = {
                activePanel = ActivePanel.NONE
                onFilterManagementClick(null)
            },
            onFrameManageClick = {
                activePanel = ActivePanel.NONE
                onFrameManagementClick()
            },
            onPresetManageClick = {
                activePanel = ActivePanel.NONE
                onPresetManagementClick()
            },
            onToolboxClick = {
                activePanel = ActivePanel.NONE
                onToolboxClick()
            },
            onMoreSettingsClick = {
                activePanel = ActivePanel.NONE
                onSettingsClick()
            },
            useJpgMax = useJpgMax,
            onJpgMaxToggle = {
                viewModel.setUseJpgMax(it)
            },
            useMultipleExposure = useMultipleExposure,
            onMultipleExposureToggle = { viewModel.setUseMultipleExposure(it) },
            oppoPhotoSettings = oppoPhotoSettings,
            onOppoPhotoSettingsChange = viewModel::updateOppoPhotoSettings,
            refocusAvailable = state.minimumFocusDistance > 0f,
            contentTopPadding = CameraTopBarBaseTopPadding + topSafePadding,
        )

        // During navigation measurement or window resizing, the viewport can be
        // shorter than the toolbar. The panel then has no available vertical space.
        val filterPanelTop = minOf(
            if (!isXpan && !isVideoMode) topBarHeight else 0.dp,
            maxHeight
        )
        val fallbackFilterPanelBottom = when {
            isXpan -> maxHeight - 48.dp
            isVideoMode -> maxHeight - 170.dp
            else -> topBarHeight + cardHeight - 48.dp
        }
        val filterPanelAnchorY = if (isXpan) {
            captureButtonBounds?.top
        } else {
            filterButtonBounds?.bottom
        }
        val requestedFilterPanelBottom = filterPanelAnchorY?.let { anchorY ->
            val parentTop = cameraScreenBounds?.top ?: 0f
            with(density) { (anchorY - parentTop).toDp() - 8.dp }
        } ?: fallbackFilterPanelBottom
        val filterPanelBottom = requestedFilterPanelBottom.coerceIn(filterPanelTop, maxHeight)

        AnimatedVisibility(
            activePanel == ActivePanel.FILTERS,
            enter = if (isXpan) {slideInVertically(initialOffsetY = { it })} else fadeIn(),
            exit = if (isXpan) {slideOutVertically(targetOffsetY = { it })} else fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(filterPanelBottom)
                    .padding(top = filterPanelTop),
                contentAlignment = Alignment.BottomCenter
            ) {
                val allPresets by viewModel.allPresets.collectAsState()
                val defaultPresetName = stringResource(R.string.preset_new_preset_default)
                val isVideoLog = isVideoMode && state.videoConfig.logProfile.isEnabled

                // LUT 选择器 (内嵌 Presets 列表与统一控制，无多余背景遮挡)
                LutSelector(
                    availableLuts = if (isVideoLog) {
                        // Prefer the six requested Log looks when they are installed.
                        // Never hide every LUT when bundled/custom LUT IDs differ or
                        // those assets have not been added to this build yet.
                        val allLuts = viewModel.selectableLutList
                        val requestedLogLuts = allLuts.filter { lut ->
                            lut.id in setOf(
                                "romance_neutral",
                                "romance_soft1",
                                "summerdusk",
                                "tealandorange",
                                "truecinematic",
                                "weddingpack1"
                            )
                        }
                        requestedLogLuts.ifEmpty { allLuts }
                    } else viewModel.selectableLutList,
                    currentLutId = currentLutId,
                    thumbnail = viewModel.previewThumbnail,
                    onLutSelected = { viewModel.setLut(it) },
                    allPresets = allPresets,
                    presetModeEnabled = !isVideoLog,
                    activePresetId = activePresetId,
                    activePresetModified = activePresetModified,
                    selectedMode = if (isVideoLog) LutSelectorMode.Style else lutSelectorMode,
                    onModeSelected = { viewModel.setLutSelectorMode(it) },
                    availableFrames = viewModel.availableFrameList,
                    currentFrameId = viewModel.currentFrameId,
                    onFrameSelected = if (isVideoLog) null else viewModel::setFrame,
                    onFrameManagementClick = {
                        activePanel = ActivePanel.NONE
                        onFrameManagementClick()
                    },
                    onPresetSelected = { preset ->
                        discardTransientLookEdits()
                        if (presetRequiresPreviewTransition(preset)) {
                            runPreviewTransition { viewModel.applyPreset(preset) }
                        } else {
                            viewModel.applyPreset(preset)
                        }
                    },
                    onCreatePresetClick = {
                        viewModel.prepareCurrentSettingsPresetDraft(defaultPresetName)
                        onPresetEditClick(null)
                    },
                    onResetPresetClick = {
                        discardTransientLookEdits()
                        val preset = allPresets.firstOrNull { it.id == activePresetId }
                        if (presetRequiresPreviewTransition(preset)) {
                            runPreviewTransition { viewModel.resetActivePreset() }
                        } else {
                            viewModel.resetActivePreset()
                        }
                    },
                    onSavePresetClick = viewModel::saveCurrentSettingsToActivePreset,
                    onPresetManagementClick = onPresetManagementClick,
                    onEditClick = {
                        videoEditOpenedFromModePill = false
                        activePanel = ActivePanel.EDIT
                    },
                    showEditButtonWhenNoLut = isVideoMode,
                    onManageClick = { lutId ->
                        activePanel = ActivePanel.NONE
                        onFilterManagementClick(lutId)
                    },
                    categoryOrder = categoryOrder,
                    headerContent = if (isVideoLog) {
                        {
                            VideoLogLutModeSelector(
                                mode = state.videoConfig.logLutMode,
                                enabled = !state.videoRecordingState.isRecording &&
                                    !state.videoRecordingState.isProcessing,
                                onModeSelected = viewModel::setVideoLogLutMode
                            )
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, top = 10.dp, end = 6.dp)
                )
            }
        }

        val videoEditPanelMaxHeight = maxHeight * 0.72f
        val isVideoEditVisible = activePanel == ActivePanel.EDIT
        val videoEditTransformOrigin = remember(videoEditPillBounds, cameraScreenBounds) {
            val pill = videoEditPillBounds
            val screen = cameraScreenBounds
            if (pill != null && screen != null && screen.width > 0f && screen.height > 0f) {
                val panelHeight = screen.height * 0.72f
                val panelTop = screen.bottom - panelHeight
                TransformOrigin(
                    pivotFractionX = ((pill.left + pill.right) * 0.5f - screen.left) / screen.width,
                    pivotFractionY = ((pill.top + pill.bottom) * 0.5f - panelTop) / panelHeight
                ).let { origin ->
                    TransformOrigin(origin.pivotFractionX.coerceIn(0f, 1f), origin.pivotFractionY.coerceIn(0f, 1f))
                }
            } else {
                TransformOrigin(0.5f, 0.86f)
            }
        }
        LaunchedEffect(isVideoEditVisible) {
            if (!isVideoEditVisible) {
                videoEditGlassBounds = null
            }
        }
        if (isVideoEditVisible) {
            BackHandler {
                if (!isVideoMode) previewRecipeParamsOverride = null
                videoEditOpenedFromModePill = false
                activePanel = ActivePanel.NONE
            }
        }
        AnimatedVisibility(
            visible = isVideoEditVisible,
            enter = if (videoEditOpenedFromModePill && isVideoMode) {
                scaleIn(
                    initialScale = 0.16f,
                    transformOrigin = videoEditTransformOrigin,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)
                ) + fadeIn(tween(durationMillis = 110))
            } else {
                slideInVertically(initialOffsetY = { it }) + fadeIn()
            },
            exit = if (videoEditOpenedFromModePill && isVideoMode) {
                scaleOut(
                    targetScale = 0.16f,
                    transformOrigin = videoEditTransformOrigin,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f)
                ) + fadeOut(tween(durationMillis = 110))
            } else {
                slideOutVertically(targetOffsetY = { it }) + fadeOut()
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            OppoCameraGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                transparency = cameraMenuTransparency,
                blurStrength = cameraMenuBlurRadius,
                onBoundsChanged = { videoEditGlassBounds = it },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = videoEditPanelMaxHeight)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(top = 6.dp, bottom = 10.dp)
                ) {
                    LutEditPanelContent(
                        lutId = currentLutId,
                        initialParams = effectiveRecipeParams,
                        onParamsPreviewChange = { previewRecipeParamsOverride = it },
                        showEffects = true,
                        replaceVignetteWithVideoBrightness = isVideoMode,
                        videoOnly = isVideoMode,
                        transparentGlassSurface = true,
                    )
                }
            }
        }

        captureAnimationSnapshot?.let { snapshot ->
            CaptureAnimationOverlay(
                snapshot = snapshot,
                modifier = Modifier.fillMaxSize(),
                onFinished = {
                    if (captureAnimationSnapshot?.id == snapshot.id) {
                        captureAnimationSnapshot = null
                    }
                }
            )
        }

    }
}

@Composable
fun MultipleExposureOverlay(
    state: com.hinnka.mycamera.viewmodel.MultipleExposureSessionState,
    onFinish: () -> Unit,
    onUndo: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.padding(8.dp)) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .wrapContentWidth(),
            color = Color.Transparent,
            shape = RoundedCornerShape(20.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color(0xD90D1117),
                                Color(0xB8141B22)
                            )
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Layers,
                    contentDescription = null,
                    tint = AccentColor,
                    modifier = Modifier.size(16.dp)
                )

                Text(
                    text = "${state.capturedCount}/${state.targetCount}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(
                        shadow = ViewfinderTextShadow
                    )
                )

                if (state.isSessionActive) {
                    IconButton(
                        onClick = onUndo,
                        enabled = state.capturedCount > 0 && !state.isProcessing,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            AppIcons.AutoMirroredOutlinedUndo,
                            contentDescription = stringResource(R.string.multiple_exposure_undo),
                            modifier = Modifier.size(16.dp),
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = onFinish,
                        enabled = state.canFinish,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = stringResource(R.string.multiple_exposure_finish),
                            modifier = Modifier.size(16.dp),
                            tint = AccentColor
                        )
                    }

                    IconButton(
                        onClick = onCancel,
                        enabled = !state.isProcessing,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.multiple_exposure_cancel),
                            modifier = Modifier.size(16.dp),
                            tint = Color.Red
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Controls(
    state: CameraState,
    uiStyle: String,
    viewModel: CameraViewModel,
    galleryViewModel: GalleryViewModel,
    latestPhoto: com.hinnka.mycamera.gallery.MediaData?,
    useMultipleExposure: Boolean,
    multipleExposureState: com.hinnka.mycamera.viewmodel.MultipleExposureSessionState,
    fastShutterEnabled: Boolean,
    onGalleryThumbnailBoundsChanged: (Rect) -> Unit,
    onCaptureButtonBoundsChanged: (Rect) -> Unit,
    onSwitchCameraClick: () -> Unit,
    onCaptureModeSelected: (CameraShootingMode) -> Unit,
    isCinematicMode: Boolean,
    modeSwitchEnabled: Boolean,
    modeSwitcherBackdrop: PrismalBackdrop,
    onVideoEditSwipeUp: () -> Unit,
    onVideoPillBoundsChanged: (Rect) -> Unit,
    onCaptureTap: () -> Unit,
    onGalleryClick: () -> Unit,
    showTrackingPad: Boolean,
    showTopOffPanPresetControls: Boolean,
    showTopOffZoomRunButton: Boolean,
    aiSubjectTrackingEnabled: Boolean,
    onAiSubjectTrackingToggle: () -> Unit,
    onTrackingPadPan: (Float, Float) -> Unit,
    onGyroPanUpdate: (Float, Float, Float) -> Unit,
    onShowPositionLockUltraWideDiagnostics: () -> Unit,
    sideControlInset: Dp?,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val context = LocalContext.current
    val captureButtonStyle by viewModel.captureButtonStyle.collectAsState()
    val captureButtonColor by viewModel.captureButtonColor.collectAsState()
    val captureButtonImagePath by viewModel.captureButtonImagePath.collectAsState()
    val captureProcessingState by viewModel.captureProcessingState.collectAsState()
    val capturedThumbnail by viewModel.capturedThumbnail.collectAsState()
    val topOffJoystickSpeed by viewModel.topOffJoystickSpeed.collectAsState()
    val topOffZoomFactor by viewModel.topOffZoomFactor.collectAsState()
    val topOffZoomLockedRatio by viewModel.topOffZoomLockedRatio.collectAsState()
    val topOffZoomPanX by viewModel.topOffZoomPanX.collectAsState()
    val topOffZoomPanY by viewModel.topOffZoomPanY.collectAsState()
    val topOffShowLatency by viewModel.topOffShowLatency.collectAsState()
    val topOffPanLatencyMs by viewModel.topOffPanLatencyMs.collectAsState()
    val customTopOffPanPresets by viewModel.topOffPanPresets.collectAsState()
    val availableTopOffPanPresets = remember(customTopOffPanPresets) {
        TopOffPanPreset.builtInPresets() + customTopOffPanPresets
    }
    var selectedTopOffPanPresetId by rememberSaveable {
        mutableStateOf(TopOffPanPreset.BUILTIN_LEFT_RIGHT_ID)
    }
    var showTopOffPanPresetPicker by remember { mutableStateOf(false) }
    var runningTopOffPanPreset by remember { mutableStateOf<TopOffPanPreset?>(null) }
    val selectedTopOffPanPreset = availableTopOffPanPresets.firstOrNull {
        it.id == selectedTopOffPanPresetId
    } ?: availableTopOffPanPresets.firstOrNull()
    val latestOnGyroPanUpdate by rememberUpdatedState(onGyroPanUpdate)
    val latestPanPresetZoomFactor by rememberUpdatedState(topOffZoomFactor)
    val latestPanPresetBaseZoom by rememberUpdatedState(state.zoomRatio.coerceAtLeast(1f))
    val runningGyroPreset = runningTopOffPanPreset?.takeIf { it.gyroMode != null }
    val gyroControllerRef = remember(runningGyroPreset?.id) {
        mutableStateOf<GyroPanPresetController?>(null)
    }
    DisposableEffect(runningGyroPreset?.id) {
        val preset = runningGyroPreset
        val gyroMode = preset?.gyroMode
        if (gyroMode == null) {
            onDispose { }
        } else if (gyroMode == GyroPanMode.POSITION_LOCK) {
            // MGC fixed-pose 12-strip correction replaces the old gyro-to-pan crop controller.
            val started = viewModel.setTopOffPositionLockActive(true)
            if (!started) {
                val selectedCamera = state.getCurrentCameraInfo()
                val selectedUltraWide = selectedCamera?.let {
                    it.lensFacing == CameraCharacteristics.LENS_FACING_BACK &&
                        (it.lensType == com.hinnka.mycamera.camera.LensType.BACK_ULTRA_WIDE ||
                            (it.intrinsicZoomRatio.isFinite() && it.intrinsicZoomRatio in 0.2f..0.85f))
                } == true
                if (selectedUltraWide) {
                    onShowPositionLockUltraWideDiagnostics()
                } else {
                    Toast.makeText(
                        context,
                        "Position Lock needs a supported camera and standard frame rate. Start it before recording.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                runningTopOffPanPreset = null
            }
            onDispose {
                if (started) viewModel.setTopOffPositionLockActive(false)
            }
        } else {
            // Gyro presets bypass the normal waypoint playback effect below. Initialize their
            // first waypoint here so the preview crop and encoder crop are active before the
            // first orientation sample arrives.
            val initialPoint = preset.points.firstOrNull()
            if (initialPoint != null) {
                val menuZoomRatio = (state.zoomRatio.coerceAtLeast(1f) * topOffZoomFactor)
                    .coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO)
                viewModel.setTopOffZoomPresetPoint(
                    menuZoomRatio,
                    initialPoint.panX,
                    initialPoint.panY,
                    initialPoint.rollDegrees,
                )
            }
            val initialOptics = viewModel.getTopOffGyroPanOptics()
            val gyroController = GyroPanPresetController(
                context = context,
                mode = gyroMode,
                initialPanX = initialPoint?.panX ?: topOffZoomPanX,
                initialPanY = initialPoint?.panY ?: topOffZoomPanY,
                initialHorizontalFieldOfViewDegrees = initialOptics.horizontalFieldOfViewDegrees,
                initialVerticalFieldOfViewDegrees = initialOptics.verticalFieldOfViewDegrees,
                initialZoomRatio = initialOptics.zoomRatio,
            ) { correction ->
                latestOnGyroPanUpdate(correction.panX, correction.panY, correction.rollDegrees)
            }
            gyroControllerRef.value = gyroController
            val sensorStarted = gyroController.start()
            if (!sensorStarted) {
                Toast.makeText(
                    context,
                    "Gyroscope rotation sensor is unavailable on this device.",
                    Toast.LENGTH_LONG,
                ).show()
                runningTopOffPanPreset = null
            }
            onDispose {
                gyroControllerRef.value = null
                gyroController.stop()
                if (sensorStarted) {
                    val finalCorrection = gyroController.currentCorrection
                    viewModel.finishTopOffGyroPanPreset(
                        finalCorrection.panX,
                        finalCorrection.panY,
                        finalCorrection.rollDegrees,
                    )
                }
            }
        }
    }

    LaunchedEffect(
        state.currentCameraId,
        state.videoConfig.aspectRatio,
        state.videoConfig.resolution,
        state.videoCapabilities.openGatePortraitAspectRatio,
        state.zoomRatio,
        topOffZoomFactor,
        topOffZoomLockedRatio,
        runningGyroPreset?.id,
    ) {
        // Read the controller's current StateFlows after the gyro start effect has applied
        // the preset waypoint; do not briefly overwrite its fresh zoom with stale Compose state.
        gyroControllerRef.value?.updateOptics(viewModel.getTopOffGyroPanOptics())
    }

    LaunchedEffect(runningTopOffPanPreset) {
        val preset = runningTopOffPanPreset ?: return@LaunchedEffect
        if (preset.gyroMode != null || preset.aiSubjectTracking) return@LaunchedEffect
        try {
            val points = preset.points
            if (points.size < 2) return@LaunchedEffect

            val speed = topOffJoystickSpeed.coerceIn(0.25f, 4f)
            // Keep the Inception signature move at exactly seven seconds; other presets use the speed control.
            val playbackSpeed = if (preset.id == TopOffPanPreset.BUILTIN_INCEPTION_ROLL_ID) 1f else speed
            val durationNs = (preset.segmentDurationMs.toDouble() / playbackSpeed * 1_000_000.0)
                .toLong()
                .coerceAtLeast(0L)
            val first = points.first()
            // Read the slider value on every frame so changing it mid-pan updates zoom immediately.
            val menuZoomRatio = {
                (latestPanPresetBaseZoom * latestPanPresetZoomFactor)
                    .coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO)
            }
            viewModel.setTopOffZoomPresetPoint(menuZoomRatio(), first.panX, first.panY)

            for (pointIndex in 1 until points.size) {
                val start = points[pointIndex - 1]
                val end = points[pointIndex]
                if (durationNs == 0L) {
                    viewModel.setTopOffZoomPresetPoint(
                        menuZoomRatio(), end.panX, end.panY, end.rollDegrees
                    )
                    continue
                }

                val segmentStartNs = withFrameNanos { it }
                while (true) {
                    val frameNs = withFrameNanos { it }
                    val linearProgress = ((frameNs - segmentStartNs).toDouble() / durationNs)
                        .toFloat()
                        .coerceIn(0f, 1f)
                    val easedProgress = linearProgress * linearProgress * (3f - 2f * linearProgress)
                    val panX = start.panX + (end.panX - start.panX) * easedProgress
                    val panY = start.panY + (end.panY - start.panY) * easedProgress
                    val rollDegrees = start.rollDegrees +
                        (end.rollDegrees - start.rollDegrees) * easedProgress
                    // Keep selected crop magnification while animating pan and roll together.
                    viewModel.setTopOffZoomPresetPoint(menuZoomRatio(), panX, panY, rollDegrees)
                    if (linearProgress >= 1f) break
                }
            }
        } finally {
            viewModel.finishTopOffPanPresetPlayback()
            if (runningTopOffPanPreset?.id == preset.id) {
                runningTopOffPanPreset = null
            }
        }
    }

    LaunchedEffect(aiSubjectTrackingEnabled) {
        if (!aiSubjectTrackingEnabled && runningTopOffPanPreset?.aiSubjectTracking == true) {
            runningTopOffPanPreset = null
        }
    }

    if (showTopOffPanPresetPicker && !showTrackingPad) {
        AlertDialog(
            onDismissRequest = { showTopOffPanPresetPicker = false },
            title = { Text("Select pan preset") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    availableTopOffPanPresets.forEach { preset ->
                        TextButton(
                            onClick = {
                                selectedTopOffPanPresetId = preset.id
                                showTopOffPanPresetPicker = false
                                val runningPreset = runningTopOffPanPreset
                                if (runningPreset != null) {
                                    val wasAiTracking = runningPreset.aiSubjectTracking
                                    if (wasAiTracking && !preset.aiSubjectTracking && aiSubjectTrackingEnabled) {
                                        onAiSubjectTrackingToggle()
                                    } else if (!wasAiTracking && preset.aiSubjectTracking && !aiSubjectTrackingEnabled) {
                                        onAiSubjectTrackingToggle()
                                    }
                                    runningTopOffPanPreset = preset
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Text(
                                    text = if (preset.id == selectedTopOffPanPresetId) {
                                        "✓ ${preset.name}"
                                    } else {
                                        preset.name
                                    },
                                )
                                Text(
                                    text = when {
                                        preset.aiSubjectTracking -> "Tap a subject or object to lock visual tracking"
                                        preset.gyroMode != null -> "Gyroscope · live orientation correction"
                                        else -> "${preset.points.size} points · ${preset.segmentDurationMs} ms per segment"
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTopOffPanPresetPicker = false }) {
                    Text("Done")
                }
            },
        )
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = CameraControlsLayoutDefaults.BottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Keep the shutter centered on its own row.
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CaptureButton(
                    captureMode = state.captureMode,
                    isProfessionalMode = state.useRaw && state.isRawSupported,
                    isCapturing = state.isCapturing,
                    photoCaptureProgress = state.photoCaptureProgress,
                    isBurstCapturing = state.burstCapturing,
                    isVideoRecording = state.videoRecordingState.isRecording,
                    isVideoProcessing = state.videoRecordingState.isProcessing,
                    isPaused = state.videoRecordingState.isPaused,
                    allowLongPress = state.captureMode == CaptureMode.PHOTO &&
                        !useMultipleExposure && fastShutterEnabled,
                    multipleExposureEnabled = useMultipleExposure && state.captureMode == CaptureMode.PHOTO,
                    multipleExposureProgress = multipleExposureState.capturedCount.toFloat() /
                        multipleExposureState.targetCount.coerceAtLeast(1).toFloat(),
                    customStyle = if (uiStyle == "OPPO" && state.captureMode != CaptureMode.VIDEO) {
                        CaptureButtonStyle.COLOR
                    } else {
                        captureButtonStyle
                    },
                    customColor = if (uiStyle == "OPPO" && state.captureMode != CaptureMode.VIDEO) {
                        0xFFFF8500.toInt()
                    } else {
                        captureButtonColor
                    },
                    customImagePath = captureButtonImagePath,
                    onTap = onCaptureTap,
                    onLongPressStart = { viewModel.startContinuousCapture() },
                    onLongPressEnd = { viewModel.stopContinuousCapture() },
                    modifier = Modifier
                        .offset(
                            y = if (state.captureMode == CaptureMode.VIDEO) (-1).dp else (-2).dp
                        )
                        .onGloballyPositioned { coordinates ->
                            onCaptureButtonBoundsChanged(coordinates.boundsInRoot())
                        },
                )


                // Show Run beside the shutter only while Top-Off Zoom is enabled.
                // Hold the trackpad to open preset selection, including AI Subject Tracking.
                if (showTopOffZoomRunButton || state.videoRecordingState.isRecording) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (showTopOffZoomRunButton) {
                            IconButton(
                                onClick = {
                                    val runningPreset = runningTopOffPanPreset
                                    if (runningPreset != null) {
                                        if (runningPreset.aiSubjectTracking && aiSubjectTrackingEnabled) {
                                            onAiSubjectTrackingToggle()
                                        }
                                        runningTopOffPanPreset = null
                                    } else {
                                        val nextPreset = selectedTopOffPanPreset
                                        runningTopOffPanPreset = nextPreset
                                        if (nextPreset?.aiSubjectTracking == true && !aiSubjectTrackingEnabled) {
                                            onAiSubjectTrackingToggle()
                                        }
                                    }
                                },
                                enabled = selectedTopOffPanPreset != null &&
                                    !state.videoRecordingState.isProcessing &&
                                    !(runningTopOffPanPreset?.gyroMode == GyroPanMode.POSITION_LOCK &&
                                        state.videoRecordingState.isRecording),
                                modifier = Modifier
                                    .size(42.dp)
                                    .background(
                                        Color.White.copy(alpha = 0.16f),
                                        CircleShape,
                                    )
                                    .border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.55f),
                                        CircleShape,
                                    ),
                            ) {
                                Icon(
                                    imageVector = if (runningTopOffPanPreset != null) {
                                        Icons.Default.Close
                                    } else {
                                        Icons.Default.PlayArrow
                                    },
                                    contentDescription = if (runningTopOffPanPreset != null) {
                                        "Stop pan preset"
                                    } else {
                                        "Run pan preset"
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }

                        if (state.videoRecordingState.isRecording) {
                            IconButton(
                                onClick = {
                                    if (state.videoRecordingState.isPaused) {
                                        viewModel.resumeVideoRecording()
                                    } else {
                                        viewModel.pauseVideoRecording()
                                    }
                                },
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(
                                        Color.White.copy(alpha = 0.16f),
                                        CircleShape,
                                    )
                                    .border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.45f),
                                        CircleShape,
                                    )
                                    .autoRotate(),
                            ) {
                                Icon(
                                    imageVector = if (state.videoRecordingState.isPaused) {
                                        Icons.Default.PlayArrow
                                    } else {
                                        AppIcons.Pause
                                    },
                                    contentDescription = if (state.videoRecordingState.isPaused) {
                                        "Resume video recording"
                                    } else {
                                        "Pause video recording"
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(23.dp),
                                )
                            }
                        }
                    }
                }

                if (showTrackingPad) {
                    if (showTopOffPanPresetControls) {
                        ZoomPanJoystick(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 24.dp),
                            onPanBy = onTrackingPadPan,
                            speedMultiplier = topOffJoystickSpeed,
                            onLongPress = { showTopOffPanPresetPicker = true },
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .offset(y = 48.dp)
                                .padding(end = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (topOffShowLatency) {
                                Text(
                                    text = "Latency ${String.format("%.1f", topOffPanLatencyMs)} ms",
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            selectedTopOffPanPreset?.let { preset ->
                                Text(
                                    text = preset.name,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (showTopOffPanPresetPicker) {
                            AlertDialog(
                                onDismissRequest = { showTopOffPanPresetPicker = false },
                                title = { Text("Select pan preset") },
                                text = {
                                    Column(
                                        modifier = Modifier.verticalScroll(rememberScrollState()),
                                    ) {
                                        availableTopOffPanPresets.forEach { preset ->
                                            TextButton(
                                                onClick = {
                                                    selectedTopOffPanPresetId = preset.id
                                                    showTopOffPanPresetPicker = false
                                                    val runningPreset = runningTopOffPanPreset
                                                    if (runningPreset != null) {
                                                        val wasAiTracking = runningPreset.aiSubjectTracking
                                                        if (wasAiTracking && !preset.aiSubjectTracking && aiSubjectTrackingEnabled) {
                                                            onAiSubjectTrackingToggle()
                                                        } else if (!wasAiTracking && preset.aiSubjectTracking && !aiSubjectTrackingEnabled) {
                                                            onAiSubjectTrackingToggle()
                                                        }
                                                        runningTopOffPanPreset = preset
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalAlignment = Alignment.Start,
                                                ) {
                                                    Text(
                                                        text = if (preset.id == selectedTopOffPanPresetId) {
                                                            "✓ ${preset.name}"
                                                        } else {
                                                            preset.name
                                                        },
                                                    )
                                                    Text(
                                                        text = when {
                                                            preset.aiSubjectTracking -> "Tap a subject or object to lock visual tracking"
                                                            preset.gyroMode != null -> "Gyroscope · live orientation correction"
                                                            else -> "${preset.points.size} points · ${preset.segmentDurationMs} ms per segment"
                                                        },
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showTopOffPanPresetPicker = false }) {
                                        Text("Done")
                                    }
                                },
                            )
                        }
                    } else {
                        ZoomPanJoystick(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 24.dp),
                            onPanBy = onTrackingPadPan,
                        )
                    }
                }

            }

            Spacer(modifier = Modifier.height(CameraControlsLayoutDefaults.ModeSwitcherSpacing))

            // Match the reference: gallery, Photo/Video selector and camera switch
            // share one horizontal row beneath the centered shutter.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CameraControlsLayoutDefaults.ModeSwitcherHeight),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = sideControlInset ?: 32.dp)
                        .onGloballyPositioned { coordinates ->
                            onGalleryThumbnailBoundsChanged(coordinates.boundsInRoot())
                        }
                        .autoRotate()
                ) {
                    GalleryThumbnail(
                        latestPhoto = latestPhoto,
                        viewModel = galleryViewModel,
                        capturedThumbnail = capturedThumbnail,
                        onCapturedThumbnailLoaded = viewModel::acknowledgeCapturedThumbnail,
                        onClick = onGalleryClick
                    )
                    key(capturedThumbnail?.captureId) {
                        GalleryProcessingOverlay(
                            pendingCount = if (
                                capturedThumbnail == null ||
                                capturedThumbnail?.bitmap != null ||
                                capturedThumbnail?.finalThumbnailLoaded == true
                            ) {
                                captureProcessingState.pendingCount
                            } else {
                                0
                            },
                            completedCount = captureProcessingState.completedCount,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }

                CaptureModeSwitcher(
                    oppoStyle = uiStyle == "OPPO",
                    modeSwitcherBackdrop = modeSwitcherBackdrop,
                    // Pro/RAW remains an internal capture option, not a visible mode.
                    shootingMode = when {
                        isCinematicMode && state.captureMode == CaptureMode.VIDEO -> CameraShootingMode.CINEMATIC
                        state.captureMode == CaptureMode.VIDEO -> CameraShootingMode.VIDEO
                        else -> CameraShootingMode.PHOTO
                    },
                    enabled = modeSwitchEnabled &&
                        !state.videoRecordingState.isRecording &&
                        !state.videoRecordingState.isProcessing,
                    onModeSelected = onCaptureModeSelected,
                    onVideoEditSwipeUp = onVideoEditSwipeUp,
                    onVideoPillBoundsChanged = onVideoPillBoundsChanged
                )

                PhysicalButton(
                    onClick = {
                        if (!state.videoRecordingState.isProcessing) {
                            onSwitchCameraClick()
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = sideControlInset ?: 32.dp)
                        .size(CameraControlsLayoutDefaults.SideButtonSize)
                        .autoRotate(),
                    shape = CircleShape,
                    backgroundColor = Color.White.copy(alpha = 0.12f)
                ) {
                    Icon(
                        imageVector = AppIcons.RestartAlt,
                        contentDescription = stringResource(R.string.switch_camera),
                        tint = Color.White.copy(
                            alpha = if (state.videoRecordingState.isProcessing) 0.35f else 1f
                        ),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}


/** Live sensor/crop scope for Position Lock, drawn above the camera preview. */
@Composable
private fun PositionLockSensorCropOverlay(
    activeArrayWidth: Int,
    activeArrayHeight: Int,
    sensorOrientationDegrees: Int,
    cropBounds: PositionLockSensorCropBounds?,
    modifier: Modifier = Modifier,
) {
    if (activeArrayWidth <= 0 || activeArrayHeight <= 0) return
    val portraitSensorAspect = if (Math.floorMod(sensorOrientationDegrees, 180) == 90) {
        minOf(activeArrayWidth, activeArrayHeight).toFloat() /
            maxOf(activeArrayWidth, activeArrayHeight).toFloat()
    } else {
        maxOf(activeArrayWidth, activeArrayHeight).toFloat() /
            minOf(activeArrayWidth, activeArrayHeight).toFloat()
    }.coerceIn(0.35f, 2.8f)

    val bounds = cropBounds ?: run {
        val fraction = 1f / POSITION_LOCK_CROP_ZOOM
        val inset = (1f - fraction) * 0.5f
        PositionLockSensorCropBounds(inset, inset, inset + fraction, inset + fraction)
    }
    val outside = bounds.isOutsideSensor
    val displayBounds = when (Math.floorMod(sensorOrientationDegrees, 360)) {
        90 -> PositionLockSensorCropBounds(
            left = 1f - bounds.bottom,
            top = bounds.left,
            right = 1f - bounds.top,
            bottom = bounds.right,
        )
        180 -> PositionLockSensorCropBounds(
            left = 1f - bounds.right,
            top = 1f - bounds.bottom,
            right = 1f - bounds.left,
            bottom = 1f - bounds.top,
        )
        270 -> PositionLockSensorCropBounds(
            left = bounds.top,
            top = 1f - bounds.right,
            right = bounds.bottom,
            bottom = 1f - bounds.left,
        )
        else -> bounds
    }

    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(9.dp))
            .padding(horizontal = 7.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "SENSOR",
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier.size(
                width = 92.dp,
                height = (76f / portraitSensorAspect + 16f).dp,
            ),
        ) {
            val sensorLeft = 8.dp.toPx()
            val sensorTop = 8.dp.toPx()
            val sensorWidth = size.width - sensorLeft * 2f
            val sensorHeight = size.height - sensorTop * 2f
            val sensorRight = sensorLeft + sensorWidth
            val sensorBottom = sensorTop + sensorHeight

            // Full active-array outline.
            drawRect(
                color = Color.White.copy(alpha = 0.88f),
                topLeft = Offset(sensorLeft, sensorTop),
                size = ComposeSize(sensorWidth, sensorHeight),
                style = Stroke(width = 1.4.dp.toPx()),
            )

            // MGC's current crop window is allowed to extend beyond the sensor outline;
            // the red stroke makes an unsafe/out-of-sensor crop immediately visible.
            val cropLeft = sensorLeft + displayBounds.left * sensorWidth
            val cropTop = sensorTop + displayBounds.top * sensorHeight
            val cropRight = sensorLeft + displayBounds.right * sensorWidth
            val cropBottom = sensorTop + displayBounds.bottom * sensorHeight
            drawRect(
                color = if (outside) Color(0xFFFF5148) else Color(0xFF36E0C0),
                topLeft = Offset(cropLeft, cropTop),
                size = ComposeSize(
                    (cropRight - cropLeft).coerceAtLeast(0.5f),
                    (cropBottom - cropTop).coerceAtLeast(0.5f),
                ),
                style = Stroke(width = 1.8.dp.toPx()),
            )

            // Position Lock anchor: exact center of the complete sensor box.
            val center = Offset(
                x = (sensorLeft + sensorRight) * 0.5f,
                y = (sensorTop + sensorBottom) * 0.5f,
            )
            val markerColor = Color(0xFFFFD45A)
            drawCircle(color = Color.Black.copy(alpha = 0.9f), radius = 4.dp.toPx(), center = center)
            drawCircle(color = markerColor, radius = 2.4.dp.toPx(), center = center)
            drawLine(
                color = markerColor,
                start = Offset(center.x - 6.dp.toPx(), center.y),
                end = Offset(center.x + 6.dp.toPx(), center.y),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = markerColor,
                start = Offset(center.x, center.y - 6.dp.toPx()),
                end = Offset(center.x, center.y + 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = if (outside) "CROP OUTSIDE" else "POSITION LOCK",
            color = if (outside) Color(0xFFFF6A60) else Color.White.copy(alpha = 0.88f),
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Keeps render progress independent of the shutter and the optional photo fly-in animation. */
@Composable
private fun GalleryProcessingOverlay(
    pendingCount: Int,
    completedCount: Long,
    modifier: Modifier = Modifier
) {
    val completionAlpha = remember { Animatable(0f) }
    var lastAcknowledgedCompletion by remember { mutableLongStateOf(completedCount) }
    val thumbnailShape = CircleShape

    LaunchedEffect(pendingCount, completedCount) {
        if (pendingCount > 0) {
            completionAlpha.snapTo(0f)
        } else if (completedCount != lastAcknowledgedCompletion) {
            lastAcknowledgedCompletion = completedCount
            // A neutral highlight acknowledges completion without implying success on failure.
            completionAlpha.snapTo(0f)
            completionAlpha.animateTo(0.75f, tween(durationMillis = 120))
            completionAlpha.animateTo(0f, tween(durationMillis = 700))
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = pendingCount > 0,
            enter = fadeIn(tween(durationMillis = 180)),
            exit = fadeOut(tween(durationMillis = 220)),
            modifier = Modifier.matchParentSize()
        ) {
            // Keep the photo visible beneath a soft diagonal reflection. The transition is
            // disposed after fade-out, so an idle thumbnail does not keep requesting frames.
            val transition = rememberInfiniteTransition(label = "thumbnailProcessing")
            val sweep = transition.animateFloat(
                initialValue = -1f,
                targetValue = 2f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1800, delayMillis = 200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "thumbnailLightSweep"
            )
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(thumbnailShape)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), thumbnailShape)
            ) {
                drawRect(Color.Black.copy(alpha = 0.08f))
                val centerX = size.width * sweep.value
                val bandWidth = size.width * 0.65f
                drawRect(
                    brush = Brush.linearGradient(
                        0f to Color.Transparent,
                        0.3f to Color.White.copy(alpha = 0.03f),
                        0.5f to Color.White.copy(alpha = 0.24f),
                        0.7f to Color.White.copy(alpha = 0.03f),
                        1f to Color.Transparent,
                        start = Offset(centerX - bandWidth, 0f),
                        end = Offset(centerX + bandWidth, size.height * 0.7f)
                    )
                )
            }
        }
        if (completionAlpha.value > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(thumbnailShape)
                    .background(Color.White.copy(alpha = completionAlpha.value * 0.08f))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = completionAlpha.value),
                        shape = thumbnailShape
                    )
            )
        }
    }
}


/**
 * 拍照按钮
 */
@Composable
fun CaptureButton(
    captureMode: CaptureMode,
    isProfessionalMode: Boolean,
    isCapturing: Boolean,
    photoCaptureProgress: PhotoCaptureProgress?,
    isBurstCapturing: Boolean,
    isVideoRecording: Boolean,
    isVideoProcessing: Boolean,
    isPaused: Boolean,
    allowLongPress: Boolean,
    multipleExposureEnabled: Boolean,
    multipleExposureProgress: Float,
    customStyle: CaptureButtonStyle,
    customColor: Int,
    customImagePath: String?,
    onTap: () -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progressColor = AccentColor
    val showMultipleExposureProgress = captureMode == CaptureMode.PHOTO && multipleExposureEnabled
    val showCaptureProgress = captureMode == CaptureMode.PHOTO && isCapturing
    val showVideoProcessingProgress = captureMode == CaptureMode.VIDEO && isVideoProcessing
    val showActivityProgress = showCaptureProgress || showVideoProcessingProgress
    val progressRingCount = (if (showMultipleExposureProgress) 1 else 0) +
        (if (showActivityProgress) 1 else 0)
    val infiniteTransition = rememberInfiniteTransition(label = "infinite transition")
    var isPressed by remember { mutableStateOf(false) }
    val customImage = remember(customImagePath) {
        customImagePath
            ?.let(::File)
            ?.takeIf(File::isFile)
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed || isCapturing || isVideoRecording || isVideoProcessing) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.5f),
        label = "captureScale"
    )

    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "videoPulse"
    )

    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1500)),
        label = "captureProgressRotation"
    )

    val captureProgress = rememberPhotoCaptureProgress(
        photoCaptureProgress.takeIf { isCapturing && captureMode == CaptureMode.PHOTO }
    )

    val currentDisabled by rememberUpdatedState(
        isCapturing ||
            isVideoProcessing ||
            (captureMode == CaptureMode.VIDEO && isVideoRecording)
    )

    PhysicalButton(
        modifier = modifier
            .size(CameraControlsLayoutDefaults.CaptureButtonSize)
            .scale(scale)
            .pointerInput(allowLongPress) {
                var isLongPressStarted = false
                detectTapGestures(
                    onTap = {
                        if (!isCapturing && !isVideoProcessing) {
                            onTap()
                        }
                    },
                    onLongPress = if (allowLongPress) {
                        {
                            if (!currentDisabled) {
                                isLongPressStarted = true
                                onLongPressStart()
                            }
                        }
                    } else null,
                    onPress = {
                        isPressed = true
                        isLongPressStarted = false
                        try {
                            tryAwaitRelease()
                        } finally {
                            isPressed = false
                            if (isLongPressStarted) {
                                onLongPressEnd()
                            }
                        }
                    }
                )
            },
        shape = CircleShape,
        backgroundColor = Color(0xFF2D2D2D),
        contentAlignment = Alignment.Center
    ) {
        val ringColor = when {
            captureMode == CaptureMode.VIDEO && isVideoProcessing ->
                Color.White.copy(alpha = 0.5f)
            captureMode == CaptureMode.VIDEO && isVideoRecording -> {
                if (isPaused) Color.White.copy(alpha = 0.8f)
                else Color.Red.copy(alpha = pulseAlpha)
            }
            else -> Color(0xFF505050)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = if (captureMode == CaptureMode.VIDEO) 2.dp else 1.dp,
                    color = ringColor,
                    shape = CircleShape
                )
        )

        // Center shutter surface
        val centerPadding by animateDpAsState(
            targetValue = when {
                captureMode == CaptureMode.VIDEO && isVideoRecording -> 19.dp
                progressRingCount > 0 -> CaptureProgressRingDefaults.contentPadding(progressRingCount)
                else -> 3.dp
            },
            animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow),
            label = "centerPadding"
        )
        val centerCorner by animateDpAsState(
            targetValue = if (captureMode == CaptureMode.VIDEO && isVideoRecording) 8.dp else 36.dp,
            label = "centerCorner"
        )
        val defaultCenterBackground = when {
            captureMode == CaptureMode.VIDEO -> {
                // Flat saturated red video shutter, matching the reference capture button.
                Modifier.background(Color(0xFFFF3038))
            }
            isProfessionalMode -> Modifier.background(AccentColor)
            else -> {
                Modifier.background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White,
                            Color(0xFFD7D7D7)
                        )
                    )
                )
            }
        }
        val useCustomAppearance = captureMode != CaptureMode.VIDEO
        val centerBackgroundModifier = when {
            useCustomAppearance && customStyle == CaptureButtonStyle.COLOR ->
                Modifier.background(Color(customColor))
            else -> defaultCenterBackground
        }

        Box(
            modifier = Modifier
                .padding(centerPadding)
                .fillMaxSize()
                .clip(RoundedCornerShape(centerCorner))
                .then(centerBackgroundModifier)
        ) {
            if (
                useCustomAppearance &&
                customStyle == CaptureButtonStyle.IMAGE &&
                customImage != null
            ) {
                AsyncImage(
                    model = customImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .autoRotate(matchParentSize = true)
                )
            }
        }
        if (showMultipleExposureProgress) {
            CaptureProgressRing(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * multipleExposureProgress.coerceIn(0f, 1f)
            )
        }
        if (showActivityProgress) {
            val isIndeterminate = isBurstCapturing || showVideoProcessingProgress
            CaptureProgressRing(
                color = progressColor,
                startAngle = if (isIndeterminate) rotation - 90f else -90f,
                sweepAngle = if (isIndeterminate) 90f else 360f * captureProgress.value,
                inset = CaptureProgressRingDefaults.OuterInset +
                    if (showMultipleExposureProgress) CaptureProgressRingDefaults.RingSpacing else 0.dp,
                modifier = if (isIndeterminate) Modifier.progressSemantics()
                    else Modifier.progressSemantics(captureProgress.value)
            )
        }
    }
}

@Composable
private fun rememberPhotoCaptureProgress(progress: PhotoCaptureProgress?): State<Float> {
    val fraction = remember(progress) {
        mutableFloatStateOf(progress?.fractionAt(SystemClock.elapsedRealtimeNanos()) ?: 0f)
    }
    LaunchedEffect(progress) {
        if (progress == null) return@LaunchedEffect
        while (isActive && fraction.floatValue < 1f) {
            withFrameNanos {
                fraction.floatValue = progress.fractionAt(SystemClock.elapsedRealtimeNanos())
            }
        }
    }
    return fraction
}

@Composable
private fun CaptureModeSwitcher(
    oppoStyle: Boolean,
    modeSwitcherBackdrop: PrismalBackdrop,
    shootingMode: CameraShootingMode,
    enabled: Boolean,
    onModeSelected: (CameraShootingMode) -> Unit,
    onVideoEditSwipeUp: () -> Unit,
    onVideoPillBoundsChanged: (Rect) -> Unit
) {
    val selectedIndex = when (shootingMode) {
        CameraShootingMode.CINEMATIC -> 0
        CameraShootingMode.VIDEO -> 1
        CameraShootingMode.PROFESSIONAL,
        CameraShootingMode.PHOTO -> 2
    }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val pillWidth = 85.5.dp
    val verticalDragOffset = remember { Animatable(0f) }
    // Pointer gesture scopes are restricted coroutine scopes. Run Animatable
    // mutations from the composable scope instead of suspending inside the gesture.
    val dragAnimationScope = rememberCoroutineScope()

    // Center the selected liquid-glass droplet while keeping one neighbouring mode
    // partially visible at each side, matching the compact camera selector layout.
    LaunchedEffect(selectedIndex, scrollState.maxValue) {
        val targetScroll = with(density) { (pillWidth * selectedIndex).roundToPx() }
        scrollState.animateScrollTo(targetScroll.coerceIn(0, scrollState.maxValue))
    }

    val outerDragGesture = Modifier.pointerInput(enabled, shootingMode) {
        if (!enabled) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                        .changes
                        .forEach { it.consume() }
                }
            }
        }

        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            var lastPosition = down.position
            var totalDrag = Offset.Zero
            var ownsVerticalDrag = false
            var latestDragOffset = 0f

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break

                val delta = change.position - lastPosition
                totalDrag += delta
                lastPosition = change.position

                if (!ownsVerticalDrag &&
                    abs(totalDrag.y) > viewConfiguration.touchSlop &&
                    abs(totalDrag.y) > abs(totalDrag.x) * 1.15f
                ) {
                    // Keep the existing Video upward-swipe shortcut for the edit panel.
                    // Other vertical pulls elastically move the whole compact pill.
                    ownsVerticalDrag = !(shootingMode == CameraShootingMode.VIDEO && totalDrag.y < 0f)
                }

                if (ownsVerticalDrag) {
                    change.consume()
                    val maxPullPx = with(density) { 44.dp.toPx() }
                    val resisted = maxPullPx *
                        (1f - kotlin.math.exp(-abs(totalDrag.y) / maxPullPx))
                    latestDragOffset = kotlin.math.sign(totalDrag.y) * resisted
                    dragAnimationScope.launch {
                        verticalDragOffset.snapTo(latestDragOffset)
                    }
                }
            }

            if (ownsVerticalDrag) {
                val releaseOffset = latestDragOffset
                dragAnimationScope.launch {
                    // Apply the final pointer position, then spring the pill back
                    // to its fixed center position.
                    verticalDragOffset.snapTo(releaseOffset)
                    verticalDragOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.42f, stiffness = 430f),
                    )
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .width(pillWidth * 2)
            .height(CameraControlsLayoutDefaults.ModeSwitcherHeight)
            .graphicsLayer { translationY = verticalDragOffset.value }
            .clip(if (oppoStyle) RoundedCornerShape(18.dp) else CircleShape)
            .background(
                if (oppoStyle) Color(0xFF202020)
                else Color(0xFF787880).copy(alpha = 0.36f)
            )
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                val segmentWidth = bounds.width * 0.5f
                val videoCenterX = bounds.left + bounds.width * 0.5f +
                    (1 - selectedIndex) * segmentWidth
                onVideoPillBoundsChanged(
                    Rect(
                        videoCenterX - segmentWidth * 0.5f,
                        bounds.top,
                        videoCenterX + segmentWidth * 0.5f,
                        bounds.bottom,
                    )
                )
            }
            .then(outerDragGesture)
            .videoPillSwipeUpGesture(
                videoSelected = shootingMode == CameraShootingMode.VIDEO,
                enabled = enabled,
                onSwipeUp = onVideoEditSwipeUp,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(scrollState),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Two half-segment gutters let the currently selected mode stay centered
            // while preserving the cropped-neighbour preview at both ends.
            Box(
                modifier = Modifier
                    .width(pillWidth * 4)
                    .height(CameraControlsLayoutDefaults.ModeSwitcherHeight),
                contentAlignment = Alignment.Center,
            ) {
                PrismalSegmentedControl(
                    labels = listOf(
                        "CINEMATIC",
                        stringResource(R.string.capture_mode_video).uppercase(),
                        stringResource(R.string.capture_mode_photo).uppercase(),
                    ),
                    selectedIndex = selectedIndex,
                    onSelected = { index ->
                        if (enabled) {
                            onModeSelected(
                                when (index) {
                                    0 -> CameraShootingMode.CINEMATIC
                                    1 -> CameraShootingMode.VIDEO
                                    else -> CameraShootingMode.PHOTO
                                }
                            )
                        }
                    },
                    backdrop = modeSwitcherBackdrop,
                    modifier = Modifier
                        .width(pillWidth * 3)
                        .height(CameraControlsLayoutDefaults.ModeSwitcherHeight),
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                    ),
                    textColor = Color.White,
                    trackColor = Color.Transparent,
                    thumbColor = if (oppoStyle) {
                        Color(0xFF303030).copy(alpha = 0.42f)
                    } else {
                        Color.White.copy(alpha = 0.28f)
                    },
                    height = CameraControlsLayoutDefaults.ModeSwitcherHeight,
                    hapticFeedback = enabled,
                )
            }
        }
    }
}

/**
 * Opens the video edit window only for an upward swipe that starts on the selected
 * Video segment. Vertical motion is consumed only after the upward threshold is crossed,
 * so ordinary taps and horizontal segment dragging keep their native behavior.
 */
private fun Modifier.videoPillSwipeUpGesture(
    videoSelected: Boolean,
    enabled: Boolean,
    onSwipeUp: () -> Unit
): Modifier = composed {
    // The callback is recreated by the parent composable. Keep the pointer-input
    // coroutine alive during recomposition and always invoke the latest callback.
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)

    pointerInput(videoSelected, enabled) {
        if (!videoSelected || !enabled) return@pointerInput

        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial
            )

            // This gesture is attached only to the Video pill, so the complete
            // pill width is eligible; Cinematic and Photo remain unaffected.
            var triggered = false
            while (true) {
                // Observe after child handlers so the segmented control cannot hide
                // movement from this parent-level swipe detector.
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val drag = change.position - down.position
                val upwardDistance = -drag.y
                val isUpwardSwipe = upwardDistance > viewConfiguration.touchSlop * 1.5f &&
                    upwardDistance > abs(drag.x) * 1.1f

                if (!triggered && isUpwardSwipe) {
                    triggered = true
                    change.consume()
                    currentOnSwipeUp()
                } else if (triggered) {
                    change.consume()
                }

                if (!change.pressed) break
            }
        }
    }
}
@Composable
private fun ModeSwitcherItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContentColor: Color = Color.Black
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = when {
                selected -> selectedContentColor.copy(alpha = 0.88f)
                enabled -> Color.White.copy(alpha = 0.82f)
                else -> Color.White.copy(alpha = 0.3f)
            },
            fontSize = 14.sp,
            lineHeight = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private fun cycleVideoResolution(state: CameraState): VideoResolutionPreset? {
    return nextOption(state.videoConfig.resolution, state.videoCapabilities.availableResolutions)
}

private fun cycleVideoFps(state: CameraState): VideoFpsPreset? {
    return nextOption(state.videoConfig.fps, state.videoCapabilities.availableFps)
}

private fun cycleVideoAspectRatio(state: CameraState): VideoAspectRatio? {
    return nextOption(state.videoConfig.aspectRatio, state.videoCapabilities.availableAspectRatios)
}

private fun cycleVideoLogProfile(state: CameraState): VideoLogProfile? {
    return nextOption(state.videoConfig.logProfile, state.videoCapabilities.availableLogProfiles)
}

private fun <T> nextOption(current: T, options: List<T>): T? {
    if (options.isEmpty()) return null
    val currentIndex = options.indexOf(current)
    return if (currentIndex == -1) {
        options.firstOrNull()
    } else {
        options[(currentIndex + 1) % options.size]
    }
}


fun Modifier.autoRotate(
    dx: Dp = 0.dp,
    dy: Dp = 0.dp,
    matchParentSize: Boolean = false
): Modifier = composed {
    val targetDegrees =
        if (OrientationObserver.rotationDegrees != 0f) OrientationObserver.rotationDegrees - 180 else 0f

    val animatedDegrees by animateFloatAsState(
        targetValue = targetDegrees,
        animationSpec = tween(durationMillis = 300),
        label = "rotationAnimation"
    )

    layout { measurable, constraints ->
        val rad = Math.toRadians(animatedDegrees.toDouble())
        val cos = abs(cos(rad))
        val sin = abs(sin(rad))

        // 核心优化：匹配父布局大小时，如果旋转接近 90 度，交换约束，
        // 从而让子组件（如 AsyncImage）按旋转后的方向进行测量，实现“铺满”效果。
        val modifiedConstraints = if (matchParentSize && sin > 0.5f) {
            Constraints(
                minWidth = constraints.minHeight,
                maxWidth = constraints.maxHeight,
                minHeight = constraints.minWidth,
                maxHeight = constraints.maxWidth
            )
        } else {
            constraints
        }

        val placeable = measurable.measure(modifiedConstraints)
        val width = placeable.width
        val height = placeable.height

        if (matchParentSize) {
            val visualWidth = width * cos + height * sin
            val visualHeight = width * sin + height * cos

            val containerWidth = constraints.maxWidth.toFloat()
            val containerHeight = constraints.maxHeight.toFloat()

            // 计算缩放：确保即使在动画中，内容也能刚好填满或不超出边界
            val scale = min(
                if (visualWidth > 0) containerWidth / visualWidth else 1.0,
                if (visualHeight > 0) containerHeight / visualHeight else 1.0
            ).toFloat().coerceAtMost(1.0f)

            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeRelativeWithLayer(
                    (constraints.maxWidth - width) / 2,
                    (constraints.maxHeight - height) / 2
                ) {
                    rotationZ = animatedDegrees
                    scaleX = scale
                    scaleY = scale
                }
            }
        } else {
            val newWidth = (placeable.width * cos + placeable.height * sin).toInt()
            val newHeight = (placeable.width * sin + placeable.height * cos).toInt()

            val nDx = dx.toPx() * sin
            val nDy = dy.toPx() * sin

            layout(newWidth, newHeight) {
                placeable.placeRelativeWithLayer(
                    x = (newWidth - placeable.width) / 2 + nDx.toInt(),
                    y = (newHeight - placeable.height) / 2 + nDy.toInt()
                ) {
                    rotationZ = animatedDegrees
                }
            }
        }
    }
}

@Composable
private fun CornerOverlay(
    modifier: Modifier = Modifier,
    radius: Dp,
    color: Color = Color.Black
) {
    Canvas(modifier = modifier) {
        val frame = Path().apply {
            addRect(Rect(0f, 0f, size.width, size.height))
        }
        val roundedContent = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                    cornerRadius = CornerRadius(radius.toPx(), radius.toPx())
                )
            )
        }
        frame.op(frame, roundedContent, PathOperation.Difference)
        drawPath(frame, color)
    }
}


private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}


/**
 * Keeps the concurrent front-camera preview proportional inside any dual-capture layout.
 *
 * TextureView stretches its producer buffer to the view bounds by default. This matrix first
 * compensates for that buffer-to-view scaling, then applies the front sensor orientation, and
 * finally center-crops uniformly to the target bounds. A producer transform that already swaps
 * the texture axes is respected to avoid applying the sensor quarter-turn twice.
 */
private fun TextureView.updateDualCaptureTextureTransform(
    streamSize: Size?,
    sensorOrientationDegrees: Int,
) {
    val input = streamSize ?: return
    val viewWidth = width
    val viewHeight = height
    if (input.width <= 0 || input.height <= 0 || viewWidth <= 0 || viewHeight <= 0) return
    val producer = surfaceTexture ?: return
    val producerMatrix = FloatArray(16)
    runCatching { producer.getTransformMatrix(producerMatrix) }.getOrElse { return }

    // TextureView already presents the camera's sensor-oriented image. Use the producer
    // matrix when it exposes the quarter-turn; otherwise use SENSOR_ORIENTATION to select
    // the displayed width/height. Do not rotate the TextureView a second time.
    val producerAxesSwapped =
        kotlin.math.abs(producerMatrix[1]) > kotlin.math.abs(producerMatrix[0]) &&
            kotlin.math.abs(producerMatrix[4]) > kotlin.math.abs(producerMatrix[5])
    val sensorAxesSwapped = sensorOrientationDegrees % 180 != 0
    val displayedWidth = if (producerAxesSwapped || sensorAxesSwapped) input.height else input.width
    val displayedHeight = if (producerAxesSwapped || sensorAxesSwapped) input.width else input.height

    // TextureView fills its bounds by default, so compensate for that non-uniform scaling
    // before applying a single uniform center-crop scale.
    val scale = maxOf(
        viewWidth.toFloat() / displayedWidth.coerceAtLeast(1),
        viewHeight.toFloat() / displayedHeight.coerceAtLeast(1),
    )
    val scaleX = scale * displayedWidth / viewWidth.toFloat()
    val scaleY = scale * displayedHeight / viewHeight.toFloat()
    val transform = Matrix().apply {
        setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    }
    setTransform(transform)
}


@Composable
private fun AiSubjectTrackingOverlay(
    enabled: Boolean,
    target: com.hinnka.mycamera.preview.PreviewEyeFocusProcessor.EyeTarget?,
) {
    if (enabled && target != null) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val left = target.faceLeft.coerceIn(0f, 1f) * size.width
            val top = target.faceTop.coerceIn(0f, 1f) * size.height
            val right = target.faceRight.coerceIn(0f, 1f) * size.width
            val bottom = target.faceBottom.coerceIn(0f, 1f) * size.height
            if (right > left && bottom > top) {
                drawRoundRect(
                    color = Color(0xFF55E69B),
                    topLeft = Offset(left, top),
                    size = ComposeSize(right - left, bottom - top),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    style = Stroke(width = 2.5.dp.toPx()),
                )
                drawCircle(
                    color = Color(0xFF55E69B),
                    radius = 3.dp.toPx(),
                    center = Offset((left + right) * 0.5f, (top + bottom) * 0.5f),
                )
            }
        }
    }
}

@Composable
private fun AiTrackingPersonIcon() {
    Canvas(modifier = Modifier.size(25.dp)) {
        val stroke = 2.dp.toPx()
        val inset = 1.5.dp.toPx()
        val corner = 5.dp.toPx()
        val right = size.width - inset
        val bottom = size.height - inset

        // Four corner brackets around a person silhouette.
        drawLine(Color.White, Offset(inset, inset + corner), Offset(inset, inset), stroke)
        drawLine(Color.White, Offset(inset, inset), Offset(inset + corner, inset), stroke)
        drawLine(Color.White, Offset(right - corner, inset), Offset(right, inset), stroke)
        drawLine(Color.White, Offset(right, inset), Offset(right, inset + corner), stroke)
        drawLine(Color.White, Offset(inset, bottom - corner), Offset(inset, bottom), stroke)
        drawLine(Color.White, Offset(inset, bottom), Offset(inset + corner, bottom), stroke)
        drawLine(Color.White, Offset(right - corner, bottom), Offset(right, bottom), stroke)
        drawLine(Color.White, Offset(right, bottom), Offset(right, bottom - corner), stroke)

        val centerX = size.width / 2f
        drawCircle(
            color = Color.White,
            radius = 3.dp.toPx(),
            center = Offset(centerX, size.height * 0.36f),
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(centerX - 7.dp.toPx(), size.height * 0.53f),
            size = ComposeSize(14.dp.toPx(), 7.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = Stroke(width = stroke),
        )
    }
}
