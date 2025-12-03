package com.vyloedge.app.speech

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

/**
 * Production-level offline Speech-to-Text service using Vosk.
 * 
 * Features:
 * - 100% offline operation
 * - Real-time partial results
 * - Small model size (~50MB)
 * - High accuracy
 */
class VoskSpeechService(private val context: Context) : RecognitionListener {
    
    companion object {
        private const val TAG = "VoskSpeech"
        private const val SAMPLE_RATE = 16000.0f
        private const val MODEL_NAME = "model-en-us"
    }
    
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var recognizer: Recognizer? = null
    
    private val _isModelLoaded = MutableStateFlow(false)
    val isModelLoaded: StateFlow<Boolean> = _isModelLoaded.asStateFlow()
    
    private val _isModelLoading = MutableStateFlow(false)
    val isModelLoading: StateFlow<Boolean> = _isModelLoading.asStateFlow()
    
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val _partialResult = MutableStateFlow("")
    val partialResult: StateFlow<String> = _partialResult.asStateFlow()
    
    private val _recognitionState = MutableStateFlow<VoskRecognitionState>(VoskRecognitionState.Idle)
    val recognitionState: StateFlow<VoskRecognitionState> = _recognitionState.asStateFlow()
    
    private var resultCallback: ((String) -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null
    
    /**
     * Initialize and load the Vosk model.
     * This should be called at app startup.
     */
    fun initializeModel(onComplete: () -> Unit = {}, onError: (String) -> Unit = {}) {
        if (_isModelLoaded.value) {
            Log.d(TAG, "Model already loaded")
            onComplete()
            return
        }
        
        if (_isModelLoading.value) {
            Log.d(TAG, "Model loading in progress")
            return
        }
        
        _isModelLoading.value = true
        _recognitionState.value = VoskRecognitionState.Loading
        
        Log.i(TAG, "📦 Unpacking Vosk model...")
        
        StorageService.unpack(
            context,
            MODEL_NAME,
            "model",
            { loadedModel ->
                model = loadedModel
                _isModelLoaded.value = true
                _isModelLoading.value = false
                _recognitionState.value = VoskRecognitionState.Ready
                Log.i(TAG, "✅ Vosk model loaded successfully")
                onComplete()
            },
            { exception ->
                _isModelLoading.value = false
                _recognitionState.value = VoskRecognitionState.Error("Model load failed: ${exception.message}")
                Log.e(TAG, "❌ Failed to load model: ${exception.message}", exception)
                onError("Failed to load speech model: ${exception.message}")
            }
        )
    }
    
    /**
     * Check if model is ready for recognition
     */
    fun isReady(): Boolean = _isModelLoaded.value && model != null
    
    /**
     * Start listening for speech
     */
    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        this.resultCallback = onResult
        this.errorCallback = onError
        
        if (!isReady()) {
            Log.e(TAG, "Model not loaded, cannot start listening")
            onError("Speech model not loaded. Please wait for initialization.")
            return
        }
        
        if (_isListening.value) {
            Log.w(TAG, "Already listening")
            return
        }
        
        try {
            // Create recognizer
            recognizer = Recognizer(model, SAMPLE_RATE)
            
            // Create speech service
            speechService = SpeechService(recognizer, SAMPLE_RATE)
            speechService?.startListening(this)
            
            _isListening.value = true
            _partialResult.value = ""
            _recognitionState.value = VoskRecognitionState.Listening
            
            Log.i(TAG, "🎤 Started listening (Vosk)")
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start listening: ${e.message}", e)
            _recognitionState.value = VoskRecognitionState.Error("Start failed: ${e.message}")
            onError("Failed to start speech recognition: ${e.message}")
        }
    }
    
    /**
     * Stop listening and release resources
     * Safe to call multiple times
     */
    fun stopListening() {
        Log.d(TAG, "stopListening called, isListening=${_isListening.value}")
        
        // Always try to stop, even if state says not listening
        // This handles edge cases where state is out of sync
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping speech service: ${e.message}")
        }
        speechService = null
        
        try {
            recognizer?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing recognizer: ${e.message}")
        }
        recognizer = null
        
        // Clear callbacks to prevent further invocations
        resultCallback = null
        errorCallback = null
        
        _isListening.value = false
        _partialResult.value = ""
        _recognitionState.value = VoskRecognitionState.Ready
        
        Log.d(TAG, "Stopped listening - resources released")
    }
    
    /**
     * Cancel recognition without processing
     */
    fun cancel() {
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling speech service: ${e.message}")
        }
        speechService = null
        
        try {
            recognizer?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing recognizer: ${e.message}")
        }
        recognizer = null
        
        _isListening.value = false
        _partialResult.value = ""
        _recognitionState.value = VoskRecognitionState.Ready
        
        Log.d(TAG, "Cancelled")
    }
    
    /**
     * Release all resources
     */
    fun release() {
        cancel()
        model?.close()
        model = null
        _isModelLoaded.value = false
        _recognitionState.value = VoskRecognitionState.Idle
        Log.d(TAG, "Released")
    }
    
    // ==================== RecognitionListener Implementation ====================
    
    override fun onPartialResult(hypothesis: String?) {
        hypothesis?.let {
            try {
                val json = JSONObject(it)
                val partial = json.optString("partial", "")
                if (partial.isNotBlank()) {
                    Log.i(TAG, "📝 Partial: $partial")
                    _partialResult.value = partial
                }
            } catch (e: Exception) {
                // Not valid JSON, might be raw text
                if (it.isNotBlank()) {
                    _partialResult.value = it
                }
            }
        }
    }
    
    override fun onResult(hypothesis: String?) {
        hypothesis?.let {
            try {
                val json = JSONObject(it)
                val text = json.optString("text", "")
                if (text.isNotBlank()) {
                    Log.i(TAG, "✅ Result: $text")
                    _partialResult.value = ""
                    _recognitionState.value = VoskRecognitionState.Ready
                    resultCallback?.invoke(text)
                }
            } catch (e: Exception) {
                if (it.isNotBlank()) {
                    resultCallback?.invoke(it)
                }
            }
        }
    }
    
    override fun onFinalResult(hypothesis: String?) {
        _isListening.value = false
        
        hypothesis?.let {
            try {
                val json = JSONObject(it)
                val text = json.optString("text", "")
                if (text.isNotBlank()) {
                    Log.i(TAG, "🏁 Final: $text")
                    _partialResult.value = ""
                    _recognitionState.value = VoskRecognitionState.Ready
                    resultCallback?.invoke(text)
                } else {
                    // No text recognized, use partial if available
                    val partial = _partialResult.value
                    if (partial.isNotBlank()) {
                        Log.i(TAG, "🏁 Using partial as final: $partial")
                        resultCallback?.invoke(partial)
                    }
                    _partialResult.value = ""
                    _recognitionState.value = VoskRecognitionState.Ready
                }
            } catch (e: Exception) {
                if (it.isNotBlank()) {
                    resultCallback?.invoke(it)
                }
                _recognitionState.value = VoskRecognitionState.Ready
            }
        }
        
        // Clean up
        recognizer?.close()
        recognizer = null
    }
    
    override fun onError(exception: Exception?) {
        Log.e(TAG, "❌ Error: ${exception?.message}", exception)
        _isListening.value = false
        _partialResult.value = ""
        _recognitionState.value = VoskRecognitionState.Error(exception?.message ?: "Unknown error")
        errorCallback?.invoke(exception?.message ?: "Speech recognition error")
    }
    
    override fun onTimeout() {
        Log.w(TAG, "⏱️ Timeout")
        _isListening.value = false
        
        // Use partial result if available
        val partial = _partialResult.value
        if (partial.isNotBlank()) {
            Log.i(TAG, "Using partial on timeout: $partial")
            resultCallback?.invoke(partial)
        }
        
        _partialResult.value = ""
        _recognitionState.value = VoskRecognitionState.Ready
    }
}

/**
 * Recognition state for UI
 */
sealed class VoskRecognitionState {
    object Idle : VoskRecognitionState()
    object Loading : VoskRecognitionState()
    object Ready : VoskRecognitionState()
    object Listening : VoskRecognitionState()
    object Processing : VoskRecognitionState()
    data class Error(val message: String) : VoskRecognitionState()
}
