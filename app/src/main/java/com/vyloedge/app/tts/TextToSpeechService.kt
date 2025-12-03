package com.vyloedge.app.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Text-to-Speech Service using Android's built-in TTS engine
 * 
 * Provides voice output for LLM responses with:
 * - Streaming speech synthesis
 * - Speech rate and pitch control
 * - Queue management for multiple utterances
 * - Callback support for speech events
 */
class TextToSpeechService(private val context: Context) : TextToSpeech.OnInitListener {
    
    companion object {
        private const val TAG = "TTSService"
        private const val DEFAULT_SPEECH_RATE = 1.0f
        private const val DEFAULT_PITCH = 1.0f
    }
    
    private var tts: TextToSpeech? = null
    
    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private var speechRate = DEFAULT_SPEECH_RATE
    private var pitch = DEFAULT_PITCH
    
    private var onSpeechStarted: (() -> Unit)? = null
    private var onSpeechCompleted: (() -> Unit)? = null
    private var onSpeechError: ((String) -> Unit)? = null
    
    /**
     * Initialize the TTS engine
     */
    fun initialize() {
        if (tts != null) {
            Log.d(TAG, "TTS already initialized")
            return
        }
        
        Log.i(TAG, "Initializing TTS engine...")
        tts = TextToSpeech(context, this)
    }
    
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            
            if (result == TextToSpeech.LANG_MISSING_DATA || 
                result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "Language not supported, trying default")
                tts?.setLanguage(Locale.getDefault())
            }
            
            // Set up utterance listener
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    Log.d(TAG, "Speech started: $utteranceId")
                    _isSpeaking.value = true
                    onSpeechStarted?.invoke()
                }
                
                override fun onDone(utteranceId: String?) {
                    Log.d(TAG, "Speech completed: $utteranceId")
                    _isSpeaking.value = false
                    onSpeechCompleted?.invoke()
                }
                
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    Log.e(TAG, "Speech error: $utteranceId")
                    _isSpeaking.value = false
                    onSpeechError?.invoke("Speech synthesis failed")
                }
                
                override fun onError(utteranceId: String?, errorCode: Int) {
                    Log.e(TAG, "Speech error: $utteranceId, code: $errorCode")
                    _isSpeaking.value = false
                    onSpeechError?.invoke("Speech error code: $errorCode")
                }
            })
            
            // Apply settings
            tts?.setSpeechRate(speechRate)
            tts?.setPitch(pitch)
            
            _isInitialized.value = true
            Log.i(TAG, "TTS initialized successfully")
        } else {
            Log.e(TAG, "TTS initialization failed with status: $status")
            _isInitialized.value = false
        }
    }
    
    /**
     * Check if TTS is enabled
     */
    fun isEnabled(): Boolean = _isEnabled.value
    
    /**
     * Enable or disable TTS
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        Log.i(TAG, "TTS ${if (enabled) "enabled" else "disabled"}")
        
        if (enabled && !_isInitialized.value) {
            initialize()
        }
        
        if (!enabled && _isSpeaking.value) {
            stop()
        }
    }
    
    /**
     * Toggle TTS enabled state
     */
    fun toggle(): Boolean {
        setEnabled(!_isEnabled.value)
        return _isEnabled.value
    }
    
    /**
     * Speak the given text
     * 
     * @param text Text to speak
     * @param flush If true, stops current speech and starts new. If false, queues.
     */
    fun speak(
        text: String,
        flush: Boolean = true,
        onStarted: (() -> Unit)? = null,
        onCompleted: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        if (!_isEnabled.value) {
            Log.d(TAG, "TTS disabled, skipping speech")
            return
        }
        
        if (!_isInitialized.value) {
            Log.w(TAG, "TTS not initialized, initializing now...")
            initialize()
            // Queue the speech for after initialization
            return
        }
        
        if (text.isBlank()) {
            Log.d(TAG, "Empty text, skipping")
            return
        }
        
        // Clean text for speech
        val cleanedText = cleanTextForSpeech(text)
        if (cleanedText.isBlank()) {
            Log.d(TAG, "Cleaned text is empty, skipping")
            return
        }
        
        // Set callbacks
        this.onSpeechStarted = onStarted
        this.onSpeechCompleted = onCompleted
        this.onSpeechError = onError
        
        val utteranceId = UUID.randomUUID().toString()
        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        
        Log.d(TAG, "Speaking: ${cleanedText.take(50)}...")
        
        tts?.speak(cleanedText, queueMode, null, utteranceId)
    }
    
    /**
     * Speak LLM response (handles markdown, code blocks, etc.)
     */
    fun speakResponse(response: String) {
        if (!_isEnabled.value) return
        
        val cleanedResponse = cleanLLMResponse(response)
        speak(cleanedResponse)
    }
    
    /**
     * Stop current speech
     */
    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
        Log.d(TAG, "Speech stopped")
    }
    
    /**
     * Set speech rate (0.5 = half speed, 1.0 = normal, 2.0 = double speed)
     */
    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2.0f)
        tts?.setSpeechRate(speechRate)
        Log.d(TAG, "Speech rate set to: $speechRate")
    }
    
    /**
     * Set pitch (0.5 = lower, 1.0 = normal, 2.0 = higher)
     */
    fun setPitch(pitchValue: Float) {
        pitch = pitchValue.coerceIn(0.5f, 2.0f)
        tts?.setPitch(pitch)
        Log.d(TAG, "Pitch set to: $pitch")
    }
    
    /**
     * Clean text for speech synthesis
     */
    private fun cleanTextForSpeech(text: String): String {
        return text
            // Remove markdown formatting
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")  // Bold
            .replace(Regex("\\*(.+?)\\*"), "$1")        // Italic
            .replace(Regex("__(.+?)__"), "$1")          // Bold
            .replace(Regex("_(.+?)_"), "$1")            // Italic
            .replace(Regex("`(.+?)`"), "$1")            // Inline code
            // Remove headers
            .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
            // Remove bullet points
            .replace(Regex("^[\\-*+]\\s+", RegexOption.MULTILINE), "")
            // Remove numbered lists
            .replace(Regex("^\\d+\\.\\s+", RegexOption.MULTILINE), "")
            // Remove links
            .replace(Regex("\\[(.+?)\\]\\(.+?\\)"), "$1")
            // Remove URLs
            .replace(Regex("https?://\\S+"), "")
            // Remove emojis (basic)
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), "")
            // Clean up whitespace
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    
    /**
     * Clean LLM response for speech
     */
    private fun cleanLLMResponse(response: String): String {
        var cleaned = response
        
        // Remove code blocks entirely (don't read code aloud)
        cleaned = cleaned.replace(Regex("```[\\s\\S]*?```"), "I've provided some code.")
        
        // Remove inline code but keep the content
        cleaned = cleaned.replace(Regex("`([^`]+)`"), "$1")
        
        // Apply general cleaning
        cleaned = cleanTextForSpeech(cleaned)
        
        // Limit length for very long responses
        if (cleaned.length > 500) {
            cleaned = cleaned.take(500) + ". And more."
        }
        
        return cleaned
    }
    
    /**
     * Check if TTS is available on this device
     */
    fun isAvailable(): Boolean {
        return _isInitialized.value
    }
    
    /**
     * Release TTS resources
     */
    fun release() {
        Log.i(TAG, "Releasing TTS resources")
        tts?.stop()
        tts?.shutdown()
        tts = null
        _isInitialized.value = false
        _isSpeaking.value = false
    }
}
