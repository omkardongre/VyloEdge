package com.vyloedge.app.rag

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * RAG Retriever - orchestrates the RAG pipeline
 * 
 * Pipeline:
 * 1. Document Upload → Parse → Chunk → Embed → Store
 * 2. Query → Embed → Vector Search → Retrieve Context → Augment Prompt
 */
class RAGRetriever(private val context: Context) {
    
    companion object {
        private const val TAG = "RAGRetriever"
        private const val DEFAULT_TOP_K = 3
        private const val MAX_CONTEXT_CHARS = 1500  // Limit context to avoid LLM overflow
        private const val MAX_CHUNK_CHARS = 500     // Truncate individual chunks
        
        // Patterns that indicate a real question (not just greeting)
        private val QUESTION_PATTERNS = listOf(
            "what", "how", "why", "when", "where", "who", "which",
            "explain", "describe", "tell me", "can you", "could you",
            "summarize", "summary", "about", "regarding", "details",
            "help", "show", "find", "search", "look up", "?",
            "document", "file", "content", "information"
        )
        
        // Simple greetings that should NOT trigger RAG
        private val GREETING_PATTERNS = listOf(
            "hi", "hello", "hey", "good morning", "good afternoon", 
            "good evening", "thanks", "thank you", "bye", "goodbye"
        )
    }
    
    /**
     * Check if query is a real question that should use RAG
     */
    private fun isRelevantQuery(query: String): Boolean {
        val lowerQuery = query.lowercase().trim()
        
        // Skip if it's just a greeting
        if (GREETING_PATTERNS.any { lowerQuery == it || lowerQuery.startsWith("$it ") || lowerQuery.startsWith("$it,") }) {
            if (!QUESTION_PATTERNS.any { lowerQuery.contains(it) }) {
                return false
            }
        }
        
        // Must contain question indicators or be longer than a simple greeting
        return lowerQuery.length > 10 || QUESTION_PATTERNS.any { lowerQuery.contains(it) }
    }
    
    private val documentParser = DocumentParser(context)
    private val textChunker = TextChunker(chunkSize = 200, chunkOverlap = 30)  // Smaller chunks for better retrieval
    private val embeddingModel = EmbeddingModel(context)
    private val vectorStore = VectorStore()
    
    // Processing state
    private val _processingState = MutableStateFlow<ProcessingState>(ProcessingState.Idle)
    val processingState: StateFlow<ProcessingState> = _processingState.asStateFlow()
    
    // Initialization state
    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()
    
    /**
     * Initialize the RAG system (embedding model)
     */
    suspend fun initialize(): Boolean {
        if (_isInitialized.value) return true
        
        _processingState.value = ProcessingState.Initializing
        
        val success = embeddingModel.initialize()
        _isInitialized.value = success
        _processingState.value = if (success) ProcessingState.Idle else ProcessingState.Error("Failed to initialize embedding model")
        
        return success
    }
    
    /**
     * Add document to RAG system
     */
    suspend fun addDocument(uri: Uri): AddDocumentResult = withContext(Dispatchers.IO) {
        if (!_isInitialized.value) {
            return@withContext AddDocumentResult.Error("RAG not initialized")
        }
        
        _processingState.value = ProcessingState.Parsing
        
        // Parse document
        val parseResult = documentParser.parseDocument(uri)
        if (parseResult is DocumentParser.ParseResult.Error) {
            _processingState.value = ProcessingState.Error(parseResult.message)
            return@withContext AddDocumentResult.Error(parseResult.message)
        }
        
        val parsed = parseResult as DocumentParser.ParseResult.Success
        Log.i(TAG, "Parsed ${parsed.fileName}: ${parsed.text.length} chars")
        
        _processingState.value = ProcessingState.Chunking
        
        // Chunk text
        val chunks = textChunker.chunkBySentence(parsed.text)
        Log.i(TAG, "Created ${chunks.size} chunks")
        
        if (chunks.isEmpty()) {
            _processingState.value = ProcessingState.Error("No content to index")
            return@withContext AddDocumentResult.Error("No content to index")
        }
        
        _processingState.value = ProcessingState.Embedding(0, chunks.size)
        
        // Generate embeddings
        val embeddings = mutableListOf<FloatArray>()
        chunks.forEachIndexed { index, chunk ->
            _processingState.value = ProcessingState.Embedding(index + 1, chunks.size)
            val embedding = embeddingModel.encode(chunk)
            if (embedding != null) {
                embeddings.add(embedding)
            } else {
                embeddings.add(FloatArray(EmbeddingModel.EMBEDDING_DIM))
            }
        }
        
        _processingState.value = ProcessingState.Storing
        
        // Store in vector database
        val docId = vectorStore.addDocument(
            fileName = parsed.fileName,
            fileType = parsed.fileType,
            chunks = chunks,
            embeddings = embeddings
        )
        
        _processingState.value = ProcessingState.Idle
        
        Log.i(TAG, "✅ Document added: ${parsed.fileName} (ID: $docId)")
        AddDocumentResult.Success(docId, parsed.fileName, chunks.size)
    }
    
    /**
     * Retrieve relevant context for a query
     */
    suspend fun retrieve(query: String, topK: Int = DEFAULT_TOP_K): List<RetrievedContext> = withContext(Dispatchers.IO) {
        if (!_isInitialized.value) {
            Log.w(TAG, "RAG not initialized")
            return@withContext emptyList()
        }
        
        if (vectorStore.getTotalChunkCount() == 0L) {
            Log.d(TAG, "No documents indexed")
            return@withContext emptyList()
        }
        
        // Skip RAG for simple greetings
        if (!isRelevantQuery(query)) {
            Log.d(TAG, "Skipping RAG for non-question: ${query.take(30)}...")
            return@withContext emptyList()
        }
        
        // Embed query
        val queryEmbedding = embeddingModel.encode(query)
        if (queryEmbedding == null) {
            Log.e(TAG, "Failed to embed query")
            return@withContext emptyList()
        }
        
        // Vector search
        val results = vectorStore.findSimilarChunks(queryEmbedding, topK)
        
        results.map { (score, chunk) ->
            RetrievedContext(
                documentName = chunk.documentName,
                chunkText = chunk.chunkText,
                similarity = score
            )
        }.also {
            Log.d(TAG, "Retrieved ${it.size} contexts for query: ${query.take(50)}...")
        }
    }
    
    /**
     * Build augmented prompt with RAG context
     * Limits context size to avoid LLM token overflow
     */
    suspend fun buildAugmentedPrompt(query: String, topK: Int = DEFAULT_TOP_K): RAGResult {
        val contexts = retrieve(query, topK)
        
        val augmentedPrompt = if (contexts.isNotEmpty()) {
            buildString {
                appendLine("Relevant context from documents:")
                appendLine()
                
                var totalChars = 0
                for ((index, ctx) in contexts.withIndex()) {
                    // Truncate chunk if too long
                    val truncatedText = if (ctx.chunkText.length > MAX_CHUNK_CHARS) {
                        ctx.chunkText.take(MAX_CHUNK_CHARS) + "..."
                    } else {
                        ctx.chunkText
                    }
                    
                    // Check if adding this chunk exceeds limit
                    if (totalChars + truncatedText.length > MAX_CONTEXT_CHARS) {
                        break
                    }
                    
                    appendLine("[${index + 1}] ${truncatedText}")
                    appendLine()
                    totalChars += truncatedText.length
                }
                
                appendLine("Question: $query")
                appendLine("Answer concisely based on the context above:")
            }
        } else {
            query // No RAG context, use original query
        }
        
        return RAGResult(
            query = query,
            contexts = contexts,
            augmentedPrompt = augmentedPrompt
        )
    }
    
    /**
     * Get all documents
     */
    fun getDocuments(): List<Document> = vectorStore.getAllDocuments()
    
    /**
     * Delete document
     */
    fun deleteDocument(docId: Long) = vectorStore.deleteDocument(docId)
    
    /**
     * Get stats
     */
    fun getStats(): RAGStats = RAGStats(
        documentCount = vectorStore.getDocumentCount().toInt(),
        chunkCount = vectorStore.getTotalChunkCount().toInt(),
        isInitialized = _isInitialized.value
    )
    
    /**
     * Check if embedding model files are available
     */
    fun areModelFilesAvailable(): Boolean = embeddingModel.areModelFilesAvailable()
    
    /**
     * Processing state
     */
    sealed class ProcessingState {
        object Idle : ProcessingState()
        object Initializing : ProcessingState()
        object Parsing : ProcessingState()
        object Chunking : ProcessingState()
        data class Embedding(val current: Int, val total: Int) : ProcessingState()
        object Storing : ProcessingState()
        data class Error(val message: String) : ProcessingState()
    }
    
    /**
     * Add document result
     */
    sealed class AddDocumentResult {
        data class Success(val docId: Long, val fileName: String, val chunkCount: Int) : AddDocumentResult()
        data class Error(val message: String) : AddDocumentResult()
    }
    
    /**
     * RAG stats
     */
    data class RAGStats(
        val documentCount: Int,
        val chunkCount: Int,
        val isInitialized: Boolean
    )
}
