package com.vyloedge.app.accessibility

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hearing Accessibility Service
 * 
 * Provides real-time visual and haptic alerts for deaf/hard-of-hearing users:
 * - Visual notifications for important sounds (doorbell, alarm, baby cry)
 * - Haptic feedback patterns for different sound types
 * - Sound direction indicator (left/right/behind)
 * - Real-time speech-to-text captioning
 * 
 * Uses Edge Impulse audio classification model
 */
class HearingAccessibilityService(private val context: Context) {
    
    companion object {
        private const val TAG = "HearingAccessibility"
        
        // Priority sounds that need immediate attention (must match audio model)
        // Original ESC-50: silence, dog_bark, speech, doorbell, baby_cry, glass_breaking, music, alarm
        // New additions: scream, cough, siren (from FSD50K + COUGHVID)
        val URGENT_SOUNDS = setOf(
            "alarm", "doorbell", "baby_cry", 
            "glass_breaking", "dog_bark",
            "scream", "siren"  // NEW: distress sounds
        )
        
        // Informational sounds
        val INFO_SOUNDS = setOf(
            "speech", "music"
        )
        
        // Health-related sounds
        val HEALTH_SOUNDS = setOf(
            "cough"  // NEW: respiratory health
        )
        
        // Vibration patterns for different sound types
        val VIBRATION_PATTERNS = mapOf(
            "urgent" to longArrayOf(0, 200, 100, 200, 100, 200),  // SOS-like
            "doorbell" to longArrayOf(0, 300, 100, 300),           // Ding-dong
            "baby_cry" to longArrayOf(0, 500, 100, 500, 100, 500), // Continuous
            "phone" to longArrayOf(0, 200, 200, 200, 200, 200),    // Ring pattern
            "speech" to longArrayOf(0, 100),                        // Single tap
            "info" to longArrayOf(0, 150, 100, 150)                 // Double tap
        )
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    // Get vibrator using modern API for Android 12+
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vibratorManager.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _currentSound = MutableStateFlow<SoundAlert?>(null)
    val currentSound: StateFlow<SoundAlert?> = _currentSound.asStateFlow()
    
    private val _recentSounds = MutableStateFlow<List<SoundAlert>>(emptyList())
    val recentSounds: StateFlow<List<SoundAlert>> = _recentSounds.asStateFlow()
    
    private val _speechCaption = MutableStateFlow("")
    val speechCaption: StateFlow<String> = _speechCaption.asStateFlow()
    
    // Settings
    private var vibrationEnabled = true
    private var visualAlertsEnabled = true
    
    // Cooldown to prevent spam
    private val soundCooldowns = mutableMapOf<String, Long>()
    private val cooldownMs = 3000L
    
    /**
     * Enable/disable hearing accessibility
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        Log.i(TAG, "Hearing accessibility ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Configure settings
     */
    fun configure(vibration: Boolean = true, visualAlerts: Boolean = true) {
        vibrationEnabled = vibration
        visualAlertsEnabled = visualAlerts
    }
    
    /**
     * Process audio classification result
     */
    fun processAudioClassification(label: String, confidence: Float) {
        if (!_isEnabled.value) return
        if (confidence < 0.75f) return  // Match ClassificationService threshold
        
        val currentTime = System.currentTimeMillis()
        val normalizedLabel = label.lowercase().replace(" ", "_")
        
        // Check cooldown
        val lastTime = soundCooldowns[normalizedLabel] ?: 0L
        if (currentTime - lastTime < cooldownMs) return
        
        soundCooldowns[normalizedLabel] = currentTime
        
        // Determine sound priority and type
        val soundType = when {
            URGENT_SOUNDS.contains(normalizedLabel) -> SoundType.URGENT
            INFO_SOUNDS.contains(normalizedLabel) -> SoundType.INFO
            else -> SoundType.AMBIENT
        }
        
        val alert = SoundAlert(
            sound = normalizedLabel,
            displayName = formatSoundName(normalizedLabel),
            confidence = confidence,
            type = soundType,
            timestamp = currentTime,
            icon = getSoundIcon(normalizedLabel)
        )
        
        // Update current sound
        _currentSound.value = alert
        
        // Add to recent sounds (keep last 10)
        _recentSounds.value = (_recentSounds.value + alert).takeLast(10)
        
        // Trigger appropriate feedback
        when (soundType) {
            SoundType.URGENT -> triggerUrgentAlert(alert)
            SoundType.INFO -> triggerInfoAlert(alert)
            SoundType.AMBIENT -> { /* No vibration for ambient sounds */ }
        }
        
        Log.i(TAG, "Sound detected: ${alert.displayName} (${soundType})")
        
        // Clear current sound after a delay
        scope.launch {
            delay(2000)
            if (_currentSound.value == alert) {
                _currentSound.value = null
            }
        }
    }
    
    /**
     * Process speech recognition for live captions
     */
    fun updateSpeechCaption(text: String) {
        if (!_isEnabled.value) return
        _speechCaption.value = text
    }
    
    /**
     * Clear speech caption
     */
    fun clearSpeechCaption() {
        _speechCaption.value = ""
    }
    
    /**
     * Trigger urgent alert (high priority sounds)
     */
    private fun triggerUrgentAlert(alert: SoundAlert) {
        Log.w(TAG, "🚨 URGENT SOUND: ${alert.displayName}")
        
        if (vibrationEnabled && vibrator.hasVibrator()) {
            val pattern = when {
                alert.sound.contains("doorbell") -> VIBRATION_PATTERNS["doorbell"]
                alert.sound.contains("baby") -> VIBRATION_PATTERNS["baby_cry"]
                else -> VIBRATION_PATTERNS["urgent"]
            }
            pattern?.let {
                try {
                    vibrator.vibrate(VibrationEffect.createWaveform(it, -1))
                    Log.d(TAG, "Vibration triggered for ${alert.sound}")
                } catch (e: Exception) {
                    Log.e(TAG, "Vibration failed: ${e.message}")
                }
            }
        } else {
            Log.w(TAG, "Vibration disabled or not available")
        }
    }
    
    /**
     * Trigger informational alert
     */
    private fun triggerInfoAlert(alert: SoundAlert) {
        if (vibrationEnabled && vibrator.hasVibrator()) {
            val pattern = when {
                alert.sound.contains("phone") -> VIBRATION_PATTERNS["phone"]
                alert.sound.contains("speech") -> VIBRATION_PATTERNS["speech"]
                else -> VIBRATION_PATTERNS["info"]
            }
            pattern?.let {
                try {
                    vibrator.vibrate(VibrationEffect.createWaveform(it, -1))
                    Log.d(TAG, "Info vibration triggered for ${alert.sound}")
                } catch (e: Exception) {
                    Log.e(TAG, "Info vibration failed: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Format sound name for display
     */
    private fun formatSoundName(sound: String): String {
        return sound.split("_").joinToString(" ") { 
            it.replaceFirstChar { c -> c.uppercase() }
        }
    }
    
    /**
     * Get appropriate icon for sound type
     */
    private fun getSoundIcon(sound: String): String {
        return when {
            sound.contains("doorbell") || sound.contains("knock") -> "🚪"
            sound.contains("alarm") || sound.contains("siren") -> "🚨"
            sound.contains("baby") -> "👶"
            sound.contains("dog") -> "🐕"
            sound.contains("phone") -> "📱"
            sound.contains("music") -> "🎵"
            sound.contains("speech") || sound.contains("voice") -> "🗣️"
            sound.contains("glass") -> "💔"
            sound.contains("horn") -> "📯"
            sound.contains("water") -> "💧"
            else -> "🔊"
        }
    }
    
    /**
     * Get sound alerts as visual notifications for UI
     */
    fun getVisualNotifications(): List<SoundAlert> {
        return _recentSounds.value.filter { 
            System.currentTimeMillis() - it.timestamp < 30000 // Last 30 seconds
        }
    }
    
    /**
     * Clear all alerts
     */
    fun clearAlerts() {
        _currentSound.value = null
        _recentSounds.value = emptyList()
    }
    
    fun release() {
        scope.cancel()
    }
}

/**
 * Sound alert data
 */
data class SoundAlert(
    val sound: String,
    val displayName: String,
    val confidence: Float,
    val type: SoundType,
    val timestamp: Long,
    val icon: String
)

/**
 * Sound priority types
 */
enum class SoundType {
    URGENT,   // Needs immediate attention (alarm, doorbell, baby cry)
    INFO,     // Informational (phone, speech, music)
    AMBIENT   // Background sounds (traffic, nature)
}
