package com.vyloedge.app.context

import java.util.Calendar

/**
 * Helper for time-based context
 */
object TimeContext {
    
    /**
     * Get current time of day label
     */
    fun getTimeOfDay(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..20 -> "evening"
            else -> "night"
        }
    }
    
    /**
     * Get formatted time string
     */
    fun getFormattedTime(): String {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)
        val amPm = if (calendar.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM"
        return String.format("%d:%02d %s", if (hour == 0) 12 else hour, minute, amPm)
    }
    
    /**
     * Check if it's currently daytime
     */
    fun isDaytime(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour in 6..18
    }
}
