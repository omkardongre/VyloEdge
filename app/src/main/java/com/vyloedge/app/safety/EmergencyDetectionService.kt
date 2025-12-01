package com.vyloedge.app.safety

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Emergency Detection & Response Service
 * 
 * Monitors for emergency situations and triggers appropriate responses:
 * - Fall detection (sudden acceleration change + impact + stillness)
 * - Distress sounds (scream, glass breaking, gunshot)
 * - Manual emergency trigger (shake gesture)
 * 
 * When emergency detected:
 * 1. Vibrate alert
 * 2. Show countdown (10 seconds to cancel)
 * 3. If not cancelled: Call emergency contact + send SMS with location
 */
class EmergencyDetectionService(private val context: Context) {
    
    companion object {
        private const val TAG = "EmergencyDetection"
        private const val FALL_DETECTION_THRESHOLD = 2.5f  // G-force
        private const val IMPACT_THRESHOLD = 3.0f          // G-force for impact
        private const val STILLNESS_THRESHOLD = 0.3f       // Movement after fall
        private const val EMERGENCY_COUNTDOWN_MS = 10000L  // 10 seconds to cancel
        
        // Emergency sound classes (must match audio model)
        // Original ESC-50: silence, dog_bark, speech, doorbell, baby_cry, glass_breaking, music, alarm
        // New additions: scream, cough, siren (from FSD50K + COUGHVID)
        val EMERGENCY_SOUNDS = setOf("glass_breaking", "alarm", "scream", "siren")
    }
    
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()
    
    private val _emergencyState = MutableStateFlow<EmergencyState>(EmergencyState.Normal)
    val emergencyState: StateFlow<EmergencyState> = _emergencyState.asStateFlow()
    
    private val _countdownSeconds = MutableStateFlow(0)
    val countdownSeconds: StateFlow<Int> = _countdownSeconds.asStateFlow()
    
    // Emergency contacts (should be configurable by user)
    private var emergencyContacts = mutableListOf<EmergencyContact>()
    
    // Fall detection state
    private var lastAccelMagnitude = 0f
    private var fallDetectedTime = 0L
    private var impactDetected = false
    
    private var emergencyJob: Job? = null
    
    /**
     * Enable/disable emergency detection
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        Log.i(TAG, "Emergency detection ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Add emergency contact
     */
    fun addEmergencyContact(name: String, phone: String, relationship: String = "") {
        emergencyContacts.add(EmergencyContact(name, phone, relationship))
        Log.i(TAG, "Added emergency contact: $name")
    }
    
    /**
     * Process accelerometer data for fall detection
     * 
     * Fall detection algorithm:
     * 1. Free-fall detection (acceleration < 0.5g)
     * 2. Impact detection (acceleration > 3g)
     * 3. Stillness detection (low movement after impact)
     */
    fun processAccelerometerData(x: Float, y: Float, z: Float) {
        if (!_isEnabled.value) return
        
        val magnitude = kotlin.math.sqrt(x * x + y * y + z * z)
        val currentTime = System.currentTimeMillis()
        
        // Phase 1: Detect free-fall (sudden drop in acceleration)
        if (magnitude < 0.5f && lastAccelMagnitude > 0.8f) {
            Log.d(TAG, "Free-fall detected")
            fallDetectedTime = currentTime
        }
        
        // Phase 2: Detect impact (high acceleration spike)
        if (fallDetectedTime > 0 && currentTime - fallDetectedTime < 1000) {
            if (magnitude > IMPACT_THRESHOLD) {
                Log.d(TAG, "Impact detected: ${magnitude}g")
                impactDetected = true
            }
        }
        
        // Phase 3: Detect stillness after impact
        if (impactDetected && currentTime - fallDetectedTime > 2000) {
            if (magnitude < STILLNESS_THRESHOLD + 1.0f) { // Near 1g (gravity only)
                Log.w(TAG, "⚠️ FALL DETECTED - User may be unconscious")
                triggerEmergency(EmergencyType.FALL, "Fall detected - user may need help")
                resetFallDetection()
            } else {
                // User is moving, false alarm
                resetFallDetection()
            }
        }
        
        // Reset if too much time passed
        if (fallDetectedTime > 0 && currentTime - fallDetectedTime > 5000) {
            resetFallDetection()
        }
        
        lastAccelMagnitude = magnitude
    }
    
    private fun resetFallDetection() {
        fallDetectedTime = 0L
        impactDetected = false
    }
    
    /**
     * Process audio classification for distress sounds
     */
    fun processAudioClassification(label: String, confidence: Float) {
        if (!_isEnabled.value) return
        if (confidence < 0.7f) return
        
        if (EMERGENCY_SOUNDS.contains(label.lowercase())) {
            Log.w(TAG, "⚠️ DISTRESS SOUND DETECTED: $label ($confidence)")
            triggerEmergency(
                EmergencyType.DISTRESS_SOUND,
                "Distress sound detected: $label"
            )
        }
    }
    
    /**
     * Manual emergency trigger (e.g., from shake gesture)
     */
    fun triggerManualEmergency() {
        Log.w(TAG, "⚠️ MANUAL EMERGENCY TRIGGERED")
        triggerEmergency(EmergencyType.MANUAL, "Manual emergency triggered")
    }
    
    /**
     * Trigger emergency response sequence
     */
    private fun triggerEmergency(type: EmergencyType, description: String) {
        if (_emergencyState.value is EmergencyState.EmergencyDetected ||
            _emergencyState.value is EmergencyState.Countdown) {
            return // Already in emergency mode
        }
        
        Log.w(TAG, "🚨 EMERGENCY: $type - $description")
        
        _emergencyState.value = EmergencyState.EmergencyDetected(type, description)
        
        // Vibrate alert
        vibrateEmergencyAlert()
        
        // Start countdown
        startEmergencyCountdown(type, description)
    }
    
    /**
     * Start countdown before calling emergency services
     */
    private fun startEmergencyCountdown(type: EmergencyType, description: String) {
        emergencyJob?.cancel()
        
        emergencyJob = scope.launch {
            _countdownSeconds.value = (EMERGENCY_COUNTDOWN_MS / 1000).toInt()
            _emergencyState.value = EmergencyState.Countdown(
                type,
                description,
                _countdownSeconds.value
            )
            
            for (i in _countdownSeconds.value downTo 1) {
                _countdownSeconds.value = i
                _emergencyState.value = EmergencyState.Countdown(type, description, i)
                delay(1000)
            }
            
            // Countdown finished, trigger emergency response
            executeEmergencyResponse(type, description)
        }
    }
    
    /**
     * Cancel emergency (user is OK)
     */
    fun cancelEmergency() {
        Log.i(TAG, "🛑 Emergency cancelled by user - current state: ${_emergencyState.value}")
        emergencyJob?.cancel()
        emergencyJob = null
        _emergencyState.value = EmergencyState.Normal
        _countdownSeconds.value = 0
        Log.i(TAG, "🛑 Emergency state reset to Normal")
    }
    
    /**
     * Execute emergency response
     */
    private suspend fun executeEmergencyResponse(type: EmergencyType, description: String) {
        _emergencyState.value = EmergencyState.Responding(type, description)
        Log.i(TAG, "🚨 Executing emergency response for: ${type.displayName}")
        
        // Get current location
        val location = getCurrentLocation()
        val locationString = if (location != null) {
            "https://maps.google.com/maps?q=${location.latitude},${location.longitude}"
        } else {
            "Location unavailable"
        }
        
        withContext(Dispatchers.Main) {
            if (emergencyContacts.isNotEmpty()) {
                // Send SMS to emergency contacts
                val message = buildEmergencyMessage(type, description, locationString)
                for (contact in emergencyContacts) {
                    sendEmergencySMS(contact.phone, message)
                }
                Log.i(TAG, "Emergency SMS sent to ${emergencyContacts.size} contacts")
            } else {
                // No contacts configured - dial emergency number
                Log.w(TAG, "No emergency contacts configured - dialing emergency number")
                dialEmergencyNumber()
            }
        }
        
        _emergencyState.value = EmergencyState.ResponseSent(type, description)
        
        // Auto-reset to normal after 5 seconds
        delay(5000)
        _emergencyState.value = EmergencyState.Normal
    }
    
    private fun buildEmergencyMessage(
        type: EmergencyType,
        description: String,
        location: String
    ): String {
        return """
🚨 EMERGENCY ALERT from VyloEdge

Type: ${type.displayName}
Details: $description
Time: ${java.text.SimpleDateFormat("HH:mm:ss").format(java.util.Date())}

Location: $location

This is an automated emergency alert. Please check on this person immediately.
        """.trimIndent()
    }
    
    private fun sendEmergencySMS(phone: String, message: String) {
        try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:$phone")
                putExtra("sms_body", message)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            Log.i(TAG, "Emergency SMS sent to $phone")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send emergency SMS", e)
        }
    }
    
    /**
     * Dial emergency number (opens phone dialer with emergency number)
     */
    private fun dialEmergencyNumber() {
        try {
            // Use ACTION_DIAL to open dialer (user must press call button)
            // This is safer than ACTION_CALL which requires CALL_PHONE permission
            val emergencyNumber = "112"  // International emergency number
            val intent = Intent(Intent.ACTION_DIAL).apply {
                data = Uri.parse("tel:$emergencyNumber")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            Log.i(TAG, "📞 Emergency dialer opened with number: $emergencyNumber")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open emergency dialer", e)
        }
    }
    
    private fun getCurrentLocation(): Location? {
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    }
    
    private fun vibrateEmergencyAlert() {
        try {
            val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            
            if (vibrator.hasVibrator()) {
                val pattern = longArrayOf(0, 500, 200, 500, 200, 500) // SOS pattern
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                Log.d(TAG, "Emergency vibration triggered")
            } else {
                Log.w(TAG, "Device does not have vibrator")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Emergency vibration failed: ${e.message}")
        }
    }
    
    fun release() {
        scope.cancel()
        emergencyJob?.cancel()
    }
}

/**
 * Emergency types
 */
enum class EmergencyType(val displayName: String) {
    FALL("Fall Detected"),
    DISTRESS_SOUND("Distress Sound"),
    MANUAL("Manual Trigger"),
    INACTIVITY("Prolonged Inactivity")
}

/**
 * Emergency contact
 */
data class EmergencyContact(
    val name: String,
    val phone: String,
    val relationship: String = ""
)

/**
 * Emergency state
 */
sealed class EmergencyState {
    object Normal : EmergencyState()
    data class EmergencyDetected(val type: EmergencyType, val description: String) : EmergencyState()
    data class Countdown(val type: EmergencyType, val description: String, val seconds: Int) : EmergencyState()
    data class Responding(val type: EmergencyType, val description: String) : EmergencyState()
    data class ResponseSent(val type: EmergencyType, val description: String) : EmergencyState()
}
