package com.vyloedge.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import com.vyloedge.app.ui.components.MessageBubble
import com.vyloedge.app.viewmodel.ChatViewModel
import com.vyloedge.app.viewmodel.VisionViewModel

/**
 * Main chat screen with message list, input field, and microphone button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatViewModel: ChatViewModel = viewModel(),
    visionViewModel: VisionViewModel = viewModel(),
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
    
    // Track camera permission state
    var cameraPermissionGranted by remember { mutableStateOf(false) }
    
    // Update chat context when objects detected
    LaunchedEffect(detectedObjects) {
        chatViewModel.updateDetectedObjects(detectedObjects)
    }
    val listState = rememberLazyListState()
    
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
    
    // Initialize vision services once
    LaunchedEffect(Unit) {
        visionViewModel.initializeVision()
    }
    
    // Auto-scroll to bottom when new message arrives
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }
    
    // Camera permission handler with proper state
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        cameraPermissionGranted = isGranted
    }

    
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("VyloEdge")
                        if (isListening) {
                            Text(
                                "🎤 Listening...",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (isTrackingActivity && chatViewModel.currentActivity.collectAsState().value != null) {
                            Text(
                                "🏃 ${chatViewModel.currentActivity.collectAsState().value}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        bottomBar = {
            Column {
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                // Camera preview overlay (when permission granted)
                if (cameraPermissionGranted) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    // Start camera with this preview
                                    if (!isCameraActive) {
                                        visionViewModel.startCamera(lifecycleOwner, this)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp)
                        )
                        
                        // Overlay text
                        if (isCameraActive) {
                            Text(
                                "📷 Detecting...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp)
                            )
                        }
                    }
                }
                

                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChatInputField(
                        onSendMessage = { text ->
                            chatViewModel.sendMessage(text)
                        },
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f)
                    )
                    
                    // Camera toggle button (PRODUCTION - Real detection)
                    FloatingActionButton(
                        onClick = {
                            if (!cameraPermissionGranted) {
                                // Request camera permission
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            } else if (!isCameraActive) {
                                // Permission already granted, ask to start camera again
                                // This triggers the AndroidView creation which calls startCamera
                                cameraPermissionGranted = true
                            } else {
                                // Stop camera
                                visionViewModel.stopCamera()
                                cameraPermissionGranted = false
                            }
                        },
                        containerColor = if (isCameraActive)
                            MaterialTheme.colorScheme.tertiary
                        else
                            MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Camera,
                            contentDescription = if (isCameraActive) "Stop camera" else "Start camera"
                        )
                    }
                    // Activity tracking button
                    FloatingActionButton(
                        onClick = {
                            if (isTrackingActivity) {
                                chatViewModel.stopActivityTracking()
                            } else {
                                chatViewModel.startActivityTracking()
                            }
                        },
                        containerColor = if (isTrackingActivity)
                            MaterialTheme.colorScheme.tertiary
                        else
                            MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = if (isTrackingActivity) Icons.Filled.Stop else Icons.Filled.DirectionsRun,
                            contentDescription = if (isTrackingActivity) "Stop activity tracking" else "Start activity tracking"
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                AssistChip(
                    onClick = { /* No action */ },
                    label = { Text(if (isLlmReady) "Ready" else "Offline") },
                    colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                        containerColor = if (isLlmReady)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.error,
                        labelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                
                // Show detected objects if camera active
                if (isCameraActive && detectedObjects.isNotEmpty()) {
                    Text(
                        modifier = Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        text = "👁 ${detectedObjects.take(3).joinToString(", ")}"
                    )
                }
                
                FloatingActionButton(
                    onClick = {
                        if (isListening) {
                            chatViewModel.stopListening()
                        } else {
                            if (chatViewModel.hasAudioPermission()) {
                                chatViewModel.startListening()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    containerColor = if (isListening)
                        MaterialTheme.colorScheme.error
                    else
                        MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Start listening"
                    )
                }
            }
        },
        modifier = modifier
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()  // Fix keyboard scroll issue
        ) {
            items(
                items = messages
                // REMOVED key: When streaming updates message.content, same ID causes Compose
                // to replace item instead of updating it, showing only last word
            ) { message ->
                MessageBubble(message = message)
            }
        }
    }
}
