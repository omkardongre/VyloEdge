package com.vyloedge.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.vyloedge.app.data.Message
import com.vyloedge.app.data.MessageType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Displays a single chat message bubble
 * Using Jetchat (Google Compose Sample) pattern
 */
@Composable
fun MessageBubble(
    message: Message,
    modifier: Modifier = Modifier
) {
    val isFromUser = message.isUser
    
    val backgroundBubbleColor = when {
        message.type == MessageType.SYSTEM -> MaterialTheme.colorScheme.surfaceVariant
        message.type == MessageType.AUDIO_EVENT -> MaterialTheme.colorScheme.tertiaryContainer
        isFromUser -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    
    val bubbleShape = if (isFromUser) {
        RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp)
    } else {
        RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp)
    }
    
    val spaceBetweenMessages = Modifier.padding(top = 4.dp)
    
    // Jetchat pattern: Row for alignment
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(spaceBetweenMessages),
        horizontalArrangement = if (isFromUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)  // Limit max width, don't force it
                .padding(horizontal = 8.dp)
        ) {
            // Jetchat pattern: Surface wraps the content
            Surface(
                color = backgroundBubbleColor,
                shape = bubbleShape
            ) {
                // Use simple Text inside Surface
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(16.dp)
                )
            }
            
            // Timestamp
            Text(
                text = formatTimestamp(message.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 2.dp)
            )
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
