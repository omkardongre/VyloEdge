package com.vyloedge.app

import android.app.Application
import android.util.Log
import com.vyloedge.app.rag.ObjectBoxStore

/**
 * VyloEdge Application class
 * Initializes app-wide components like ObjectBox
 */
class VyloEdgeApplication : Application() {
    
    companion object {
        private const val TAG = "VyloEdgeApp"
    }
    
    override fun onCreate() {
        super.onCreate()
        
        // Initialize ObjectBox for RAG vector database
        try {
            ObjectBoxStore.init(this)
            Log.i(TAG, "✅ ObjectBox initialized")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Failed to initialize ObjectBox: ${e.message}", e)
        }
    }
    
    override fun onTerminate() {
        super.onTerminate()
        ObjectBoxStore.close()
    }
}
