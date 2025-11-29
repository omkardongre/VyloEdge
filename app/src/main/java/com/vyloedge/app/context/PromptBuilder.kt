package com.vyloedge.app.context

/**
 * Builds context-aware prompts for LLM
 * Aggregates multimodal context into structured prompts
 */
class PromptBuilder {
    
    /**
     * Build a contextual prompt with all available information
     */
    fun buildContextualPrompt(
        userQuery: String,
        context: UserContext
    ): String {
        val contextSection = buildContextSection(context)
        
        return """
            You are VyloEdge, a personal AI assistant running on an Android phone.
            You provide helpful, context-aware responses based on the user's environment.
            
            $contextSection
            
            User: $userQuery
            Assistant:
        """.trimIndent()
    }
    
    /**
     * Build context section from UserContext
     * Public for RAG integration
     */
    fun buildContextSection(context: UserContext): String {
        val parts = mutableListOf<String>()
        
        // Activity
        context.currentActivity?.let {
            parts.add("Current activity: $it")
        }
        
        // Acoustic scene (environment type)
        context.acousticScene?.let {
            parts.add("Environment: $it")
        }
        
        // Audio environment
        if (context.recentSounds.isNotEmpty()) {
            parts.add("Nearby sounds: ${context.recentSounds.joinToString(", ")}")
        }
        
        // Vision
        if (context.visibleObjects.isNotEmpty()) {
            parts.add("Visible objects: ${context.visibleObjects.joinToString(", ")}")
        }
        
        // Time
        if (context.timeOfDay.isNotEmpty()) {
            parts.add("Time of day: ${context.timeOfDay}")
        }
        
        // Location (if available)
        context.location?.label?.let {
            parts.add("Location: $it")
        }
        
        return if (parts.isEmpty()) {
            ""
        } else {
            "Context:\n${parts.joinToString("\n")}\n"
        }
    }
    
    /**
     * Build prompt for "point and ask" scenarios
     * When user points camera and asks "what's that?"
     */
    fun buildPointAndAskPrompt(
        userQuery: String,
        visibleObjects: List<String>
    ): String {
        return """
            You are VyloEdge. The user is pointing their camera and asking about what they see.
            
            Visible in camera: ${visibleObjects.joinToString(", ")}
            
            User: $userQuery
            Assistant: Based on what I can see,
        """.trimIndent()
    }
    
    /**
     * Build simple prompt without context
     * Fallback for when no context is available
     */
    fun buildSimplePrompt(userQuery: String): String {
        return """
            You are VyloEdge, a personal AI assistant running on an Android phone.
            
            User: $userQuery
            Assistant:
        """.trimIndent()
    }
    
    /**
     * Detect if query is a "pointing" question
     */
    fun isPointingQuestion(query: String): Boolean {
        val lowerQuery = query.lowercase()
        return lowerQuery.contains("what") && (
            lowerQuery.contains("this") ||
            lowerQuery.contains("that") ||
            lowerQuery.contains("see") ||
            lowerQuery.contains("looking at")
        )
    }
}
