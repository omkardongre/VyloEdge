package com.vyloedge.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.audio.ClassificationService
import com.vyloedge.app.data.Message
import com.vyloedge.app.data.MessageType
import com.vyloedge.app.ml.GemmaInferenceService
import com.vyloedge.app.ml.GemmaModel
import com.vyloedge.app.sensors.ActivityRecognitionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for chat interface with audio classification
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {
    
    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()
    
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val _isTrackingActivity = MutableStateFlow(false)
    val isTrackingActivity: StateFlow<Boolean> = _isTrackingActivity.asStateFlow()
    
    private val _currentActivity = MutableStateFlow<String?>(null)
    val currentActivity: StateFlow<String?> = _currentActivity.asStateFlow()
    
    private val _isLlmReady = MutableStateFlow(false)
    val isLlmReady: StateFlow<Boolean> = _isLlmReady.asStateFlow()
    
    private val _llmError = MutableStateFlow<String?>(null)
    val llmError: StateFlow<String?> = _llmError.asStateFlow()
    
    // Vision context
    private val _detectedObjects = MutableStateFlow<List<String>>(emptyList())
    val detectedObjects: StateFlow<List<String>> = _detectedObjects.asStateFlow()
    
    private val _isVisionActive = MutableStateFlow(false)
    val isVisionActive: StateFlow<Boolean> = _isVisionActive.asStateFlow()
    
    private val classificationService = ClassificationService(application)
    private val activityService = ActivityRecognitionService(application)
    private val gemmaService = GemmaInferenceService(application)
    
    companion object {
        private const val TAG = "ChatViewModel"
    }
    
    init {
        // Initialize services
        classificationService.initialize()
        activityService.initialize()
        
        // Check if LLM model is available
        initializeLlm()
    }
    
    /**
     * Initialize Gemma LLM if model is available
     */
    private fun initializeLlm() {
        viewModelScope.launch {
            try {
                val selectedModel = GemmaModel.selectedModel
                val modelExists = GemmaModel.modelExists(
                    getApplication<Application>().filesDir.absolutePath,
                    selectedModel
                )
                
                if (modelExists) {
                    Log.d(TAG, "Found model: ${selectedModel.modelName}, initializing...")
                    
                    // Clear any previous messages
                    _messages.value = emptyList()
                    
                    addMessage(
                        content = "🤖 Initializing AI model...",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                    
                    gemmaService.initialize(selectedModel)
                    _isLlmReady.value = true
                    
                    // Clear initialization message and show welcome
                    _messages.value = emptyList()
                    addMessage(
                        content = "Hello! I'm VyloEdge, your on-device AI assistant. I can understand your questions and the world around you. How can I help?",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                } else {
                    Log.w(TAG, "Model not found: ${selectedModel.modelName}")
                    addMessage(
                        content = "⚠️ AI model not installed. Please download a model from settings.",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize LLM: ${e.message}", e)
                _llmError.value = e.message
                _messages.value = emptyList()
                addMessage(
                    content = "❌ Failed to load AI model: ${e.message}",
                    isUser = false,
                    type = MessageType.SYSTEM
                )
            }
        }
    }
    
    /**
     * Check if microphone permission is granted
     */
    fun hasAudioPermission(): Boolean {
        return classificationService.hasPermission()
    }
    
    /**
     * Start listening for audio events
     */
    fun startListening() {
        if (_isListening.value) return
        
        if (!hasAudioPermission()) {
            addMessage(
                content = "⚠️ Microphone permission required",
                isUser = false,
                type = MessageType.SYSTEM
            )
            return
        }
        
        _isListening.value = true
        addMessage(
            content = "🎤 Listening for audio events...",
            isUser = false,
            type = MessageType.SYSTEM
        )
        
        classificationService.start { label, confidence ->
            onAudioEventDetected(label, confidence)
        }
    }
    
    /**
     * Stop listening
     */
    fun stopListening() {
        if (!_isListening.value) return
        
        _isListening.value = false
        classificationService.stop()
        
        addMessage(
            content = "🔇 Stopped listening",
            isUser = false,
            type = MessageType.SYSTEM
        )
    }
    
    /**
     * Add a new message to the chat
     */
    fun addMessage(
        content: String,
        isUser: Boolean,
        type: MessageType = MessageType.TEXT
    ) {
        val message = Message(
            content = content,
            isUser = isUser,
            type = type
        )
        
        _messages.update { currentMessages ->
            currentMessages + message
        }
    }
    
    /**
     * Send a user message
     */
    fun sendMessage(text: String) {
        if (text.isBlank()) return
        
        val trimmedText = text.trim()
        
        // Add user message
        addMessage(
            content = trimmedText,
            isUser = true
        )
        
        // Check if LLM is ready
        if (!_isLlmReady.value) {
            addMessage(
                content = "⚠️ AI model not ready. Please wait for initialization or download a model.",
                isUser = false,
                type = MessageType.SYSTEM
            )
            return
        }
        
        // Generate response with LLM
        viewModelScope.launch {
            try {
                _isLoading.value = true
                
                // Build prompt (simple for now, will enhance in Phase 3)
                val prompt = buildPrompt(trimmedText)
                
                // Create empty assistant message for streaming
                val assistantMessage = Message(
                    content = "",
                    isUser = false
                )
                
                // Add to messages and get its index
                _messages.update { it + assistantMessage }
                val messageIndex = _messages.value.size - 1
                
                // Variable to accumulate the full response
                var fullResponse = ""
                
                // Generate response with streaming
                gemmaService.generateResponseStreaming(prompt) { partialResponse ->
                    // Accumulate the response
                    fullResponse += partialResponse
                    
                    // Update the message at the specific index
                    viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        _messages.update { messages ->
                            messages.toMutableList().apply {
                                if (size > messageIndex) {
                                    this[messageIndex] = this[messageIndex].copy(
                                        content = fullResponse
                                    )
                                }
                            }
                        }
                    }
                }
                
                Log.d(TAG, "Response generated successfully")
                
            } catch (e: Exception) {
                Log.e(TAG, "Error generating response: ${e.message}", e)
                addMessage(
                    content = "❌ Error: ${e.message}",
                    isUser = false,
                    type = MessageType.SYSTEM
                )
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Build prompt with context (audio, vision, activity)
     */
    private fun buildPrompt(userMessage: String): String {
        val contextParts = mutableListOf<String>()
        
        // Add vision context
        if (_detectedObjects.value.isNotEmpty()) {
            val objects = _detectedObjects.value.take(5).joinToString(", ")
            contextParts.add("I see: $objects")
        }
        
        // Add activity context (if available - future)
        // Add audio context (if available - future)
        // Add time/location context (if available - future)
        
        return if (contextParts.isNotEmpty()) {
            val context = contextParts.joinToString(" | ")
            "[Context: $context]\n\nUser: $userMessage"
        } else {
            userMessage
        }
    }
    
    /**
     * Update detected objects from vision pipeline
     */
    fun updateDetectedObjects(objects: List<String>) {
        _detectedObjects.value = objects
    }
    
    /**
     * Toggle vision detection
     */
    fun setVisionActive(active: Boolean) {
        _isVisionActive.value = active
    }
    
    /**
     * Handle audio event detection
     */
    private fun onAudioEventDetected(eventName: String, confidence: Float) {
        val confidencePercent = (confidence * 100).toInt()
        addMessage(
            content = "🔊 $eventName ($confidencePercent%)",
            isUser = false,
            type = MessageType.AUDIO_EVENT
        )
    }
    
    /**
     * Start activity recognition
     */
    fun startActivityTracking() {
        if (_isTrackingActivity.value) return
        
        _isTrackingActivity.value = true
        addMessage(
            content = "🏃 Tracking your activity...",
            isUser = false,
            type = MessageType.SYSTEM
        )
        
        activityService.start { activity, confidence ->
            onActivityDetected(activity, confidence)
        }
    }
    
    /**
     * Stop activity recognition
     */
    fun stopActivityTracking() {
        if (!_isTrackingActivity.value) return
        
        _isTrackingActivity.value = false
        activityService.stop()
        _currentActivity.value = null
        
        addMessage(
            content = "⏸️ Stopped activity tracking",
            isUser = false,
            type = MessageType.SYSTEM
        )
    }
    
    /**
     * Handle activity detection
     */
    private fun onActivityDetected(activity: String, confidence: Float) {
        _currentActivity.value = activity
        val confidencePercent = (confidence * 100).toInt()
        addMessage(
            content = "🏃 Activity: $activity ($confidencePercent%)",
            isUser = false,
            type = MessageType.SYSTEM
        )
    }
    
    /**
     * Clear all messages
     */
    fun clearMessages() {
        _messages.value = emptyList()
    }
    
    /**
     * Retry LLM initialization
     */
    fun retryLlmInit() {
        initializeLlm()
    }
    
    override fun onCleared() {
        super.onCleared()
        classificationService.release()
        activityService.release()
        gemmaService.close()
    }
}
