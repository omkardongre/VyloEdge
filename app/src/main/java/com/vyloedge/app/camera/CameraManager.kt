package com.vyloedge.app.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.vyloedge.app.vision.ObjectDetectionService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Manages CameraX lifecycle and frame analysis
 * Integrates with ObjectDetectionService for real-time object detection
 */
class CameraManager(
    private val context: Context,
    private val detectionService: ObjectDetectionService
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var preview: Preview? = null
    private var cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    
    companion object {
        private const val TAG = "CameraManager"
        private const val TARGET_FPS = 30
    }
    
    /**
     * Start camera with preview and analysis
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onError: (String) -> Unit = {}
    ) {
        Log.d(TAG, "startCamera called")
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        
        cameraProviderFuture.addListener({
            try {
                Log.d(TAG, "Camera provider future completed")
                cameraProvider = cameraProviderFuture.get()
                
                // Setup preview
                preview = Preview.Builder()
                    .build()
                    .also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                
                // Setup image analysis for object detection
                // Use 640x480 to ensure performance and compatibility
                imageAnalysis = ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also {
                        it.setAnalyzer(cameraExecutor) { imageProxy ->
                            analyzeFrame(imageProxy)
                        }
                    }
                
                // Select back camera
                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                
                // Unbind all use cases before rebinding
                cameraProvider?.unbindAll()
                
                // Resume detection before binding
                detectionService.resumeDetection()
                
                // Bind use cases to camera
                Log.d(TAG, "Binding use cases to lifecycle")
                cameraProvider?.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
                
                Log.d(TAG, "Camera started successfully - Use cases bound")
                
            } catch (e: Exception) {
                Log.e(TAG, "Camera initialization failed", e)
                onError("Failed to start camera: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }
    
    /**
     * Analyze camera frame for object detection
     */
    private fun analyzeFrame(imageProxy: ImageProxy) {
        try {
            // Log every 30 frames to avoid spam, but ensure we see activity
            val timestamp = System.currentTimeMillis()
            if (timestamp % 1000 < 50) { // Log roughly once per second
                Log.d(TAG, "Analyzing frame: ${imageProxy.width}x${imageProxy.height}, format: ${imageProxy.format}")
            }
            
            // Pass frame to detection service
            detectionService.detectLiveFrame(imageProxy)
        } catch (e: Exception) {
            Log.e(TAG, "Frame analysis failed", e)
            imageProxy.close()
        }
    }
    
    /**
     * Stop camera and release resources
     */
    fun stopCamera() {
        // FIRST: Stop detection callbacks to prevent stale results
        detectionService.stopDetection()
        
        // THEN: Unbind camera
        cameraProvider?.unbindAll()
        imageAnalysis?.clearAnalyzer()
        Log.d(TAG, "Camera stopped - detection callbacks suppressed")
    }
    
    /**
     * Release all resources
     */
    fun release() {
        stopCamera()
        cameraExecutor.shutdown()
        detectionService.clearDetector()
        Log.d(TAG, "Camera manager released")
    }
    
    /**
     * Check if camera is currently active
     */
    fun isActive(): Boolean {
        return cameraProvider != null && imageAnalysis != null
    }
}
