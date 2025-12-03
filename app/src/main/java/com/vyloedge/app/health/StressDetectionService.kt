package com.vyloedge.app.health

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stress Detection Service using rPPG (Remote Photoplethysmography)
 * 
 * Analyzes subtle color changes in facial skin to detect pulse signal,
 * then converts to stress/fatigue levels for proactive alerts.
 * 
 * ## How rPPG Works:
 * 1. Camera captures face (front camera preferred)
 * 2. Extract ROI (cheek regions) from face
 * 3. Track green channel intensity over time
 * 4. Apply FFT to find heart rate frequency
 * 5. Calculate HRV from beat intervals
 * 6. Convert to stress/fatigue level
 * 
 * ## ARM Optimization:
 * - Uses efficient array operations for NEON SIMD acceleration
 * - Processes at 30 FPS for accurate signal
 * - Bandpass filter optimized for mobile
 * 
 * ## Key Difference from Ojas:
 * - Ojas: Shows heart rate number for medical monitoring
 * - VyloEdge: Shows stress level for accessibility safety alerts
 */
class StressDetectionService(
    private val context: Context
) {
    companion object {
        private const val TAG = "StressDetectionService"
        
        // Signal buffer size (100 samples at ~30fps = ~3 seconds)
        private const val BUFFER_SIZE = 100
        
        // Heart rate frequency range (0.83-3 Hz = 50-180 BPM)
        private const val MIN_HR_FREQ = 0.83
        private const val MAX_HR_FREQ = 3.0
        
        // Minimum samples before analysis
        private const val MIN_SAMPLES_FOR_ANALYSIS = 60
        
        // Update interval for stress analysis (ms)
        private const val ANALYSIS_INTERVAL_MS = 1000L
    }
    
    // ML Kit Face Detector
    private var faceDetector: FaceDetector? = null
    
    // Signal buffers
    private val greenChannelBuffer = mutableListOf<Double>()
    private val timestampBuffer = mutableListOf<Long>()
    private val heartRateBuffer = mutableListOf<Double>()
    
    // Processing state
    private var lastAnalysisTime = 0L
    private var isProcessing = false
    
    // Analyzers
    private val stressAnalyzer = StressAnalyzer()
    
    // State flows
    private val _stressResult = MutableStateFlow<StressAnalyzer.StressResult?>(null)
    val stressResult: StateFlow<StressAnalyzer.StressResult?> = _stressResult.asStateFlow()
    
    private val _isCalibrating = MutableStateFlow(true)
    val isCalibrating: StateFlow<Boolean> = _isCalibrating.asStateFlow()
    
    private val _debugInfo = MutableStateFlow("")
    val debugInfo: StateFlow<String> = _debugInfo.asStateFlow()
    
    // Listener interface
    interface StressDetectionListener {
        fun onStressResult(result: StressAnalyzer.StressResult)
        fun onCalibrationProgress(progress: Float)
        fun onError(message: String)
    }
    
    private var listener: StressDetectionListener? = null
    
    init {
        setupFaceDetector()
    }
    
    /**
     * Setup ML Kit Face Detector
     * Configured for real-time performance
     */
    private fun setupFaceDetector() {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)  // We don't need landmarks
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.3f)  // Require face to be at least 30% of image
            .build()
        
        faceDetector = FaceDetection.getClient(options)
        Log.d(TAG, "Face detector initialized")
    }
    
    /**
     * Process camera frame for stress detection
     * Call this from camera analyzer
     */
    @androidx.camera.core.ExperimentalGetImage
    fun processFrame(imageProxy: ImageProxy) {
        if (isProcessing) {
            imageProxy.close()
            return
        }
        
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        
        isProcessing = true
        
        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )
        
        faceDetector?.process(inputImage)
            ?.addOnSuccessListener { faces ->
                if (faces.isNotEmpty()) {
                    processFace(faces[0], imageProxy)
                } else {
                    _debugInfo.value = "No face detected"
                }
                imageProxy.close()
                isProcessing = false
            }
            ?.addOnFailureListener { e ->
                Log.e(TAG, "Face detection failed", e)
                listener?.onError("Face detection failed: ${e.message}")
                imageProxy.close()
                isProcessing = false
            }
    }
    
    /**
     * Process detected face to extract rPPG signal
     */
    private fun processFace(face: Face, imageProxy: ImageProxy) {
        try {
            // Convert to bitmap for pixel access
            val bitmap = imageProxyToBitmap(imageProxy)
            if (bitmap == null) {
                Log.w(TAG, "Failed to convert image to bitmap")
                return
            }
            
            // Get face bounding box
            val faceBounds = face.boundingBox
            
            // Extract ROI (cheek regions)
            val greenValue = extractGreenFromROI(bitmap, faceBounds)
            
            if (greenValue > 0) {
                // Add to buffer
                val currentTime = System.currentTimeMillis()
                addToBuffer(greenValue, currentTime)
                
                // Update calibration progress
                val progress = greenChannelBuffer.size.toFloat() / MIN_SAMPLES_FOR_ANALYSIS
                _isCalibrating.value = progress < 1.0f
                listener?.onCalibrationProgress(progress.coerceAtMost(1.0f))
                
                // Analyze if enough samples and interval passed
                if (greenChannelBuffer.size >= MIN_SAMPLES_FOR_ANALYSIS &&
                    currentTime - lastAnalysisTime >= ANALYSIS_INTERVAL_MS) {
                    analyzeSignal()
                    lastAnalysisTime = currentTime
                }
                
                _debugInfo.value = "Samples: ${greenChannelBuffer.size}, Green: ${greenValue.toInt()}"
            }
            
            bitmap.recycle()
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing face", e)
        }
    }
    
    /**
     * Extract average green channel value from face ROI
     * Focuses on cheek regions which have good blood flow visibility
     */
    private fun extractGreenFromROI(bitmap: Bitmap, faceBounds: Rect): Double {
        // Calculate cheek ROIs (left and right cheeks)
        val faceWidth = faceBounds.width()
        val faceHeight = faceBounds.height()
        
        // Left cheek ROI (relative to face bounds)
        val leftCheekLeft = faceBounds.left + (faceWidth * 0.1).toInt()
        val leftCheekRight = faceBounds.left + (faceWidth * 0.4).toInt()
        val leftCheekTop = faceBounds.top + (faceHeight * 0.4).toInt()
        val leftCheekBottom = faceBounds.top + (faceHeight * 0.7).toInt()
        
        // Right cheek ROI
        val rightCheekLeft = faceBounds.left + (faceWidth * 0.6).toInt()
        val rightCheekRight = faceBounds.left + (faceWidth * 0.9).toInt()
        val rightCheekTop = leftCheekTop
        val rightCheekBottom = leftCheekBottom
        
        // Clamp to bitmap bounds
        val leftROI = Rect(
            leftCheekLeft.coerceIn(0, bitmap.width - 1),
            leftCheekTop.coerceIn(0, bitmap.height - 1),
            leftCheekRight.coerceIn(0, bitmap.width - 1),
            leftCheekBottom.coerceIn(0, bitmap.height - 1)
        )
        
        val rightROI = Rect(
            rightCheekLeft.coerceIn(0, bitmap.width - 1),
            rightCheekTop.coerceIn(0, bitmap.height - 1),
            rightCheekRight.coerceIn(0, bitmap.width - 1),
            rightCheekBottom.coerceIn(0, bitmap.height - 1)
        )
        
        // Extract green channel average from both cheeks
        val leftGreen = extractGreenAverage(bitmap, leftROI)
        val rightGreen = extractGreenAverage(bitmap, rightROI)
        
        return (leftGreen + rightGreen) / 2.0
    }
    
    /**
     * Extract average green channel value from ROI
     * Green channel shows strongest pulse signal
     */
    private fun extractGreenAverage(bitmap: Bitmap, roi: Rect): Double {
        if (roi.width() <= 0 || roi.height() <= 0) return 0.0
        
        var greenSum = 0L
        var pixelCount = 0
        
        val pixels = IntArray(roi.width() * roi.height())
        try {
            bitmap.getPixels(
                pixels,
                0,
                roi.width(),
                roi.left,
                roi.top,
                roi.width(),
                roi.height()
            )
            
            for (pixel in pixels) {
                val green = (pixel shr 8) and 0xFF
                greenSum += green
                pixelCount++
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting pixels", e)
            return 0.0
        }
        
        return if (pixelCount > 0) greenSum.toDouble() / pixelCount else 0.0
    }
    
    /**
     * Add sample to buffer, maintaining fixed size
     */
    private fun addToBuffer(greenValue: Double, timestamp: Long) {
        greenChannelBuffer.add(greenValue)
        timestampBuffer.add(timestamp)
        
        // Maintain buffer size
        while (greenChannelBuffer.size > BUFFER_SIZE) {
            greenChannelBuffer.removeAt(0)
            timestampBuffer.removeAt(0)
        }
    }
    
    /**
     * Analyze buffered signal to extract heart rate and stress
     */
    private fun analyzeSignal() {
        if (greenChannelBuffer.size < MIN_SAMPLES_FOR_ANALYSIS) return
        
        try {
            val signal = greenChannelBuffer.toDoubleArray()
            
            // Calculate sample rate from timestamps
            val duration = (timestampBuffer.last() - timestampBuffer.first()) / 1000.0
            val sampleRate = signal.size / duration
            
            Log.d(TAG, "Analyzing signal: ${signal.size} samples, ${"%.1f".format(sampleRate)} Hz")
            
            // Process signal
            var processed = SignalProcessor.detrend(signal)
            processed = SignalProcessor.hammingWindow(processed)
            processed = SignalProcessor.normalize(processed)
            
            // Get power spectrum
            val powerSpectrum = SignalProcessor.powerSpectrum(processed)
            val freqBins = SignalProcessor.getFrequencyBins(sampleRate, processed.size)
            
            // Find dominant frequency (heart rate)
            val dominantFreq = SignalProcessor.findDominantFrequency(
                powerSpectrum,
                freqBins,
                MIN_HR_FREQ,
                MAX_HR_FREQ
            )
            
            // Convert to BPM
            val heartRate = dominantFreq * 60
            
            // Add to heart rate buffer for HRV calculation
            if (heartRate in 50.0..180.0) {
                heartRateBuffer.add(heartRate)
                while (heartRateBuffer.size > 30) {
                    heartRateBuffer.removeAt(0)
                }
            }
            
            // Calculate HRV (RMSSD from beat intervals)
            val hrv = if (heartRateBuffer.size >= 5) {
                val intervals = heartRateBuffer.map { 60000.0 / it }  // Convert to ms intervals
                SignalProcessor.calculateRMSSD(intervals.toDoubleArray())
            } else {
                40.0  // Default medium HRV
            }
            
            Log.d(TAG, "Heart Rate: ${"%.1f".format(heartRate)} BPM, HRV: ${"%.1f".format(hrv)} ms")
            
            // Analyze stress
            val result = stressAnalyzer.analyze(
                heartRate = heartRate,
                hrv = hrv
            )
            
            _stressResult.value = result
            listener?.onStressResult(result)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error analyzing signal", e)
        }
    }
    
    /**
     * Convert ImageProxy to Bitmap
     */
    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val buffer = imageProxy.planes[0].buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            
            // This is simplified - for RGBA_8888 format
            val bitmap = Bitmap.createBitmap(
                imageProxy.width,
                imageProxy.height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(imageProxy.planes[0].buffer.rewind())
            bitmap
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert ImageProxy to Bitmap", e)
            null
        }
    }
    
    /**
     * Set listener for stress detection callbacks
     */
    fun setListener(listener: StressDetectionListener) {
        this.listener = listener
    }
    
    /**
     * Get current stress level for context fusion
     */
    fun getCurrentStressLevel(): StressAnalyzer.StressLevel {
        return _stressResult.value?.stressLevel ?: StressAnalyzer.StressLevel.UNKNOWN
    }
    
    /**
     * Get current stress score (0-100)
     */
    fun getCurrentStressScore(): Int {
        return _stressResult.value?.stressScore ?: 0
    }
    
    /**
     * Check if user should be alerted about stress/fatigue
     */
    fun shouldAlert(): Boolean {
        return _stressResult.value?.shouldAlert ?: false
    }
    
    /**
     * Get message for TTS
     */
    fun getMessage(): String {
        return _stressResult.value?.message ?: "Stress detection is calibrating."
    }
    
    /**
     * Reset detection state
     */
    fun reset() {
        greenChannelBuffer.clear()
        timestampBuffer.clear()
        heartRateBuffer.clear()
        stressAnalyzer.reset()
        _stressResult.value = null
        _isCalibrating.value = true
        lastAnalysisTime = 0L
    }
    
    /**
     * Release resources
     */
    fun release() {
        reset()
        faceDetector?.close()
        faceDetector = null
    }
}
