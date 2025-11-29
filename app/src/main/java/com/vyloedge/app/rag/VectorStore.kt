package com.vyloedge.app.rag

import android.util.Log
import io.objectbox.Box

/**
 * Vector store using ObjectBox with HNSW indexing
 * Provides storage and similarity search for document chunks
 */
class VectorStore {
    
    companion object {
        private const val TAG = "VectorStore"
    }
    
    private val documentBox: Box<Document> by lazy {
        ObjectBoxStore.store.boxFor(Document::class.java)
    }
    
    private val chunkBox: Box<Chunk> by lazy {
        ObjectBoxStore.store.boxFor(Chunk::class.java)
    }
    
    /**
     * Add a document with its chunks
     */
    fun addDocument(
        fileName: String,
        fileType: String,
        chunks: List<String>,
        embeddings: List<FloatArray>
    ): Long {
        // Create document
        val document = Document(
            fileName = fileName,
            fileType = fileType,
            chunkCount = chunks.size
        )
        val docId = documentBox.put(document)
        
        // Create chunks with embeddings
        chunks.forEachIndexed { index, chunkText ->
            val chunk = Chunk(
                documentId = docId,
                documentName = fileName,
                chunkText = chunkText,
                chunkIndex = index,
                embedding = embeddings.getOrNull(index) ?: FloatArray(384)
            )
            chunkBox.put(chunk)
        }
        
        Log.i(TAG, "Added document '$fileName' with ${chunks.size} chunks")
        return docId
    }
    
    /**
     * Find similar chunks using HNSW vector search across ALL documents
     */
    fun findSimilarChunks(
        queryEmbedding: FloatArray,
        topK: Int = 5
    ): List<Pair<Float, Chunk>> {
        return try {
            val totalChunks = chunkBox.count()
            Log.d(TAG, "Searching across $totalChunks chunks from ${documentBox.count()} documents")
            
            val results = chunkBox
                .query(Chunk_.embedding.nearestNeighbors(queryEmbedding, topK * 2))
                .build()
                .findWithScores()
                .map { Pair(it.score.toFloat(), it.get()) }
                .take(topK)
            
            // Log which documents the results came from
            val docNames = results.map { it.second.documentName }.distinct()
            Log.d(TAG, "Found ${results.size} results from documents: $docNames")
            
            results
        } catch (e: Exception) {
            Log.e(TAG, "Vector search failed: ${e.message}", e)
            emptyList()
        }
    }
    
    /**
     * Get all documents
     */
    fun getAllDocuments(): List<Document> {
        return documentBox.all
    }
    
    /**
     * Get document by ID
     */
    fun getDocument(docId: Long): Document? {
        return documentBox.get(docId)
    }
    
    /**
     * Get chunks for a document
     */
    fun getChunksForDocument(docId: Long): List<Chunk> {
        return chunkBox
            .query(Chunk_.documentId.equal(docId))
            .build()
            .find()
    }
    
    /**
     * Delete document and its chunks
     */
    fun deleteDocument(docId: Long) {
        // Delete chunks first
        val chunkIds = chunkBox
            .query(Chunk_.documentId.equal(docId))
            .build()
            .findIds()
            .toList()
        chunkBox.removeByIds(chunkIds)
        
        // Delete document
        documentBox.remove(docId)
        
        Log.i(TAG, "Deleted document $docId with ${chunkIds.size} chunks")
    }
    
    /**
     * Get total chunk count
     */
    fun getTotalChunkCount(): Long {
        return chunkBox.count()
    }
    
    /**
     * Get total document count
     */
    fun getDocumentCount(): Long {
        return documentBox.count()
    }
    
    /**
     * Clear all data
     */
    fun clearAll() {
        chunkBox.removeAll()
        documentBox.removeAll()
        Log.i(TAG, "Cleared all documents and chunks")
    }
}
