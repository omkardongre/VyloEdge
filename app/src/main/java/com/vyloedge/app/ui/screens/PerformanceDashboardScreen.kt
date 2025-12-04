package com.vyloedge.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.benchmark.ThermalManager

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PerformanceDashboardScreen(
    performanceMonitor: PerformanceMonitor,
    onBackClick: () -> Unit
) {
    val snapshot by performanceMonitor.snapshot.collectAsState()
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Performance Dashboard") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // System Metrics Row
            Text(
                text = "System Metrics",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Memory,
                    title = "Memory",
                    value = "${snapshot.memoryUsedMB.toInt()} MB",
                    subtitle = "of ${snapshot.memoryTotalMB.toInt()} MB",
                    progress = snapshot.memoryUsagePercent / 100f,
                    progressColor = when {
                        snapshot.memoryUsagePercent > 80 -> Color(0xFFE53935)
                        snapshot.memoryUsagePercent > 60 -> Color(0xFFFFA726)
                        else -> Color(0xFF43A047)
                    }
                )
                
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.BatteryFull,
                    title = "Battery",
                    value = "${snapshot.batteryPercent}%",
                    subtitle = if (snapshot.isCharging) "Charging" else "On battery",
                    progress = snapshot.batteryPercent / 100f,
                    progressColor = when {
                        snapshot.batteryPercent < 20 -> Color(0xFFE53935)
                        snapshot.batteryPercent < 50 -> Color(0xFFFFA726)
                        else -> Color(0xFF43A047)
                    }
                )
            }
            
            // Thermal Status
            ThermalStatusCard(
                thermalState = snapshot.thermalState,
                inferenceMode = snapshot.inferenceMode
            )
            
            // Edge Impulse Model Inference Times (only shows active models)
            Text(
                text = "Edge Impulse Model Latencies",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            
            // Filter to only show Edge Impulse models (not LLM)
            val edgeImpulseModels = snapshot.modelLatencies.filterKeys { model ->
                model in listOf("Audio Events", "Activity", "Acoustic Scene", "Gesture")
            }
            
            if (edgeImpulseModels.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Text(
                        text = "Enable features (mic, activity, gesture) to see latencies.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                edgeImpulseModels.forEach { (model, latency) ->
                    InferenceTimeBar(
                        modelName = model,
                        latencyMs = latency,
                        maxLatencyMs = 100f
                    )
                }
            }
            
            // Vision Model (Object Detection) - Only show when active
            val visionLatency = snapshot.modelLatencies["Vision"]
            if (visionLatency != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Vision (Object Detection)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                InferenceTimeBar(
                    modelName = "EfficientDet Lite",
                    latencyMs = visionLatency,
                    maxLatencyMs = 200f  // Vision usually under 200ms
                )
                // Show ARM optimizations for MediaPipe
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OptimizationBadge(name = "XNNPACK", active = true)
                    OptimizationBadge(name = "ARM CPU", active = true)
                }
            }
            
            // LLM Inference (separate section - not Edge Impulse)
            val llmLatency = snapshot.modelLatencies["On-Device LLM"]
            if (llmLatency != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "On-Device LLM (Qwen/SmolLM)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                InferenceTimeBar(
                    modelName = "Response Time",
                    latencyMs = llmLatency,
                    maxLatencyMs = 5000f  // LLM takes longer
                )
            }
            
            // ARM Optimizations (Edge Impulse Models)
            Text(
                text = "Edge Impulse ARM Optimizations",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Verified optimizations from Edge Impulse model config
                OptimizationBadge(name = "INT8 Quantized", active = true)  // EI_CLASSIFIER_QUANTIZATION_ENABLED=1
                OptimizationBadge(name = "NEON SIMD", active = true)  // TFLite USE_NEON kernels
                OptimizationBadge(name = "Native C++", active = true)  // Edge Impulse JNI
                OptimizationBadge(name = "ARM Cortex-A", active = true)  // Target processor
            }
            
            // Device Info
            Text(
                text = "Device Information",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            
            val deviceInfo = performanceMonitor.getDeviceInfo()
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DeviceInfoRow("Device", deviceInfo.deviceName)
                    DeviceInfoRow("Architecture", deviceInfo.cpuAbi)
                    DeviceInfoRow("ARM64", if (deviceInfo.isArm64) "Yes" else "No")
                    DeviceInfoRow("Android SDK", deviceInfo.sdkVersion.toString())
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MetricCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    value: String,
    subtitle: String,
    progress: Float,
    progressColor: Color
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        label = "progress"
    )
    
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = progressColor,
                trackColor = progressColor.copy(alpha = 0.2f)
            )
        }
    }
}

@Composable
private fun ThermalStatusCard(
    thermalState: ThermalManager.ThermalState,
    inferenceMode: ThermalManager.InferenceMode
) {
    val (stateColor, stateText, stateEmoji) = when (thermalState) {
        ThermalManager.ThermalState.NOMINAL -> Triple(Color(0xFF43A047), "Cool", "🟢")
        ThermalManager.ThermalState.FAIR -> Triple(Color(0xFFFFA726), "Warm", "🟡")
        ThermalManager.ThermalState.SERIOUS -> Triple(Color(0xFFFF7043), "Hot", "🟠")
        ThermalManager.ThermalState.CRITICAL -> Triple(Color(0xFFE53935), "Critical", "🔴")
    }
    
    val modeText = when (inferenceMode) {
        ThermalManager.InferenceMode.FULL -> "Full Performance"
        ThermalManager.InferenceMode.REDUCED -> "Reduced (2s interval)"
        ThermalManager.InferenceMode.MINIMAL -> "Minimal (5s interval)"
        ThermalManager.InferenceMode.PAUSED -> "Paused"
    }
    
    val animatedColor by animateColorAsState(
        targetValue = stateColor,
        label = "thermal_color"
    )
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = animatedColor.copy(alpha = 0.1f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Thermostat,
                    contentDescription = null,
                    tint = animatedColor,
                    modifier = Modifier.size(28.dp)
                )
                Column {
                    Text(
                        text = "Thermal State",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = "$stateEmoji $stateText",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = animatedColor
                    )
                }
            }
            
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Inference Mode",
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = modeText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun InferenceTimeBar(
    modelName: String,
    latencyMs: Float,
    maxLatencyMs: Float
) {
    val progress = (latencyMs / maxLatencyMs).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        label = "latency_progress"
    )
    
    val barColor = when {
        latencyMs > 50 -> Color(0xFFE53935)
        latencyMs > 30 -> Color(0xFFFFA726)
        else -> Color(0xFF43A047)
    }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = barColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = "%.1f ms".format(latencyMs),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = barColor
                )
            }
            
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = barColor,
                trackColor = barColor.copy(alpha = 0.2f)
            )
        }
    }
}

@Composable
private fun OptimizationBadge(
    name: String,
    active: Boolean
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        color = if (active) Color(0xFF43A047) else Color.Gray,
                        shape = CircleShape
                    )
            )
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun DeviceInfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
