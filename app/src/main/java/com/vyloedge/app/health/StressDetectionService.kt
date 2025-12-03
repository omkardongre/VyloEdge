package com.vyloedge.app.health

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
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
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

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
        
        isProcessing = true
        frameCount++
        
        try {
            // Log every 30 frames
            if (frameCount % 30 == 0L) {
                Log.d(TAG, "💓 Processing frame $frameCount, format: ${imageProxy.format}, size: ${imageProxy.width}x${imageProxy.height}")
            }
            
            val mediaImage = imageProxy.image
            if (mediaImage == null) {
                Log.w(TAG, "💓 MediaImage is null")
                imageProxy.close()
                isProcessing = false
                return
            }
            
            // Create InputImage for face detection
            val inputImage = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )
            
            // Store bitmap data before face detection (it might consume the buffer)
            val bitmapData = extractBitmapData(imageProxy)
            
            faceDetector?.process(inputImage)
                ?.addOnSuccessListener { faces ->
                    if (faces.isNotEmpty()) {
                        val face = faces[0]
                        if (frameCount % 30 == 0L) {
                            Log.d(TAG, "💓 Face detected! Bounds: ${face.boundingBox}")
                        }
                        
                        // Convert stored data to bitmap
                        val bitmap = bitmapData?.let { createBitmapFromData(it, imageProxy.width, imageProxy.height) }
                        if (bitmap != null) {
                            processFaceWithBitmap(face, bitmap)
                            bitmap.recycle()
                        } else {
                            _debugInfo.value = "Bitmap conversion failed"
                        }
                    } else {
                        _debugInfo.value = "No face - look at camera"
                        listener?.onCalibrationProgress(0f)
                    }
                    imageProxy.close()
                    isProcessing = false
                }
                ?.addOnFailureListener { e ->
                    Log.e(TAG, "💓 Face detection failed: ${e.message}")
                    _debugInfo.value = "Face detection error"
                    imageProxy.close()
                    isProcessing = false
                }
        } catch (e: Exception) {
            Log.e(TAG, "💓 Error processing frame: ${e.message}", e)
            _debugInfo.value = "Processing error"
            imageProxy.close()
            isProcessing = false
        }
    }
    
    // Frame counter for logging
    private var frameCount = 0L
    
    // Data class to hold bitmap data
    private data class BitmapData(val pixels: IntArray, val width: Int, val height: Int)
    
    /**
     * Extract pixel data from ImageProxy before face detection
     */
    private fun extractBitmapData(imageProxy: ImageProxy): BitmapData? {
        return try {
            val bitmap = imageProxyToBitmap(imageProxy)
            if (bitmap != null) {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val data = BitmapData(pixels, bitmap.width, bitmap.height)
                bitmap.recycle()
                data
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "💓 Failed to extract bitmap data: ${e.message}")
            null
        }
    }
    
    /**
     * Create bitmap from stored pixel data
     */
    private fun createBitmapFromData(data: BitmapData, width: Int, height: Int): Bitmap? {
        return try {
            val bitmap = Bitmap.createBitmap(data.width, data.height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(data.pixels, 0, data.width, 0, 0, data.width, data.height)
            bitmap
        } catch (e: Exception) {
            Log.e(TAG, "💓 Failed to create bitmap from data: ${e.message}")
            null
        }
    }
    
    /**
     * Process detected face with pre-extracted bitmap to get rPPG signal
     */
    private fun processFaceWithBitmap(face: Face, bitmap: Bitmap) {
        try {
            // Get face bounding box
            val faceBounds = face.boundingBox
            
            // Extract ROI (cheek regions) - green channel
            val greenValue = extractGreenFromROI(bitmap, faceBounds)
            
            if (greenValue > 0) {
                // Add to buffer
                val currentTime = System.currentTimeMillis()
                addToBuffer(greenValue, currentTime)
                
                // Update calibration progress
                val progress = greenChannelBuffer.size.toFloat() / MIN_SAMPLES_FOR_ANALYSIS
                _isCalibrating.value = progress < 1.0f
                listener?.onCalibrationProgress(progress.coerceAtMost(1.0f))
                
                Log.d(TAG, "💓 Progress: ${(progress * 100).toInt()}%, Samples: ${greenChannelBuffer.size}")
                
                // Analyze if enough samples and interval passed
                if (greenChannelBuffer.size >= MIN_SAMPLES_FOR_ANALYSIS &&
                    currentTime - lastAnalysisTime >= ANALYSIS_INTERVAL_MS) {
                    analyzeSignal()
                    lastAnalysisTime = currentTime
                }
                
                _debugInfo.value = "Samples: ${greenChannelBuffer.size}/${MIN_SAMPLES_FOR_ANALYSIS}"
            } else {
                _debugInfo.value = "Low signal - check lighting"
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing face", e)
            _debugInfo.value = "Processing error"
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
     * Handles both RGBA_8888 and YUV_420_888 formats
     */
    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            when (imageProxy.format) {
                ImageFormat.YUV_420_888 -> {
                    yuvToRgbBitmap(imageProxy)
                }
                android.graphics.PixelFormat.RGBA_8888, 1 -> {
                    rgbaToBitmap(imageProxy)
                }
                else -> {
                    Log.w(TAG, "Unsupported format: ${imageProxy.format}, trying YUV conversion")
                    yuvToRgbBitmap(imageProxy)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert ImageProxy to Bitmap: ${e.message}", e)
            null
        }
    }
    
    /**
     * Convert YUV_420_888 to RGB Bitmap
     * Uses proper NV21 conversion for compatibility
     */
    private fun yuvToRgbBitmap(imageProxy: ImageProxy): Bitmap? {
        try {
            val width = imageProxy.width
            val height = imageProxy.height
            
            val yPlane = imageProxy.planes[0]
            val uPlane = imageProxy.planes[1]
            val vPlane = imageProxy.planes[2]
            
            val yBuffer = yPlane.buffer
            val uBuffer = uPlane.buffer
            val vBuffer = vPlane.buffer
            
            // Rewind buffers to start
            yBuffer.rewind()
            uBuffer.rewind()
            vBuffer.rewind()
            
            val ySize = width * height
            val uvSize = width * height / 4
            
            val nv21 = ByteArray(ySize + uvSize * 2)
            
            // Copy Y plane
            val yRowStride = yPlane.rowStride
            if (yRowStride == width) {
                yBuffer.get(nv21, 0, ySize)
            } else {
                for (row in 0 until height) {
                    yBuffer.position(row * yRowStride)
                    yBuffer.get(nv21, row * width, width)
                }
            }
            
            // Copy UV planes (interleaved for NV21: VUVU...)
            val uvRowStride = uPlane.rowStride
            val uvPixelStride = uPlane.pixelStride
            var uvIndex = ySize
            
            for (row in 0 until height / 2) {
                for (col in 0 until width / 2) {
                    val uIndex = row * uvRowStride + col * uvPixelStride
                    val vIndex = row * uvRowStride + col * uvPixelStride
                    
                    if (uIndex < uBuffer.remaining() && vIndex < vBuffer.remaining()) {
                        nv21[uvIndex++] = vBuffer.get(vIndex)
                        nv21[uvIndex++] = uBuffer.get(uIndex)
                    }
                }
            }
            
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val out = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 85, out)
            val imageBytes = out.toByteArray()
            
            val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            Log.d(TAG, "💓 Bitmap created: ${bitmap?.width}x${bitmap?.height}")
            return bitmap
        } catch (e: Exception) {
            Log.e(TAG, "YUV conversion failed: ${e.message}", e)
            return null
        }
    }
    
    /**
     * Convert RGBA_8888 to Bitmap
     */
    private fun rgbaToBitmap(imageProxy: ImageProxy): Bitmap? {
        val plane = imageProxy.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * imageProxy.width
        
        val bitmapWidth = imageProxy.width + rowPadding / pixelStride
        val bitmap = Bitmap.createBitmap(
            bitmapWidth,
            imageProxy.height,
            Bitmap.Config.ARGB_8888
        )
        
        buffer.rewind()
        bitmap.copyPixelsFromBuffer(buffer)
        
        return if (bitmapWidth != imageProxy.width) {
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, imageProxy.width, imageProxy.height)
            bitmap.recycle()
            cropped
        } else {
            bitmap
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
