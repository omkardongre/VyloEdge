package com.vyloedge.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vyloedge.app.ui.screens.ChatScreen
import com.vyloedge.app.ui.screens.ModelDownloadScreen
import com.vyloedge.app.viewmodel.ChatViewModel
import com.vyloedge.app.viewmodel.ModelManagementViewModel

/**
 * Root navigation composable
 * Routes between model download screen and chat screen
 */
@Composable
fun VyloEdgeApp(
    chatViewModel: ChatViewModel = viewModel(),
    modelViewModel: ModelManagementViewModel = viewModel()
) {
    var showChat by rememberSaveable { mutableStateOf(false) }
    
    // Back button handling
    if (showChat) {
        BackHandler {
            showChat = false  // Go back to model selection
        }
    }
    
    if (!showChat) {
        // Show model selection screen first
        ModelDownloadScreenWrapper(
            modelViewModel = modelViewModel,
            onContinue = {
                // User clicked Continue, navigate to chat
                chatViewModel.retryLlmInit()
                showChat = true
            }
        )
    } else {
        ChatScreen(chatViewModel = chatViewModel)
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
