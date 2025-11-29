package com.vyloedge.app.rag

import io.objectbox.annotation.Entity
import io.objectbox.annotation.HnswIndex
import io.objectbox.annotation.Id
import io.objectbox.annotation.Index

/**
 * Document entity - stores uploaded document metadata
 */
@Entity
data class Document(
    @Id var id: Long = 0,
    var fileName: String = "",
    var fileType: String = "", // pdf, docx, txt
    var addedTime: Long = System.currentTimeMillis(),
    var chunkCount: Int = 0
)

/**
 * Chunk entity - stores text chunks with embeddings for vector search
 * Uses HNSW index for fast approximate nearest neighbor search
 */
@Entity
data class Chunk(
    @Id var id: Long = 0,
    @Index var documentId: Long = 0,
    var documentName: String = "",
    var chunkText: String = "",
    var chunkIndex: Int = 0,
    // 384-dimensional embedding from MiniLM-L6-v2
    @HnswIndex(dimensions = 384) var embedding: FloatArray = floatArrayOf()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as Chunk
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}

/**
 * Retrieved context for RAG prompt
 */
data class RetrievedContext(
    val documentName: String,
    val chunkText: String,
    val similarity: Float
)

/**
 * RAG query result
 */
data class RAGResult(
    val query: String,
    val contexts: List<RetrievedContext>,
    val augmentedPrompt: String
)
