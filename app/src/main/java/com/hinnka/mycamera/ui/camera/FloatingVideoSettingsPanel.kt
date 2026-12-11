package com.hinnka.mycamera.ui.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hinnka.mycamera.camera.TopOffPanPreset
import com.hinnka.mycamera.video.VideoCapabilities
import com.hinnka.mycamera.video.VideoConfig
import com.hinnka.mycamera.video.VideoFpsPreset
import com.hinnka.mycamera.video.VideoResolutionPreset

private val ResolutionGlassBrush = Brush.verticalGradient(
    listOf(Color(0xCC333336), Color(0xBF26262A))
)
private val ResolutionGlassRim = Color.White.copy(alpha = 0.20f)
private val ResolutionYellow = Color(0xFFFFD60A)
private val ResolutionSpringEnter = spring<IntOffset>(
    dampingRatio = 0.80f,
    stiffness = Spring.StiffnessMediumLow
)
private val ResolutionSpringExit = spring<IntOffset>(
    dampingRatio = 0.95f,
    stiffness = Spring.StiffnessMedium
)

/**
 * iOS-camera style Resolution / Frame Rate window. It uses the same preview
 * beneath the glass and keeps the camera's actual supported combinations as
 * the source of truth. Advanced lens options remain available in a collapsed
 * section so the existing camera features are not lost.
 */
@Composable
fun FloatingVideoSettingsPanel(
    isOpen: Boolean,
    videoConfig: VideoConfig,
    videoCapabilities: VideoCapabilities,
    onResolutionSelected: (VideoResolutionPreset) -> Unit,
    onFpsSelected: (VideoFpsPreset) -> Unit,
    virtualTelephotoEnabled: Boolean,
    onVirtualTelephotoEnabledChange: (Boolean) -> Unit,
    topOffZoomAvailable: Boolean,
    topOffZoomEnabled: Boolean,
    topOffZoomFactor: Float,
    onTopOffZoomEnabledChange: (Boolean) -> Unit,
    onTopOffZoomFactorChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    glassTransparency: Float,
    glassBlurStrength: Float,
    onGlassBoundsChanged: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    val resolutionOptions = VideoResolutionPreset.entries
    val supportedResolutions = videoCapabilities.availableResolutions.toSet()
    val fpsOptions = videoCapabilities.availableFpsByResolution[videoConfig.resolution]
        ?.takeIf { it.isNotEmpty() }
        ?: videoCapabilities.availableFps
    val supportedFps = fpsOptions.toSet()

    androidx.compose.runtime.LaunchedEffect(isOpen) {
        if (!isOpen) {
            advancedExpanded = false
            onGlassBoundsChanged(null)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        AnimatedVisibility(
            visible = isOpen,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(
                animationSpec = ResolutionSpringEnter,
                initialOffsetY = { -it }
            ) + fadeIn(),
            exit = slideOutVertically(
                animationSpec = ResolutionSpringExit,
                targetOffsetY = { -it }
            ) + fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = 420.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { onGlassBoundsChanged(it.boundsInRoot()) }
                    .clip(RoundedCornerShape(24.dp))
                    .background(ResolutionGlassBrush)
                    .border(1.dp, ResolutionGlassRim, RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "RESOLUTION",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(88.dp)
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        resolutionOptions.forEach { option ->
                            val supported = option in supportedResolutions
                            val selected = supported && videoConfig.resolution == option
                            ResolutionChoice(
                                label = when (option) {
                                    VideoResolutionPreset.UHD_2160P -> "4K"
                                    VideoResolutionPreset.THREE_K -> "3K"
                                    VideoResolutionPreset.QHD_1440P -> "2K"
                                    VideoResolutionPreset.FHD_1080P -> "HD"
                                    VideoResolutionPreset.HD_720P -> "720p"
                                },
                                selected = selected,
                                enabled = supported,
                                onClick = { if (supported) onResolutionSelected(option) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "FRAME RATE",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(88.dp)
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VideoFpsPreset.entries.forEach { option ->
                            val supported = option in supportedFps
                            val selected = supported && videoConfig.fps == option
                            ResolutionChoice(
                                label = option.fps.toString(),
                                selected = selected,
                                enabled = supported,
                                onClick = { if (supported) onFpsSelected(option) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "ADVANCED LENS OPTIONS",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (advancedExpanded) "−" else "+",
                        color = ResolutionYellow,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                AnimatedVisibility(
                    visible = advancedExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        ResolutionToggleRow(
                            title = "Virtual telephoto",
                            subtitle = "Enable the 3.5× lens for Special Video",
                            checked = virtualTelephotoEnabled,
                            onCheckedChange = onVirtualTelephotoEnabledChange
                        )
                        Spacer(Modifier.height(8.dp))
                        if (topOffZoomAvailable) {
                            ResolutionToggleRow(
                                title = "Top Off Zoom",
                                subtitle = "Hold a selected crop while recording",
                                checked = topOffZoomEnabled,
                                onCheckedChange = onTopOffZoomEnabledChange
                            )
                            if (topOffZoomEnabled) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Zoom value", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
                                    Text(
                                        String.format(java.util.Locale.US, "%.1fx", topOffZoomFactor),
                                        color = ResolutionYellow,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = topOffZoomFactor.coerceIn(1f, TopOffPanPreset.MAX_ZOOM_RATIO),
                                    onValueChange = onTopOffZoomFactorChange,
                                    valueRange = 1f..TopOffPanPreset.MAX_ZOOM_RATIO,
                                    steps = 17,
                                    colors = SliderDefaults.colors(
                                        thumbColor = ResolutionYellow,
                                        activeTrackColor = Color.White.copy(alpha = 0.85f),
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    )
                                )
                            }
                        } else {
                            Text(
                                "Top Off Zoom is unavailable in the current camera configuration.",
                                color = Color.White.copy(alpha = 0.45f),
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResolutionChoice(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(
                enabled = true,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 5.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (selected) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(ResolutionYellow))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.30f)
                selected -> ResolutionYellow
                else -> Color.White
            },
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun ResolutionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.48f), fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = ResolutionYellow,
                uncheckedThumbColor = Color.White.copy(alpha = 0.82f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f)
            )
        )
    }
}
