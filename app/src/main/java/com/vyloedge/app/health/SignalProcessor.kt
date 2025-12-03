package com.vyloedge.app.health

import android.util.Log
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Signal processing utilities for rPPG analysis
 * Implements FFT, bandpass filtering, and signal detrending
 * 
 * ARM Optimization: Uses efficient array operations that can leverage NEON SIMD
 */
object SignalProcessor {
    
    private const val TAG = "SignalProcessor"
    
    /**
     * Detrend signal to remove linear trend (baseline drift)
     * Important for removing slow changes in lighting
     */
    fun detrend(signal: DoubleArray): DoubleArray {
        if (signal.isEmpty()) return signal
        
        val n = signal.size
        val result = DoubleArray(n)
        
        // Calculate linear regression
        var sumX = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumX2 = 0.0
        
        for (i in 0 until n) {
            sumX += i.toDouble()
            sumY += signal[i]
            sumXY += i * signal[i]
            sumX2 += i * i.toDouble()
        }
        
        val slope = (n * sumXY - sumX * sumY) / (n * sumX2 - sumX * sumX)
        val intercept = (sumY - slope * sumX) / n
        
        // Remove trend
        for (i in 0 until n) {
            result[i] = signal[i] - (slope * i + intercept)
        }
        
        return result
    }
    
    /**
     * Apply Hamming window to reduce spectral leakage
     */
    fun hammingWindow(signal: DoubleArray): DoubleArray {
        val n = signal.size
        val result = DoubleArray(n)
        
        for (i in 0 until n) {
            val window = 0.54 - 0.46 * cos(2 * PI * i / (n - 1))
            result[i] = signal[i] * window
        }
        
        return result
    }
    
    /**
     * Normalize signal to unit norm
     */
    fun normalize(signal: DoubleArray): DoubleArray {
        val norm = sqrt(signal.sumOf { it * it })
        return if (norm > 0) signal.map { it / norm }.toDoubleArray() else signal
    }
    
    /**
     * Simple real FFT implementation
     * Returns magnitude spectrum
     * 
     * For production: Consider using JTransforms library for optimized FFT
     */
    fun rfft(signal: DoubleArray): DoubleArray {
        val n = signal.size
        val halfN = n / 2 + 1
        val magnitude = DoubleArray(halfN)
        
        for (k in 0 until halfN) {
            var real = 0.0
            var imag = 0.0
            
            for (t in 0 until n) {
                val angle = 2 * PI * k * t / n
                real += signal[t] * cos(angle)
                imag -= signal[t] * sin(angle)
            }
            
            magnitude[k] = sqrt(real * real + imag * imag)
        }
        
        return magnitude
    }
    
    /**
     * Get power spectrum (magnitude squared)
     */
    fun powerSpectrum(signal: DoubleArray): DoubleArray {
        val magnitude = rfft(signal)
        return magnitude.map { it * it }.toDoubleArray()
    }
    
    /**
     * Get frequency bins for FFT result
     */
    fun getFrequencyBins(sampleRate: Double, signalLength: Int): DoubleArray {
        val halfN = signalLength / 2 + 1
        return DoubleArray(halfN) { k -> k * sampleRate / signalLength }
    }
    
    /**
     * Butterworth bandpass filter coefficients
     * 
     * @param lowCut Low cutoff frequency in Hz
     * @param highCut High cutoff frequency in Hz
     * @param sampleRate Sample rate in Hz
     * @param order Filter order
     */
    fun butterworthBandpass(
        signal: DoubleArray,
        lowCut: Double,
        highCut: Double,
        sampleRate: Double,
        order: Int = 3
    ): DoubleArray {
        // Simplified bandpass using cascaded low and high pass
        val nyquist = sampleRate / 2
        val lowNorm = lowCut / nyquist
        val highNorm = highCut / nyquist
        
        // First apply high-pass
        var filtered = highPassFilter(signal, lowNorm, order)
        // Then apply low-pass
        filtered = lowPassFilter(filtered, highNorm, order)
        
        return filtered
    }
    
    /**
     * Simple first-order high-pass filter
     */
    private fun highPassFilter(signal: DoubleArray, cutoff: Double, order: Int): DoubleArray {
        val alpha = 1 / (1 + cutoff * 2 * PI)
        var result = signal.clone()
        
        repeat(order) {
            val temp = DoubleArray(signal.size)
            temp[0] = result[0]
            for (i in 1 until signal.size) {
                temp[i] = alpha * (temp[i - 1] + result[i] - result[i - 1])
            }
            result = temp
        }
        
        return result
    }
    
    /**
     * Simple first-order low-pass filter
     */
    private fun lowPassFilter(signal: DoubleArray, cutoff: Double, order: Int): DoubleArray {
        val alpha = cutoff * 2 * PI / (1 + cutoff * 2 * PI)
        var result = signal.clone()
        
        repeat(order) {
            val temp = DoubleArray(signal.size)
            temp[0] = result[0]
            for (i in 1 until signal.size) {
                temp[i] = temp[i - 1] + alpha * (result[i] - temp[i - 1])
            }
            result = temp
        }
        
        return result
    }
    
    /**
     * Find dominant frequency in a specific range
     * 
     * @param powerSpectrum Power spectrum from FFT
     * @param freqBins Frequency bins
     * @param minFreq Minimum frequency to search (Hz)
     * @param maxFreq Maximum frequency to search (Hz)
     * @return Dominant frequency in Hz
     */
    fun findDominantFrequency(
        powerSpectrum: DoubleArray,
        freqBins: DoubleArray,
        minFreq: Double,
        maxFreq: Double
    ): Double {
        var maxPower = 0.0
        var dominantFreq = 0.0
        
        for (i in powerSpectrum.indices) {
            if (freqBins[i] >= minFreq && freqBins[i] <= maxFreq) {
                if (powerSpectrum[i] > maxPower) {
                    maxPower = powerSpectrum[i]
                    dominantFreq = freqBins[i]
                }
            }
        }
        
        return dominantFreq
    }
    
    /**
     * Calculate signal variance (for HRV estimation)
     */
    fun calculateVariance(signal: DoubleArray): Double {
        if (signal.isEmpty()) return 0.0
        val mean = signal.average()
        return signal.sumOf { (it - mean).pow(2) } / signal.size
    }
    
    /**
     * Calculate RMSSD (Root Mean Square of Successive Differences)
     * Common HRV metric
     */
    fun calculateRMSSD(intervals: DoubleArray): Double {
        if (intervals.size < 2) return 0.0
        
        var sumSquaredDiff = 0.0
        for (i in 1 until intervals.size) {
            val diff = intervals[i] - intervals[i - 1]
            sumSquaredDiff += diff * diff
        }
        
        return sqrt(sumSquaredDiff / (intervals.size - 1))
    }
}
