package com.vyloedge.app.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages IMU sensors (Accelerometer + Gyroscope) for activity recognition
 * 
 * Captures 100Hz sensor data for Edge Impulse activity classification
 */
class IMUSensorManager(context: Context) : SensorEventListener {
    
    companion object {
        private const val TAG = "IMUSensorManager"
        // UPDATED: Match Edge Impulse model training configuration
        private const val SAMPLING_RATE_US = 20000 // 50Hz = 20ms = 20000us (was 10000 for 100Hz)
        private const val WINDOW_SIZE_MS = 2560 // 2.56 seconds (was 2000ms)
        private const val SAMPLES_PER_WINDOW = 128 // 50Hz * 2.56s = 128 samples (was 200)
    }
    
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    
    // Sensor data buffers (3 axes each: x, y, z)
    private val accelBuffer = mutableListOf<FloatArray>()
    private val gyroBuffer = mutableListOf<FloatArray>()
    
    private var isRecording = false
    private var lastTimestamp = 0L
    
    private val _sensorState = MutableStateFlow<SensorState>(SensorState.STOPPED)
    val sensorState: StateFlow<SensorState> = _sensorState.asStateFlow()
    
    /**
     * Initialize sensors
     */
    fun initialize(): Boolean {
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        
        if (accelerometer == null) {
            Log.e(TAG, "Accelerometer not available")
            _sensorState.value = SensorState.ERROR("Accelerometer not found")
            return false
        }
        
        if (gyroscope == null) {
            Log.e(TAG, "Gyroscope not available")
            _sensorState.value = SensorState.ERROR("Gyroscope not found")
            return false
        }
        
        Log.i(TAG, "IMU sensors initialized successfully")
        return true
    }
    
    /**
     * Start recording sensor data
     */
    fun startRecording() {
        if (isRecording) {
            Log.w(TAG, "Already recording")
            return
        }
        
        // Clear buffers
        accelBuffer.clear()
        gyroBuffer.clear()
        lastTimestamp = 0L
        
        // Register sensors at 100Hz
        val registered = sensorManager.registerListener(
            this,
            accelerometer,
            SAMPLING_RATE_US
        ) && sensorManager.registerListener(
            this,
            gyroscope,
            SAMPLING_RATE_US
        )
        
        if (registered) {
            isRecording = true
            _sensorState.value = SensorState.RECORDING
            Log.i(TAG, "Started IMU recording at 50Hz (128 samples, 2.56s window)")
        } else {
            Log.e(TAG, "Failed to register sensor listeners")
            _sensorState.value = SensorState.ERROR("Failed to start sensors")
        }
    }
    
    /**
     * Stop recording sensor data
     */
    fun stopRecording() {
        if (!isRecording) return
        
        sensorManager.unregisterListener(this)
        isRecording = false
        _sensorState.value = SensorState.STOPPED
        Log.i(TAG, "Stopped IMU recording")
    }
    
    /**
     * Get current sensor window for activity classification
     * Returns null if not enough data collected yet
     */
    fun getSensorWindow(): IMUWindow? {
        if (accelBuffer.size < SAMPLES_PER_WINDOW || gyroBuffer.size < SAMPLES_PER_WINDOW) {
            return null
        }
        
        // Take last SAMPLES_PER_WINDOW samples
        val accelData = accelBuffer.takeLast(SAMPLES_PER_WINDOW)
        val gyroData = gyroBuffer.takeLast(SAMPLES_PER_WINDOW)
        
        // Convert to flat FloatArray for Edge Impulse (6 features: ax, ay, az, gx, gy, gz)
        val features = FloatArray(SAMPLES_PER_WINDOW * 6)
        for (i in 0 until SAMPLES_PER_WINDOW) {
            features[i * 6 + 0] = accelData[i][0] // accel_x
            features[i * 6 + 1] = accelData[i][1] // accel_y
            features[i * 6 + 2] = accelData[i][2] // accel_z
            features[i * 6 + 3] = gyroData[i][0]  // gyro_x
            features[i * 6 + 4] = gyroData[i][1]  // gyro_y
            features[i * 6 + 5] = gyroData[i][2]  // gyro_z
        }
        
        return IMUWindow(
            features = features,
            sampleCount = SAMPLES_PER_WINDOW,
            windowSizeMs = WINDOW_SIZE_MS
        )
    }
    
    /**
     * Get sensor window for gesture recognition (3-axis accelerometer only)
     * 
     * Edge Impulse gesture model specs:
     * - 125 samples at 62.5Hz = 2000ms window
     * - 3 axes (accX, accY, accZ)
     * - Total features: 125 * 3 = 375
     * 
     * Since we sample at 50Hz, we need to interpolate/resample
     * 50Hz * 2s = 100 samples, but model expects 125 samples
     * We'll use 100 samples from 2 seconds and let the classifier adapt
     */
    fun getGestureWindow(): IMUWindow? {
        // Model expects 125 samples, but at 50Hz we get ~100 samples in 2 seconds
        // Use 100 samples and the classifier will pad if needed
        val gestureWindowSamples = 125  // Match model expectation
        val gestureWindowMs = 2000
        val actualSamplesNeeded = 100   // What we can provide at 50Hz
        
        if (accelBuffer.size < actualSamplesNeeded) {
            return null
        }
        
        // Take last 100 samples (2 seconds at 50Hz)
        val accelData = accelBuffer.takeLast(actualSamplesNeeded)
        
        // Create feature array with 3-axis accelerometer data only
        // Interpolate to 125 samples to match model expectation
        val features = FloatArray(gestureWindowSamples * 3)
        
        for (i in 0 until gestureWindowSamples) {
            // Map index from 125 samples to 100 samples
            val srcIndex = (i * (actualSamplesNeeded - 1)) / (gestureWindowSamples - 1)
            val safeIndex = srcIndex.coerceIn(0, accelData.size - 1)
            
            features[i * 3 + 0] = accelData[safeIndex][0] // accel_x
            features[i * 3 + 1] = accelData[safeIndex][1] // accel_y
            features[i * 3 + 2] = accelData[safeIndex][2] // accel_z
        }
        
        return IMUWindow(
            features = features,
            sampleCount = gestureWindowSamples,
            windowSizeMs = gestureWindowMs
        )
    }
    
    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !isRecording) return
        
        val values = floatArrayOf(event.values[0], event.values[1], event.values[2])
        
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                accelBuffer.add(values)
                // Keep buffer size reasonable (last 5 seconds = 500 samples)
                if (accelBuffer.size > 500) {
                    accelBuffer.removeAt(0)
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                gyroBuffer.add(values)
                if (gyroBuffer.size > 500) {
                    gyroBuffer.removeAt(0)
                }
            }
        }
    }
    
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        Log.d(TAG, "Sensor accuracy changed: ${sensor?.name}, accuracy: $accuracy")
    }
    
    /**
     * Release resources
     */
    fun release() {
        stopRecording()
        accelBuffer.clear()
        gyroBuffer.clear()
    }
}

/**
 * IMU data window for classification
 */
data class IMUWindow(
    val features: FloatArray,
    val sampleCount: Int,
    val windowSizeMs: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        
        other as IMUWindow
        
        if (!features.contentEquals(other.features)) return false
        if (sampleCount != other.sampleCount) return false
        if (windowSizeMs != other.windowSizeMs) return false
        
        return true
    }
    
    override fun hashCode(): Int {
        var result = features.contentHashCode()
        result = 31 * result + sampleCount
        result = 31 * result + windowSizeMs
        return result
    }
}

/**
 * IMU sensor states
 */
sealed class SensorState {
    object STOPPED : SensorState()
    object RECORDING : SensorState()
    data class ERROR(val message: String) : SensorState()
}
