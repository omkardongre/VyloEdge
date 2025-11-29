package com.vyloedge.app.rag

import android.content.Context
import android.util.Log
import com.ml.shubham0204.sentence_embeddings.SentenceEmbedding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sentence embedding model using MiniLM-L6-v2
 * Generates 384-dimensional embeddings for text
 */
class EmbeddingModel(private val context: Context) {
    
    companion object {
        private const val TAG = "EmbeddingModel"
        private const val MODEL_FILENAME = "all-MiniLM-L6-V2.onnx"
        private const val TOKENIZER_FILENAME = "tokenizer.json"
        const val EMBEDDING_DIM = 384
    }
    
    private val sentenceEmbedding = SentenceEmbedding()
    private var isInitialized = false
    
    /**
     * Initialize the embedding model
     * Must be called before encode()
     */
    suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        if (isInitialized) return@withContext true
        
        try {
            val modelFile = copyAssetToFile(MODEL_FILENAME)
            val tokenizerFile = copyAssetToFile(TOKENIZER_FILENAME)
            
            if (!modelFile.exists()) {
                Log.e(TAG, "Model file not found: ${modelFile.absolutePath}")
                return@withContext false
            }
            
            if (!tokenizerFile.exists()) {
                Log.e(TAG, "Tokenizer file not found: ${tokenizerFile.absolutePath}")
                return@withContext false
            }
            
            val tokenizerBytes = tokenizerFile.readBytes()
            
            sentenceEmbedding.init(
                modelFile.absolutePath,
                tokenizerBytes,
                useTokenTypeIds = false,
                outputTensorName = "last_hidden_state",
                normalizeEmbeddings = false
            )
            
            isInitialized = true
            Log.i(TAG, "✅ Embedding model initialized")
            true
        } catch (e: Exception) {
            Log.e(TAG, "❌ Failed to initialize embedding model: ${e.message}", e)
            false
        }
    }
    
    /**
     * Generate embedding for text
     * Returns 384-dimensional float array
     */
    suspend fun encode(text: String): FloatArray? = withContext(Dispatchers.IO) {
        if (!isInitialized) {
            Log.e(TAG, "Model not initialized")
            return@withContext null
        }
        
        try {
            sentenceEmbedding.encode(text)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encode text: ${e.message}", e)
            null
        }
    }
    
    /**
     * Generate embeddings for multiple texts
     */
    suspend fun encodeBatch(texts: List<String>): List<FloatArray?> = withContext(Dispatchers.IO) {
        texts.map { encode(it) }
    }
    
    /**
     * Compute cosine similarity between two embeddings
     */
    fun cosineSimilarity(e1: FloatArray, e2: FloatArray): Float {
        if (e1.size != e2.size) return 0f
        
        var dotProduct = 0f
        var norm1 = 0f
        var norm2 = 0f
        
        for (i in e1.indices) {
            dotProduct += e1[i] * e2[i]
            norm1 += e1[i] * e1[i]
            norm2 += e2[i] * e2[i]
        }
        
        val magnitude = kotlin.math.sqrt(norm1) * kotlin.math.sqrt(norm2)
        return if (magnitude > 0) dotProduct / magnitude else 0f
    }
    
    /**
     * Copy asset file to internal storage
     */
    private fun copyAssetToFile(filename: String): File {
        val file = File(context.filesDir, filename)
        if (!file.exists()) {
            try {
                context.assets.open(filename).use { input ->
                    file.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                Log.d(TAG, "Copied $filename to ${file.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy $filename: ${e.message}")
            }
        }
        return file
    }
    
    /**
     * Check if model files exist in assets
     */
    fun areModelFilesAvailable(): Boolean {
        return try {
            context.assets.open(MODEL_FILENAME).close()
            context.assets.open(TOKENIZER_FILENAME).close()
            true
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * Check if initialized
     */
    fun isReady(): Boolean = isInitialized
}
