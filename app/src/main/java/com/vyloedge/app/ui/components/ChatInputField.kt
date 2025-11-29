package com.vyloedge.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/**
 * Chat input field with send button and voice input
 */
@Composable
fun ChatInputField(
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isRecognizing: Boolean = false,
    partialResult: String = "",
    onVoiceClick: () -> Unit = {}
) {
    // Local text state for typing
    var typedText by remember { mutableStateOf("") }
    
    // When recognition ends with a result, keep it in typedText
    LaunchedEffect(isRecognizing, partialResult) {
        if (!isRecognizing && partialResult.isBlank() && typedText.isBlank()) {
            // Recognition ended, text was already sent
        } else if (isRecognizing && partialResult.isNotBlank()) {
            // Update typed text with partial result
            typedText = partialResult
        }
    }
    
    // What to display in the text field
    val displayText = when {
        isRecognizing && partialResult.isNotBlank() -> partialResult
        isRecognizing -> typedText  // Show previous typed text while listening
        else -> typedText
    }
    
    // Animation for recording state
    val micScale by animateFloatAsState(
        targetValue = if (isRecognizing) 1.2f else 1f,
        animationSpec = tween(300),
        label = "mic_scale"
    )
    
    val micColor by animateColorAsState(
        targetValue = if (isRecognizing) 
            MaterialTheme.colorScheme.error 
        else 
            MaterialTheme.colorScheme.primary,
        animationSpec = tween(300),
        label = "mic_color"
    )
    
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Voice input button
        IconButton(
            onClick = onVoiceClick,
            enabled = enabled,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = if (isRecognizing) "Stop recording" else "Voice input",
                tint = micColor,
                modifier = Modifier.scale(micScale)
            )
        }
        
        // Text input field
        OutlinedTextField(
            value = displayText,
            onValueChange = { if (!isRecognizing) typedText = it },
            modifier = Modifier.weight(1f),
            placeholder = { 
                Text(
                    if (isRecognizing) "Listening..." else "Type or speak..."
                ) 
            },
            enabled = enabled && !isRecognizing,
            shape = RoundedCornerShape(24.dp),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Send
            ),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (displayText.isNotBlank()) {
                        onSendMessage(displayText)
                        typedText = ""
                    }
                }
            ),
            singleLine = true
        )
        
        // Send button
        IconButton(
            onClick = {
                if (displayText.isNotBlank()) {
                    onSendMessage(displayText)
                    typedText = ""
                }
            },
            enabled = enabled && displayText.isNotBlank() && !isRecognizing,
            modifier = Modifier.padding(start = 4.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Send message"
            )
        }
    }
}

/**
 * Simplified chat input without voice (for backwards compatibility)
 */
@Composable
fun ChatInputFieldSimple(
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    ChatInputField(
        onSendMessage = onSendMessage,
        modifier = modifier,
        enabled = enabled,
        isRecognizing = false,
        partialResult = "",
        onVoiceClick = {}
    )
}
