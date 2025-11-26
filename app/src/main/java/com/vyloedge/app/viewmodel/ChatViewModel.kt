package com.vyloedge.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.data.Message
import com.vyloedge.app.data.MessageType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for chat interface
 * Manages message state and user interactions
 */
class ChatViewModel : ViewModel() {
    
    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()
    
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    init {
        // Add welcome message
        addMessage(
            content = "Hello! I'm VyloEdge, your audio-aware AI assistant. I can detect sounds around you and provide contextual assistance.",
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
     * Add audio classification result as a message
     */
    fun onAudioEventDetected(eventName: String, confidence: Float) {
        val confidencePercent = (confidence * 100).toInt()
        addMessage(
            content = "🔊 Detected: $eventName ($confidencePercent% confidence)",
            isUser = false,
            type = MessageType.AUDIO_EVENT
        )
    }
    
    /**
     * Clear all messages
     */
    fun clearMessages() {
        _messages.value = emptyList()
    }
}
