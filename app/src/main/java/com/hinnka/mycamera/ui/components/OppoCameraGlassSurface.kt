package com.hinnka.mycamera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.hinnka.mycamera.ui.theme.LocalHasselbladUiStyle

/**
 * Dark camera glass surface for the live GL preview.
 *
 * LutRenderer supplies the actual blurred camera frame behind this substrate. Keep the
 * substrate consistently dark and avoid extra multi-stop white diffusion layers, which can
 * read as horizontal bands on top of a moving camera image.
 */
@Composable
fun OppoCameraGlassSurface(
    modifier: Modifier = Modifier,
    transparency: Float = 0.55f,
    blurStrength: Float = 22f,
    onBoundsChanged: (Rect?) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val hasselbladStyle = LocalHasselbladUiStyle.current
    val userTransparency = transparency.coerceIn(0f, 1f)
    val blurAmount = blurStrength.coerceIn(0f, 50f) / 50f
    // Even at the most transparent setting, retain a dark 78% substrate so the menu never
    // turns pale or loses contrast over bright camera scenes.
    val substrateAlpha = (0.78f + (1f - userTransparency) * 0.08f + blurAmount * 0.02f)
        .coerceIn(0.76f, 0.90f)
    val shadowStrength = 1f - userTransparency * 0.28f

    val shape = RoundedCornerShape(if (hasselbladStyle) 32.dp else 30.dp)
    val borderBrush = remember(hasselbladStyle) {
        if (hasselbladStyle) {
            Brush.verticalGradient(
                0.0f to Color(0x52FFFFFF),
                0.35f to Color(0x1CFFFFFF),
                1.0f to Color(0x0DFFFFFF)
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.20f),
                    Color.White.copy(alpha = 0.10f),
                    Color.Black.copy(alpha = 0.22f),
                )
            )
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .shadow(
                elevation = 16.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.34f * shadowStrength),
                spotColor = Color.Black.copy(alpha = 0.62f * shadowStrength),
            )
            .clip(shape)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
    ) {
        // The GPU renderer keeps the same live blur; Hasselblad mode swaps only the
        // optical tint/border to the reference camera's three-stop smoked-glass palette.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    if (hasselbladStyle) {
                        val opacityBoost = 1.20f
                        Brush.verticalGradient(
                            0.0f to Color(0x823F4248).copy(alpha = (0x82 / 255f * opacityBoost).coerceIn(0f, 1f)),
                            0.48f to Color(0xAD212328).copy(alpha = (0xAD / 255f * opacityBoost).coerceIn(0f, 1f)),
                            1.0f to Color(0xD4111316).copy(alpha = (0xD4 / 255f * opacityBoost).coerceIn(0f, 1f))
                        )
                    } else {
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF090B10).copy(alpha = substrateAlpha),
                                Color(0xFF040509).copy(alpha = (substrateAlpha + 0.045f).coerceAtMost(0.94f)),
                            )
                        )
                    }
                )
        )

        // Keep all controls sharp and readable above the optical material.
        content()

        // A restrained neutral rim replaces the old bright white/gold sheen.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.16f),
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent,
                        )
                    )
                )
        )
    }
}
