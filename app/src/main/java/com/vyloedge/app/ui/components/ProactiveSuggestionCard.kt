package com.vyloedge.app.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vyloedge.app.intelligence.ProactiveSuggestion
import com.vyloedge.app.intelligence.SuggestionType

/**
 * Card showing proactive AI suggestions based on context
 */
@Composable
fun ProactiveSuggestionCard(
    suggestion: ProactiveSuggestion?,
    onAccept: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = suggestion != null,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        suggestion?.let { s ->
            val containerColor = when (s.type) {
                SuggestionType.ROUTINE -> MaterialTheme.colorScheme.primaryContainer
                SuggestionType.HEALTH -> MaterialTheme.colorScheme.tertiaryContainer
                SuggestionType.SAFETY -> MaterialTheme.colorScheme.errorContainer
                SuggestionType.ALERT -> MaterialTheme.colorScheme.secondaryContainer
                SuggestionType.CONTEXT -> MaterialTheme.colorScheme.surfaceVariant
            }
            
            val contentColor = when (s.type) {
                SuggestionType.ROUTINE -> MaterialTheme.colorScheme.onPrimaryContainer
                SuggestionType.HEALTH -> MaterialTheme.colorScheme.onTertiaryContainer
                SuggestionType.SAFETY -> MaterialTheme.colorScheme.onErrorContainer
                SuggestionType.ALERT -> MaterialTheme.colorScheme.onSecondaryContainer
                SuggestionType.CONTEXT -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = containerColor)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            // Icon
                            Text(
                                text = s.icon,
                                fontSize = 24.sp
                            )
                            
                            Spacer(modifier = Modifier.width(12.dp))
                            
                            // Title
                            Text(
                                text = s.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = contentColor
                            )
                        }
                        
                        // Dismiss button
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = contentColor.copy(alpha = 0.7f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    // Message
                    Text(
                        text = s.message,
                        fontSize = 14.sp,
                        color = contentColor.copy(alpha = 0.85f),
                        lineHeight = 20.sp
                    )
                    
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    // Action button
                    Button(
                        onClick = { onAccept(s.action) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = contentColor,
                            contentColor = containerColor
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            text = "Sure!",
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sound alert banner for hearing accessibility
 */
@Composable
fun SoundAlertBanner(
    sound: String?,
    icon: String,
    isUrgent: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = sound != null,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        val backgroundColor = if (isUrgent) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
        
        val contentColor = if (isUrgent) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        }
        
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = backgroundColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = icon,
                        fontSize = 24.sp
                    )
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Column {
                        Text(
                            text = if (isUrgent) "SOUND ALERT" else "Sound Detected",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = contentColor.copy(alpha = 0.7f)
                        )
                        Text(
                            text = sound ?: "",
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp,
                            color = contentColor
                        )
                    }
                }
                
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = contentColor
                    )
                }
            }
        }
    }
}
