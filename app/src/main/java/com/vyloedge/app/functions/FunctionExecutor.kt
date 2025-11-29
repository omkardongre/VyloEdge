package com.vyloedge.app.functions

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import java.text.SimpleDateFormat
import java.util.*

/**
 * Executes function calls by invoking Android system intents and APIs
 */
class FunctionExecutor(private val context: Context) {
    
    companion object {
        private const val TAG = "FunctionExecutor"
    }
    
    private var flashlightOn = false
    
    /**
     * Execute a function call and return the result
     * Only includes reliable, tested functions
     */
    fun execute(call: FunctionCall): FunctionResult {
        Log.d(TAG, "Executing function: ${call.functionName} with params: ${call.parameters}")
        
        return try {
            when (call.functionName) {
                // Core working functions only
                "set_alarm" -> setAlarm(call.parameters)
                "set_timer" -> setTimer(call.parameters)
                "make_call" -> makeCall(call.parameters)
                "open_app" -> openApp(call.parameters)
                "toggle_flashlight" -> toggleFlashlight(call.parameters)
                "search_web" -> searchWeb(call.parameters)
                "take_photo" -> openCamera()
                "send_sms" -> sendSms(call.parameters)
                "set_brightness" -> setBrightness(call.parameters)
                else -> FunctionResult.Error(
                    "Function not supported: ${call.functionName}",
                    ErrorCode.FUNCTION_NOT_FOUND
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing ${call.functionName}: ${e.message}", e)
            FunctionResult.Error(
                "Failed to execute ${call.functionName}: ${e.message}",
                ErrorCode.EXECUTION_FAILED
            )
        }
    }
    
    // ==================== ALARM FUNCTIONS ====================
    
    private fun setAlarm(params: Map<String, Any>): FunctionResult {
        val timeStr = params["time"]?.toString() ?: return FunctionResult.Error(
            "Time parameter required", ErrorCode.INVALID_PARAMETERS
        )
        val label = params["label"]?.toString() ?: "Alarm"
        
        // Parse time in various formats (7am, 7:30pm, 07:00, etc.)
        val parsedTime = parseTime(timeStr) ?: return FunctionResult.Error(
            "Invalid time format", ErrorCode.INVALID_PARAMETERS
        )
        
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, parsedTime.first)
            putExtra(AlarmClock.EXTRA_MINUTES, parsedTime.second)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success(
                "Alarm set for ${String.format("%02d:%02d", parsedTime.first, parsedTime.second)}",
                mapOf("hour" to parsedTime.first, "minute" to parsedTime.second, "label" to label)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set alarm: ${e.message}", e)
            FunctionResult.Error("Failed to set alarm: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    /**
     * Parse time string in various formats to hour and minute
     */
    private fun parseTime(timeStr: String): Pair<Int, Int>? {
        val cleanTime = timeStr.lowercase().trim()
        
        // Handle "7am", "7:30pm", "7 am", etc.
        val amPmRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)""")
        val match = amPmRegex.find(cleanTime)
        
        if (match != null) {
            var hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val amPm = match.groupValues[3]
            
            if (amPm == "pm" && hour != 12) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            
            return Pair(hour, minute)
        }
        
        // Handle "07:00" format
        if (cleanTime.matches(Regex("""\d{1,2}:\d{2}"""))) {
            val parts = cleanTime.split(":")
            return Pair(parts[0].toInt(), parts[1].toInt())
        }
        
        // Handle just hour "7"
        if (cleanTime.matches(Regex("""\d{1,2}"""))) {
            return Pair(cleanTime.toInt(), 0)
        }
        
        return null
    }
    
    private fun setTimer(params: Map<String, Any>): FunctionResult {
        val minutes = when (val m = params["minutes"]) {
            is Int -> m
            is String -> m.toIntOrNull()
            is Number -> m.toInt()
            else -> null
        } ?: return FunctionResult.Error("Minutes parameter required", ErrorCode.INVALID_PARAMETERS)
        
        val label = params["label"]?.toString() ?: "Timer"
        
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60) // Convert to seconds
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success(
                "Timer set for $minutes minutes",
                mapOf("minutes" to minutes, "label" to label)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set timer: ${e.message}", e)
            FunctionResult.Error("Failed to set timer: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    // ==================== COMMUNICATION FUNCTIONS ====================
    
    private fun sendSms(params: Map<String, Any>): FunctionResult {
        val phoneNumber = params["phone_number"]?.toString() ?: return FunctionResult.Error(
            "Phone number required", ErrorCode.INVALID_PARAMETERS
        )
        val message = params["message"]?.toString() ?: return FunctionResult.Error(
            "Message required", ErrorCode.INVALID_PARAMETERS
        )
        
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$phoneNumber")
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        context.startActivity(intent)
        
        return FunctionResult.Success(
            "Opening SMS to $phoneNumber",
            mapOf("phone_number" to phoneNumber, "message" to message)
        )
    }
    
    private fun makeCall(params: Map<String, Any>): FunctionResult {
        val phoneNumber = params["phone_number"]?.toString() ?: return FunctionResult.Error(
            "Phone number required", ErrorCode.INVALID_PARAMETERS
        )
        
        // Clean phone number
        val cleanNumber = phoneNumber.replace(Regex("[^0-9+*#]"), "")
        
        val intent = Intent(Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:$cleanNumber")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success(
                "Opening dialer for $cleanNumber",
                mapOf("phone_number" to cleanNumber)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open dialer: ${e.message}", e)
            FunctionResult.Error("Failed to open dialer: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    private fun sendWhatsApp(params: Map<String, Any>): FunctionResult {
        val phoneNumber = params["phone_number"]?.toString() ?: return FunctionResult.Error(
            "Phone number required", ErrorCode.INVALID_PARAMETERS
        )
        val message = params["message"]?.toString() ?: ""
        
        // Clean phone number (remove spaces, dashes)
        val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
        
        // Check if WhatsApp is installed (try both regular and business)
        val whatsappPackage = when {
            isAppInstalled("com.whatsapp") -> "com.whatsapp"
            isAppInstalled("com.whatsapp.w4b") -> "com.whatsapp.w4b"
            else -> null
        }
        
        if (whatsappPackage == null) {
            return FunctionResult.Error("WhatsApp is not installed", ErrorCode.APP_NOT_INSTALLED)
        }
        
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("https://wa.me/$cleanNumber?text=${Uri.encode(message)}")
            setPackage(whatsappPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success(
                "Opening WhatsApp to $cleanNumber",
                mapOf("phone_number" to cleanNumber, "message" to message)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open WhatsApp: ${e.message}", e)
            FunctionResult.Error("Failed to open WhatsApp: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    // ==================== CALENDAR FUNCTIONS ====================
    
    private fun createEvent(params: Map<String, Any>): FunctionResult {
        val title = params["title"]?.toString() ?: "Event"
        val dateStr = params["date"]?.toString()
        val timeStr = params["time"]?.toString()
        val duration = when (val d = params["duration"]) {
            is Int -> d
            is String -> d.toIntOrNull() ?: 60
            is Number -> d.toInt()
            else -> 60
        }
        val location = params["location"]?.toString()
        
        // Calculate start time
        val startTime = if (dateStr != null && timeStr != null) {
            parseDateTime(dateStr, timeStr) ?: System.currentTimeMillis() + 3600000L
        } else if (dateStr != null) {
            parseDateOnly(dateStr) ?: System.currentTimeMillis() + 3600000L
        } else {
            // Default to 1 hour from now
            System.currentTimeMillis() + 3600000L
        }
        val endTime = startTime + (duration * 60 * 1000L)
        
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startTime)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endTime)
            location?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success(
                "Opening calendar to create event '$title'",
                mapOf("title" to title)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create event: ${e.message}", e)
            FunctionResult.Error("Failed to open calendar: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    /**
     * Parse date string to timestamp (date only, time defaults to 9am)
     */
    private fun parseDateOnly(dateStr: String): Long? {
        val lowerDate = dateStr.lowercase()
        val calendar = java.util.Calendar.getInstance()
        
        return when {
            lowerDate.contains("today") -> {
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 9)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.timeInMillis
            }
            lowerDate.contains("tomorrow") -> {
                calendar.add(java.util.Calendar.DAY_OF_MONTH, 1)
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 9)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.timeInMillis
            }
            else -> {
                try {
                    val formats = listOf(
                        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()),
                        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()),
                        SimpleDateFormat("dd-MM-yyyy", Locale.getDefault()),
                        SimpleDateFormat("dd MMM", Locale.getDefault()),
                        SimpleDateFormat("MMM dd", Locale.getDefault())
                    )
                    for (format in formats) {
                        try {
                            return format.parse(dateStr)?.time
                        } catch (e: Exception) { }
                    }
                    null
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
    
    private fun createReminder(params: Map<String, Any>): FunctionResult {
        // Use calendar event as reminder
        return createEvent(params + mapOf("duration" to 0))
    }
    
    // ==================== SYSTEM FUNCTIONS ====================
    
    private fun openApp(params: Map<String, Any>): FunctionResult {
        val appName = params["app_name"]?.toString()?.lowercase()?.trim() ?: return FunctionResult.Error(
            "App name required", ErrorCode.INVALID_PARAMETERS
        )
        
        Log.d(TAG, "Attempting to open app: $appName")
        
        // Try known package names first
        val packageName = getPackageNameForApp(appName)
        if (packageName != null) {
            Log.d(TAG, "Found package name: $packageName")
            return tryLaunchPackage(packageName, appName)
        }
        
        // Try system intents
        val systemIntent = getSystemIntent(appName)
        if (systemIntent != null) {
            return try {
                systemIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(systemIntent)
                Log.d(TAG, "Launched system intent for: $appName")
                FunctionResult.Success("Opening $appName")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch system intent: ${e.message}")
                FunctionResult.Error("Could not open $appName", ErrorCode.EXECUTION_FAILED)
            }
        }
        
        // Try dynamic search
        val foundPackage = findInstalledAppByName(appName)
        if (foundPackage != null) {
            return tryLaunchPackage(foundPackage, appName)
        }
        
        return FunctionResult.Error("Could not find app: $appName", ErrorCode.APP_NOT_INSTALLED)
    }
    
    private fun tryLaunchPackage(packageName: String, appName: String): FunctionResult {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                Log.d(TAG, "Successfully launched: $packageName")
                FunctionResult.Success("Opening $appName")
            } else {
                Log.e(TAG, "No launch intent for: $packageName")
                FunctionResult.Error("Cannot launch $appName", ErrorCode.EXECUTION_FAILED)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error launching $packageName: ${e.message}")
            FunctionResult.Error("Failed to open $appName: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    private fun setBrightness(params: Map<String, Any>): FunctionResult {
        val level = when (val l = params["level"]) {
            is Int -> l
            is String -> l.toIntOrNull()
            else -> null
        } ?: return FunctionResult.Error("Brightness level required (0-100)", ErrorCode.INVALID_PARAMETERS)
        
        if (level !in 0..100) {
            return FunctionResult.Error("Brightness must be 0-100", ErrorCode.INVALID_PARAMETERS)
        }
        
        // Open brightness settings (direct change requires WRITE_SETTINGS permission)
        val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        
        return FunctionResult.Success("Opening display settings to adjust brightness to $level%")
    }
    
    private fun toggleFlashlight(params: Map<String, Any>): FunctionResult {
        val enabled = when (val e = params["enabled"]) {
            is Boolean -> e
            is String -> e.lowercase() == "true" || e == "1"
            else -> !flashlightOn
        }
        
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull()
            
            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, enabled)
                flashlightOn = enabled
                FunctionResult.Success(
                    "Flashlight turned ${if (enabled) "on" else "off"}",
                    mapOf("enabled" to enabled)
                )
            } else {
                FunctionResult.Error("No camera with flash found", ErrorCode.EXECUTION_FAILED)
            }
        } catch (e: Exception) {
            FunctionResult.Error("Failed to toggle flashlight: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    private fun searchWeb(params: Map<String, Any>): FunctionResult {
        val query = params["query"]?.toString() ?: return FunctionResult.Error(
            "Search query required", ErrorCode.INVALID_PARAMETERS
        )
        
        // Use browser intent as fallback since ACTION_WEB_SEARCH may not be handled
        val searchUrl = "https://www.google.com/search?q=${Uri.encode(query)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        return try {
            context.startActivity(intent)
            FunctionResult.Success("Searching for: $query", mapOf("query" to query))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to search: ${e.message}", e)
            FunctionResult.Error("Failed to open browser: ${e.message}", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    // ==================== MEDIA FUNCTIONS ====================
    
    private fun playMusic(params: Map<String, Any>): FunctionResult {
        val query = params["query"]?.toString() ?: return FunctionResult.Error(
            "Music query required", ErrorCode.INVALID_PARAMETERS
        )
        
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE)
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        context.startActivity(intent)
        
        return FunctionResult.Success("Playing music: $query", mapOf("query" to query))
    }
    
    private fun openCamera(): FunctionResult {
        return try {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            FunctionResult.Success("Opening camera")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera: ${e.message}")
            FunctionResult.Error("Failed to open camera", ErrorCode.EXECUTION_FAILED)
        }
    }
    
    // ==================== NOTES FUNCTIONS ====================
    
    private fun addNote(params: Map<String, Any>): FunctionResult {
        val content = params["content"]?.toString() ?: return FunctionResult.Error(
            "Note content required", ErrorCode.INVALID_PARAMETERS
        )
        val title = params["title"]?.toString() ?: "Quick Note"
        
        // Try to open a notes app or use share intent
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, content)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        
        context.startActivity(Intent.createChooser(intent, "Save note to...").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        
        return FunctionResult.Success(
            "Creating note: $title",
            mapOf("title" to title, "content" to content)
        )
    }
    
    // ==================== HELPER FUNCTIONS ====================
    
    private fun parseDateTime(dateStr: String, timeStr: String): Long? {
        return try {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            dateFormat.parse("$dateStr $timeStr")?.time
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing date/time: ${e.message}")
            null
        }
    }
    
    private fun isAppInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
    
    private fun getPackageNameForApp(appName: String): String? {
        // Try exact match first
        val appMap = mapOf(
            "chrome" to "com.android.chrome",
            "browser" to "com.android.chrome",
            "youtube" to "com.google.android.youtube",
            "maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "photos" to "com.google.android.apps.photos",
            "drive" to "com.google.android.apps.docs",
            "calendar" to "com.google.android.calendar",
            "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "telegram" to "org.telegram.messenger",
            "snapchat" to "com.snapchat.android",
            "tiktok" to "com.zhiliaoapp.musically",
            "linkedin" to "com.linkedin.android",
            "amazon" to "com.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "paytm" to "net.one97.paytm",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "google pay" to "com.google.android.apps.nbu.paisa.user"
        )
        
        val exactMatch = appMap[appName]
        if (exactMatch != null) return exactMatch
        
        // Try to find app by searching installed packages
        return findInstalledAppByName(appName)
    }
    
    /**
     * Search installed apps by name
     */
    private fun findInstalledAppByName(appName: String): String? {
        val pm = context.packageManager
        val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        
        for (app in installedApps) {
            val label = pm.getApplicationLabel(app).toString().lowercase()
            if (label.contains(appName) || appName.contains(label)) {
                // Verify it has a launch intent
                if (pm.getLaunchIntentForPackage(app.packageName) != null) {
                    Log.d(TAG, "Found app '$appName' -> ${app.packageName}")
                    return app.packageName
                }
            }
        }
        
        return null
    }
    
    private fun getSystemIntent(appName: String): Intent? {
        return when (appName) {
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            "wifi", "wi-fi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            "contacts" -> Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people"))
            "phone", "dialer" -> Intent(Intent.ACTION_DIAL)
            "messages", "sms" -> Intent(Intent.ACTION_VIEW, Uri.parse("sms:"))
            "calculator" -> Intent().setClassName("com.android.calculator2", "com.android.calculator2.Calculator")
            "clock", "alarm" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            else -> null
        }
    }
}
