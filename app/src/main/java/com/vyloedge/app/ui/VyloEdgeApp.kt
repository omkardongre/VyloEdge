package com.vyloedge.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.ui.screens.ChatScreen
import com.vyloedge.app.ui.screens.ModelDownloadScreen
import com.vyloedge.app.ui.screens.PerformanceDashboardScreen
import com.vyloedge.app.viewmodel.ChatViewModel
import com.vyloedge.app.viewmodel.ModelManagementViewModel

/**
 * Root navigation composable
 * Routes between model download screen and chat screen
 */
enum class Screen {
    MODEL_DOWNLOAD,
    CHAT,
    PERFORMANCE
}

@Composable
fun VyloEdgeApp(
    chatViewModel: ChatViewModel = viewModel(),
    modelViewModel: ModelManagementViewModel = viewModel()
) {
    var currentScreen by rememberSaveable { mutableStateOf(Screen.MODEL_DOWNLOAD) }
    val context = LocalContext.current
    
    // Get performance monitor from application
    val performanceMonitor = (context.applicationContext as? VyloEdgeApplication)?.performanceMonitor
    
    // Back button handling
    BackHandler(enabled = currentScreen != Screen.MODEL_DOWNLOAD) {
        currentScreen = when (currentScreen) {
            Screen.PERFORMANCE -> Screen.CHAT
            Screen.CHAT -> Screen.MODEL_DOWNLOAD
            else -> Screen.MODEL_DOWNLOAD
        }
    }
    
    when (currentScreen) {
        Screen.MODEL_DOWNLOAD -> {
            ModelDownloadScreenWrapper(
                modelViewModel = modelViewModel,
                onContinue = {
                    chatViewModel.retryLlmInit()
                    currentScreen = Screen.CHAT
                }
            )
        }
        Screen.CHAT -> {
            ChatScreen(
                chatViewModel = chatViewModel,
                onNavigateToPerformance = {
                    currentScreen = Screen.PERFORMANCE
                }
            )
        }
        Screen.PERFORMANCE -> {
            if (performanceMonitor != null) {
                PerformanceDashboardScreen(
                    performanceMonitor = performanceMonitor,
                    onBackClick = {
                        currentScreen = Screen.CHAT
                    }
                )
            }
        }
    }
}

@Composable
private fun ModelDownloadScreenWrapper(
    modelViewModel: ModelManagementViewModel,
    onContinue: () -> Unit
) {
    val selectedModel by modelViewModel.selectedModel.collectAsState()
    val installedModels by modelViewModel.installedModels.collectAsState()
    val downloadState by modelViewModel.downloadState.collectAsState()
    val availableStorage by modelViewModel.availableStorageMB.collectAsState()
    
    ModelDownloadScreen(
        availableModels = modelViewModel.getAvailableModels(),
        installedModels = installedModels,
        selectedModel = selectedModel,
        downloadState = downloadState,
        availableStorageMB = availableStorage,
        onModelSelected = { model ->
            modelViewModel.selectModel(model)
        },
        onDownloadClick = { model ->
            // For gated models, need HF token
            // For now, null (will prompt or fail if needed)
            modelViewModel.downloadModel(model, hfToken = null)
        },
        onCancelDownload = {
            modelViewModel.cancelDownload()
        },
        onDeleteModel = { model ->
            modelViewModel.deleteModel(model)
        },
        onContinue = {
            modelViewModel.resetDownloadState()
            onContinue()
        }
    )
}
