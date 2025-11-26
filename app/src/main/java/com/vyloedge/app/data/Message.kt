package com.vyloedge.app.data

import java.util.UUID

/**
 * Represents a single chat message
 */
data class Message(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val type: MessageType = MessageType.TEXT
)

enum class MessageType {
    TEXT,              // Regular text message
    AUDIO_EVENT,       // Audio classification result
    SYSTEM             // System notification
}
