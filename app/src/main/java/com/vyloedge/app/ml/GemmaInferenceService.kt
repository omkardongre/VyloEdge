package com.vyloedge.app.ml

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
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
    
    companion object {
        private const val TAG = "GemmaInferenceService"
        private const val MAX_TOKENS = 1024
        private const val DECODE_TOKEN_OFFSET = 256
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
        
        llmSession?.close()
        llmSession = LlmInferenceSession.createFromOptions(
            llmInference ?: throw IllegalStateException("LLM inference not initialized"),
            sessionOptions
        )
        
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
        
        try {
            val session = llmSession ?: throw IllegalStateException("Session not created")
            
            // Add query chunk
            session.addQueryChunk(prompt)
            
            // Generate response with async callback using ProgressListener
            val futureResult = session.generateResponseAsync { partialResult, done ->
                // Update UI with partial result
                // Note: This callback runs on a background thread
                onPartialResult(partialResult)
            }
            
            // Wait for completion and get final result
            val response = futureResult.get()
            
            Log.d(TAG, "Streaming complete (${response.length} chars)")
            response
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in streaming generation: ${e.message}", e)
            throw InferenceException("Failed to generate streaming response: ${e.message}", e)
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
     */
    fun resetSession() {
        if (isInitialized) {
            createSession()
            Log.d(TAG, "Session reset")
        }
    }

    /**
     * Check if service is ready for inference
     */
    fun isReady(): Boolean = isInitialized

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
