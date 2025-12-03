package com.vyloedge.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.health.StressAnalyzer
import com.vyloedge.app.health.StressDetectionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * ViewModel for Stress Detection feature
 * 
 * Manages camera lifecycle for front-facing stress detection
 * Separate from main camera (VisionViewModel) which uses back camera
 */
class StressViewModel(application: Application) : AndroidViewModel(application) {
    
    companion object {
        private const val TAG = "StressViewModel"
    }
    
    // Stress Detection Service
    private var stressService: StressDetectionService? = null
    
    // Camera components
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    
    // State
    private val _isStressDetectionEnabled = MutableStateFlow(false)
    val isStressDetectionEnabled: StateFlow<Boolean> = _isStressDetectionEnabled.asStateFlow()
    
    private val _stressLevel = MutableStateFlow(StressAnalyzer.StressLevel.UNKNOWN)
    val stressLevel: StateFlow<StressAnalyzer.StressLevel> = _stressLevel.asStateFlow()
    
    private val _stressScore = MutableStateFlow(0)
    val stressScore: StateFlow<Int> = _stressScore.asStateFlow()
    
    private val _fatigueLevel = MutableStateFlow(StressAnalyzer.FatigueLevel.NONE)
    val fatigueLevel: StateFlow<StressAnalyzer.FatigueLevel> = _fatigueLevel.asStateFlow()
    
    private val _stressMessage = MutableStateFlow("")
    val stressMessage: StateFlow<String> = _stressMessage.asStateFlow()
    
    private val _isCalibrating = MutableStateFlow(true)
    val isCalibrating: StateFlow<Boolean> = _isCalibrating.asStateFlow()
    
    private val _calibrationProgress = MutableStateFlow(0f)
    val calibrationProgress: StateFlow<Float> = _calibrationProgress.asStateFlow()
    
    private val _shouldAlert = MutableStateFlow(false)
    val shouldAlert: StateFlow<Boolean> = _shouldAlert.asStateFlow()
    
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    
    init {
        initializeService()
    }
    
    private fun initializeService() {
        stressService = StressDetectionService(getApplication())
        
        stressService?.setListener(object : StressDetectionService.StressDetectionListener {
            override fun onStressResult(result: StressAnalyzer.StressResult) {
                viewModelScope.launch {
                    _stressLevel.value = result.stressLevel
                    _stressScore.value = result.stressScore
                    _fatigueLevel.value = result.fatigueLevel
                    _stressMessage.value = result.message
                    _shouldAlert.value = result.shouldAlert
                    _isCalibrating.value = false
                }
            }
            
            override fun onCalibrationProgress(progress: Float) {
                viewModelScope.launch {
                    _calibrationProgress.value = progress
                    _isCalibrating.value = progress < 1.0f
                }
            }
            
            override fun onError(message: String) {
                viewModelScope.launch {
                    _error.value = message
                    Log.e(TAG, "Stress detection error: $message")
                }
            }
        })
        
        // Observe stress service state flows
        viewModelScope.launch {
            stressService?.isCalibrating?.collect { calibrating ->
                _isCalibrating.value = calibrating
            }
        }
    }
    
    /**
     * Start stress detection with front camera
     */
    @androidx.camera.core.ExperimentalGetImage
    fun startStressDetection(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        Log.d(TAG, "Starting stress detection")
        
        val cameraProviderFuture = ProcessCameraProvider.getInstance(getApplication())
        
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                
                // Setup preview
                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                
                // Setup image analysis for stress detection
                val imageAnalysis = ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also {
                        it.setAnalyzer(cameraExecutor) { imageProxy ->
                            stressService?.processFrame(imageProxy)
                        }
                    }
                
                // Use FRONT camera for stress detection (face analysis)
                val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                
                // Unbind and rebind
                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
                
                _isStressDetectionEnabled.value = true
                Log.d(TAG, "Stress detection started with front camera")
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start stress detection", e)
                _error.value = "Failed to start stress detection: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(getApplication()))
    }
    
    /**
     * Stop stress detection
     */
    fun stopStressDetection() {
        Log.d(TAG, "Stopping stress detection")
        
        cameraProvider?.unbindAll()
        stressService?.reset()
        
        _isStressDetectionEnabled.value = false
        _stressLevel.value = StressAnalyzer.StressLevel.UNKNOWN
        _stressScore.value = 0
        _isCalibrating.value = true
        _calibrationProgress.value = 0f
    }
    
    /**
     * Toggle stress detection
     */
    @androidx.camera.core.ExperimentalGetImage
    fun toggleStressDetection(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        if (_isStressDetectionEnabled.value) {
            stopStressDetection()
        } else {
            startStressDetection(lifecycleOwner, previewView)
        }
    }
    
    /**
     * Get current stress level as string for display
     */
    fun getStressLevelString(): String {
        return when (_stressLevel.value) {
            StressAnalyzer.StressLevel.LOW -> "Relaxed"
            StressAnalyzer.StressLevel.MEDIUM -> "Normal"
            StressAnalyzer.StressLevel.HIGH -> "Stressed"
            StressAnalyzer.StressLevel.UNKNOWN -> "Calibrating..."
        }
    }
    
    /**
     * Get stress level color (for UI)
     */
    fun getStressLevelColor(): Long {
        return when (_stressLevel.value) {
            StressAnalyzer.StressLevel.LOW -> 0xFF4CAF50      // Green
            StressAnalyzer.StressLevel.MEDIUM -> 0xFFFF9800  // Orange
            StressAnalyzer.StressLevel.HIGH -> 0xFFF44336    // Red
            StressAnalyzer.StressLevel.UNKNOWN -> 0xFF9E9E9E // Gray
        }
    }
    
    /**
     * Get fatigue level string
     */
    fun getFatigueLevelString(): String {
        return when (_fatigueLevel.value) {
            StressAnalyzer.FatigueLevel.NONE -> "None"
            StressAnalyzer.FatigueLevel.MILD -> "Mild"
            StressAnalyzer.FatigueLevel.MODERATE -> "Moderate"
            StressAnalyzer.FatigueLevel.SEVERE -> "Severe"
        }
    }
    
    /**
     * Clear error
     */
    fun clearError() {
        _error.value = null
    }
    
    /**
     * Acknowledge alert (user saw the alert)
     */
    fun acknowledgeAlert() {
        _shouldAlert.value = false
    }
    
    override fun onCleared() {
        super.onCleared()
        stopStressDetection()
        stressService?.release()
        cameraExecutor.shutdown()
    }
}
