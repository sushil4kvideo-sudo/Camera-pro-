package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hinnka.mycamera.R
import com.hinnka.mycamera.camera.CameraInfo
import com.hinnka.mycamera.camera.LensType
import com.hinnka.mycamera.viewmodel.CameraViewModel
import com.hinnka.mycamera.ui.theme.AccentColor
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * 显示模式：变焦倍率 or 35mm等效焦距
 */
enum class ZoomDisplayMode {
    ZOOM_RATIO,      // 显示 .7x, 1x, 2x, 3x
    FOCAL_LENGTH;    // 显示 35mm, 50mm, 85mm 等

    fun next(): ZoomDisplayMode {
        return if (this == ZOOM_RATIO) FOCAL_LENGTH else ZOOM_RATIO
    }

    companion object {
        fun fromPersistedName(name: String?): ZoomDisplayMode {
            return entries.firstOrNull { it.name == name } ?: FOCAL_LENGTH
        }
    }
}

@Composable
fun ZoomControlBar(
    viewModel: CameraViewModel,
    zoomRatio: Float,
    availableCameras: List<CameraInfo>,
    currentCameraId: String,
    onZoomChange: (Float) -> Unit,
    onPreviewZoomChange: (Float) -> Unit = onZoomChange,
    onZoomStopClick: (Float) -> Unit,
    onLensSwitch: (String) -> Unit,
    enabled: Boolean = true,
    allowLensSwitch: Boolean = true,
    hasselbladStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    val displayMode by viewModel.zoomDisplayMode.collectAsState()

    val currentCamera = availableCameras.find { it.cameraId == currentCameraId }
    val isCameraReady = currentCamera != null

    // 获取当前相机信息
    val mainCamera =
        availableCameras.find { it.lensType == if (currentCamera?.lensType == LensType.FRONT) LensType.FRONT else LensType.BACK_MAIN }

    // 根据可用相机计算变焦档位
    val customFocalLengths by viewModel.customFocalLengths.collectAsState(initial = emptyList())
    val hiddenFocalLengths by viewModel.hiddenFocalLengths.collectAsState(initial = emptyList())
    val lensZoomStops = viewModel.calculateLensZoomStops(availableCameras, currentCamera)
    val allZoomStops = viewModel.allZoomStops(
        lensZoomStops,
        mainCamera,
        currentCamera,
        customFocalLengths,
        hiddenFocalLengths,
    )

    val cameraState by viewModel.state.collectAsState()
    val positionLockActive by viewModel.topOffPositionLockActive.collectAsState()
    val positionLockMinimumZoom by viewModel.positionLockMinimumDisplayZoomRatio.collectAsState()
    val positionLockMaximumZoom by viewModel.positionLockMaximumDisplayZoomRatio.collectAsState()
    val normalMinimumZoom = remember(cameraState.availableCameras) {
        cameraState.availableCameras.filter { it.lensType != LensType.FRONT }
            .minOfOrNull { it.minZoom * it.displayIntrinsicZoomRatio } ?: 1f
    }
    val normalMaximumZoom = remember(cameraState.availableCameras) {
        cameraState.availableCameras.filter { it.lensType != LensType.FRONT }
            .maxOfOrNull { it.maxZoom * it.displayIntrinsicZoomRatio } ?: 20f
    }
    // Position Lock cannot switch physical sensors; expose only the crop range
    // that its currently locked sensor can actually render.
    val minZoom = if (positionLockActive) positionLockMinimumZoom else normalMinimumZoom
    val maxZoom = if (positionLockActive) positionLockMaximumZoom else normalMaximumZoom
    val zoomStops = allZoomStops.filter {
        it >= minZoom - 0.001f && it <= maxZoom + 0.001f
    }.ifEmpty { listOf(zoomRatio.coerceIn(minZoom, maxZoom)) }

    var isContinuousZooming by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(0L) }
    // 使用内部状态暂存变焦值，避免 StateFlow 异步导致的“拉回”现象
    var internalZoomRatio by remember { mutableFloatStateOf(zoomRatio) }
    var isDragging by remember { mutableStateOf(false) }
    
    fun closeContinuousZoomBar() {
        if (!isContinuousZooming) return

        isContinuousZooming = false
        // Position Lock is a continuous software crop on one fixed sensor.
        // Keep the exact freehand value instead of snapping to another lens preset.
        if (positionLockActive) return

        val settlement = settleContinuousZoomStop(
            zoomStops = zoomStops,
            zoomRatio = internalZoomRatio
        )
        settlement.snapZoomStop?.let(onZoomChange)
    }

    // Keep the local value synchronized unless a drag or continuous-zoom interaction is active.
    LaunchedEffect(zoomRatio, isDragging, isContinuousZooming, viewModel.isZooming) {
        if (viewModel.isZooming || (!isDragging && !isContinuousZooming)) {
            internalZoomRatio = zoomRatio
        }
    }

    // 监听外部变焦状态 (如预览 Pinch)
    LaunchedEffect(viewModel.isZooming) {
        if (viewModel.isZooming) {
            isContinuousZooming = true
        }
        lastInteractionTime = System.currentTimeMillis()
    }

    LaunchedEffect(enabled) {
        if (!enabled) {
            isDragging = false
            isContinuousZooming = false
            internalZoomRatio = zoomRatio
        }
    }

    // 自动恢复默认 UI 的定时器
    LaunchedEffect(isContinuousZooming, lastInteractionTime, isDragging, viewModel.isZooming) {
        if (isContinuousZooming && !isDragging && !viewModel.isZooming) {
            delay(2000)
            if (isContinuousZooming && !isDragging && !viewModel.isZooming) {
                closeContinuousZoomBar()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(CameraControlsLayoutDefaults.ZoomBarHeight)
            .pointerInput(isCameraReady, enabled, minZoom, maxZoom, zoomStops) {
                if (!isCameraReady || !enabled) return@pointerInput
                var dragAccumulated = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragAccumulated = 0f
                        isDragging = true
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (!isContinuousZooming) {
                            dragAccumulated += dragAmount
                            if (abs(dragAccumulated) > 10.dp.toPx()) {
                                isContinuousZooming = true
                            }
                        }

                        if (isContinuousZooming) {
                            change.consume()
                            lastInteractionTime = System.currentTimeMillis()
                            // 使用指数变焦公式计算新倍率
                            // Match Oppocam's 1.35x zoom-slider sensitivity multiplier while retaining
                            // this slider's logarithmic zoom mapping.
                            val sensitivity = 0.0027f
                            val newZoom = (internalZoomRatio * exp(-dragAmount.toDouble() * sensitivity).toFloat()).coerceIn(minZoom, maxZoom)
                            internalZoomRatio = newZoom
                            
                            onPreviewZoomChange(newZoom)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        dragAccumulated = 0f
                        lastInteractionTime = System.currentTimeMillis()
                    },
                    onDragCancel = {
                        isDragging = false
                        dragAccumulated = 0f
                        lastInteractionTime = System.currentTimeMillis()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Zoom Ruler (Center)
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (!isCameraReady) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = AccentColor,
                    strokeWidth = 2.dp
                )
            } else if (isContinuousZooming) {
                ZoomContinuousRuler(
                    zoomRatio = internalZoomRatio,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    mainCamera = mainCamera,
                    displayMode = displayMode,
                    hasselbladStyle = hasselbladStyle,
                    onClose = {
                        lastInteractionTime = System.currentTimeMillis()
                        closeContinuousZoomBar()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                ZoomPresetPill(
                    zoomRatio = internalZoomRatio,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    enabled = enabled,
                    hasselbladStyle = hasselbladStyle,
                    zoomStops = zoomStops,
                    onPresetClick = { preset ->
                        val matchingLensCameras = availableCameras
                            .filter { camera ->
                                val matchesFacing = if (currentCamera?.lensType == LensType.FRONT) {
                                    camera.lensType == LensType.FRONT
                                } else {
                                    camera.lensType != LensType.FRONT &&
                                        camera.lensType != LensType.BACK_MACRO
                                }
                                matchesFacing &&
                                    camera.displayIntrinsicZoomRatio > 0f &&
                                    abs(camera.displayIntrinsicZoomRatio - preset) <= 0.01f
                            }
                            .sortedWith(compareBy<CameraInfo>({ it.displayIntrinsicZoomRatio }, { it.cameraId }))

                        val currentIndex = matchingLensCameras.indexOfFirst { it.cameraId == currentCameraId }
                        val targetCameraId = when {
                            matchingLensCameras.isEmpty() -> null
                            currentIndex >= 0 && matchingLensCameras.size > 1 ->
                                matchingLensCameras[(currentIndex + 1) % matchingLensCameras.size].cameraId
                            else -> matchingLensCameras.first().cameraId
                        }

                        if (allowLensSwitch && targetCameraId != null && targetCameraId != currentCameraId) {
                            onLensSwitch(targetCameraId)
                        } else {
                            onZoomStopClick(preset)
                        }
                    },
                    modifier = Modifier.wrapContentWidth().fillMaxHeight()
                )
            }
        }
    }
}

internal fun buildVisibleZoomPresets(
    minZoom: Float,
    maxZoom: Float,
    includeExtendedDigitalPresets: Boolean,
): List<Float> {
    // Keep the primary preset strip consistent across devices. Once the user
    // reaches 3x, restore the extended digital shortcuts that were available
    // before: 5x and 10x. Do not add hardware-specific lens ratios.
    val presets = if (includeExtendedDigitalPresets) {
        listOf(0.7f, 1f, 2f, 3f, 5f, 10f)
    } else {
        listOf(0.7f, 1f, 2f, 3f)
    }
    return presets.filter { zoom ->
        zoom >= minZoom - 0.001f && zoom <= maxZoom + 0.001f
    }
}

internal fun formatZoomPresetLabel(preset: Float): String {
    val formatted = formatZoomRatioLabel(preset).removeSuffix("x")
    return when {
        formatted.startsWith("0.") -> formatted.removePrefix("0")
        formatted.endsWith(".0") -> formatted.removeSuffix(".0")
        else -> formatted
    }
}

@Composable
private fun ZoomPresetPill(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    enabled: Boolean,
    hasselbladStyle: Boolean,
    zoomStops: List<Float>,
    onPresetClick: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val visiblePresets = if (hasselbladStyle) {
        zoomStops.distinct().sorted().filter { it >= minZoom - 0.001f && it <= maxZoom + 0.001f }
    } else {
        buildVisibleZoomPresets(
            minZoom = minZoom,
            maxZoom = maxZoom,
            includeExtendedDigitalPresets = zoomRatio >= 3f,
        )
    }
    val selectedPreset = visiblePresets.firstOrNull { abs(it - zoomRatio) <= 0.05f }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (hasselbladStyle) (-12).dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visiblePresets.forEach { preset ->
            val selected = if (hasselbladStyle) {
                visiblePresets.minByOrNull { abs(it - zoomRatio) }?.let {
                    abs(it - preset) < 0.001f && abs(it - zoomRatio) <= 0.12f
                } == true
            } else {
                selectedPreset != null && abs(selectedPreset - preset) <= 0.01f
            }
            if (hasselbladStyle) {
                val pillSize by animateDpAsState(
                    targetValue = if (selected) 33.dp else 28.dp,
                    animationSpec = spring(stiffness = 420f),
                    label = "hasselblad_zoom_pill_size"
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onPresetClick(preset) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(pillSize)
                            .clip(CircleShape)
                            .background(if (selected) Color(0xB344464A) else Color.Transparent)
                    )
                    Text(
                        text = if (selected) formatZoomPresetLabel(zoomRatio) else formatZoomPresetLabel(preset),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color(0xFFFF7E15) else Color.White,
                            textAlign = TextAlign.Center,
                            shadow = if (!selected) androidx.compose.ui.graphics.Shadow(
                                color = Color(0x99000000),
                                offset = Offset(0f, 1f),
                                blurRadius = 3f
                            ) else null
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .width(37.dp)
                        .height(29.dp)
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onPresetClick(preset) },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(29.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF484651))
                        )
                    }
                    val label = formatZoomPresetLabel(preset)
                    Text(
                        text = if (selected) label + "x" else label,
                        style = TextStyle(
                            fontSize = if (selected) 14.sp else 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * 连续变焦标尺
 */
@Composable
fun ZoomContinuousRuler(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    mainCamera: CameraInfo?,
    displayMode: ZoomDisplayMode,
    hasselbladStyle: Boolean = false,
    onClose: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val rulerYellow = if (hasselbladStyle) Color(0xFFFF7E15) else Color(0xFFFFD52A)
    val closeDescription = stringResource(R.string.close)
    val currentText = when (displayMode) {
        ZoomDisplayMode.ZOOM_RATIO -> formatZoomRatioLabel(zoomRatio)
        ZoomDisplayMode.FOCAL_LENGTH -> zoomRatioToFocalLength(zoomRatio, mainCamera) + "mm"
    }

    Box(modifier = modifier.fillMaxSize()) {
        // The track uses the same 33dp parent height as ZoomPresetPill.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(if (hasselbladStyle) Color(0xE61A1A1C) else Color.Black.copy(alpha = 0.4f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val safeZoom = zoomRatio.coerceAtLeast(0.001f).toDouble()
                val centerX = size.width / 2f
                val centerY = size.height / 2f
                val halfTickRange = (size.width / 2f - 48.dp.toPx()).coerceAtLeast(0f)
                if (halfTickRange > 0f) {
                    // Logarithmic ticks glide beneath the fixed center indicator as zoom changes.
                    val logRangePerPixel = ln(1.5) / (halfTickRange * 2.0)
                    val visibleMin = maxOf(
                        minZoom.toDouble(),
                        safeZoom * exp(-halfTickRange * logRangePerPixel)
                    )
                    val visibleMax = minOf(
                        maxZoom.toDouble(),
                        safeZoom * exp(halfTickRange * logRangePerPixel)
                    )
                    val tickLogStep = ln(1.01)
                    if (visibleMin > 0.0 && visibleMax >= visibleMin) {
                        val firstTick = kotlin.math.ceil(ln(visibleMin) / tickLogStep).toInt()
                        val lastTick = kotlin.math.floor(ln(visibleMax) / tickLogStep).toInt()
                        for (tickIndex in firstTick..lastTick) {
                            val tickZoom = exp(tickIndex * tickLogStep)
                            val x = centerX +
                                (ln(tickZoom / safeZoom) / logRangePerPixel).toFloat()
                            if (x < centerX - halfTickRange || x > centerX + halfTickRange) continue

                            val majorTick = tickIndex % 5 == 0
                            val tickHeight = if (majorTick) 17.dp.toPx() else 11.dp.toPx()
                            drawLine(
                                color = Color.White.copy(alpha = if (majorTick) 0.86f else 0.58f),
                                start = Offset(x, centerY - tickHeight / 2f),
                                end = Offset(x, centerY + tickHeight / 2f),
                                strokeWidth = if (majorTick) 1.35.dp.toPx() else 1.dp.toPx()
                            )
                        }
                    }
                }
            }

            // Fixed yellow indicator and close control, matching the reference screenshot.
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(2.5.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(rulerYellow)
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(if (hasselbladStyle) Color(0xE61A1A1C) else Color.Black.copy(alpha = 0.4f))
                    .clickable(onClick = onClose)
                    .semantics { contentDescription = closeDescription },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(11.dp)) {
                    val stroke = 1.7.dp.toPx()
                    val inset = size.width * 0.22f
                    drawLine(
                        color = Color.White.copy(alpha = 0.94f),
                        start = Offset(inset, inset),
                        end = Offset(size.width - inset, size.height - inset),
                        strokeWidth = stroke
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.94f),
                        start = Offset(size.width - inset, inset),
                        end = Offset(inset, size.height - inset),
                        strokeWidth = stroke
                    )
                }
            }
        }

        // Keep the live zoom readout just above the pill, as in the screenshot.
        Text(
            text = currentText,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-20).dp),
            style = TextStyle(
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = rulerYellow,
                shadow = ViewfinderTextShadow
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * 变焦倍率转换为35mm等效焦距
 */
private fun zoomRatioToFocalLength(zoomRatio: Float, mainCamera: CameraInfo?): String {
    if (mainCamera == null || mainCamera.focalLength35mmEquivalent <= 0) {
        // 默认主摄为23mm等效
        return (23f * zoomRatio).toInt().toString()
    }
    return (mainCamera.focalLength35mmEquivalent * zoomRatio).roundToInt().toString()
}
