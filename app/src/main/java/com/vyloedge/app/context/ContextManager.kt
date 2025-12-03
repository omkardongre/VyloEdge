package com.vyloedge.app.context

import android.content.Context
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Central manager for collecting and aggregating multimodal context
 * Combines audio events, activity recognition, vision, time, and device state
 */
class ContextManager(private val context: Context) {
    
    private val _currentContext = MutableStateFlow(UserContext())
    val currentContext: StateFlow<UserContext> = _currentContext.asStateFlow()
    
    /**
     * Update current activity (from ActivityRecognitionService)
     */
    fun updateActivity(activity: String?) {
        _currentContext.value = _currentContext.value.copy(
            currentActivity = activity
        )
    }
    
    /**
     * Update recent sounds (from ClassificationService)
     */
    fun updateSounds(sounds: List<String>) {
        // Keep last 3 sounds
        _currentContext.value = _currentContext.value.copy(
            recentSounds = sounds.takeLast(3)
        )
    }
    
    /**
     * Add a single sound to recent sounds
     */
    fun addSound(sound: String) {
        val current = _currentContext.value.recentSounds.toMutableList()
        current.add(sound)
        _currentContext.value = _currentContext.value.copy(
            recentSounds = current.takeLast(3)
        )
    }
    
    /**
     * Clear recent sounds (when no sound detected for a while)
     */
    fun clearSounds() {
        _currentContext.value = _currentContext.value.copy(
            recentSounds = emptyList()
        )
    }
    
    /**
     * Update visible objects (from VisionViewModel)
     */
    fun updateVisibleObjects(objects: List<String>) {
        // Keep top 5 objects
        _currentContext.value = _currentContext.value.copy(
            visibleObjects = objects.take(5)
        )
    }
    
    /**
     * Update acoustic scene (from AcousticSceneService)
     */
    fun updateAcousticScene(scene: String?, confidence: Float = 0f) {
        _currentContext.value = _currentContext.value.copy(
            acousticScene = scene,
            acousticSceneConfidence = confidence
        )
    }
    
    /**
     * Update time of day
     */
    fun updateTimeOfDay() {
        _currentContext.value = _currentContext.value.copy(
            timeOfDay = TimeContext.getTimeOfDay(),
            timestamp = System.currentTimeMillis()
        )
    }
    
    /**
     * Update location context
     */
    fun updateLocation(location: LocationContext?) {
        _currentContext.value = _currentContext.value.copy(
            location = location
        )
    }
    
    /**
     * Update device state (battery, network)
     */
    fun updateDeviceState() {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryLevel = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        
        _currentContext.value = _currentContext.value.copy(
            batteryLevel = batteryLevel,
            networkAvailable = isNetworkAvailable()
        )
    }
    
    /**
     * Update recent conversation messages
     */
    fun updateRecentMessages(messages: List<String>) {
        // Keep last 3 messages for conversation context
        _currentContext.value = _currentContext.value.copy(
            recentMessages = messages.takeLast(3)
        )
    }
    
    /**
     * Update stress and fatigue levels (from StressDetectionService)
     */
    fun updateStressLevel(
        stressLevel: String?,
        stressScore: Int,
        fatigueLevel: String?,
        alertMessage: String?
    ) {
        _currentContext.value = _currentContext.value.copy(
            stressLevel = stressLevel,
            stressScore = stressScore,
            fatigueLevel = fatigueLevel,
            healthAlertMessage = alertMessage
        )
    }
    
    /**
     * Clear stress context
     */
    fun clearStressContext() {
        _currentContext.value = _currentContext.value.copy(
            stressLevel = null,
            stressScore = 0,
            fatigueLevel = null,
            healthAlertMessage = null
        )
    }
    
    /**
     * Check if network is available
     */
    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) 
            as? android.net.ConnectivityManager
        val activeNetwork = connectivityManager?.activeNetwork
        return activeNetwork != null
    }
    
    /**
     * Get current context snapshot
     */
    fun getCurrentContext(): UserContext {
        return _currentContext.value
    }
    
    /**
     * Reset context to defaults
     */
    fun reset() {
        _currentContext.value = UserContext()
    }
}
