package com.vyloedge.app.rag

import android.content.Context
import io.objectbox.BoxStore

/**
 * ObjectBox database store singleton
 * Provides vector database with HNSW indexing for RAG
 */
object ObjectBoxStore {
    
    private var _store: BoxStore? = null
    
    val store: BoxStore
        get() = _store ?: throw IllegalStateException("ObjectBox not initialized. Call init() first.")
    
    /**
     * Initialize ObjectBox store
     * Must be called once at app startup (Application.onCreate)
     */
    fun init(context: Context) {
        if (_store == null) {
            _store = MyObjectBox.builder()
                .androidContext(context.applicationContext)
                .build()
        }
    }
    
    /**
     * Close the store (call on app termination if needed)
     */
    fun close() {
        _store?.close()
        _store = null
    }
    
    /**
     * Check if store is initialized
     */
    fun isInitialized(): Boolean = _store != null
}
