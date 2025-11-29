package com.vyloedge.app.rag

/**
 * Text chunker for splitting documents into overlapping chunks
 * Uses word-based chunking with configurable size and overlap
 */
class TextChunker(
    private val chunkSize: Int = 512,      // Target words per chunk
    private val chunkOverlap: Int = 50     // Words to overlap between chunks
) {
    
    /**
     * Split text into overlapping chunks
     */
    fun chunk(text: String): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        
        if (words.size <= chunkSize) {
            return listOf(text.trim())
        }
        
        val chunks = mutableListOf<String>()
        var startIndex = 0
        
        while (startIndex < words.size) {
            val endIndex = minOf(startIndex + chunkSize, words.size)
            val chunkWords = words.subList(startIndex, endIndex)
            chunks.add(chunkWords.joinToString(" "))
            
            // Move start index forward by (chunkSize - overlap)
            startIndex += (chunkSize - chunkOverlap)
            
            // Prevent infinite loop if overlap >= chunkSize
            if (startIndex <= 0) startIndex = endIndex
        }
        
        return chunks
    }
    
    /**
     * Split text by sentences first, then combine into chunks
     * Better for preserving semantic meaning
     */
    fun chunkBySentence(text: String): List<String> {
        // Split by sentence-ending punctuation
        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
            .filter { it.isNotBlank() }
        
        if (sentences.isEmpty()) {
            return chunk(text) // Fallback to word-based
        }
        
        val chunks = mutableListOf<String>()
        val currentChunk = StringBuilder()
        var currentWordCount = 0
        
        for (sentence in sentences) {
            val sentenceWords = sentence.split(Regex("\\s+")).size
            
            if (currentWordCount + sentenceWords > chunkSize && currentChunk.isNotEmpty()) {
                // Save current chunk
                chunks.add(currentChunk.toString().trim())
                
                // Start new chunk with overlap from previous
                val overlapText = getOverlapText(currentChunk.toString(), chunkOverlap)
                currentChunk.clear()
                currentChunk.append(overlapText)
                currentWordCount = overlapText.split(Regex("\\s+")).size
            }
            
            currentChunk.append(sentence).append(" ")
            currentWordCount += sentenceWords
        }
        
        // Add remaining text
        if (currentChunk.isNotBlank()) {
            chunks.add(currentChunk.toString().trim())
        }
        
        return chunks
    }
    
    /**
     * Get last N words for overlap
     */
    private fun getOverlapText(text: String, wordCount: Int): String {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        return if (words.size <= wordCount) {
            text
        } else {
            words.takeLast(wordCount).joinToString(" ")
        }
    }
}
