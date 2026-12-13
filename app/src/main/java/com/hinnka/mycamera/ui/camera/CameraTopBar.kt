package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.hinnka.mycamera.ui.theme.AccentColor
import com.hinnka.mycamera.R
import com.hinnka.mycamera.video.CaptureMode
import com.hinnka.mycamera.video.VideoAspectRatio
import com.hinnka.mycamera.video.VideoCapabilities
import com.hinnka.mycamera.video.VideoConfig
import com.hinnka.mycamera.video.VideoLogProfile
import com.hinnka.mycamera.video.VideoResolutionPreset
import com.hinnka.mycamera.ui.icons.AppIcons

@Composable
fun CameraTopBar(
    captureMode: CaptureMode,
    isRecording: Boolean,
    recordingElapsedMs: Long,
    flashMode: Int,
    onFlashToggle: () -> Unit,
    useLivePhoto: Boolean,
    onLivePhotoToggle: () -> Unit,
    isFrontCamera: Boolean,
    onStylesClick: () -> Unit,
    useRaw: Boolean,
    rawSupported: Boolean,
    onRawToggle: () -> Unit,
    videoConfig: VideoConfig,
    videoCapabilities: VideoCapabilities,
    onVideoTorchToggle: () -> Unit,
    onVideoResolutionClick: () -> Unit,
    onVideoFpsClick: () -> Unit,
    videoHdrEnabled: Boolean,
    videoHdrAutoEnabled: Boolean = false,
    onVideoHdrToggle: () -> Unit,
    onVideoEffectsClick: () -> Unit = {},
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (captureMode == CaptureMode.VIDEO) {
        VideoTopBar(
            isRecording = isRecording,
            recordingElapsedMs = recordingElapsedMs,
            videoConfig = videoConfig,
            videoCapabilities = videoCapabilities,
            onVideoTorchToggle = onVideoTorchToggle,
            onVideoResolutionClick = onVideoResolutionClick,
            onVideoFpsClick = onVideoFpsClick,
            onSettingsClick = onSettingsClick,
            modifier = modifier
        )
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 26.dp, start = 10.dp, end = 10.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(1.dp))

        GlassPill(hPad = 6.dp, vPad = 1.dp) {
            TopBarActionButton(
                onClick = onFlashToggle,
                contentDescription = stringResource(R.string.flash)
            ) {
                TopBarFlashGlyph(
                    color = if (flashMode == 0) Color.White else AccentColor,
                    off = flashMode == 0
                )
            }

            if (isFrontCamera) {
                TopBarActionButton(
                    onClick = onLivePhotoToggle,
                    contentDescription = stringResource(R.string.settings_use_live_photo)
                ) {
                    TopBarLiveGlyph(
                        color = if (useLivePhoto) AccentColor else Color.White
                    )
                }
            } else {
                TopBarActionButton(
                    onClick = onStylesClick,
                    contentDescription = "Styles"
                ) {
                    TopBarStylesGlyph(color = Color.White)
                }
            }

            TopBarActionButton(
                onClick = onSettingsClick,
                contentDescription = stringResource(R.string.settings)
            ) {
                SixDotMenuIcon()
            }
        }
    }
}

@Composable
private fun TopBarFlashGlyph(
    color: Color,
    off: Boolean
) {
    Canvas(Modifier.size(16.dp)) {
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
        drawPath(bolt, color)
        if (off) {
            drawLine(
                color,
                Offset(w * 0.12f, h * 0.92f),
                Offset(w * 0.88f, h * 0.08f),
                strokeWidth = w * 0.09f
            )
        }
    }
}

@Composable
private fun TopBarLiveGlyph(color: Color) {
    Canvas(Modifier.size(16.dp)) {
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
private fun TopBarStylesGlyph(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.055f
        val square = w * 0.34f
        listOf(0.10f, 0.28f, 0.46f).forEach { offset ->
            drawRoundRect(
                color,
                topLeft = Offset(w * offset, h * (0.62f - offset)),
                size = Size(square, square),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                style = Stroke(width = stroke)
            )
        }
    }
}

@Composable
private fun GlassPill(
    modifier: Modifier = Modifier,
    hPad: androidx.compose.ui.unit.Dp = 6.dp,
    vPad: androidx.compose.ui.unit.Dp = 1.dp,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xE038383D), Color(0xD62B2B30))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            .padding(horizontal = hPad, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun TopBarActionButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(28.dp).scale(0.8f).autoRotate().offset(y = 10.dp),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
private fun SixDotMenuIcon() {
    Canvas(modifier = Modifier.size(16.dp)) {
        val radius = size.width * 0.075f
        for (row in 0..2) {
            for (column in 0..1) {
                drawCircle(
                    Color.White,
                    radius,
                    Offset(
                        size.width * (0.34f + 0.32f * column),
                        size.height * (0.26f + 0.24f * row)
                    )
                )
            }
        }
    }
}

@Composable
private fun VideoTopBar(
    isRecording: Boolean,
    recordingElapsedMs: Long,
    videoConfig: VideoConfig,
    videoCapabilities: VideoCapabilities,
    onVideoTorchToggle: () -> Unit,
    onVideoResolutionClick: () -> Unit,
    onVideoFpsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 13.dp, start = 10.dp, end = 10.dp)
            .height(42.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (isRecording) {
                Spacer(Modifier.weight(1f))
            } else {
                VideoParameterCluster(
                    videoConfig = videoConfig,
                    onResolutionClick = onVideoResolutionClick,
                    onFpsClick = onVideoFpsClick
                )
            }

            GlassPill(hPad = 6.dp, vPad = 1.dp) {
                TopBarActionButton(
                    onClick = onVideoTorchToggle,
                    contentDescription = stringResource(R.string.video_torch_chip)
                ) {
                    TopBarFlashGlyph(
                        color = when {
                            !videoCapabilities.supportsTorch -> Color.White.copy(alpha = 0.30f)
                            videoConfig.torchEnabled -> AccentColor
                            else -> Color.White
                        },
                        off = !videoConfig.torchEnabled
                    )
                }
                TopBarActionButton(
                    onClick = onSettingsClick,
                    contentDescription = stringResource(R.string.settings)
                ) {
                    SixDotMenuIcon()
                }
            }
        }

        if (isRecording) {
            RecordingHud(
                elapsedMs = recordingElapsedMs,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun VideoParameterCluster(
    videoConfig: VideoConfig,
    onResolutionClick: () -> Unit,
    onFpsClick: () -> Unit
) {
    GlassPill(
        modifier = Modifier
            .height(40.dp)
            .clickable(onClick = onResolutionClick),
        hPad = 13.dp,
        vPad = 1.dp
    ) {
        val isOpenGate = videoConfig.aspectRatio == VideoAspectRatio.OPEN_GATE
        val resolutionLabel = if (isOpenGate) {
            stringResource(R.string.video_resolution_max)
        } else when (videoConfig.resolution) {
            VideoResolutionPreset.UHD_2160P -> "4K"
            VideoResolutionPreset.THREE_K -> "3K"
            VideoResolutionPreset.QHD_1440P -> "2K"
            VideoResolutionPreset.FHD_1080P -> "HD"
            VideoResolutionPreset.HD_720P -> "720p"
        }
        Text(resolutionLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(" RES", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
        Spacer(Modifier.width(9.dp))
        Text(videoConfig.fps.fps.toString(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(" FPS", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
    }
}

@Composable
private fun RecordingHud(
    elapsedMs: Long,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recBlink")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recDotAlpha"
    )

    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.5f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color.Red.copy(alpha = dotAlpha))
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = formatRecordingDuration(elapsedMs),
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp
                )
            )
        }
    }
}

private fun formatRecordingDuration(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d".format(minutes, seconds)
}
