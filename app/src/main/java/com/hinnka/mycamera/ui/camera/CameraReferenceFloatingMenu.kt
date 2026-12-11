package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hinnka.mycamera.R
import com.hinnka.mycamera.camera.AspectRatio
import com.hinnka.mycamera.ui.icons.AppIcons
import com.hinnka.mycamera.video.CaptureMode
import com.hinnka.mycamera.video.VideoStabilizationMode
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val ReferencePanelBrush = Brush.verticalGradient(
    listOf(Color(0xCC333336), Color(0xBF26262A))
)
private val ReferenceButtonColor = Color(0xF238383B)
private val ReferenceRim = Color.White.copy(alpha = 0.20f)
private val ReferenceYellow = Color(0xFFFFD60A)
private val ReferenceSheetEnter = spring<IntOffset>(
    dampingRatio = 0.80f,
    stiffness = Spring.StiffnessMediumLow
)
private val ReferenceSheetExit = spring<IntOffset>(
    dampingRatio = 0.95f,
    stiffness = Spring.StiffnessMedium
)

private enum class ReferenceMenuPage {
    FLASH, TIMER, EXPOSURE, ASPECT, STYLES, FILTER, CONFIG, ACTION
}

private data class ReferenceMenuItem(
    val label: String,
    val active: Boolean,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
    val icon: @Composable (Color) -> Unit
)

@Composable
internal fun CameraReferenceFloatingMenu(
    visible: Boolean,
    captureMode: CaptureMode,
    aspectRatio: AspectRatio,
    topSheetAspectRatios: List<AspectRatio>,
    onAspectRatioChange: (AspectRatio) -> Unit,
    photoFlashMode: Int,
    onPhotoFlashModeChange: (Int) -> Unit,
    useLivePhoto: Boolean,
    onLivePhotoToggle: () -> Unit,
    timerSeconds: Int,
    onTimerSelect: (Int) -> Unit,
    exposureCompensation: Int,
    exposureCompensationRange: IntRange,
    exposureCompensationStep: Float,
    onExposureCompensationChange: (Int) -> Unit,
    onPhotoFilterClick: () -> Unit,
    onStylesClick: () -> Unit,
    useRaw: Boolean,
    isRawSupported: Boolean,
    onRawToggle: () -> Unit,
    ultraHdrEnabled: Boolean,
    onUltraHdrToggle: (Boolean) -> Unit,
    useJpgMax: Boolean,
    onJpgMaxToggle: (Boolean) -> Unit,
    useMultipleExposure: Boolean,
    onMultipleExposureToggle: (Boolean) -> Unit,
    photoPreviewStabilizationEnabled: Boolean,
    photoPreviewStabilizationAvailable: Boolean,
    onPhotoPreviewStabilizationChange: (Boolean) -> Unit,
    videoTorchEnabled: Boolean,
    onVideoTorchToggle: () -> Unit,
    videoHdrEnabled: Boolean,
    onVideoHdrToggle: () -> Unit,
    videoStabilizationMode: VideoStabilizationMode,
    videoActionModeAvailable: Boolean,
    onVideoStabilizationModeChange: (VideoStabilizationMode) -> Unit,
    spatialVideoEnabled: Boolean,
    onVideoSpatialVideoClick: () -> Unit,
    onVideoDualCaptureClick: () -> Unit,
    onVideoEditClick: () -> Unit,
    gridEnabled: Boolean,
    onGridToggle: () -> Unit,
    onMoreSettingsClick: () -> Unit,
    onDismiss: () -> Unit,
    onGlassBoundsChanged: (androidx.compose.ui.geometry.Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableStateOf<ReferenceMenuPage?>(null) }

    androidx.compose.runtime.LaunchedEffect(visible, captureMode) {
        if (!visible) {
            page = null
            onGlassBoundsChanged(null)
        } else {
            page = null
        }
    }

    androidx.activity.compose.BackHandler(enabled = visible && page != null) {
        page = null
    }

    val isPhoto = captureMode == CaptureMode.PHOTO

    val items = if (isPhoto) {
        listOf(
            ReferenceMenuItem("FLASH", photoFlashMode != 0, onClick = { page = ReferenceMenuPage.FLASH }) {
                ReferenceFlashGlyph(it, Modifier.size(28.dp), photoFlashMode == 0)
            },
            ReferenceMenuItem("LIVE", useLivePhoto, onClick = onLivePhotoToggle) {
                ReferenceLiveGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("TIMER", timerSeconds > 0, onClick = { page = ReferenceMenuPage.TIMER }) {
                ReferenceTimerGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("EXPOSURE", exposureCompensation != 0, onClick = { page = ReferenceMenuPage.EXPOSURE }) {
                ReferenceExposureGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("STYLES", false, onClick = { page = ReferenceMenuPage.STYLES }) {
                ReferenceStylesGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("FILTER", false, onClick = { page = ReferenceMenuPage.FILTER }) {
                ReferenceFilterGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("ASPECT", false, onClick = { page = ReferenceMenuPage.ASPECT }) {
                ReferenceAspectGlyph(it, aspectRatio.getDisplayName(), Modifier.size(28.dp))
            },
            ReferenceMenuItem(
                "CONFIG",
                useRaw || ultraHdrEnabled || useJpgMax || useMultipleExposure,
                onClick = { page = ReferenceMenuPage.CONFIG }
            ) {
                ReferenceConfigGlyph(it, Modifier.size(28.dp))
            },
            // This project does not expose an actual Night extension. Keep
            // the reference tile present but honestly disabled.
            ReferenceMenuItem("NIGHT MODE", false, enabled = false, onClick = {}) {
                ReferenceMoonGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("PENGATURAN", false, onClick = onMoreSettingsClick) {
                ReferenceGearGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("GRID", gridEnabled, onClick = onGridToggle) {
                ReferenceGridGlyph(it, Modifier.size(28.dp))
            }
        )
    } else {
        listOf(
            ReferenceMenuItem("FLASH", videoTorchEnabled, onClick = onVideoTorchToggle) {
                ReferenceFlashGlyph(it, Modifier.size(28.dp), !videoTorchEnabled)
            },
            ReferenceMenuItem("EXPOSURE", exposureCompensation != 0, onClick = { page = ReferenceMenuPage.EXPOSURE }) {
                ReferenceExposureGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem(
                "ACTION",
                videoStabilizationMode == VideoStabilizationMode.ENHANCED,
                enabled = videoActionModeAvailable,
                onClick = { page = ReferenceMenuPage.ACTION }
            ) {
                ReferenceRunnerGlyph(
                    it,
                    Modifier.size(28.dp),
                    off = videoStabilizationMode != VideoStabilizationMode.ENHANCED
                )
            },
            ReferenceMenuItem("PENGATURAN", false, onClick = onMoreSettingsClick) {
                ReferenceGearGlyph(it, Modifier.size(28.dp))
            },
            ReferenceMenuItem("GRID", gridEnabled, onClick = onGridToggle) {
                ReferenceGridGlyph(it, Modifier.size(28.dp))
            }
        )
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = slideInVertically(
            animationSpec = ReferenceSheetEnter,
            initialOffsetY = { it }
        ) + fadeIn(),
        exit = slideOutVertically(
            animationSpec = ReferenceSheetExit,
            targetOffsetY = { it }
        ) + fadeOut()
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(34.dp))
                    .onGloballyPositioned { onGlassBoundsChanged(it.boundsInRoot()) }
                    .background(ReferencePanelBrush)
                    .border(1.dp, ReferenceRim, RoundedCornerShape(34.dp))
                    .pointerInput(visible) {
                        var dragTotal = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onDragEnd = { dragTotal = 0f },
                            onDragCancel = { dragTotal = 0f }
                        ) { _, dragAmount ->
                            dragTotal += dragAmount
                            if (dragTotal > 90f) {
                                dragTotal = 0f
                                onDismiss()
                            }
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
                    .padding(vertical = 14.dp)
            ) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        (slideInVertically(
                            animationSpec = ReferenceSheetEnter,
                            initialOffsetY = { it / 3 }
                        ) + fadeIn()) togetherWith
                            (fadeOut(tween(120)) + slideOutVertically(
                                animationSpec = ReferenceSheetExit,
                                targetOffsetY = { it / 3 }
                            ))
                    },
                    label = "cameraReferenceFloatingWindow"
                ) { targetPage ->
                    if (targetPage == null) {
                        Column(Modifier.padding(bottom = 10.dp)) {
                            items.chunked(3).forEach { rowItems ->
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    rowItems.forEach { item ->
                                        ReferenceControlButton(item)
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(Modifier.width(86.dp))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    } else {
                        ReferenceSubPanel(
                            page = targetPage,
                            captureMode = captureMode,
                            photoFlashMode = photoFlashMode,
                            onPhotoFlashModeChange = onPhotoFlashModeChange,
                            timerSeconds = timerSeconds,
                            onTimerSelect = onTimerSelect,
                            exposureCompensation = exposureCompensation,
                            exposureCompensationRange = exposureCompensationRange,
                            exposureCompensationStep = exposureCompensationStep,
                            onExposureCompensationChange = onExposureCompensationChange,
                            aspectRatio = aspectRatio,
                            topSheetAspectRatios = topSheetAspectRatios,
                            onAspectRatioChange = onAspectRatioChange,
                            useRaw = useRaw,
                            isRawSupported = isRawSupported,
                            onRawToggle = onRawToggle,
                            ultraHdrEnabled = ultraHdrEnabled,
                            onUltraHdrToggle = onUltraHdrToggle,
                            useJpgMax = useJpgMax,
                            onJpgMaxToggle = onJpgMaxToggle,
                            useMultipleExposure = useMultipleExposure,
                            onMultipleExposureToggle = onMultipleExposureToggle,
                            photoPreviewStabilizationEnabled = photoPreviewStabilizationEnabled,
                            photoPreviewStabilizationAvailable = photoPreviewStabilizationAvailable,
                            onPhotoPreviewStabilizationChange = onPhotoPreviewStabilizationChange,
                            videoHdrEnabled = videoHdrEnabled,
                            onVideoHdrToggle = onVideoHdrToggle,
                            videoStabilizationMode = videoStabilizationMode,
                            videoActionModeAvailable = videoActionModeAvailable,
                            onVideoStabilizationModeChange = onVideoStabilizationModeChange,
                            spatialVideoEnabled = spatialVideoEnabled,
                            onVideoSpatialVideoClick = onVideoSpatialVideoClick,
                            onVideoDualCaptureClick = onVideoDualCaptureClick,
                            onVideoEditClick = onVideoEditClick,
                            onPhotoFilterClick = onPhotoFilterClick,
                            onStylesClick = onStylesClick,
                            onBack = { page = null }
                        )
                    }
                }
            }
        }
    }

}

@Composable
private fun ReferenceControlButton(item: ReferenceMenuItem) {
    val alpha = if (item.enabled) 1f else 0.35f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(86.dp)
            .clickable(onClick = item.onClick)
            .padding(vertical = 4.dp)
    ) {
        Box(
            Modifier
                .size(62.dp)
                .clip(CircleShape)
                .background(if (item.enabled) ReferenceButtonColor else ReferenceButtonColor.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            item.icon(
                when {
                    !item.enabled -> Color.White.copy(alpha = 0.32f)
                    item.active -> ReferenceYellow
                    else -> Color.White
                }.copy(alpha = alpha)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.label,
            color = Color.White.copy(alpha = alpha),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ReferenceSubPanel(
    page: ReferenceMenuPage,
    captureMode: CaptureMode,
    photoFlashMode: Int,
    onPhotoFlashModeChange: (Int) -> Unit,
    timerSeconds: Int,
    onTimerSelect: (Int) -> Unit,
    exposureCompensation: Int,
    exposureCompensationRange: IntRange,
    exposureCompensationStep: Float,
    onExposureCompensationChange: (Int) -> Unit,
    aspectRatio: AspectRatio,
    topSheetAspectRatios: List<AspectRatio>,
    onAspectRatioChange: (AspectRatio) -> Unit,
    useRaw: Boolean,
    isRawSupported: Boolean,
    onRawToggle: () -> Unit,
    ultraHdrEnabled: Boolean,
    onUltraHdrToggle: (Boolean) -> Unit,
    useJpgMax: Boolean,
    onJpgMaxToggle: (Boolean) -> Unit,
    useMultipleExposure: Boolean,
    onMultipleExposureToggle: (Boolean) -> Unit,
    photoPreviewStabilizationEnabled: Boolean,
    photoPreviewStabilizationAvailable: Boolean,
    onPhotoPreviewStabilizationChange: (Boolean) -> Unit,
    videoHdrEnabled: Boolean,
    onVideoHdrToggle: () -> Unit,
    videoStabilizationMode: VideoStabilizationMode,
    videoActionModeAvailable: Boolean,
    onVideoStabilizationModeChange: (VideoStabilizationMode) -> Unit,
    spatialVideoEnabled: Boolean,
    onVideoSpatialVideoClick: () -> Unit,
    onVideoDualCaptureClick: () -> Unit,
    onVideoEditClick: () -> Unit,
    onPhotoFilterClick: () -> Unit,
    onStylesClick: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 2.dp)
    ) {
        Text(
            "‹  Control",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 13.sp,
            modifier = Modifier.clickable(onClick = onBack).padding(vertical = 2.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            page.name.replace('_', ' '),
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))

        when (page) {
            ReferenceMenuPage.FLASH -> {
                val choices = listOf(0 to "OFF", 1 to "FLASH", 2 to "TORCH")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { (value, label) ->
                        ReferenceOptionChip(label, photoFlashMode == value) { onPhotoFlashModeChange(value) }
                    }
                }
            }
            ReferenceMenuPage.TIMER -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 3, 5, 10).forEach { seconds ->
                        ReferenceOptionChip(
                            if (seconds == 0) "OFF" else "${seconds}s",
                            timerSeconds == seconds
                        ) { onTimerSelect(seconds) }
                    }
                }
            }
            ReferenceMenuPage.EXPOSURE -> {
                val lower = exposureCompensationRange.first
                val upper = exposureCompensationRange.last
                val span = (upper - lower).coerceAtLeast(1)
                val normalized = (
                    (exposureCompensation - lower).toFloat() / span * 2f - 1f
                ).coerceIn(-1f, 1f)
                if (upper == lower) {
                    Text(
                        "Exposure compensation is not supported by this camera.",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 12.sp
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            String.format(
                                java.util.Locale.US,
                                "%+.1f",
                                exposureCompensation * exposureCompensationStep
                            ),
                            color = ReferenceYellow,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        ReferenceExposureTickControl(
                            norm = normalized,
                            onNormChange = { value ->
                                val index = lower + (((value + 1f) / 2f) * span).roundToInt()
                                onExposureCompensationChange(index.coerceIn(lower, upper))
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "DRAG TO ADJUST EXPOSURE",
                            color = Color.White.copy(alpha = 0.48f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                    }
                }
            }
            ReferenceMenuPage.ASPECT -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AspectRatio.sanitizeTopSheetRatios(topSheetAspectRatios).forEach { ratio ->
                        ReferenceOptionChip(ratio.getDisplayName(), aspectRatio == ratio) {
                            onAspectRatioChange(ratio)
                        }
                    }
                }
            }
            ReferenceMenuPage.STYLES -> {
                Text(
                    "Camera styles and the processing pipeline",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                ReferenceOptionChip("OPEN STYLES", false, onStylesClick)
            }
            ReferenceMenuPage.FILTER -> {
                Text(
                    "Choose a look or filter from the camera's live filter library.",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                ReferenceOptionChip("OPEN FILTERS", false, onPhotoFilterClick)
            }
            ReferenceMenuPage.CONFIG -> {
                ReferenceToggleRow("RAW capture", useRaw, isRawSupported, onRawToggle)
                ReferenceToggleRow("Ultra HDR", ultraHdrEnabled, true) { onUltraHdrToggle(!ultraHdrEnabled) }
                ReferenceToggleRow("JPG Max", useJpgMax, true) { onJpgMaxToggle(!useJpgMax) }
                ReferenceToggleRow("Multiple exposure", useMultipleExposure, true) { onMultipleExposureToggle(!useMultipleExposure) }
                ReferenceToggleRow(
                    "Preview stabilization",
                    photoPreviewStabilizationEnabled,
                    photoPreviewStabilizationAvailable
                ) { onPhotoPreviewStabilizationChange(!photoPreviewStabilizationEnabled) }
            }
            ReferenceMenuPage.ACTION -> {
                ReferenceToggleRow(
                    "ACTION stabilization",
                    videoStabilizationMode == VideoStabilizationMode.ENHANCED,
                    videoActionModeAvailable
                ) {
                    onVideoStabilizationModeChange(
                        if (videoStabilizationMode == VideoStabilizationMode.ENHANCED) {
                            VideoStabilizationMode.OFF
                        } else {
                            VideoStabilizationMode.ENHANCED
                        }
                    )
                }
                ReferenceToggleRow("HDR video", videoHdrEnabled, true, onVideoHdrToggle)
                ReferenceToggleRow("Special Video", spatialVideoEnabled, true, onVideoSpatialVideoClick)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReferenceOptionChip("DUAL CAPTURE", false, onVideoDualCaptureClick)
                    ReferenceOptionChip("VIDEO EDIT", false, onVideoEditClick)
                }
            }
        }
    }
}

@Composable
private fun ReferenceExposureTickControl(
    norm: Float,
    onNormChange: (Float) -> Unit
) {
    val currentNorm by rememberUpdatedState(norm)
    var gestureStartNorm by remember { mutableFloatStateOf(0f) }
    var dragAcc by remember { mutableFloatStateOf(0f) }

    Canvas(
        Modifier
            .width(118.dp)
            .height(24.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        gestureStartNorm = currentNorm
                        dragAcc = 0f
                    },
                    onDragEnd = { },
                    onDragCancel = { }
                ) { change, drag ->
                    change.consume()
                    dragAcc += drag
                    onNormChange(
                        (gestureStartNorm + dragAcc / 130f).coerceIn(-1f, 1f)
                    )
                }
            }
    ) {
        val ticks = 21
        val stepX = size.width / (ticks - 1)
        val centre = (ticks - 1) / 2
        val shift = -norm * size.width / 2f
        for (i in 0 until ticks) {
            val x = i * stepX + shift
            if (x < -4f || x > size.width + 4f) continue
            val isCentre = i == centre
            val height = if (isCentre) size.height * 0.92f else size.height * 0.52f
            drawLine(
                color = Color.White.copy(alpha = if (isCentre) 0.95f else 0.5f),
                start = Offset(x, (size.height - height) / 2f),
                end = Offset(x, (size.height + height) / 2f),
                strokeWidth = if (isCentre) 2.2f else 1.4f
            )
        }
        drawLine(
            color = ReferenceYellow,
            start = Offset(size.width / 2f, 0f),
            end = Offset(size.width / 2f, size.height),
            strokeWidth = 2.4f
        )
    }
}

@Composable
private fun ReferenceOptionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .border(
                1.dp,
                if (selected) ReferenceYellow.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.15f),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) ReferenceYellow else Color.White,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun ReferenceToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = Color.White.copy(alpha = if (enabled) 0.92f else 0.35f),
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        Box(
            Modifier
                .size(width = 32.dp, height = 18.dp)
                .clip(CircleShape)
                .background(if (checked && enabled) ReferenceYellow else Color.White.copy(alpha = 0.18f)),
            contentAlignment = if (checked && enabled) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .padding(2.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (checked && enabled) Color.Black else Color.White.copy(alpha = 0.82f))
            )
        }
    }
    Spacer(Modifier.height(7.dp))
}

@Composable
private fun ReferenceFlashGlyph(color: Color, modifier: Modifier = Modifier, off: Boolean = false) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bolt = Path().apply {
            moveTo(w * 0.58f, h * 0.02f)
            lineTo(w * 0.20f, h * 0.57f)
            lineTo(w * 0.42f, h * 0.57f)
            lineTo(w * 0.32f, h * 0.98f)
            lineTo(w * 0.82f, h * 0.40f)
            lineTo(w * 0.56f, h * 0.40f)
            close()
        }
        drawPath(bolt, color, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round))
        if (off) {
            drawLine(color, Offset(w * 0.12f, h * 0.08f), Offset(w * 0.88f, h * 0.92f), 1.5.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun ReferenceExposureGlyph(color: Color, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            "±",
            color = color,
            fontSize = 26.sp,
            fontWeight = FontWeight.Light
        )
    }
}

@Composable
private fun ReferenceStylesGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.055f
        val square = w * 0.34f
        val offsets = listOf(0.10f, 0.28f, 0.46f)
        for (offset in offsets) {
            drawRoundRect(
                color,
                topLeft = Offset(w * offset, h * (0.62f - offset)),
                size = Size(square, square),
                cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
                style = Stroke(width = sw)
            )
        }
    }
}

@Composable
private fun ReferenceFilterGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val radius = w * 0.20f
        val stroke = w * 0.05f
        drawCircle(color, radius, Offset(w * 0.50f, h * 0.34f), style = Stroke(stroke))
        drawCircle(color, radius, Offset(w * 0.36f, h * 0.60f), style = Stroke(stroke))
        drawCircle(color, radius, Offset(w * 0.64f, h * 0.60f), style = Stroke(stroke))
    }
}

@Composable
private fun ReferenceLiveGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val centre = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            color,
            w * 0.40f,
            centre,
            style = Stroke(
                w * 0.05f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.09f, w * 0.07f))
            )
        )
        drawCircle(color, w * 0.22f, centre, style = Stroke(w * 0.055f))
        drawCircle(color, w * 0.06f, centre)
    }
}

@Composable
private fun ReferenceTimerGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val centre = Offset(w / 2f, h / 2f)
        val radius = w * 0.34f
        drawCircle(color, radius, centre, style = Stroke(width = w * 0.055f))
        drawLine(color, Offset(w / 2f, h * 0.06f), Offset(w / 2f, h * 0.18f), w * 0.07f)
        drawLine(color, centre, Offset(w / 2f, h * 0.30f), w * 0.06f)
        drawLine(color, centre, Offset(w * 0.68f, h * 0.60f), w * 0.06f)
    }
}

@Composable
private fun ReferenceAspectGlyph(
    color: Color,
    text: String,
    modifier: Modifier = Modifier
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val stroke = w * 0.055f
            val length = w * 0.16f
            val left = w * 0.16f
            val right = w * 0.84f
            val top = h * 0.18f
            val bottom = h * 0.82f
            drawLine(color, Offset(left, top), Offset(left + length, top), stroke)
            drawLine(color, Offset(left, top), Offset(left, top + length), stroke)
            drawLine(color, Offset(right, top), Offset(right - length, top), stroke)
            drawLine(color, Offset(right, top), Offset(right, top + length), stroke)
            drawLine(color, Offset(left, bottom), Offset(left + length, bottom), stroke)
            drawLine(color, Offset(left, bottom), Offset(left, bottom - length), stroke)
            drawLine(color, Offset(right, bottom), Offset(right - length, bottom), stroke)
            drawLine(color, Offset(right, bottom), Offset(right, bottom - length), stroke)
        }
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ReferenceConfigGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.055f
        val rows = listOf(0.26f to 0.66f, 0.50f to 0.34f, 0.74f to 0.58f)
        rows.forEach { (yFraction, knobFraction) ->
            val y = h * yFraction
            drawLine(color, Offset(w * 0.14f, y), Offset(w * 0.86f, y), stroke)
            drawCircle(
                color,
                w * 0.085f,
                Offset(w * (0.14f + 0.72f * knobFraction), y),
                style = Stroke(stroke)
            )
        }
    }
}

@Composable
private fun ReferenceMoonGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width * 0.48f, size.height * 0.5f)
        val r = size.minDimension * 0.34f
        drawCircle(color, r, c, style = Stroke(1.8.dp.toPx()))
        drawCircle(ReferenceButtonColor, r * 0.78f, Offset(c.x + r * 0.55f, c.y - r * 0.45f))
    }
}

@Composable
private fun ReferenceRunnerGlyph(
    color: Color,
    modifier: Modifier = Modifier,
    off: Boolean = false
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.06f
        drawCircle(color, w * 0.075f, Offset(w * 0.58f, h * 0.16f))
        drawLine(color, Offset(w * 0.54f, h * 0.26f), Offset(w * 0.46f, h * 0.52f), stroke)
        drawLine(color, Offset(w * 0.52f, h * 0.34f), Offset(w * 0.72f, h * 0.44f), stroke)
        drawLine(color, Offset(w * 0.52f, h * 0.34f), Offset(w * 0.36f, h * 0.50f), stroke)
        drawLine(color, Offset(w * 0.46f, h * 0.52f), Offset(w * 0.66f, h * 0.66f), stroke)
        drawLine(color, Offset(w * 0.66f, h * 0.66f), Offset(w * 0.64f, h * 0.86f), stroke)
        drawLine(color, Offset(w * 0.46f, h * 0.52f), Offset(w * 0.30f, h * 0.72f), stroke)
        drawLine(color, Offset(w * 0.30f, h * 0.72f), Offset(w * 0.16f, h * 0.70f), stroke)
        drawLine(color, Offset(w * 0.06f, h * 0.36f), Offset(w * 0.24f, h * 0.36f), stroke)
        drawLine(color, Offset(w * 0.10f, h * 0.50f), Offset(w * 0.26f, h * 0.50f), stroke)
        if (off) {
            drawLine(
                color,
                Offset(w * 0.10f, h * 0.92f),
                Offset(w * 0.90f, h * 0.08f),
                w * 0.055f
            )
        }
    }
}

@Composable
private fun ReferenceGearGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val centre = Offset(w / 2f, h / 2f)
        val stroke = w * 0.055f
        drawCircle(color, w * 0.16f, centre, style = Stroke(stroke))
        for (index in 0 until 8) {
            val angle = Math.toRadians(index * 45.0)
            val x1 = centre.x + w * 0.24f * cos(angle).toFloat()
            val y1 = centre.y + w * 0.24f * sin(angle).toFloat()
            val x2 = centre.x + w * 0.36f * cos(angle).toFloat()
            val y2 = centre.y + w * 0.36f * sin(angle).toFloat()
            drawLine(color, Offset(x1, y1), Offset(x2, y2), stroke)
        }
        drawCircle(color, w * 0.30f, centre, style = Stroke(stroke))
    }
}

@Composable
private fun ReferenceGridGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.05f
        drawRect(
            color,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.72f, h * 0.72f),
            style = Stroke(stroke)
        )
        drawLine(color, Offset(w * 0.38f, h * 0.14f), Offset(w * 0.38f, h * 0.86f), stroke)
        drawLine(color, Offset(w * 0.62f, h * 0.14f), Offset(w * 0.62f, h * 0.86f), stroke)
        drawLine(color, Offset(w * 0.14f, h * 0.38f), Offset(w * 0.86f, h * 0.38f), stroke)
        drawLine(color, Offset(w * 0.14f, h * 0.62f), Offset(w * 0.86f, h * 0.62f), stroke)
    }
}
