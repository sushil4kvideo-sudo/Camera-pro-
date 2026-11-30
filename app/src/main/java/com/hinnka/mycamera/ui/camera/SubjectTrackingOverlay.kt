package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.hinnka.mycamera.preview.PreviewSubjectTrackingProcessor

private val TrackingAccent = Color(0xFF43E68A)
private val DetectionAccent = Color(0xFF6BCBFF)

@Composable
internal fun SubjectTrackingOverlay(
    target: PreviewSubjectTrackingProcessor.Target?,
    detections: List<PreviewSubjectTrackingProcessor.Target> = emptyList(),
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
            // Show the detector's full multi-object result set in light blue.
            detections.take(12).forEach { detection ->
                val l = detection.left.coerceIn(0f, 1f) * size.width
                val t = detection.top.coerceIn(0f, 1f) * size.height
                val r = detection.right.coerceIn(0f, 1f) * size.width
                val b = detection.bottom.coerceIn(0f, 1f) * size.height
                if (r > l && b > t) {
                    drawRoundRect(
                        color = DetectionAccent.copy(alpha = 0.78f),
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        cornerRadius = CornerRadius(7.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }

            // The selected/actively tracked object stays visually distinct in green.
            if (target != null) {
                val l = left * size.width
                val t = top * size.height
                val r = right * size.width
                val b = bottom * size.height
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

        val visibleLabels = detections.distinctBy { it.label }.take(4)
        if (visibleLabels.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleLabels.forEach { detection ->
                    Text(
                        text = "${detection.label} ${(detection.confidence * 100).toInt()}%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .background(
                                color = Color.Black.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(50),
                            )
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
