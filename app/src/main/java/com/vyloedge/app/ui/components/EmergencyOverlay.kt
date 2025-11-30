package com.vyloedge.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vyloedge.app.safety.EmergencyState
import com.vyloedge.app.safety.EmergencyType

/**
 * Full-screen emergency overlay with countdown
 * Shows when emergency is detected (fall, distress sounds)
 */
@Composable
fun EmergencyOverlay(
    state: EmergencyState,
    countdown: Int,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Only show for active emergency states
    val showOverlay = state is EmergencyState.EmergencyDetected ||
                      state is EmergencyState.Countdown ||
                      state is EmergencyState.Responding
    
    if (!showOverlay) return
    
    // Pulsing animation
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )
    
    val backgroundColor by animateColorAsState(
        targetValue = if (countdown <= 3) Color(0xFFD32F2F) else Color(0xFFE53935),
        animationSpec = tween(300),
        label = "bgColor"
    )
    
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor.copy(alpha = 0.95f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            // Emergency icon
            Text(
                text = "🚨",
                fontSize = 72.sp,
                modifier = Modifier.scale(scale)
            )
            
            Spacer(modifier = Modifier.height(24.dp))
            
            // Emergency type
            val (type, description) = when (state) {
                is EmergencyState.EmergencyDetected -> state.type to state.description
                is EmergencyState.Countdown -> state.type to state.description
                is EmergencyState.Responding -> state.type to state.description
                else -> EmergencyType.MANUAL to ""
            }
            
            Text(
                text = type.displayName.uppercase(),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            Text(
                text = description,
                fontSize = 16.sp,
                color = Color.White.copy(alpha = 0.9f),
                textAlign = TextAlign.Center
            )
            
            Spacer(modifier = Modifier.height(32.dp))
            
            // Countdown or status
            when (state) {
                is EmergencyState.Countdown -> {
                    // Large countdown number
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .background(Color.White.copy(alpha = 0.2f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$countdown",
                            fontSize = 64.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.scale(scale)
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        text = "Calling emergency contact in...",
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                }
                
                is EmergencyState.Responding -> {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        text = "Sending emergency alert...",
                        fontSize = 16.sp,
                        color = Color.White
                    )
                }
                
                is EmergencyState.ResponseSent -> {
                    Text(
                        text = "✓",
                        fontSize = 72.sp,
                        color = Color.White
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        text = "Emergency alert sent!",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                
                else -> {}
            }
            
            Spacer(modifier = Modifier.height(48.dp))
            
            // Cancel button (only during countdown)
            if (state is EmergencyState.Countdown || state is EmergencyState.EmergencyDetected) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFFD32F2F)
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(56.dp)
                ) {
                    Text(
                        text = "I'M OK - CANCEL",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Text(
                    text = "Tap if this is a false alarm",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}
