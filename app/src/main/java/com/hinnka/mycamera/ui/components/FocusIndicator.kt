package com.hinnka.mycamera.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hinnka.mycamera.R
import com.hinnka.mycamera.camera.FocusPointSource
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

// The reference camera uses a direct, linear EV scale from the bottom to the top of the sun rail.
private fun exposureTrackProgressToValueProgress(trackProgress: Float): Float =
    trackProgress.coerceIn(0f, 1f)

private fun exposureValueProgressToTrackProgress(valueProgress: Float): Float =
    valueProgress.coerceIn(0f, 1f)

/**
 * 对焦指示器
 */
@Composable
fun FocusIndicator(
    position: Pair<Float, Float>?,
    meteringPosition: Pair<Float, Float>? = null,
    canMoveMeteringPoint: Boolean = false,
    onMeteringPointMove: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onFocusPointMove: (Float, Float, Float, Boolean) -> Unit = { _, _, _, _ -> },
    onMeteringPointMerge: () -> Unit = {},
    source: FocusPointSource = FocusPointSource.MANUAL,
    isFocusLocked: Boolean = false,
    isFocusing: Boolean,
    focusSuccess: Boolean?,
    exposureCompensation: Int = 0,
    exposureCompensationRange: IntRange = 0..0,
    isExposureAdjustmentEnabled: Boolean = false,
    onExposureCompensationChange: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var visible by remember { mutableStateOf(position != null) }
    var isExposureSliderDragging by remember { mutableStateOf(false) }
    var lastKnownFocusPosition by remember { mutableStateOf(position) }
    val isSeparated = source == FocusPointSource.MANUAL && meteringPosition != null
    val currentFocusPosition by rememberUpdatedState(position ?: lastKnownFocusPosition)
    val currentIsSeparated by rememberUpdatedState(isSeparated)
    val currentMeteringPosition by rememberUpdatedState(meteringPosition ?: position)
    val currentOnMeteringPointMove by rememberUpdatedState(onMeteringPointMove)
    val currentOnFocusPointMove by rememberUpdatedState(onFocusPointMove)
    val currentOnMeteringPointMerge by rememberUpdatedState(onMeteringPointMerge)
    val currentExposureCompensationRange by rememberUpdatedState(exposureCompensationRange)
    val currentExposureCompensation by rememberUpdatedState(exposureCompensation)
    val currentIsExposureAdjustmentEnabled by rememberUpdatedState(isExposureAdjustmentEnabled)
    val currentOnExposureCompensationChange by rememberUpdatedState(onExposureCompensationChange)
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(
        color = Color.White,
        fontSize = 12.sp,
        shadow = Shadow(Color.Black, Offset(0f, 1f), 3f),
    )
    val focusLabel = textMeasurer.measure(stringResource(R.string.camera_focus_point_label), labelStyle)
    val meteringLabel = textMeasurer.measure(stringResource(R.string.camera_metering_point_label), labelStyle)
    
    // 透明度动画
    val alpha by animateFloatAsState(
        targetValue = when {
            isSeparated -> 1f
            isFocusing -> 1f
            source == FocusPointSource.EYE && position != null -> 0.9f
            isFocusLocked && focusSuccess != false -> 0.9f
            focusSuccess == true -> 0.8f
            isFocusLocked -> 0.6f
            focusSuccess == false -> 0.5f
            else -> 0f
        },
        animationSpec = tween(300),
        label = "focusAlpha"
    )

    // 聚焦动画
    val scale by animateFloatAsState(
        targetValue = if (focusSuccess == true) 0.8f else 1f,
        animationSpec = tween(300),
        label = "focusScale"
    )
    
    // The reference camera uses one consistent yellow focus/exposure reticle.
    val color = Color(0xFFFFD54F)

    LaunchedEffect(position, isExposureSliderDragging) {
        if (position != null) {
            lastKnownFocusPosition = position
            visible = true
        } else if (!isExposureSliderDragging) {
            delay(200)
            if (!isExposureSliderDragging) visible = false
        }
    }

    // Keep the last reticle anchor while a finger is adjusting EV. A transient AF
    // state clear must not move the active slider to (0, 0) or cancel its gesture.
    val displayPosition = position ?: lastKnownFocusPosition ?: Pair(0f, 0f)
    val density = LocalDensity.current

    AnimatedVisibility(visible = visible, modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier.fillMaxSize()
                    .pointerInput(
                        canMoveMeteringPoint,
                        source,
                        isExposureAdjustmentEnabled,
                        exposureCompensationRange,
                    ) {
                        val density = this
                        val exposureRange = currentExposureCompensationRange
                        val hasExposureSlider = currentIsExposureAdjustmentEnabled &&
                            exposureRange.first < exposureRange.last
                        if (
                            source != FocusPointSource.MANUAL ||
                            (!canMoveMeteringPoint && !hasExposureSlider)
                        ) {
                            return@pointerInput
                        }

                        val hitRadius = 24.dp.toPx()
                        val circleRadius = 11.dp.toPx()
                        val focusHalfSize = 30.dp.toPx()
                        val focusHitHalfSize = 38.dp.toPx()
                        val mergeRadius = 16.dp.toPx()
                        val sliderSideOffset = 50.dp.toPx()
                        val sliderHalfTrack = 28.dp.toPx()
                        val sliderHitRadius = 25.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val focus = currentFocusPosition ?: return@awaitEachGesture
                            val focusCenter = Offset(focus.first * size.width, focus.second * size.height)
                            val focusDelta = down.position - focusCenter

                            // The EV rail sits just outside the focus brackets. Keep it inside
                            // the preview and mirror it to the left when the subject is near an edge.
                            val sliderSide = if (
                                focusCenter.x + sliderSideOffset <= size.width - 18.dp.toPx()
                            ) 1f else -1f
                            val sliderCenterX = (focusCenter.x + sliderSide * sliderSideOffset)
                                .coerceIn(18.dp.toPx(), (size.width - 18.dp.toPx()).coerceAtLeast(18.dp.toPx()))
                            val sliderTop = (focusCenter.y - sliderHalfTrack).coerceAtLeast(12.dp.toPx())
                            val sliderBottom = (focusCenter.y + sliderHalfTrack)
                                .coerceAtMost((size.height - 12.dp.toPx()).coerceAtLeast(12.dp.toPx()))
                            val hitsExposureSlider = hasExposureSlider &&
                                sliderBottom > sliderTop &&
                                abs(down.position.x - sliderCenterX) <= sliderHitRadius &&
                                down.position.y >= sliderTop - 16.dp.toPx() &&
                                down.position.y <= sliderBottom + 16.dp.toPx()

                            if (hitsExposureSlider) {
                                val range = currentExposureCompensationRange
                                fun updateExposure(pointerY: Float) {
                                    val height = (sliderBottom - sliderTop).coerceAtLeast(1f)
                                    val trackProgress = ((sliderBottom - pointerY) / height).coerceIn(0f, 1f)
                                    val valueProgress = exposureTrackProgressToValueProgress(trackProgress)
                                    val value = (
                                        range.first + valueProgress * (range.last - range.first)
                                    ).roundToInt().coerceIn(range.first, range.last)
                                    currentOnExposureCompensationChange(value)
                                }

                                // A tap on the EV control is the quick Auto/0 EV reset.
                                // Dragging is required to make another fine exposure adjustment.
                                down.consume()
                                val dragStart = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                    if (currentEvent.changes.count { it.pressed } == 1) change.consume()
                                }
                                if (dragStart == null) {
                                    if (currentExposureCompensation != 0) {
                                        currentOnExposureCompensationChange(0)
                                    } else {
                                        updateExposure(down.position.y)
                                    }
                                    return@awaitEachGesture
                                }

                                isExposureSliderDragging = true
                                try {
                                    updateExposure(dragStart.position.y)
                                    drag(dragStart.id) { change ->
                                        if (change.pressed) {
                                            change.consume()
                                            updateExposure(change.position.y)
                                        }
                                    }
                                } finally {
                                    isExposureSliderDragging = false
                                }
                                return@awaitEachGesture
                            }

                            // Match the reference camera's full-preview vertical EV gesture:
                            // once a focus point exists, an upward/downward swipe adjusts compensation
                            // in discrete 26dp steps, even when the finger starts away from the small rail.
                            if (hasExposureSlider) {
                                val meteringPoint = currentMeteringPosition ?: focus
                                val meteringCenter = Offset(
                                    meteringPoint.first * size.width,
                                    meteringPoint.second * size.height
                                )
                                val touchesFocusBox =
                                    abs(down.position.x - focusCenter.x) <= focusHitHalfSize &&
                                        abs(down.position.y - focusCenter.y) <= focusHitHalfSize
                                val touchesMeteringCircle =
                                    (down.position - meteringCenter).getDistance() <= hitRadius
                                if (!touchesFocusBox && !touchesMeteringCircle) {
                                    val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                                        if (abs(overSlop.y) > abs(overSlop.x)) change.consume()
                                    }
                                    if (start != null) {
                                        val stepPixels = 26.dp.toPx()
                                        var accumulatedPixels = 0f
                                        var exposureValue = currentExposureCompensation

                                        fun applyVerticalExposureDrag(deltaY: Float) {
                                            accumulatedPixels -= deltaY
                                            val steps = (accumulatedPixels / stepPixels).toInt()
                                            if (steps != 0) {
                                                accumulatedPixels -= steps * stepPixels
                                                exposureValue = (exposureValue + steps)
                                                    .coerceIn(
                                                        currentExposureCompensationRange.first,
                                                        currentExposureCompensationRange.last
                                                    )
                                                currentOnExposureCompensationChange(exposureValue)
                                            }
                                        }

                                        applyVerticalExposureDrag(start.position.y - down.position.y)
                                        drag(start.id) { change ->
                                            if (
                                                change.pressed &&
                                                currentEvent.changes.count { it.pressed } == 1
                                            ) {
                                                applyVerticalExposureDrag(
                                                    change.position.y - change.previousPosition.y
                                                )
                                                change.consume()
                                            }
                                        }
                                    }
                                    return@awaitEachGesture
                                }
                            }

                            if (!canMoveMeteringPoint) return@awaitEachGesture
                            val point = currentMeteringPosition ?: return@awaitEachGesture
                            val meteringCenter = Offset(point.first * size.width, point.second * size.height)
                            val meteringDistance = (down.position - meteringCenter).getDistance()
                            val hitsMetering = meteringDistance <= hitRadius
                            val hitsFocus = currentIsSeparated &&
                                abs(focusDelta.x) <= focusHitHalfSize && abs(focusDelta.y) <= focusHitHalfSize
                            if (!hitsMetering && !hitsFocus) return@awaitEachGesture
                            // 命中范围重叠时优先圈本身，其余选择较近的标记；一次手势只拖动一个目标。
                            val draggingFocus = hitsFocus && (!hitsMetering ||
                                (meteringDistance > circleRadius && focusDelta.getDistance() < meteringDistance))
                            val center = if (draggingFocus) focusCenter else meteringCenter
                            // 只在越过拖动阈值后消费事件，保留原有点按与长按锁焦。
                            val start = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                if (currentEvent.changes.count { it.pressed } == 1) change.consume()
                            }
                                ?: return@awaitEachGesture
                            val grabOffset = center - down.position
                            var separatedDuringDrag = currentIsSeparated
                            var mergedDuringDrag = false
                            var lastFocusTarget: Offset? = null
                            var lastFocusAspectRatio = 1f
                            fun move(pointer: Offset) {
                                if (mergedDuringDrag) return
                                val width = size.width.toFloat()
                                val height = size.height.toFloat()
                                if (width <= 0f || height <= 0f) return
                                val radius = if (draggingFocus) focusHalfSize else circleRadius
                                val insetX = radius.coerceAtMost(width / 2f)
                                val insetY = radius.coerceAtMost(height / 2f)
                                val target = pointer + grabOffset
                                val normalized = Offset(
                                    target.x.coerceIn(insetX, width - insetX) / width,
                                    target.y.coerceIn(insetY, height - insetY) / height,
                                )
                                if (draggingFocus) {
                                    lastFocusTarget = normalized
                                    lastFocusAspectRatio = width / height
                                    currentOnFocusPointMove(normalized.x, normalized.y, width / height, false)
                                } else {
                                    val distanceToFocus = (target - focusCenter).getDistance()
                                    if (separatedDuringDrag && distanceToFocus <= mergeRadius) {
                                        mergedDuringDrag = true
                                        currentOnMeteringPointMerge()
                                    } else if (separatedDuringDrag || distanceToFocus > hitRadius) {
                                        // 拉出距离大于吸附距离，防止中心附近反复分离、合并。
                                        separatedDuringDrag = true
                                        currentOnMeteringPointMove(normalized.x, normalized.y, width / height)
                                    }
                                }
                            }
                            try {
                                move(start.position)
                                drag(start.id) { change ->
                                    if (currentEvent.changes.count { it.pressed } == 1) {
                                        change.consume()
                                        move(change.position)
                                    }
                                }
                            } finally {
                                // 包括多指接管或手势取消，均以最后接受的位置结束，避免留下未完成的 AF 状态。
                                lastFocusTarget?.let { target ->
                                    currentOnFocusPointMove(target.x, target.y, lastFocusAspectRatio, true)
                                }
                            }
                        }
                    }
            ) {
                val x = displayPosition.first * size.width
                val y = displayPosition.second * size.height
                val boxSize = (if (source == FocusPointSource.EYE) 24.dp else 60.dp).toPx() * scale
                val halfSize = boxSize / 2
                val strokeWidth = (if (source == FocusPointSource.EYE) 1.5.dp else 1.6.dp).toPx()
                val drawColor = color.copy(alpha = alpha)

                // Full yellow focus box with the four small centre ticks, matching the ZIP camera.
                drawRect(
                    color = drawColor,
                    topLeft = Offset(x - halfSize, y - halfSize),
                    size = Size(boxSize, boxSize),
                    style = Stroke(width = strokeWidth)
                )
                val centreTickLength = boxSize * 0.09f
                drawLine(
                    drawColor,
                    Offset(x, y - halfSize),
                    Offset(x, y - halfSize + centreTickLength),
                    strokeWidth
                )
                drawLine(
                    drawColor,
                    Offset(x, y + halfSize - centreTickLength),
                    Offset(x, y + halfSize),
                    strokeWidth
                )
                drawLine(
                    drawColor,
                    Offset(x - halfSize, y),
                    Offset(x - halfSize + centreTickLength, y),
                    strokeWidth
                )
                drawLine(
                    drawColor,
                    Offset(x + halfSize - centreTickLength, y),
                    Offset(x + halfSize, y),
                    strokeWidth
                )

                if (
                    source == FocusPointSource.MANUAL &&
                    isExposureAdjustmentEnabled &&
                    exposureCompensationRange.first < exposureCompensationRange.last
                ) {
                    val sliderSide = if (x + 50.dp.toPx() <= size.width - 18.dp.toPx()) 1f else -1f
                    val sliderX = (x + sliderSide * 50.dp.toPx())
                        .coerceIn(18.dp.toPx(), (size.width - 18.dp.toPx()).coerceAtLeast(18.dp.toPx()))
                    val trackTop = (y - 28.dp.toPx()).coerceAtLeast(12.dp.toPx())
                    val trackBottom = (y + 28.dp.toPx())
                        .coerceAtMost((size.height - 12.dp.toPx()).coerceAtLeast(12.dp.toPx()))
                    if (trackBottom > trackTop) {
                        val range = exposureCompensationRange
                        val valueProgress = (
                            (exposureCompensation - range.first).toFloat() /
                                (range.last - range.first).toFloat()
                            ).coerceIn(0f, 1f)
                        val trackProgress = exposureValueProgressToTrackProgress(valueProgress)
                        val thumbY = trackBottom - trackProgress * (trackBottom - trackTop)
                        val railColor = color.copy(alpha = 0.55f * alpha)
                        val thumbRadius = 9.dp.toPx()
                        val thumbGap = thumbRadius + 2.dp.toPx()
                        if (thumbY - thumbGap > trackTop) {
                            drawLine(
                                color = railColor,
                                start = Offset(sliderX, trackTop),
                                end = Offset(sliderX, thumbY - thumbGap),
                                strokeWidth = 2.dp.toPx(),
                            )
                        }
                        if (thumbY + thumbGap < trackBottom) {
                            drawLine(
                                color = railColor,
                                start = Offset(sliderX, thumbY + thumbGap),
                                end = Offset(sliderX, trackBottom),
                                strokeWidth = 2.dp.toPx(),
                            )
                        }
                        val sunCenter = Offset(sliderX, thumbY)
                        val rayInner = 5.5.dp.toPx()
                        val rayOuter = 8.dp.toPx()
                        for (ray in 0 until 8) {
                            val angle = Math.PI * ray / 4.0
                            val directionX = kotlin.math.cos(angle).toFloat()
                            val directionY = kotlin.math.sin(angle).toFloat()
                            drawLine(
                                color = color.copy(alpha = alpha),
                                start = Offset(
                                    sunCenter.x + directionX * rayInner,
                                    sunCenter.y + directionY * rayInner,
                                ),
                                end = Offset(
                                    sunCenter.x + directionX * rayOuter,
                                    sunCenter.y + directionY * rayOuter,
                                ),
                                strokeWidth = 1.7.dp.toPx(),
                            )
                        }
                        drawCircle(
                            color = color.copy(alpha = alpha),
                            radius = 3.5.dp.toPx(),
                            center = sunCenter,
                        )
                    }
                }

                if (source == FocusPointSource.MANUAL && (canMoveMeteringPoint || isSeparated)) {
                    val point = meteringPosition ?: displayPosition
                    val center = Offset(point.first * size.width, point.second * size.height)
                    val radius = 11.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                    if (isSeparated) {
                        fun labelTopLeft(center: Offset, radius: Float, width: Int, height: Int): Offset {
                            val below = center.y + radius + 5.dp.toPx()
                            val top = if (below + height <= size.height) below
                                else center.y - radius - 5.dp.toPx() - height
                            return Offset(
                                (center.x - width / 2f).coerceIn(0f, (size.width - width).coerceAtLeast(0f)),
                                top.coerceIn(0f, (size.height - height).coerceAtLeast(0f)),
                            )
                        }
                        drawText(
                            focusLabel,
                            topLeft = labelTopLeft(Offset(x, y), halfSize, focusLabel.size.width, focusLabel.size.height),
                        )
                        drawText(
                            meteringLabel,
                            topLeft = labelTopLeft(center, radius, meteringLabel.size.width, meteringLabel.size.height),
                        )
                    }
                }
            }

            if (source == FocusPointSource.MANUAL && isFocusLocked && position != null) {
                val badgeWidth = 68.dp
                val badgeHeight = 16.dp
                val badgeWidthPx = with(density) { badgeWidth.toPx() }
                val badgeHeightPx = with(density) { badgeHeight.toPx() }
                val focusHalfSizePx = with(density) { 30.dp.toPx() }
                val gapPx = with(density) { 5.dp.toPx() }
                val maxWidthPx = constraints.maxWidth.toFloat()
                val maxHeightPx = constraints.maxHeight.toFloat()
                val focusX = displayPosition.first * maxWidthPx
                val focusY = displayPosition.second * maxHeightPx
                val offsetX = (focusX - badgeWidthPx / 2f)
                    .coerceIn(0f, (maxWidthPx - badgeWidthPx).coerceAtLeast(0f))
                val offsetY = (focusY - focusHalfSizePx - badgeHeightPx - gapPx)
                    .coerceIn(0f, (maxHeightPx - badgeHeightPx).coerceAtLeast(0f))

                Box(
                    modifier = Modifier
                        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                        .size(width = badgeWidth, height = badgeHeight)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color.copy(alpha = alpha.coerceAtLeast(0.75f))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "AE/AF LOCK",
                        color = Color.Black,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
