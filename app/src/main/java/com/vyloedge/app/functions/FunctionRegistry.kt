package com.vyloedge.app.functions

/**
 * Registry of all available functions that can be called by the LLM
 * Provides function definitions and descriptions for prompt building
 */
object FunctionRegistry {
    
    private val functions = mutableMapOf<String, FunctionDefinition>()
    
    init {
        registerAllFunctions()
    }
    
    private fun registerAllFunctions() {
        // Alarm functions
        register(
            FunctionDefinition(
                name = "set_alarm",
                description = "Set an alarm for a specific time",
                parameters = listOf(
                    FunctionParameter("time", ParameterType.TIME, "Time like 7am, 7:30pm, or 07:00"),
                    FunctionParameter("label", ParameterType.STRING, "Label for the alarm", required = false, defaultValue = "Alarm")
                ),
                category = FunctionCategory.ALARM
            )
        )
        
        register(
            FunctionDefinition(
                name = "set_timer",
                description = "Set a countdown timer",
                parameters = listOf(
                    FunctionParameter("minutes", ParameterType.INTEGER, "Duration in minutes"),
                    FunctionParameter("label", ParameterType.STRING, "Label for the timer", required = false, defaultValue = "Timer")
                ),
                category = FunctionCategory.ALARM
            )
        )
        
        // Communication functions
        register(
            FunctionDefinition(
                name = "make_call",
                description = "Make a phone call - opens dialer with number",
                parameters = listOf(
                    FunctionParameter("phone_number", ParameterType.STRING, "Phone number to call")
                ),
                category = FunctionCategory.COMMUNICATION
            )
        )
        
        register(
            FunctionDefinition(
                name = "send_sms",
                description = "Send an SMS text message",
                parameters = listOf(
                    FunctionParameter("phone_number", ParameterType.STRING, "Phone number to send to"),
                    FunctionParameter("message", ParameterType.STRING, "Message content")
                ),
                category = FunctionCategory.COMMUNICATION
            )
        )
        
        // System functions
        register(
            FunctionDefinition(
                name = "open_app",
                description = "Open an application by name",
                parameters = listOf(
                    FunctionParameter("app_name", ParameterType.STRING, "App name: whatsapp, youtube, gmail, chrome, camera, settings, maps, instagram, facebook, telegram, spotify")
                ),
                category = FunctionCategory.SYSTEM
            )
        )
        
        register(
            FunctionDefinition(
                name = "toggle_flashlight",
                description = "Turn flashlight on or off",
                parameters = listOf(
                    FunctionParameter("enabled", ParameterType.BOOLEAN, "true to turn on, false to turn off")
                ),
                category = FunctionCategory.SYSTEM
            )
        )
        
        register(
            FunctionDefinition(
                name = "search_web",
                description = "Search Google for information",
                parameters = listOf(
                    FunctionParameter("query", ParameterType.STRING, "Search query")
                ),
                category = FunctionCategory.SYSTEM
            )
        )
        
        register(
            FunctionDefinition(
                name = "set_brightness",
                description = "Open display settings to adjust brightness",
                parameters = listOf(
                    FunctionParameter("level", ParameterType.INTEGER, "Brightness level 0-100")
                ),
                category = FunctionCategory.SYSTEM
            )
        )
        
        // Media functions
        register(
            FunctionDefinition(
                name = "take_photo",
                description = "Open camera to take a photo",
                parameters = listOf(),
                category = FunctionCategory.MEDIA
            )
        )
    }
    
    private fun register(definition: FunctionDefinition) {
        functions[definition.name] = definition
    }
    
    fun getFunction(name: String): FunctionDefinition? = functions[name]
    
    fun getAllFunctions(): List<FunctionDefinition> = functions.values.toList()
    
    fun getFunctionsByCategory(category: FunctionCategory): List<FunctionDefinition> =
        functions.values.filter { it.category == category }
    
    /**
     * Build function descriptions for LLM prompt
     */
    fun buildFunctionPrompt(): String = buildString {
        appendLine("Available functions you can call:")
        appendLine()
        
        functions.values.sortedBy { it.category.name }.forEach { func ->
            appendLine("- ${func.name}: ${func.description}")
            if (func.parameters.isNotEmpty()) {
                append("  Parameters: ")
                appendLine(func.parameters.joinToString(", ") { p ->
                    "${p.name} (${p.type.name.lowercase()}${if (!p.required) ", optional" else ""})"
                })
            }
        }
    }
    
    /**
     * Build compact function list for context-limited prompts
     */
    fun buildCompactFunctionList(): String = buildString {
        appendLine("Functions: ${functions.keys.joinToString(", ")}")
    }
}
