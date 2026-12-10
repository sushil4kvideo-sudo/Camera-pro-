package com.hinnka.mycamera.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * OppoCam-style floating quick-switch controls for the Photo viewfinder.
 *
 * These are lens-switch actions, not duplicate preview surfaces: the camera controller
 * owns the already-prepared ultra-wide stream and performs the in-place hand-off when
 * the device exposes a compatible logical multi-camera pair.
 */
@Composable
internal fun PhotoInstantSwitchOverlay(
    ultraWideLabel: String?,
    showFront: Boolean,
    showMain: Boolean,
    mainLabel: String,
    instantSwitchReady: Boolean,
    onUltraWideClick: () -> Unit,
    onFrontClick: () -> Unit,
    onMainClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ultraWideLabel == null && !showFront && !showMain) return

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopEnd,
    ) {
        Column(
            modifier = Modifier.padding(top = 80.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            ultraWideLabel?.let {
                InstantSwitchPill(
                    title = it,
                    subtitle = if (instantSwitchReady) "Instant switch" else "Tap to switch",
                    onClick = onUltraWideClick,
                )
            }
            if (showFront) {
                InstantSwitchPill(
                    title = "FRONT",
                    subtitle = "Tap to switch",
                    onClick = onFrontClick,
                )
            }
            if (showMain) {
                InstantSwitchPill(
                    title = mainLabel,
                    subtitle = if (instantSwitchReady) "Instant switch" else "Tap to switch",
                    onClick = onMainClick,
                )
            }
        }
    }
}

@Composable
private fun InstantSwitchPill(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xD91A1A1A),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0x33FFD54F)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "⚡",
                    color = Color(0xFFFFD54F),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
        }
    }
}
