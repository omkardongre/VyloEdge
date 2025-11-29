package com.vyloedge.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Manages microphone audio capture for Edge Impulse classification
 * 
 * Captures 16kHz mono PCM audio and converts to FloatArray
 */
class AudioCaptureManager(private val context: Context) {
    
    companion object {
        private const val TAG = "AudioCaptureManager"
        private const val SAMPLE_RATE = 16000  // Edge Impulse model requirement
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val BUFFER_SIZE_MULTIPLIER = 2
    }
    
    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    
    private val _captureState = MutableStateFlow<CaptureState>(CaptureState.STOPPED)
    val captureState: StateFlow<CaptureState> = _captureState.asStateFlow()
    
    private val bufferSize = AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        CHANNEL_CONFIG,
        AUDIO_FORMAT
    ) * BUFFER_SIZE_MULTIPLIER
    
    /**
     * Check if microphone permission is granted
     */
    fun hasPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
    
    /**
     * Initialize AudioRecord instance
     */
    fun initialize(): Boolean {
        if (!hasPermission()) {
            Log.e(TAG, "Microphone permission not granted")
            _captureState.value = CaptureState.ERROR("Permission denied")
            return false
        }
        
        // Always release and recreate for clean state
        // This fixes the issue where AudioRecord stops working after stop/restart
        if (audioRecord != null) {
            Log.i(TAG, "Releasing existing AudioRecord for fresh start")
            try {
                if (isRecording) {
                    audioRecord?.stop()
                    isRecording = false
                }
                audioRecord?.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing old AudioRecord: ${e.message}")
            }
            audioRecord = null
        }
        
        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
            
            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord not initialized properly")
                _captureState.value = CaptureState.ERROR("Initialization failed")
                return false
            }
            
            Log.i(TAG, "AudioRecord initialized successfully")
            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception during AudioRecord init", e)
            _captureState.value = CaptureState.ERROR("Security exception")
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioRecord", e)
            _captureState.value = CaptureState.ERROR(e.message ?: "Unknown error")
            return false
        }
    }
    
    /**
     * Capture audio buffer and convert to FloatArray
     * 
     * @param sampleCount Number of samples to capture (1 second = 16000)
     * @return FloatArray of audio samples normalized to [-1.0, 1.0]
     */
    suspend fun captureBuffer(sampleCount: Int): FloatArray? = withContext(Dispatchers.IO) {
        if (audioRecord == null || audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord not initialized")
            return@withContext null
        }
        
        try {
            // Start recording if not already
            if (!isRecording) {
                audioRecord?.startRecording()
                isRecording = true
                _captureState.value = CaptureState.RECORDING
                Log.i(TAG, "Started recording")
            }
            
            // Read PCM 16-bit data
            val audioBuffer = ShortArray(sampleCount)
            var totalRead = 0
            
            while (totalRead < sampleCount) {
                val read = audioRecord?.read(
                    audioBuffer,
                    totalRead,
                    sampleCount - totalRead
                ) ?: 0
                
                if (read < 0) {
                    Log.e(TAG, "Error reading audio data: $read")
                    return@withContext null
                }
                
                totalRead += read
            }
            
            // Convert to FloatArray (normalize from Short range to [-1.0, 1.0])
            val floatBuffer = FloatArray(sampleCount)
            for (i in 0 until sampleCount) {
                floatBuffer[i] = audioBuffer[i] / 32768.0f
            }
            
            Log.d(TAG, "Captured $sampleCount samples")
            return@withContext floatBuffer
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during audio capture", e)
            _captureState.value = CaptureState.ERROR(e.message ?: "Capture failed")
            return@withContext null
        }
    }
    
    /**
     * Start recording (public method for external control)
     */
    fun startRecording(): Boolean {
        if (audioRecord == null || audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord not initialized, cannot start recording")
            return false
        }
        
        if (!isRecording) {
            try {
                audioRecord?.startRecording()
                isRecording = true
                _captureState.value = CaptureState.RECORDING
                Log.i(TAG, "Started recording")
                return true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start recording", e)
                return false
            }
        }
        return true // Already recording
    }
    
    /**
     * Stop recording without releasing resources
     */
    fun stopRecording() {
        try {
            if (isRecording) {
                audioRecord?.stop()
                isRecording = false
                _captureState.value = CaptureState.STOPPED
                Log.i(TAG, "Stopped recording (resources retained)")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping recording", e)
        }
    }
    
    /**
     * Capture specific number of audio samples
     * Alias for captureBuffer for clarity
     */
    suspend fun captureAudioSamples(sampleCount: Int): FloatArray? {
        return captureBuffer(sampleCount)
    }
    
    /**
     * Stop recording - releases AudioRecord for clean restart
     */
    fun stop() {
        try {
            if (isRecording) {
                audioRecord?.stop()
                isRecording = false
                Log.i(TAG, "Stopped recording")
            }
            // Release AudioRecord so next initialize() creates fresh instance
            audioRecord?.release()
            audioRecord = null
            _captureState.value = CaptureState.STOPPED
            Log.i(TAG, "AudioRecord released for clean restart")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping recording", e)
        }
    }
    
    /**
     * Release all resources
     */
    fun release() {
        stop()
        audioRecord?.release()
        audioRecord = null
        Log.i(TAG, "Released AudioRecord resources")
    }
    
    /**
     * Get current sample rate
     */
    fun getSampleRate(): Int = SAMPLE_RATE
}

/**
 * Audio capture states
 */
sealed class CaptureState {
    object STOPPED : CaptureState()
    object RECORDING : CaptureState()
    data class ERROR(val message: String) : CaptureState()
}
