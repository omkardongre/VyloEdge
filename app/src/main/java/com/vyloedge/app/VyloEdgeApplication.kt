package com.vyloedge.app

import android.app.Application
import android.util.Log
import com.vyloedge.app.benchmark.PerformanceMonitor
import com.vyloedge.app.rag.ObjectBoxStore

/**
 * VyloEdge Application class
 * Initializes app-wide components like ObjectBox and PerformanceMonitor
 */
class VyloEdgeApplication : Application() {
    
    companion object {
        private const val TAG = "VyloEdgeApp"
    }
    
    lateinit var performanceMonitor: PerformanceMonitor
        private set
    
    override fun onCreate() {
        super.onCreate()
        
        // Initialize ObjectBox for RAG vector database
        try {
            ObjectBoxStore.init(this)
            Log.i(TAG, "✅ ObjectBox initialized")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Failed to initialize ObjectBox: ${e.message}", e)
        }
        
        // Initialize Performance Monitor
        performanceMonitor = PerformanceMonitor(this)
        performanceMonitor.startMonitoring()
        Log.i(TAG, "✅ PerformanceMonitor initialized")
    }
    
    override fun onTerminate() {
        super.onTerminate()
        performanceMonitor.stopMonitoring()
        ObjectBoxStore.close()
    }
}
