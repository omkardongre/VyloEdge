package com.vyloedge.app.ml

import com.google.mediapipe.tasks.genai.llminference.LlmInference.Backend

/**
 * Model configuration for supported LLMs
 * File format uses .task extension (MediaPipe LiteRT format)
 */
enum class GemmaModel(
    val modelName: String,
    val fileName: String,
    val downloadUrl: String,
    val modelSizeMB: Int,
    val needsAuth: Boolean,
    val preferredBackend: Backend,
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val description: String
) {
    /**
     * Qwen 2.5 0.5B - Smallest model, no auth required
     * Best for initial testing
     */
    QWEN2_0_5B_INSTRUCT(
        modelName = "Qwen 2.5 0.5B (CPU)",
        fileName = "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        modelSizeMB = 512,
        needsAuth = false,
        preferredBackend = Backend.CPU,
        temperature = 0.95f,
        topK = 40,
        topP = 1.0f,
        maxTokens = 1024,
        description = "Tiny model, fast download, no authentication"
    ),

    /**
     * Qwen 2.5 1.5B - Balanced model, no auth required  
     * Recommended for production use
     */
    QWEN2_1_5B_INSTRUCT(
        modelName = "Qwen 2.5 1.5B (CPU)",
        fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        modelSizeMB = 1536,
        needsAuth = false,
        preferredBackend = Backend.CPU,
        temperature = 0.95f,
        topK = 40,
        topP = 1.0f,
        maxTokens = 1024,
        description = "Good quality, no authentication required"
    ),
    
    /**
     * SmolLM 135M - Ultra lightweight, no auth required
     * Fastest inference, great for testing
     */
    SMOLLM_135M_INSTRUCT(
        modelName = "SmolLM 135M (CPU)",
        fileName = "SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
        downloadUrl = "https://huggingface.co/litert-community/SmolLM-135M-Instruct/resolve/main/SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
        modelSizeMB = 128,
        needsAuth = false,
        preferredBackend = Backend.CPU,
        temperature = 0.95f,
        topK = 40,
        topP = 1.0f,
        maxTokens = 1024,
        description = "Ultra-fast, smallest download, no auth"
    );

    companion object {
        /**
         * Default model selection - use non-gated model
         */
        var selectedModel: GemmaModel = QWEN2_0_5B_INSTRUCT

        /**
         * Get model storage path in app's internal storage
         */
        fun getModelPath(filesDir: String, model: GemmaModel): String {
            return "$filesDir/models/${model.fileName}"
        }

        /**
         * Check if model file exists
         */
        fun modelExists(filesDir: String, model: GemmaModel): Boolean {
            val file = java.io.File(getModelPath(filesDir, model))
            return file.exists() && file.length() > 0
        }

        /**
         * Get human-readable model size string
         */
        fun getModelSizeString(model: GemmaModel): String {
            return String.format("%.1f GB", model.modelSizeMB / 1024.0)
        }
    }
}
