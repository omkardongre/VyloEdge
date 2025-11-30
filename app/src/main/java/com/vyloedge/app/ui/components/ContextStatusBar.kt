package com.vyloedge.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Compact context status bar - SINGLE SOURCE of sensor data display
 * Shows activity, acoustic scene, audio, vision, and gesture as chips
 */
@Composable
fun ContextStatusBar(
    currentActivity: String?,
    detectedObjects: List<String>,
    currentAudio: String? = null,
    acousticScene: String? = null,
    lastGesture: String? = null,
    modifier: Modifier = Modifier
) {
    // Only show if we have context
    val hasContext = currentActivity != null || detectedObjects.isNotEmpty() || 
                     currentAudio != null || acousticScene != null || lastGesture != null
    if (hasContext) {
        Row(
            modifier = modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Activity chip
            if (currentActivity != null) {
                AssistChip(
                    onClick = { },
                    label = { Text(currentActivity) },
                    leadingIcon = {
                        Icon(Icons.Filled.DirectionsRun, "Activity")
                    },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            
            // Acoustic scene chip
            if (acousticScene != null) {
                AssistChip(
                    onClick = { },
                    label = { Text(acousticScene) },
                    leadingIcon = {
                        Icon(Icons.Filled.Home, "Scene")
                    },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            
            // Audio chip
            if (currentAudio != null) {
                AssistChip(
                    onClick = { },
                    label = { Text(currentAudio) },
                    leadingIcon = {
                        Icon(Icons.Filled.Mic, "Audio")
                    },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            
            // Vision chip (top 3 objects)
            if (detectedObjects.isNotEmpty()) {
                val objectsText = detectedObjects.take(3).joinToString(", ")
                AssistChip(
                    onClick = { },
                    label = { Text(objectsText) },
                    leadingIcon = {
                        Icon(Icons.Filled.Camera, "Vision")
                    },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            
            // Gesture chip
            if (lastGesture != null && lastGesture != "idle") {
                AssistChip(
                    onClick = { },
                    label = { Text(lastGesture) },
                    leadingIcon = {
                        Icon(Icons.Filled.Gesture, "Gesture")
                    }
                )
            }
        }
    }
}
