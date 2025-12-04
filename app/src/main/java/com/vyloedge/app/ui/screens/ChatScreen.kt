package com.vyloedge.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vyloedge.app.ui.components.ChatInputField
import com.vyloedge.app.ui.components.ContextStatusBar
import com.vyloedge.app.ui.components.MessageBubble
import com.vyloedge.app.ui.components.EmergencyOverlay
import com.vyloedge.app.ui.components.ProactiveSuggestionCard
import com.vyloedge.app.ui.components.SoundAlertBanner
import com.vyloedge.app.viewmodel.ChatViewModel
import com.vyloedge.app.viewmodel.VisionViewModel
import com.vyloedge.app.accessibility.SoundType

/**
 * Main chat screen with message list, input field, and microphone button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatViewModel: ChatViewModel = viewModel(),
    visionViewModel: VisionViewModel = viewModel(),
    onNavigateToPerformance: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val messages by chatViewModel.messages.collectAsState()
    val isLoading by chatViewModel.isLoading.collectAsState()
    val isListening by chatViewModel.isListening.collectAsState()
    val isTrackingActivity by chatViewModel.isTrackingActivity.collectAsState()
    val isLlmReady by chatViewModel.isLlmReady.collectAsState()
    
    // Vision states
    val detectedObjects by visionViewModel.detectedObjects.collectAsState()
    val isCameraActive by visionViewModel.isCameraActive.collectAsState()
    
    // Get current activity for context bar
    val currentActivity by chatViewModel.currentActivity.collectAsState()
    
    // Get current audio for context bar
    val currentAudio by chatViewModel.currentAudio.collectAsState()
    
    // Get current vision for context bar (Single Source of Truth)
    val currentVisionContext by chatViewModel.currentVisionContext.collectAsState()
    
    // Get current acoustic scene for context bar
    val currentAcousticScene by chatViewModel.currentAcousticScene.collectAsState()
    
    // Speech recognition states
    val isSpeechRecognizing by chatViewModel.isSpeechRecognizing.collectAsState()
    val speechPartialResult by chatViewModel.speechPartialResult.collectAsState()
    
    // Gesture recognition states
    val isGestureActive by chatViewModel.isGestureActive.collectAsState()
    val lastGesture by chatViewModel.lastGesture.collectAsState()
    
    // TTS states
    val isTtsEnabled by chatViewModel.isTtsEnabled.collectAsState()
    val isTtsSpeaking by chatViewModel.isTtsSpeaking.collectAsState()
    
    // Emergency states
    val emergencyState by chatViewModel.emergencyState.collectAsState()
    val emergencyCountdown by chatViewModel.emergencyCountdown.collectAsState()
    
    // Proactive suggestions
    val currentSuggestion by chatViewModel.currentSuggestion.collectAsState()
    
    // Accessibility states
    val isVisualAccessibilityEnabled by chatViewModel.isVisualAccessibilityEnabled.collectAsState()
    val currentSoundAlert by chatViewModel.currentSoundAlert.collectAsState()
    
    // Stress detection states
    val isStressDetectionActive by chatViewModel.isStressDetectionActive.collectAsState()
    val stressLevel by chatViewModel.stressLevel.collectAsState()
    val stressScore by chatViewModel.stressScore.collectAsState()
    val isStressCalibrating by chatViewModel.isStressCalibrating.collectAsState()
    val stressCalibrationProgress by chatViewModel.stressCalibrationProgress.collectAsState()
    
    // Fall detection states
    val isFallDetectionActive by chatViewModel.isFallDetectionActive.collectAsState()
    val fallState by chatViewModel.fallState.collectAsState()
    val fallDetected by chatViewModel.fallDetected.collectAsState()
    val fallCountdown by chatViewModel.fallCountdown.collectAsState()
    
    // Track camera permission state
    var cameraPermissionGranted by remember { mutableStateOf(false) }
    // Track if user wants camera preview visible
    var showCameraPreview by remember { mutableStateOf(false) }
    // Track if stress detection camera is visible
    var showStressCameraPreview by remember { mutableStateOf(false) }
    // Track what camera type user wanted when requesting permission
    var pendingCameraType by remember { mutableStateOf<String?>(null) } // "object" or "stress"
    // Track if documents screen is shown
    var showDocumentsScreen by remember { mutableStateOf(false) }
    // Track overflow menu state
    var showOverflowMenu by remember { mutableStateOf(false) }
    
    // Update chat context when objects detected
    LaunchedEffect(detectedObjects) {
        chatViewModel.updateDetectedObjects(detectedObjects)
    }
    
    val listState = rememberLazyListState()
    
    // Only scroll to bottom when a new message arrives (not when keyboard opens)
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }
    
    // Permission launcher
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // Will be used for camera or audio
        }
    }
    
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    
    // Wire performance monitor to VisionViewModel for ARM metrics display
    LaunchedEffect(Unit) {
        val performanceMonitor = (context.applicationContext as? com.vyloedge.app.VyloEdgeApplication)?.performanceMonitor
        performanceMonitor?.let { visionViewModel.setPerformanceMonitor(it) }
    }
    
    // Initialize vision services once
    LaunchedEffect(Unit) {
        visionViewModel.initializeVision()
    }
    
    // Initialize Vosk speech model at startup
    LaunchedEffect(Unit) {
        chatViewModel.initializeVoskModel()
    }
    
    // REMOVED AUTO-SCROLL - was hiding messages when typing
    // Let user control scroll position manually
    
    // Camera permission handler with proper state
    // Uses pendingCameraType to open correct camera after permission granted
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        cameraPermissionGranted = isGranted
        if (isGranted) {
            when (pendingCameraType) {
                "stress" -> {
                    // User wanted stress detection (front camera)
                    showStressCameraPreview = true
                    showCameraPreview = false
                }
                "object" -> {
                    // User wanted object detection (back camera)
                    showCameraPreview = true
                    showStressCameraPreview = false
                    chatViewModel.setVisionActive(true)
                }
                else -> {
                    // Default: don't auto-start any camera
                }
            }
            pendingCameraType = null
        }
    }

    
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top App Bar
        TopAppBar(
            title = {
                Text(
                    text = "VyloEdge",
                    maxLines = 1
                )
            },
            actions = {
                // Camera button (Object Detection - Back Camera)
                IconButton(
                    onClick = {
                        if (!cameraPermissionGranted) {
                            pendingCameraType = "object"
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else if (!showCameraPreview) {
                            // Stop stress detection if running (uses front camera)
                            if (isStressDetectionActive || showStressCameraPreview) {
                                chatViewModel.stopStressDetection()
                                showStressCameraPreview = false
                            }
                            // Start object detection camera
                            showCameraPreview = true
                            chatViewModel.setVisionActive(true)
                        } else {
                            // Stop object detection camera
                            showCameraPreview = false
                            visionViewModel.stopCamera()
                            chatViewModel.clearVisionContext()
                            chatViewModel.setVisionActive(false)
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Camera,
                        contentDescription = if (showCameraPreview) "Stop camera" else "Start camera",
                        // Only show active when OBJECT DETECTION camera is running (not stress detection)
                        tint = if (showCameraPreview && !showStressCameraPreview)
                            MaterialTheme.colorScheme.tertiary
                        else
                            MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                
                // Voice button
                IconButton(
                    onClick = {
                        if (isListening) {
                            chatViewModel.stopListening()
                            chatViewModel.clearAudioContext()
                        } else {
                            if (chatViewModel.hasAudioPermission()) {
                                chatViewModel.startListening()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Start listening",
                        tint = if (isListening)
                            MaterialTheme.colorScheme.error
                        else
                            MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                
                // Activity tracking button
                IconButton(
                    onClick = {
                        if (isTrackingActivity) {
                            chatViewModel.stopActivityTracking()
                        } else {
                            chatViewModel.startActivityTracking()
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isTrackingActivity) Icons.Filled.Stop else Icons.Filled.DirectionsRun,
                        contentDescription = if (isTrackingActivity) "Stop activity tracking" else "Start activity tracking",
                        tint = if (isTrackingActivity) 
                            MaterialTheme.colorScheme.error 
                        else 
                            MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                
                // Gesture recognition button
                IconButton(
                    onClick = {
                        if (isGestureActive) {
                            chatViewModel.stopGestureRecognition()
                        } else {
                            chatViewModel.startGestureRecognition()
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.Gesture,
                        contentDescription = if (isGestureActive) "Stop gesture control" else "Start gesture control",
                        tint = if (isGestureActive) 
                            MaterialTheme.colorScheme.tertiary 
                        else 
                            MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                
                // Overflow menu for less-used options
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        // TTS toggle
                        DropdownMenuItem(
                            text = { 
                                Text(if (isTtsEnabled) "Disable Voice Output" else "Enable Voice Output")
                            },
                            onClick = { 
                                if (isTtsSpeaking) {
                                    chatViewModel.stopTts()
                                } else {
                                    chatViewModel.toggleTts()
                                }
                                showOverflowMenu = false
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isTtsEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                                    contentDescription = null,
                                    tint = if (isTtsEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                        
                        // Documents
                        DropdownMenuItem(
                            text = { Text("Documents") },
                            onClick = { 
                                showDocumentsScreen = true
                                showOverflowMenu = false
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null
                                )
                            }
                        )
                        
                        // Stress Detection toggle
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    if (isStressDetectionActive) "Stop Stress Check" 
                                    else "Check Stress Level"
                                )
                            },
                            onClick = { 
                                if (isStressDetectionActive) {
                                    // Stop stress detection
                                    chatViewModel.stopStressDetection()
                                    showStressCameraPreview = false
                                } else {
                                    if (cameraPermissionGranted) {
                                        // IMPORTANT: Stop object detection camera FIRST
                                        // This prevents camera conflict (back vs front)
                                        if (showCameraPreview || isCameraActive) {
                                            showCameraPreview = false
                                            visionViewModel.stopCamera()
                                            chatViewModel.clearVisionContext()
                                            chatViewModel.setVisionActive(false)
                                        }
                                        // Then enable stress detection preview
                                        showStressCameraPreview = true
                                    } else {
                                        pendingCameraType = "stress"
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                }
                                showOverflowMenu = false
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isStressDetectionActive) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    contentDescription = null,
                                    tint = if (isStressDetectionActive) 
                                        MaterialTheme.colorScheme.error 
                                    else 
                                        MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                        
                        // Fall Detection toggle
                        DropdownMenuItem(
                            text = { 
                                Text(
                                    if (isFallDetectionActive) "Stop Fall Detection" 
                                    else "Enable Fall Detection"
                                )
                            },
                            onClick = { 
                                if (isFallDetectionActive) {
                                    chatViewModel.stopFallDetection()
                                } else {
                                    chatViewModel.startFallDetection()
                                }
                                showOverflowMenu = false
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Security,
                                    contentDescription = null,
                                    tint = if (isFallDetectionActive) 
                                        MaterialTheme.colorScheme.primary 
                                    else 
                                        MaterialTheme.colorScheme.onSurface
                                )
                            }
                        )
                        
                        // Performance Dashboard
                        if (onNavigateToPerformance != null) {
                            DropdownMenuItem(
                                text = { Text("Performance") },
                                onClick = { 
                                    onNavigateToPerformance()
                                    showOverflowMenu = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Speed,
                                        contentDescription = null
                                    )
                                }
                            )
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        )
        
        // Context Status Bar
        ContextStatusBar(
            currentActivity = currentActivity,
            detectedObjects = currentVisionContext, // Use ContextManager state
            currentAudio = currentAudio,
            acousticScene = currentAcousticScene,
            lastGesture = lastGesture
        )
        
        // Sound Alert Banner (Hearing Accessibility)
        currentSoundAlert?.let { alert ->
            SoundAlertBanner(
                sound = alert.displayName,
                icon = alert.icon,
                isUrgent = alert.type == SoundType.URGENT,
                onDismiss = { /* Auto-dismisses */ }
            )
        }
        
        // Proactive Suggestion Card
        ProactiveSuggestionCard(
            suggestion = currentSuggestion,
            onAccept = { action -> chatViewModel.executeSuggestionAction(action) },
            onDismiss = { chatViewModel.dismissSuggestion() }
        )
        
        // Messages list (fills remaining space, scrollable)
        LazyColumn(
            state = listState,
            reverseLayout = false,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                bottom = 8.dp,
                top = 8.dp,
                start = 8.dp,
                end = 8.dp
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(
                items = messages
            ) { message ->
                MessageBubble(message = message)
            }
        }
        
        // Loading indicator with cancel button
        if (isLoading) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Generating...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(12.dp))
                TextButton(
                    onClick = { chatViewModel.cancelGeneration() }
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        
        // Camera preview (collapsible)  
        if (cameraPermissionGranted && showCameraPreview) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                // Camera preview fills the box
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            visionViewModel.startCamera(lifecycleOwner, this)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                
                // Close button - TOP RIGHT with high zIndex to be above AndroidView
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .zIndex(10f)  // Ensure above AndroidView
                        .size(40.dp)
                        .background(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = {
                            showCameraPreview = false
                            visionViewModel.stopCamera()
                            chatViewModel.clearVisionContext()
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close camera",
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        
        // Stress Detection Camera Preview (Front Camera)
        // Use state to track if camera is ready
        var stressCameraReady by remember { mutableStateOf(false) }
        
        // Stop object detection and wait before starting stress detection
        LaunchedEffect(showStressCameraPreview) {
            if (showStressCameraPreview) {
                // IMPORTANT: Reset showCameraPreview to ensure it's false
                showCameraPreview = false
                
                // First ensure object detection camera is fully stopped
                visionViewModel.stopCamera()
                chatViewModel.setVisionActive(false)
                chatViewModel.clearVisionContext()
                
                // Explicitly release camera provider on first launch
                try {
                    val cameraProviderFuture = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context)
                    val cameraProvider = cameraProviderFuture.get()
                    cameraProvider.unbindAll()
                } catch (e: Exception) {
                    // Ignore - might not be initialized yet
                }
                
                // Wait for camera to be fully released
                kotlinx.coroutines.delay(500)
                stressCameraReady = true
            } else {
                stressCameraReady = false
            }
        }
        
        if (cameraPermissionGranted && showStressCameraPreview && stressCameraReady) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                // Front camera preview - key ensures fresh instance
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            @androidx.camera.core.ExperimentalGetImage
                            chatViewModel.startStressDetection(lifecycleOwner, this)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                )
                
                // Stress Status Overlay - TOP LEFT
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .background(
                            color = Color.Black.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = when (stressLevel?.lowercase()) {
                                "low" -> Color(0xFF4CAF50)    // Green
                                "medium" -> Color(0xFFFF9800) // Orange
                                "high" -> Color(0xFFF44336)   // Red
                                else -> Color.White
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isStressCalibrating) {
                                "Calibrating... ${(stressCalibrationProgress * 100).toInt()}%"
                            } else {
                                when (stressLevel?.lowercase()) {
                                    "low" -> "Relaxed"
                                    "medium" -> "Normal"
                                    "high" -> "Stressed"
                                    else -> "Analyzing..."
                                }
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    
                    // Calibration progress bar
                    if (isStressCalibrating) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { stressCalibrationProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.3f)
                        )
                    }
                }
                
                // Instructions - BOTTOM
                Text(
                    text = "Look at the camera and hold still",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .background(
                            color = Color.Black.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                
                // Close button - TOP RIGHT
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .zIndex(10f)
                        .size(40.dp)
                        .background(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = {
                            showStressCameraPreview = false
                            chatViewModel.stopStressDetection()
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close stress detection",
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        
        // Input field with voice input
        ChatInputField(
            onSendMessage = { text ->
                chatViewModel.sendMessage(text)
            },
            enabled = !isLoading,
            isRecognizing = isSpeechRecognizing,
            partialResult = speechPartialResult,
            onVoiceClick = {
                if (isSpeechRecognizing) {
                    chatViewModel.stopSpeechRecognition()
                } else {
                    chatViewModel.startSpeechRecognition { recognizedText ->
                        // Auto-send or just fill the input
                        if (recognizedText.isNotBlank()) {
                            chatViewModel.sendMessage(recognizedText)
                        }
                    }
                }
            },
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
        )
    }
    
    // Documents screen overlay
    if (showDocumentsScreen) {
        DocumentsScreen(
            ragRetriever = chatViewModel.ragRetriever,
            onBackClick = { showDocumentsScreen = false }
        )
    }
    
    // Emergency overlay (highest priority)
    EmergencyOverlay(
        state = emergencyState,
        countdown = emergencyCountdown,
        onCancel = { chatViewModel.cancelEmergency() }
    )
    
    // Fall Detection Alert Overlay
    if (fallState == com.vyloedge.app.safety.FallState.FALL_DETECTED) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.85f))
                .zIndex(100f),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(32.dp)
            ) {
                // Warning icon
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = Color.Red,
                    modifier = Modifier.size(80.dp)
                )
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Text(
                    text = "FALL DETECTED!",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Text(
                    text = "Are you okay?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White
                )
                
                Spacer(modifier = Modifier.height(24.dp))
                
                // Countdown
                Text(
                    text = "Emergency call in ${fallCountdown}s",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color(0xFFFF9800)
                )
                
                Spacer(modifier = Modifier.height(32.dp))
                
                // I'm OK button
                androidx.compose.material3.Button(
                    onClick = { chatViewModel.acknowledgeFallOk() },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF4CAF50)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                ) {
                    Text(
                        text = "I'M OK",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Help button
                androidx.compose.material3.OutlinedButton(
                    onClick = { 
                        chatViewModel.stopFallDetection()
                        // Trigger emergency immediately
                    },
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.Red
                    ),
                    border = androidx.compose.foundation.BorderStroke(2.dp, Color.Red),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(
                        text = "NEED HELP",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}
