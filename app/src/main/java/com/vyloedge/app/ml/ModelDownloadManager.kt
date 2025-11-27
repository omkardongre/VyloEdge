package com.vyloedge.app.ml

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Manages downloading LLM models from Hugging Face
 */
class ModelDownloadManager(private val context: Context) {
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()
    
    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()
    
    companion object {
        private const val TAG = "ModelDownloadManager"
        private const val CHUNK_SIZE = 8192
    }

    /**
     * Download a model file from Hugging Face
     * @param model The model to download
     * @param hfToken Optional Hugging Face access token for gated models
     */
    suspend fun downloadModel(
        model: GemmaModel,
        hfToken: String? = null
    ) = withContext(Dispatchers.IO) {
        try {
            _downloadState.value = DownloadState.Downloading(0f, 0L, model.modelSizeMB.toLong() * 1024 * 1024)
            
            // Create models directory if it doesn't exist
            val modelsDir = File(context.filesDir, "models")
            if (!modelsDir.exists()) {
                modelsDir.mkdirs()
            }
            
            val modelFile = File(modelsDir, model.fileName)
            
            // Build request with optional auth token
            val requestBuilder = Request.Builder().url(model.downloadUrl)
            if (hfToken != null && model.needsAuth) {
                requestBuilder.addHeader("Authorization", "Bearer $hfToken")
            }
            
            val request = requestBuilder.build()
            
            Log.d(TAG, "Starting download: ${model.modelName}")
            Log.d(TAG, "URL: ${model.downloadUrl}")
            
            val response = client.newCall(request).execute()
            
            if (!response.isSuccessful) {
                throw DownloadException("Download failed with code: ${response.code}")
            }
            
            val body = response.body ?: throw DownloadException("Empty response body")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            
            body.byteStream().use { inputStream ->
                FileOutputStream(modelFile).use { outputStream ->
                    val buffer = ByteArray(CHUNK_SIZE)
                    var bytesRead: Int
                    
                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        // Check for cancellation
                        if (!(_downloadState.value is DownloadState.Downloading)) {
                            throw CancellationException("Download cancelled")
                        }
                        
                        outputStream.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead
                        
                        // Update progress
                        val progress = if (totalBytes > 0) {
                            (downloadedBytes.toFloat() / totalBytes.toFloat())
                        } else {
                            0f
                        }
                        
                        _downloadState.value = DownloadState.Downloading(
                            progress = progress,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes
                        )
                    }
                }
            }
            
            Log.d(TAG, "Download completed: ${model.modelName}")
            _downloadState.value = DownloadState.Completed(modelFile.absolutePath)
            
        } catch (e: CancellationException) {
            Log.w(TAG, "Download cancelled")
            _downloadState.value = DownloadState.Cancelled
            
        } catch (e: Exception) {
            Log.e(TAG, "Download failed: ${e.message}", e)
            _downloadState.value = DownloadState.Failed(e.message ?: "Unknown error")
        }
    }

    /**
     * Cancel ongoing download
     */
    fun cancelDownload() {
        if (_downloadState.value is DownloadState.Downloading) {
            _downloadState.value = DownloadState.Cancelled
        }
    }

    /**
     * Reset download state
     */
    fun resetState() {
        _downloadState.value = DownloadState.Idle
    }

    /**
     * Check available storage space
     * @param requiredMB Required space in megabytes
     * @return true if enough space is available
     */
    fun hasEnoughStorage(requiredMB: Int): Boolean {
        val bytesAvailable = context.filesDir.usableSpace
        val mbAvailable = bytesAvailable / (1024 * 1024)
        return mbAvailable >= requiredMB + 512 // Add 512MB buffer
    }

    /**
     * Get available storage in MB
     */
    fun getAvailableStorageMB(): Long {
        return context.filesDir.usableSpace / (1024 * 1024)
    }

    /**
     * Delete a model file
     */
    fun deleteModel(model: GemmaModel): Boolean {
        val modelPath = GemmaModel.getModelPath(context.filesDir.absolutePath, model)
        val file = File(modelPath)
        return if (file.exists()) {
            val deleted = file.delete()
            if (deleted) {
                Log.d(TAG, "Deleted model: ${model.modelName}")
            }
            deleted
        } else {
            false
        }
    }
}

/**
 * Download state sealed class
 */
sealed class DownloadState {
    object Idle : DownloadState()
    
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : DownloadState() {
        fun getProgressPercentage(): Int = (progress * 100).toInt()
        
        fun getDownloadedMB(): String = String.format("%.1f MB", downloadedBytes / (1024.0 * 1024.0))
        
        fun getTotalMB(): String = String.format("%.1f MB", totalBytes / (1024.0 * 1024.0))
    }
    
    data class Completed(val filePath: String) : DownloadState()
    
    data class Failed(val error: String) : DownloadState()
    
    object Cancelled : DownloadState()
}

/**
 * Download-specific exception
 */
class DownloadException(message: String) : Exception(message)
