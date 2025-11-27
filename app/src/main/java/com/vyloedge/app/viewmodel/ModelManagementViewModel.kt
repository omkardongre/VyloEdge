package com.vyloedge.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.ml.DownloadState
import com.vyloedge.app.ml.GemmaModel
import com.vyloedge.app.ml.ModelDownloadManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for model download and management screen
 */
class ModelManagementViewModel(application: Application) : AndroidViewModel(application) {
    
    private val downloadManager = ModelDownloadManager(application)
    
    private val _selectedModel = MutableStateFlow<GemmaModel?>(null)
    val selectedModel: StateFlow<GemmaModel?> = _selectedModel.asStateFlow()
    
    private val _installedModels = MutableStateFlow<List<GemmaModel>>(emptyList())
    val installedModels: StateFlow<List<GemmaModel>> = _installedModels.asStateFlow()
    
    private val _availableStorageMB = MutableStateFlow(0L)
    val availableStorageMB: StateFlow<Long> = _availableStorageMB.asStateFlow()
    
    val downloadState: StateFlow<DownloadState> = downloadManager.downloadState
    
    companion object {
        private const val TAG = "ModelManagementVM"
    }
    
    init {
        checkInstalledModels()
        updateAvailableStorage()
        
        // Auto-select first installed model or default
        if (_installedModels.value.isNotEmpty()) {
            _selectedModel.value = _installedModels.value.first()
            GemmaModel.selectedModel = _installedModels.value.first()
        } else {
            _selectedModel.value = GemmaModel.QWEN2_0_5B_INSTRUCT
        }
    }
    
    /**
     * Get list of all available models
     */
    fun getAvailableModels(): List<GemmaModel> {
        return GemmaModel.values().toList()
    }
    
    /**
     * Select a model for download or use
     */
    fun selectModel(model: GemmaModel) {
        _selectedModel.value = model
        if (_installedModels.value.contains(model)) {
            GemmaModel.selectedModel = model
            Log.d(TAG, "Selected installed model: ${model.modelName}")
        }
    }
    
    /**
     * Start downloading a model
     */
    fun downloadModel(model: GemmaModel, hfToken: String? = null) {
        viewModelScope.launch {
            // Check storage
            if (!downloadManager.hasEnoughStorage(model.modelSizeMB)) {
                Log.e(TAG, "Insufficient storage for ${model.modelName}")
                return@launch
            }
            
            Log.d(TAG, "Starting download: ${model.modelName}")
            downloadManager.downloadModel(model, hfToken)
            
            // After download completes, refresh installed models
            if (downloadState.value is DownloadState.Completed) {
                checkInstalledModels()
                updateAvailableStorage()
            }
        }
    }
    
    /**
     * Cancel ongoing download
     */
    fun cancelDownload() {
        downloadManager.cancelDownload()
    }
    
    /**
     * Delete a model
     */
    fun deleteModel(model: GemmaModel) {
        val deleted = downloadManager.deleteModel(model)
        if (deleted) {
            Log.d(TAG, "Deleted model: ${model.modelName}")
            checkInstalledModels()
            updateAvailableStorage()
            
            // If deleted model was selected, select another one
            if (_selectedModel.value == model) {
                _selectedModel.value = if (_installedModels.value.isNotEmpty()) {
                    _installedModels.value.first()
                } else {
                    null
                }
            }
        }
    }
    
    /**
     * Reset download state
     */
    fun resetDownloadState() {
        downloadManager.resetState()
    }
    
    /**
     * Check which models are installed
     */
    private fun checkInstalledModels() {
        val filesDir = getApplication<Application>().filesDir.absolutePath
        val installed = GemmaModel.values().filter { model ->
            GemmaModel.modelExists(filesDir, model)
        }
        _installedModels.value = installed
        Log.d(TAG, "Installed models: ${installed.map { it.modelName }}")
    }
    
    /**
     * Update available storage
     */
    private fun updateAvailableStorage() {
        _availableStorageMB.value = downloadManager.getAvailableStorageMB()
    }
    
    /**
     * Check if any model is installed
     */
    fun hasAnyModelInstalled(): Boolean {
        return _installedModels.value.isNotEmpty()
    }
}
