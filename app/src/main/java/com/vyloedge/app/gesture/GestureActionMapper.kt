package com.vyloedge.app.gesture

import android.util.Log

/**
 * Maps detected gestures to application actions
 * 
 * Gesture → Action mapping (Edge Impulse model labels):
 * - wave: Open/activate assistant (start listening)
 * - updown: Cancel current operation
 * - tap: Confirm/select
 * - snake: Navigate / scroll
 * - thumbs_up: Confirm action / positive feedback
 * - idle: No action
 */
class GestureActionMapper {
    
    companion object {
        private const val TAG = "GestureActionMapper"
    }
    
    /**
     * Gesture action types
     */
    enum class GestureAction {
        ACTIVATE_ASSISTANT,    // Start voice input
        CANCEL_OPERATION,      // Cancel current LLM generation
        CONFIRM_ACTION,        // Confirm pending action
        NAVIGATE,              // Navigate / scroll
        POSITIVE_FEEDBACK,     // Thumbs up confirmation
        NONE                   // No action
    }
    
    /**
     * Gesture action result with metadata
     */
    data class GestureActionResult(
        val action: GestureAction,
        val gesture: String,
        val confidence: Float,
        val message: String
    )
    
    // Gesture to action mapping (matching Edge Impulse model labels)
    private val gestureActionMap = mapOf(
        "wave" to GestureAction.ACTIVATE_ASSISTANT,
        "updown" to GestureAction.CANCEL_OPERATION,
        "tap" to GestureAction.CONFIRM_ACTION,
        "snake" to GestureAction.NAVIGATE,
        "thumbs_up" to GestureAction.POSITIVE_FEEDBACK,
        "idle" to GestureAction.NONE
    )
    
    // User-friendly messages for each action
    private val actionMessages = mapOf(
        GestureAction.ACTIVATE_ASSISTANT to "Wave detected - Activating assistant",
        GestureAction.CANCEL_OPERATION to "Up-down detected - Cancelling operation",
        GestureAction.CONFIRM_ACTION to "Tap detected - Confirming action",
        GestureAction.NAVIGATE to "Snake detected - Navigating",
        GestureAction.POSITIVE_FEEDBACK to "Thumbs up detected - Confirmed",
        GestureAction.NONE to ""
    )
    
    /**
     * Map a detected gesture to an action
     * 
     * @param gesture The detected gesture name
     * @param confidence The detection confidence (0-1)
     * @return GestureActionResult with the mapped action
     */
    fun mapGestureToAction(gesture: String, confidence: Float): GestureActionResult {
        val action = gestureActionMap[gesture.lowercase()] ?: GestureAction.NONE
        val message = actionMessages[action] ?: ""
        
        Log.d(TAG, "Mapping gesture '$gesture' (${(confidence * 100).toInt()}%) -> $action")
        
        return GestureActionResult(
            action = action,
            gesture = gesture,
            confidence = confidence,
            message = message
        )
    }
    
    /**
     * Check if a gesture should trigger an action
     * 
     * @param gesture The detected gesture name
     * @param confidence The detection confidence
     * @param minConfidence Minimum confidence threshold
     * @return true if gesture should trigger an action
     */
    fun shouldTriggerAction(
        gesture: String, 
        confidence: Float, 
        minConfidence: Float = 0.6f
    ): Boolean {
        if (gesture.lowercase() == "idle") return false
        if (confidence < minConfidence) return false
        return gestureActionMap.containsKey(gesture.lowercase())
    }
    
    /**
     * Get all supported gestures
     */
    fun getSupportedGestures(): List<String> {
        return gestureActionMap.keys.filter { it != "idle" }
    }
    
    /**
     * Get action description for a gesture
     */
    fun getGestureDescription(gesture: String): String {
        return when (gesture.lowercase()) {
            "wave" -> "Wave your hand to activate the assistant"
            "updown" -> "Move device up-down to cancel operation"
            "tap" -> "Tap to confirm an action"
            "snake" -> "Snake motion to navigate"
            "thumbs_up" -> "Thumbs up to confirm positively"
            "idle" -> "Device at rest"
            else -> "Unknown gesture"
        }
    }
}
