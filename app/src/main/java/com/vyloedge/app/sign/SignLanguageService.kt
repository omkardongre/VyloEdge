package com.vyloedge.app.sign

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sign Language Recognition Service
 * 
 * ## Purpose:
 * Translates ASL (American Sign Language) gestures to text/speech
 * for accessibility - helping deaf/hard-of-hearing users communicate
 * 
 * ## ARM Optimization Showcase:
 * 1. MediaPipe Hands: Uses ARM NEON internally for image processing
 * 2. TFLite GPU Delegate: Optimized for ARM Mali GPUs
 * 3. XNNPACK: ARM NEON optimized inference backend
 * 
 * ## Architecture:
 * ```
 * Camera → MediaPipe Hands → 21 Landmarks → Classifier → Letter → Word Builder → TTS
 *              ↓                                ↓
 *         ARM NEON                      GPU/XNNPACK
 * ```
 * 
 * ## Difference from Edge Impulse Gesture:
 * - Edge Impulse Gesture: IMU-based (wave, shake, tap)
 * - Sign Language: Camera-based hand landmarks → ASL alphabet
 */
class SignLanguageService(
    private val context: Context,
    private val onSignDetected: (String) -> Unit = {},
    private val onWordComplete: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "SignLanguageService"
        private const val LETTER_HOLD_TIME_MS = 1000L  // Hold letter for 1 sec to confirm
        private const val WORD_TIMEOUT_MS = 3000L     // 3 sec pause = word complete
        private const val MIN_CONFIDENCE = 0.6f
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private var landmarkExtractor: HandLandmarkExtractor? = null
    private var classifier: SignLanguageClassifier? = null
    
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    
    private val _currentLetter = MutableStateFlow<String?>(null)
    val currentLetter: StateFlow<String?> = _currentLetter.asStateFlow()
    
    private val _currentWord = MutableStateFlow("")
    val currentWord: StateFlow<String> = _currentWord.asStateFlow()
    
    private val _completedWords = MutableStateFlow<List<String>>(emptyList())
    val completedWords: StateFlow<List<String>> = _completedWords.asStateFlow()
    
    private val _inferenceStats = MutableStateFlow(InferenceStats())
    val inferenceStats: StateFlow<InferenceStats> = _inferenceStats.asStateFlow()
    
    // Letter confirmation tracking
    private var lastDetectedLetter: String? = null
    private var letterStartTime: Long = 0
    private var lastDetectionTime: Long = 0
    
    /**
     * Initialize the service
     */
    fun initialize(): Boolean {
        try {
            // Initialize classifier
            classifier = SignLanguageClassifier(context)
            if (!classifier!!.initialize()) {
                Log.w(TAG, "TFLite model not found, using geometric classifier")
            }
            
            // Initialize landmark extractor
            landmarkExtractor = HandLandmarkExtractor(context) { result ->
                processLandmarks(result)
            }
            
            if (!landmarkExtractor!!.initialize()) {
                Log.e(TAG, "Failed to initialize hand landmark extractor")
                return false
            }
            
            Log.i(TAG, "SignLanguageService initialized successfully")
            Log.i(TAG, "Using GPU: ${classifier?.isUsingGpu()}")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize SignLanguageService: ${e.message}")
            return false
        }
    }
    
    /**
     * Start sign language recognition
     */
    fun start() {
        if (_isRunning.value) return
        
        _isRunning.value = true
        _currentWord.value = ""
        _completedWords.value = emptyList()
        lastDetectedLetter = null
        
        // Start word timeout checker
        scope.launch {
            while (_isRunning.value) {
                delay(500)
                checkWordTimeout()
            }
        }
        
        Log.i(TAG, "Sign language recognition started")
    }
    
    /**
     * Stop recognition
     */
    fun stop() {
        _isRunning.value = false
        _currentLetter.value = null
        Log.i(TAG, "Sign language recognition stopped")
    }
    
    /**
     * Process detected hand landmarks
     */
    private fun processLandmarks(result: HandLandmarkResult) {
        if (!_isRunning.value) return
        
        val startTime = System.currentTimeMillis()
        
        // Classify landmarks to letter
        val classification = classifier?.classify(result.landmarks)
            ?: classifier?.classifyGeometric(result.landmarks)
            ?: return
        
        val totalTime = System.currentTimeMillis() - startTime
        
        // Update stats
        _inferenceStats.value = _inferenceStats.value.copy(
            lastInferenceMs = classification.inferenceTimeMs,
            totalInferences = _inferenceStats.value.totalInferences + 1,
            averageInferenceMs = classifier?.getAverageInferenceTime() ?: 0f,
            isUsingGpu = classifier?.isUsingGpu() ?: false
        )
        
        if (classification.confidence >= MIN_CONFIDENCE && classification.letter != "?") {
            handleDetectedLetter(classification.letter)
        } else {
            // No confident detection - might be transition
            _currentLetter.value = null
        }
        
        lastDetectionTime = System.currentTimeMillis()
    }
    
    /**
     * Handle detected letter with confirmation logic
     */
    private fun handleDetectedLetter(letter: String) {
        val now = System.currentTimeMillis()
        
        if (letter == lastDetectedLetter) {
            // Same letter held - check if confirmed
            if (now - letterStartTime >= LETTER_HOLD_TIME_MS) {
                confirmLetter(letter)
                lastDetectedLetter = null  // Reset to require new hold
            }
        } else {
            // New letter detected
            lastDetectedLetter = letter
            letterStartTime = now
            _currentLetter.value = letter
            
            onSignDetected(letter)
            Log.d(TAG, "Detected letter: $letter (hold to confirm)")
        }
    }
    
    /**
     * Confirm letter and add to word
     */
    private fun confirmLetter(letter: String) {
        when (letter) {
            "space" -> {
                // Complete current word
                completeWord()
            }
            "delete" -> {
                // Remove last letter
                val current = _currentWord.value
                if (current.isNotEmpty()) {
                    _currentWord.value = current.dropLast(1)
                }
            }
            else -> {
                // Add letter to word
                _currentWord.value += letter
                Log.i(TAG, "Confirmed letter: $letter, word: ${_currentWord.value}")
            }
        }
        
        _currentLetter.value = null
    }
    
    /**
     * Check if word should be completed due to timeout
     */
    private fun checkWordTimeout() {
        if (_currentWord.value.isEmpty()) return
        
        val now = System.currentTimeMillis()
        if (now - lastDetectionTime > WORD_TIMEOUT_MS) {
            completeWord()
        }
    }
    
    /**
     * Complete current word
     */
    private fun completeWord() {
        val word = _currentWord.value
        if (word.isNotEmpty()) {
            _completedWords.value = _completedWords.value + word
            _currentWord.value = ""
            
            onWordComplete(word)
            Log.i(TAG, "Word completed: $word")
        }
    }
    
    /**
     * Get full sentence from completed words
     */
    fun getSentence(): String {
        return _completedWords.value.joinToString(" ")
    }
    
    /**
     * Clear all words
     */
    fun clearWords() {
        _currentWord.value = ""
        _completedWords.value = emptyList()
    }
    
    /**
     * Release resources
     */
    fun release() {
        stop()
        landmarkExtractor?.release()
        classifier?.release()
        scope.cancel()
    }
}

/**
 * Inference statistics for benchmarking
 */
data class InferenceStats(
    val lastInferenceMs: Long = 0,
    val totalInferences: Int = 0,
    val averageInferenceMs: Float = 0f,
    val isUsingGpu: Boolean = false
)
