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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
        GlassPill(
            modifier = Modifier
                .height(40.dp)
                .clickable(enabled = rawSupported, onClick = onRawToggle),
            hPad = 12.dp,
            vPad = 1.dp
        ) {
            Text(
                text = stringResource(
                    if (useRaw && rawSupported) R.string.gallery_raw_badge
                    else R.string.camera_capture_format_jpeg
                ),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.camera_capture_resolution_12),
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 9.sp
            )
        }

        GlassPill(hPad = 6.dp, vPad = 1.dp) {
            TopBarActionButton(
                onClick = onFlashToggle,
                contentDescription = stringResource(R.string.flash)
            ) {
                Icon(
                    imageVector = when (flashMode) {
                        0 -> AppIcons.FlashOff
                        1 -> AppIcons.FlashOn
                        2 -> AppIcons.FlashlightOn
                        else -> AppIcons.FlashOff
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (flashMode == 0) Color.White else AccentColor
                )
            }

            if (isFrontCamera) {
                TopBarActionButton(
                    onClick = onLivePhotoToggle,
                    contentDescription = stringResource(R.string.settings_use_live_photo)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_live_photo),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (useLivePhoto) AccentColor else Color.White
                    )
                }
            } else {
                TopBarActionButton(
                    onClick = onStylesClick,
                    contentDescription = "Styles"
                ) {
                    Icon(
                        imageVector = AppIcons.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = Color.White
                    )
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
            modifier = Modifier.size(28.dp).autoRotate(),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

@Composable
private fun SixDotMenuIcon() {
    Canvas(modifier = Modifier.size(20.dp)) {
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
                    Icon(
                        imageVector = if (videoConfig.torchEnabled) AppIcons.FlashlightOn else AppIcons.FlashlightOff,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = when {
                            !videoCapabilities.supportsTorch -> Color.White.copy(alpha = 0.30f)
                            videoConfig.torchEnabled -> AccentColor
                            else -> Color.White
                        }
                    )
                }
                if (!isRecording) {
                    TopBarActionButton(
                        onClick = onSettingsClick,
                        contentDescription = stringResource(R.string.settings)
                    ) {
                        SixDotMenuIcon()
                    }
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
