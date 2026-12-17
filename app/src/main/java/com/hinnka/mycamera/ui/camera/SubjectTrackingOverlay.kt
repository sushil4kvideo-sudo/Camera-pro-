package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.hinnka.mycamera.preview.PreviewSubjectTrackingProcessor

private val TrackingAccent = Color(0xFF43E68A)

@Composable
internal fun SubjectTrackingOverlay(
    target: PreviewSubjectTrackingProcessor.Target?,
    @Suppress("UNUSED_PARAMETER") detections: List<PreviewSubjectTrackingProcessor.Target> = emptyList(),
    cropZoomRatio: Float = 1f,
    cropPanX: Float = 0f,
    cropPanY: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val animation = spring<Float>(dampingRatio = 0.9f, stiffness = 520f)
    val left by animateFloatAsState(
        target?.left?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = animation,
        label = "tracked-subject-left",
    )
    val top by animateFloatAsState(
        target?.top?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = animation,
        label = "tracked-subject-top",
    )
    val right by animateFloatAsState(
        target?.right?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = animation,
        label = "tracked-subject-right",
    )
    val bottom by animateFloatAsState(
        target?.bottom?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = animation,
        label = "tracked-subject-bottom",
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Draw only the one object explicitly selected by the user. Detector
            // categories, confidence labels and unselected detections stay invisible.
            if (target != null) {
                // Tracking bounds are in the uncropped source frame; map them through
                // the same active crop as the GL preview so the box stays over the object.
                val zoom = cropZoomRatio.takeIf { it.isFinite() }?.coerceIn(1f, 10f) ?: 1f
                val panX = cropPanX.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
                val panY = cropPanY.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
                val cropOffsetX = (zoom - 1f) * (0.5f + 0.5f * panX)
                val cropOffsetY = (zoom - 1f) * (0.5f + 0.5f * panY)
                val l = (left * zoom - cropOffsetX).coerceIn(0f, 1f) * size.width
                val t = (top * zoom - cropOffsetY).coerceIn(0f, 1f) * size.height
                val r = (right * zoom - cropOffsetX).coerceIn(0f, 1f) * size.width
                val b = (bottom * zoom - cropOffsetY).coerceIn(0f, 1f) * size.height
                if (r > l && b > t) {
                    drawRoundRect(
                        color = TrackingAccent,
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        cornerRadius = CornerRadius(11.dp.toPx()),
                        style = Stroke(width = 2.dp.toPx()),
                    )

                    val corner = 13.dp.toPx()
                    val stroke = 3.dp.toPx()
                    drawLine(TrackingAccent, Offset(l, t + corner), Offset(l, t), stroke)
                    drawLine(TrackingAccent, Offset(l, t), Offset(l + corner, t), stroke)
                    drawLine(TrackingAccent, Offset(r - corner, t), Offset(r, t), stroke)
                    drawLine(TrackingAccent, Offset(r, t), Offset(r, t + corner), stroke)
                    drawLine(TrackingAccent, Offset(l, b - corner), Offset(l, b), stroke)
                    drawLine(TrackingAccent, Offset(l, b), Offset(l + corner, b), stroke)
                    drawLine(TrackingAccent, Offset(r - corner, b), Offset(r, b), stroke)
                    drawLine(TrackingAccent, Offset(r, b), Offset(r, b - corner), stroke)
                }
            }
        }
    }
}
