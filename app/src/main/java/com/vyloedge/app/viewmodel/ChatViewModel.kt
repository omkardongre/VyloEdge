package com.vyloedge.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.audio.ClassificationService
import com.vyloedge.app.data.Message
import com.vyloedge.app.data.MessageType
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
    
    private val classificationService = ClassificationService(application)
    private val activityService = ActivityRecognitionService(application)
    
    init {
        // Add welcome message
        addMessage(
            content = "Hello! I'm VyloEdge. Tap the microphone button to start listening for audio events.",
            isUser = false,
            type = MessageType.SYSTEM
        )
        
        // Initialize services
        classificationService.initialize()
        activityService.initialize()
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
        
        // Add user message
        addMessage(
            content = text.trim(),
            isUser = true
        )
        
        // TODO: Process with AI (Week 3)
        // For now, just echo back
        viewModelScope.launch {
            _isLoading.value = true
            kotlinx.coroutines.delay(500) // Simulate processing
            addMessage(
                content = "I received your message: \"$text\"",
                isUser = false
            )
            _isLoading.value = false
        }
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
    
    override fun onCleared() {
        super.onCleared()
        classificationService.release()
        activityService.release()
    }
}
