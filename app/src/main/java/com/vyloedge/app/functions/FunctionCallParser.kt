package com.vyloedge.app.functions

import android.util.Log
import org.json.JSONObject
import org.json.JSONException

/**
 * Parser for extracting function calls from LLM responses
 * Handles JSON extraction and parameter validation
 */
class FunctionCallParser {
    
    companion object {
        private const val TAG = "FunctionCallParser"
        
        // Patterns to detect function call intent (flexible matching)
        // Only includes working, tested functions
        private val FUNCTION_INDICATORS = listOf(
            // Alarm - require "alarm" + action word
            "set alarm", "create alarm", "alarm for", "alarm at",
            // Timer - require "timer" + action word
            "set timer", "timer for", "countdown for",
            // Call - require "call" + number pattern
            "call ", "dial ", "make a call", "phone call",
            // SMS
            "send sms", "send text", "text to ",
            // Apps - require "open" + app name
            "open app", "launch app", "open whatsapp", "open youtube", "open camera",
            "open chrome", "open settings", "open maps", "open spotify", "open gmail",
            "open instagram", "open facebook", "open telegram",
            // Flashlight - specific commands
            "turn on flashlight", "turn off flashlight", "flashlight on", "flashlight off",
            "turn on torch", "turn off torch",
            // Brightness
            "set brightness", "brightness to", "adjust brightness",
            // Camera
            "take photo", "take picture", "open camera",
            // Search - require "search" + query pattern
            "search for ", "google search", "look up ", "search on google"
        )
        
        // Patterns that should NOT trigger function calling (normal conversation)
        private val CONVERSATION_PATTERNS = listOf(
            "hi", "hello", "hey", "good morning", "good evening", "good night",
            "how are you", "what is", "who is", "why", "explain", "tell me about",
            "thanks", "thank you", "bye", "goodbye", "ok", "okay", "yes", "no",
            "what do you think", "can you help", "i need help", "help me"
        )
    }
    
    /**
     * Parse LLM response to extract function call or text response
     */
    fun parse(llmResponse: String): LLMResponse {
        // Try to extract JSON from response
        val jsonResult = extractJson(llmResponse)
        
        if (jsonResult != null) {
            return try {
                val functionCall = parseJsonToFunctionCall(jsonResult)
                if (validateFunctionCall(functionCall)) {
                    LLMResponse.FunctionCallResponse(functionCall)
                } else {
                    LLMResponse.Error("Invalid function call parameters")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing function call: ${e.message}")
                LLMResponse.Error("Failed to parse function call: ${e.message}")
            }
        }
        
        // No JSON found, return as text response
        return LLMResponse.TextResponse(llmResponse)
    }
    
    /**
     * Check if user message likely requires a function call
     */
    fun isFunctionCallIntent(userMessage: String): Boolean {
        val lowerMessage = userMessage.lowercase().trim()
        
        // First check if it's a normal conversation (should NOT be function call)
        if (CONVERSATION_PATTERNS.any { lowerMessage.startsWith(it) || lowerMessage == it }) {
            return false
        }
        
        // Check for function call indicators
        return FUNCTION_INDICATORS.any { lowerMessage.contains(it) }
    }
    
    /**
     * Extract JSON object from LLM response
     * Handles responses with JSON embedded in text
     */
    private fun extractJson(response: String): String? {
        // Try to find JSON block
        val jsonPatterns = listOf(
            Regex("""\{[\s\S]*"function"[\s\S]*\}"""),
            Regex("""\{[\s\S]*"name"[\s\S]*"params"[\s\S]*\}"""),
            Regex("""\{[^{}]*\}""")
        )
        
        for (pattern in jsonPatterns) {
            val match = pattern.find(response)
            if (match != null) {
                val jsonStr = match.value
                // Validate it's actual JSON
                try {
                    JSONObject(jsonStr)
                    return jsonStr
                } catch (e: JSONException) {
                    continue
                }
            }
        }
        
        // Try to parse malformed LLM output like "function : call\nparams : phone_number : 123"
        val malformedJson = tryParseMalformedOutput(response)
        if (malformedJson != null) {
            return malformedJson
        }
        
        return null
    }
    
    /**
     * Try to parse malformed LLM output that looks like key:value pairs
     */
    private fun tryParseMalformedOutput(response: String): String? {
        try {
            val lines = response.lines().map { it.trim() }.filter { it.isNotEmpty() }
            
            var functionName: String? = null
            val params = mutableMapOf<String, String>()
            
            for (line in lines) {
                // Match "function : name" or "function: name"
                val funcMatch = Regex("""function\s*:\s*(\w+)""", RegexOption.IGNORE_CASE).find(line)
                if (funcMatch != null) {
                    functionName = funcMatch.groupValues[1]
                    continue
                }
                
                // Match "param_name : value" patterns
                val paramMatch = Regex("""(\w+)\s*:\s*(.+)""").find(line)
                if (paramMatch != null) {
                    val key = paramMatch.groupValues[1].lowercase()
                    val value = paramMatch.groupValues[2].trim()
                    if (key !in listOf("function", "params", "parameters")) {
                        params[key] = value
                    }
                }
            }
            
            if (functionName != null) {
                // Build valid JSON
                val paramsJson = params.entries.joinToString(", ") { (k, v) ->
                    "\"$k\": \"$v\""
                }
                return """{"function": "$functionName", "params": {$paramsJson}}"""
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing malformed output: ${e.message}")
        }
        
        return null
    }
    
    /**
     * Parse JSON string to FunctionCall object
     */
    private fun parseJsonToFunctionCall(jsonStr: String): FunctionCall {
        val json = JSONObject(jsonStr)
        
        // Support multiple JSON formats
        val rawFunctionName = when {
            json.has("function") -> json.getString("function")
            json.has("name") -> json.getString("name")
            json.has("action") -> json.getString("action")
            else -> throw IllegalArgumentException("No function name found in JSON")
        }
        
        // Normalize function names (LLM might use short names)
        val functionName = normalizeFunctionName(rawFunctionName)
        
        val params = mutableMapOf<String, Any>()
        
        // Extract parameters
        val paramsObj = when {
            json.has("params") -> json.optJSONObject("params")
            json.has("parameters") -> json.optJSONObject("parameters")
            json.has("args") -> json.optJSONObject("args")
            else -> null
        }
        
        paramsObj?.let { p ->
            p.keys().forEach { key ->
                val value = p.get(key)
                params[key] = when (value) {
                    is String -> value
                    is Int -> value
                    is Boolean -> value
                    is Double -> value.toInt()
                    else -> value.toString()
                }
            }
        }
        
        // Also check for flat parameters (not nested in params object)
        json.keys().forEach { key ->
            if (key !in listOf("function", "name", "action", "params", "parameters", "args")) {
                val value = json.get(key)
                params[key] = when (value) {
                    is String -> value
                    is Int -> value
                    is Boolean -> value
                    is Double -> value.toInt()
                    else -> value.toString()
                }
            }
        }
        
        Log.d(TAG, "Parsed function call: $functionName with params: $params")
        return FunctionCall(functionName, normalizeParams(functionName, params))
    }
    
    /**
     * Normalize function names from LLM output to registry names
     */
    private fun normalizeFunctionName(name: String): String {
        val normalized = name.lowercase().trim()
        return when (normalized) {
            "call", "dial", "phone" -> "make_call"
            "alarm", "setalarm" -> "set_alarm"
            "timer", "settimer" -> "set_timer"
            "sms", "text", "message" -> "send_sms"
            "flashlight", "torch", "flash" -> "toggle_flashlight"
            "search", "google", "lookup" -> "search_web"
            "camera", "photo" -> "open_app"
            "event", "calendar", "schedule" -> "create_event"
            "reminder", "remind" -> "create_reminder"
            "note", "notes" -> "add_note"
            "music", "song" -> "play_music"
            else -> normalized.replace(" ", "_")
        }
    }
    
    /**
     * Normalize parameter names from LLM output
     */
    private fun normalizeParams(functionName: String, params: MutableMap<String, Any>): Map<String, Any> {
        val normalized = mutableMapOf<String, Any>()
        
        for ((key, value) in params) {
            val normalizedKey = when (key.lowercase()) {
                "phone", "number", "phonenumber", "phone_number" -> "phone_number"
                "msg", "text", "content" -> "message"
                "query", "search", "q" -> "query"
                "name", "appname", "app" -> "app_name"
                "on", "off", "state" -> "enabled"
                else -> key.lowercase()
            }
            normalized[normalizedKey] = value
        }
        
        // Special handling for camera command
        if (functionName == "open_app" && !normalized.containsKey("app_name")) {
            normalized["app_name"] = "camera"
        }
        
        return normalized
    }
    
    /**
     * Validate function call against registry
     */
    private fun validateFunctionCall(call: FunctionCall): Boolean {
        val definition = FunctionRegistry.getFunction(call.functionName)
        if (definition == null) {
            Log.w(TAG, "Unknown function: ${call.functionName}")
            return false
        }
        
        // Check required parameters
        for (param in definition.parameters) {
            if (param.required && !call.parameters.containsKey(param.name)) {
                Log.w(TAG, "Missing required parameter: ${param.name}")
                return false
            }
        }
        
        return true
    }
    
    /**
     * Build prompt instruction for function calling
     */
    fun buildFunctionCallingInstruction(): String = """
You are an AI assistant that can execute device functions. When the user asks you to perform an action, respond ONLY with a JSON object.

IMPORTANT: Output ONLY the JSON, no other text before or after.

Format: {"function": "function_name", "params": {"param1": "value1"}}

Examples:
- "Set alarm for 7am" → {"function": "set_alarm", "params": {"time": "07:00"}}
- "Set timer for 5 minutes" → {"function": "set_timer", "params": {"minutes": 5}}
- "Turn on flashlight" → {"function": "toggle_flashlight", "params": {"enabled": true}}
- "Turn off flashlight" → {"function": "toggle_flashlight", "params": {"enabled": false}}
- "Open camera" → {"function": "open_app", "params": {"app_name": "camera"}}
- "Call 1234567890" → {"function": "make_call", "params": {"phone_number": "1234567890"}}
- "Search for weather" → {"function": "search_web", "params": {"query": "weather"}}
- "Create event meeting tomorrow at 3pm" → {"function": "create_event", "params": {"title": "meeting", "date": "2025-11-30", "time": "15:00"}}

${FunctionRegistry.buildFunctionPrompt()}

Remember: Output ONLY the JSON object, nothing else.
""".trimIndent()
    
    /**
     * Parse time string in various formats to HH:mm
     */
    fun parseTimeString(timeStr: String): String? {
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
            
            return String.format("%02d:%02d", hour, minute)
        }
        
        // Handle "07:00" format
        if (cleanTime.matches(Regex("""\d{1,2}:\d{2}"""))) {
            val parts = cleanTime.split(":")
            return String.format("%02d:%02d", parts[0].toInt(), parts[1].toInt())
        }
        
        // Handle just hour "7"
        if (cleanTime.matches(Regex("""\d{1,2}"""))) {
            return String.format("%02d:00", cleanTime.toInt())
        }
        
        return null
    }
}
