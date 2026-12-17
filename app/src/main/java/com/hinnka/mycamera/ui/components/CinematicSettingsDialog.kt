package com.hinnka.mycamera.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hinnka.mycamera.ml.DepthEngine
import com.hinnka.mycamera.ml.DepthModelDownloadState
import com.hinnka.mycamera.video.CinematicBlurStyle
import com.hinnka.mycamera.video.CinematicMode
import java.util.Locale

@Composable
fun CinematicSettingsDialog(
    isOpen: Boolean,
    mode: CinematicMode,
    engine: DepthEngine,
    depthAnythingReady: Boolean,
    miDaSReady: Boolean,
    modelOperationState: DepthModelDownloadState,
    aperture: Float,
    edgeSoftness: Float,
    blurStyle: CinematicBlurStyle,
    onModeChange: (CinematicMode) -> Unit,
    onEngineChange: (DepthEngine) -> Unit,
    onImportModel: () -> Unit,
    onDownloadDepthAnything: () -> Unit,
    onApertureChange: (Float) -> Unit,
    onEdgeSoftnessChange: (Float) -> Unit,
    onBlurStyleChange: (CinematicBlurStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isOpen) return

    val selectedModelReady = when (engine) {
        DepthEngine.DEPTH_ANYTHING_V2 -> depthAnythingReady
        DepthEngine.MIDAS -> miDaSReady
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF0181A1F),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE0E2E7),
        shape = RoundedCornerShape(28.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("CINEMATIC", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Live depth-of-field video",
                    color = Color(0xFFADB2BC),
                    fontSize = 12.sp,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CinematicMode.entries.forEach { option ->
                        FilterChip(
                            selected = mode == option,
                            onClick = { onModeChange(option) },
                            label = { Text(option.name) },
                        )
                    }
                }

                Text("DEPTH ENGINE", color = Color(0xFFB9BEC8), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DepthEngine.entries.forEach { option ->
                        FilterChip(
                            selected = engine == option,
                            onClick = { onEngineChange(option) },
                            label = { Text(if (option == DepthEngine.MIDAS) "MiDaS" else "Depth Anything V2") },
                        )
                    }
                }
                Text(
                    when {
                        selectedModelReady -> "✓ ${engine.displayName} model ready"
                        modelOperationState is DepthModelDownloadState.Importing -> "Importing and validating model…"
                        modelOperationState is DepthModelDownloadState.Downloading ->
                            if (modelOperationState.isInstalling) "Installing Depth Anything V2…"
                            else "Downloading Depth Anything V2…"
                        modelOperationState is DepthModelDownloadState.Failed -> "Model import/download failed. Try another TFLite file."
                        else -> "${engine.displayName} model not installed"
                    },
                    color = if (selectedModelReady) Color(0xFF9ED8A8) else Color(0xFFFFC66D),
                    fontSize = 12.sp,
                )
                val modelOperationBusy = modelOperationState is DepthModelDownloadState.Importing ||
                    modelOperationState is DepthModelDownloadState.Downloading
                if (!selectedModelReady) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onImportModel,
                            enabled = !modelOperationBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Import .tflite")
                        }
                        if (engine == DepthEngine.DEPTH_ANYTHING_V2) {
                            Button(
                                onClick = onDownloadDepthAnything,
                                enabled = !modelOperationBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Download")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row {
                    Text("DEPTH APERTURE", modifier = Modifier.weight(1f), color = Color(0xFFB9BEC8))
                    Text(
                        "f/${String.format(Locale.US, "%.1f", aperture)}",
                        color = Color(0xFFFFD400),
                    )
                }
                Slider(
                    value = aperture,
                    onValueChange = onApertureChange,
                    valueRange = 1.4f..16f,
                )

                Row {
                    Text("EDGE SOFTNESS", modifier = Modifier.weight(1f), color = Color(0xFFB9BEC8))
                    Text("${(edgeSoftness * 100f).toInt()}%", color = Color(0xFFFFD400))
                }
                Slider(
                    value = edgeSoftness,
                    onValueChange = onEdgeSoftnessChange,
                    valueRange = 0f..1f,
                )

                Text("BLUR STYLE", color = Color(0xFFB9BEC8), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CinematicBlurStyle.entries.take(3).forEach { option ->
                        FilterChip(
                            selected = blurStyle == option,
                            onClick = { onBlurStyleChange(option) },
                            label = { Text(option.displayName, fontSize = 11.sp) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CinematicBlurStyle.entries.drop(3).forEach { option ->
                        FilterChip(
                            selected = blurStyle == option,
                            onClick = { onBlurStyleChange(option) },
                            label = { Text(option.displayName, fontSize = 11.sp) },
                        )
                    }
                }
                Text(
                    "Tap a subject or background in the viewfinder to move focus. " +
                        "Depth inference is shared with preview and recording.",
                    color = Color(0xFFADB2BC),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
