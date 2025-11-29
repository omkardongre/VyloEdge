package com.vyloedge.app.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Production-level Speech-to-Text service using Android SpeechRecognizer.
 * 
 * Key requirements:
 * - SpeechRecognizer MUST be created and used on the main thread
 * - Proper lifecycle management (destroy when done)
 * - Handles partial results for real-time feedback
 */
class SpeechRecognitionService(private val context: Context) {
    
    companion object {
        private const val TAG = "SpeechRecognition"
    }
    
    // Handler for main thread operations
    private val mainHandler = Handler(Looper.getMainLooper())
    
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognitionListener: RecognitionListener? = null
    
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val _recognitionState = MutableStateFlow<RecognitionState>(RecognitionState.Idle)
    val recognitionState: StateFlow<RecognitionState> = _recognitionState.asStateFlow()
    
    private val _partialResult = MutableStateFlow("")
    val partialResult: StateFlow<String> = _partialResult.asStateFlow()
    
    private var resultCallback: ((String) -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null
    
    /**
     * Check if speech recognition is available
     */
    fun isAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context)
    }
    
    /**
     * Check if offline recognition is available (Android 10+)
     */
    fun isOfflineAvailable(): Boolean {
        return try {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } catch (e: Exception) {
            Log.w(TAG, "Offline check failed: ${e.message}")
            false
        }
    }
    
    /**
     * Initialize speech recognizer (call before use)
     */
    fun initialize() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            initializeInternal()
        } else {
            mainHandler.post { initializeInternal() }
        }
    }
    
    private fun initializeInternal() {
        if (speechRecognizer != null) {
            Log.d(TAG, "Already initialized")
            return
        }
        
        if (!isAvailable()) {
            Log.e(TAG, "Speech recognition not available on device")
            _recognitionState.value = RecognitionState.Error("Speech recognition not available")
            return
        }
        
        try {
            // Create recognizer
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
            
            // Create and set listener
            recognitionListener = createListener()
            speechRecognizer?.setRecognitionListener(recognitionListener)
            
            Log.i(TAG, "✅ SpeechRecognizer initialized (offline: ${isOfflineAvailable()})")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize: ${e.message}", e)
            _recognitionState.value = RecognitionState.Error("Init failed: ${e.message}")
        }
    }
    
    /**
     * Start listening for speech input
     */
    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        this.resultCallback = onResult
        this.errorCallback = onError
        
        if (Looper.myLooper() == Looper.getMainLooper()) {
            startListeningInternal()
        } else {
            mainHandler.post { startListeningInternal() }
        }
    }
    
    private fun startListeningInternal() {
        Log.d(TAG, "startListeningInternal called")
        
        if (_isListening.value) {
            Log.w(TAG, "Already listening, ignoring")
            return
        }
        
        // Initialize if needed
        if (speechRecognizer == null) {
            initializeInternal()
        }
        
        val recognizer = speechRecognizer
        if (recognizer == null) {
            Log.e(TAG, "SpeechRecognizer is null after init")
            errorCallback?.invoke("Speech recognizer not available")
            _recognitionState.value = RecognitionState.Error("Not initialized")
            return
        }
        
        // Create intent with all necessary extras
        // NOTE: Do NOT use EXTRA_PREFER_OFFLINE unless user has downloaded offline pack
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            // Longer silence thresholds to give user more time
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 500L)
        }
        
        try {
            _partialResult.value = ""
            _isListening.value = true
            _recognitionState.value = RecognitionState.Listening
            
            recognizer.startListening(intent)
            Log.i(TAG, "🎤 Started listening")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start: ${e.message}", e)
            _isListening.value = false
            _recognitionState.value = RecognitionState.Error("Start failed")
            errorCallback?.invoke("Failed to start: ${e.message}")
        }
    }
    
    /**
     * Stop listening and process current audio
     */
    fun stopListening() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stopListeningInternal()
        } else {
            mainHandler.post { stopListeningInternal() }
        }
    }
    
    private fun stopListeningInternal() {
        if (!_isListening.value) return
        
        try {
            speechRecognizer?.stopListening()
            _isListening.value = false
            _recognitionState.value = RecognitionState.Processing
            Log.d(TAG, "Stopped listening")
        } catch (e: Exception) {
            Log.e(TAG, "Stop error: ${e.message}")
        }
    }
    
    /**
     * Cancel recognition without processing
     */
    fun cancel() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelInternal()
        } else {
            mainHandler.post { cancelInternal() }
        }
    }
    
    private fun cancelInternal() {
        try {
            speechRecognizer?.cancel()
            _isListening.value = false
            _partialResult.value = ""
            _recognitionState.value = RecognitionState.Idle
            Log.d(TAG, "Cancelled")
        } catch (e: Exception) {
            Log.e(TAG, "Cancel error: ${e.message}")
        }
    }
    
    /**
     * Release all resources
     */
    fun release() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseInternal()
        } else {
            mainHandler.post { releaseInternal() }
        }
    }
    
    private fun releaseInternal() {
        cancelInternal()
        try {
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Destroy error: ${e.message}")
        }
        speechRecognizer = null
        recognitionListener = null
        resultCallback = null
        errorCallback = null
        Log.d(TAG, "Released")
    }
    
    /**
     * Create the recognition listener with proper callbacks
     */
    private fun createListener(): RecognitionListener {
        return object : RecognitionListener {
            
            override fun onReadyForSpeech(params: Bundle?) {
                Log.i(TAG, "📢 Ready for speech")
                _recognitionState.value = RecognitionState.Listening
            }
            
            override fun onBeginningOfSpeech() {
                Log.i(TAG, "🗣️ Speech started")
                _recognitionState.value = RecognitionState.Recording
            }
            
            override fun onRmsChanged(rmsdB: Float) {
                // Audio level - can use for visualization
            }
            
            override fun onBufferReceived(buffer: ByteArray?) {
                // Raw audio buffer
            }
            
            override fun onEndOfSpeech() {
                Log.i(TAG, "🔇 Speech ended")
                _isListening.value = false
                _recognitionState.value = RecognitionState.Processing
            }
            
            override fun onError(error: Int) {
                val msg = errorToString(error)
                Log.e(TAG, "❌ Error: $msg (code=$error)")
                
                _isListening.value = false
                
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> {
                        // Not really an error - just no match found
                        val partial = _partialResult.value
                        if (partial.isNotBlank()) {
                            Log.d(TAG, "Using partial result: $partial")
                            resultCallback?.invoke(partial)
                        }
                        _recognitionState.value = RecognitionState.Idle
                    }
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        // Timeout - also use partial if available
                        val partial = _partialResult.value
                        if (partial.isNotBlank()) {
                            resultCallback?.invoke(partial)
                        }
                        _recognitionState.value = RecognitionState.Idle
                    }
                    else -> {
                        _recognitionState.value = RecognitionState.Error(msg)
                        errorCallback?.invoke(msg)
                    }
                }
                
                _partialResult.value = ""
            }
            
            override fun onResults(results: Bundle?) {
                Log.i(TAG, "✅ Results received")
                
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                
                Log.d(TAG, "Matches: $matches")
                Log.d(TAG, "Confidence: ${confidence?.toList()}")
                
                val text = matches?.firstOrNull()?.trim() ?: ""
                
                _isListening.value = false
                _partialResult.value = ""
                _recognitionState.value = RecognitionState.Idle
                
                if (text.isNotBlank()) {
                    Log.i(TAG, "📝 Final result: $text")
                    resultCallback?.invoke(text)
                } else {
                    Log.w(TAG, "Empty result")
                }
            }
            
            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim() ?: ""
                
                if (text.isNotBlank()) {
                    Log.i(TAG, "📝 Partial: $text")
                    _partialResult.value = text
                }
            }
            
            override fun onEvent(eventType: Int, params: Bundle?) {
                Log.d(TAG, "Event: $eventType")
            }
        }
    }
    
    private fun errorToString(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        SpeechRecognizer.ERROR_CLIENT -> "Client error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "No permission"
        SpeechRecognizer.ERROR_NETWORK -> "Network error"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
        SpeechRecognizer.ERROR_NO_MATCH -> "No match"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Busy"
        SpeechRecognizer.ERROR_SERVER -> "Server error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Speech timeout"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Language not supported"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Language unavailable"
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Server disconnected"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Too many requests"
        else -> "Unknown ($error)"
    }
}

/**
 * Recognition state for UI
 */
sealed class RecognitionState {
    object Idle : RecognitionState()
    object Listening : RecognitionState()
    object Recording : RecognitionState()
    object Processing : RecognitionState()
    data class Error(val message: String) : RecognitionState()
}
