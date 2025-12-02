package com.vyloedge.app.ml

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.vyloedge.app.VyloEdgeApplication
import com.vyloedge.app.benchmark.PerformanceMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Service for managing Gemma LLM inference using MediaPipe API
 * Handles model loading, session management, and text generation
 */
class GemmaInferenceService(private val context: Context) {
    
    private var llmInference: LlmInference? = null
    private var llmSession: LlmInferenceSession? = null
    private var isInitialized = false
    private var currentModel: GemmaModel? = null
    @Volatile
    private var isGenerating = false
    @Volatile
    private var isCancelled = false
    @Volatile
    private var wasCancelledMidGeneration = false  // Track if last generation was cancelled
    private var sessionTurnCount = 0
    private var currentFuture: com.google.common.util.concurrent.ListenableFuture<String>? = null
    
    // Performance monitoring
    private val performanceMonitor: PerformanceMonitor? = try {
        (context.applicationContext as? VyloEdgeApplication)?.performanceMonitor
    } catch (e: Exception) {
        null
    }
    
    // Token timing for per-token latency
    private var tokenCount = 0
    private var generationStartTime = 0L
    
    companion object {
        private const val TAG = "GemmaInferenceService"
        private const val MAX_TOKENS = 1024
        private const val DECODE_TOKEN_OFFSET = 256
        private const val MAX_TURNS_PER_SESSION = 8  // Reset after N conversation turns
    }

    /**
     * Initialize the LLM engine with selected model
     * @param model The Gemma model variant to use
     * @throws ModelNotFoundException if model file doesn't exist
     * @throws ModelLoadException if model fails to load
     */
    suspend fun initialize(model: GemmaModel) = withContext(Dispatchers.IO) {
        try {
            // Check if model file exists
            val modelPath = GemmaModel.getModelPath(context.filesDir.absolutePath, model)
            if (!File(modelPath).exists()) {
                throw ModelNotFoundException("Model file not found at: $modelPath")
            }
            
            Log.d(TAG, "Loading model: ${model.modelName} from $modelPath")
            
            // Create LLM inference options
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelPath)
                .setMaxTokens(model.maxTokens)
                .setPreferredBackend(model.preferredBackend)
                .build()
            
            // Create LLM instance
            llmInference = LlmInference.createFromOptions(context, options)
            currentModel = model
            
            // Create initial session
            createSession()
            
            isInitialized = true
            Log.d(TAG, "Model initialized successfully: ${model.modelName}")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize model: ${e.message}", e)
            isInitialized = false
            throw ModelLoadException("Failed to load model: ${e.message}", e)
        }
    }

    /**
     * Create a new inference session with model parameters
     */
    private fun createSession() {
        val model = currentModel ?: throw IllegalStateException("Model not initialized")
        
        val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTemperature(model.temperature)
            .setTopK(model.topK)
            .setTopP(model.topP)
            .build()
        
        try {
            llmSession?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing previous session: ${e.message}")
        }
        
        llmSession = LlmInferenceSession.createFromOptions(
            llmInference ?: throw IllegalStateException("LLM inference not initialized"),
            sessionOptions
        )
        sessionTurnCount = 0
        
        Log.d(TAG, "New session created")
    }

    /**
     * Generate a response for the given prompt
     * @param prompt User input text
     * @return Generated response text
     */
    suspend fun generateResponse(prompt: String): String = withContext(Dispatchers.IO) {
        if (!isInitialized) {
            throw IllegalStateException("Model not initialized. Call initialize() first")
        }
        
        try {
            val session = llmSession ?: throw IllegalStateException("Session not created")
            
            // Add query chunk
            session.addQueryChunk(prompt)
            
            // Generate response synchronously
            val response = session.generateResponse()
            
            Log.d(TAG, "Generated response (${response.length} chars)")
            response
            
        } catch (e: Exception) {
            Log.e(TAG, "Error generating response: ${e.message}", e)
            throw InferenceException("Failed to generate response: ${e.message}", e)
        }
    }

    /**
     * Generate response with streaming callback for progressive updates
     * Maintains conversation context within session, auto-resets on context overflow
     * @param prompt User input text
     * @param onPartialResult Callback invoked with partial results as they're generated
     * @return Final complete response
     */
    suspend fun generateResponseStreaming(
        prompt: String,
        onPartialResult: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        if (!isInitialized) {
            throw IllegalStateException("Model not initialized. Call initialize() first")
        }
        
        // Prevent concurrent generation
        if (isGenerating) {
            throw IllegalStateException("Previous invocation still processing")
        }
        
        isGenerating = true
        isCancelled = false
        tokenCount = 0
        generationStartTime = System.currentTimeMillis()
        
        try {
            // CRITICAL: If previous generation was cancelled, we MUST reset session
            // because the session still has the incomplete query in its context
            if (wasCancelledMidGeneration) {
                Log.d(TAG, "Previous generation was cancelled, resetting session for clean start")
                createSession()
                wasCancelledMidGeneration = false
            }
            
            // Reset session proactively if approaching context limit
            if (sessionTurnCount >= MAX_TURNS_PER_SESSION) {
                Log.d(TAG, "Proactive session reset after $sessionTurnCount turns")
                createSession()
            }
            
            // Try to generate, auto-retry with fresh session on context overflow
            generateWithAutoRetry(prompt, onPartialResult)
            
        } finally {
            isGenerating = false
            currentFuture = null
        }
    }
    
    /**
     * Internal method that handles generation with automatic retry on context overflow
     */
    private suspend fun generateWithAutoRetry(
        prompt: String,
        onPartialResult: (String) -> Unit,
        isRetry: Boolean = false
    ): String {
        val session = llmSession ?: throw IllegalStateException("Session not created")
        
        // Check if already cancelled
        if (isCancelled) {
            Log.d(TAG, "Generation cancelled before start")
            return ""
        }
        
        return try {
            // Add query chunk
            session.addQueryChunk(prompt)
            sessionTurnCount++
            
            // Generate response with async callback that checks cancellation
            val futureResult = session.generateResponseAsync { partialResult, done ->
                if (!isCancelled) {
                    tokenCount++
                    onPartialResult(partialResult)
                }
            }
            
            // Store future for cancellation
            currentFuture = futureResult
            
            // Wait for completion and get final result
            val response = futureResult.get()
            
            // Check if cancelled during generation
            if (isCancelled) {
                Log.d(TAG, "Generation was cancelled")
                return ""
            }
            
            // Record LLM performance metrics
            val totalTime = System.currentTimeMillis() - generationStartTime
            if (tokenCount > 0) {
                // Record latency for performance monitoring (model-agnostic name)
                performanceMonitor?.recordLatency("On-Device LLM", totalTime.toFloat())
                Log.d(TAG, "LLM metrics: $tokenCount tokens in ${totalTime}ms")
            }
            
            Log.d(TAG, "Streaming complete (${response.length} chars), turn $sessionTurnCount")
            response
            
        } catch (e: java.util.concurrent.CancellationException) {
            Log.d(TAG, "Generation cancelled via future")
            ""
        } catch (e: Exception) {
            // If cancelled, don't treat as error
            if (isCancelled) {
                Log.d(TAG, "Generation cancelled during error handling")
                return ""
            }
            
            val errorMsg = e.message ?: ""
            
            // Check if this is a context overflow error (addQueryChunk failed)
            if (!isRetry && (errorMsg.contains("add query chunk") || errorMsg.contains("context"))) {
                Log.w(TAG, "Context overflow detected, auto-resetting session and retrying")
                createSession()
                // Retry once with fresh session
                return generateWithAutoRetry(prompt, onPartialResult, isRetry = true)
            }
            
            // For other errors or if retry also failed, reset and throw
            Log.e(TAG, "Error in streaming generation: ${e.message}", e)
            try {
                createSession()
            } catch (resetError: Exception) {
                Log.e(TAG, "Failed to reset session: ${resetError.message}")
            }
            throw InferenceException("Failed to generate response: ${e.message}", e)
        }
    }

    /**
     * Estimate remaining tokens available in context window
     * @param newPrompt The prompt to be added
     * @return Estimated number of tokens remaining
     */
    fun estimateRemainingTokens(newPrompt: String): Int {
        if (!isInitialized) return -1
        
        return try {
            val session = llmSession ?: return -1
            val currentContext = newPrompt
            
            if (currentContext.isEmpty()) return MAX_TOKENS
            
            val usedTokens = session.sizeInTokens(currentContext)
            val remaining = MAX_TOKENS - usedTokens - DECODE_TOKEN_OFFSET
            
            maxOf(0, remaining)
        } catch (e: Exception) {
            Log.e(TAG, "Error estimating tokens: ${e.message}")
            -1
        }
    }

    /**
     * Reset the current session (clears conversation history)
     * Safe to call - will not reset if currently generating
     */
    fun resetSession() {
        if (isInitialized && !isGenerating) {
            try {
                createSession()
                Log.d(TAG, "Session reset")
            } catch (e: Exception) {
                Log.e(TAG, "Error resetting session: ${e.message}")
            }
        }
    }

    /**
     * Check if service is ready for inference
     */
    fun isReady(): Boolean = isInitialized
    
    /**
     * Check if currently generating a response
     */
    fun isCurrentlyGenerating(): Boolean = isGenerating
    
    /**
     * Cancel current generation immediately
     * Sets flag so next generation knows to reset session
     */
    fun cancelGeneration() {
        Log.d(TAG, "Cancel requested, isGenerating=$isGenerating")
        isCancelled = true
        
        // Mark that we cancelled mid-generation - next generation MUST reset session
        if (isGenerating) {
            wasCancelledMidGeneration = true
            Log.d(TAG, "Marked for session reset on next generation")
        }
        
        // Cancel the future if it exists
        currentFuture?.let { future ->
            try {
                future.cancel(true)
                Log.d(TAG, "Future cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "Error cancelling future: ${e.message}")
            }
        }
        currentFuture = null
        isGenerating = false
    }

    /**
     * Get currently loaded model
     */
    fun getCurrentModel(): GemmaModel? = currentModel

    /**
     * Release resources
     * Should be called in onDestroy() or when service is no longer needed
     */
    fun close() {
        try {
            llmSession?.close()
            llmInference?.close()
            isInitialized = false
            Log.d(TAG, "Resources released")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing resources: ${e.message}")
        }
    }
}

/**
 * Custom exceptions
 */
class ModelNotFoundException(message: String) : Exception(message)
class ModelLoadException(message: String, cause: Throwable? = null) : Exception(message, cause)
class InferenceException(message: String, cause: Throwable? = null) : Exception(message, cause)
