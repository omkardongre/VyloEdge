package com.vyloedge.app.rag

import android.content.Context
import android.net.Uri
import android.util.Log
import com.itextpdf.text.pdf.PdfReader
import com.itextpdf.text.pdf.parser.PdfTextExtractor
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.InputStream

/**
 * Document parser for PDF, DOCX, and TXT files
 */
class DocumentParser(private val context: Context) {
    
    companion object {
        private const val TAG = "DocumentParser"
    }
    
    /**
     * Parse document from URI and extract text
     */
    fun parseDocument(uri: Uri): ParseResult {
        val fileName = getFileName(uri)
        val fileType = getFileType(fileName)
        
        return try {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return ParseResult.Error("Cannot open file")
            
            val text = when (fileType) {
                "pdf" -> parsePdf(inputStream)
                "docx" -> parseDocx(inputStream)
                "txt" -> parseTxt(inputStream)
                else -> return ParseResult.Error("Unsupported file type: $fileType")
            }
            
            inputStream.close()
            
            if (text.isBlank()) {
                ParseResult.Error("No text content found in document")
            } else {
                Log.i(TAG, "Parsed $fileName: ${text.length} characters")
                ParseResult.Success(
                    fileName = fileName,
                    fileType = fileType,
                    text = text.trim()
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse document: ${e.message}", e)
            ParseResult.Error("Failed to parse: ${e.message}")
        }
    }
    
    /**
     * Parse PDF file
     */
    private fun parsePdf(inputStream: InputStream): String {
        val pdfReader = PdfReader(inputStream)
        val textBuilder = StringBuilder()
        
        for (i in 1..pdfReader.numberOfPages) {
            val pageText = PdfTextExtractor.getTextFromPage(pdfReader, i)
            textBuilder.append(pageText).append("\n")
        }
        
        pdfReader.close()
        return textBuilder.toString()
    }
    
    /**
     * Parse DOCX file
     */
    private fun parseDocx(inputStream: InputStream): String {
        val document = XWPFDocument(inputStream)
        val textBuilder = StringBuilder()
        
        for (paragraph in document.paragraphs) {
            textBuilder.append(paragraph.text).append("\n")
        }
        
        // Also extract text from tables
        for (table in document.tables) {
            for (row in table.rows) {
                for (cell in row.tableCells) {
                    textBuilder.append(cell.text).append(" ")
                }
                textBuilder.append("\n")
            }
        }
        
        document.close()
        return textBuilder.toString()
    }
    
    /**
     * Parse plain text file
     */
    private fun parseTxt(inputStream: InputStream): String {
        return inputStream.bufferedReader().use { it.readText() }
    }
    
    /**
     * Get file name from URI
     */
    private fun getFileName(uri: Uri): String {
        var name = "unknown"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }
    
    /**
     * Get file type from file name
     */
    private fun getFileType(fileName: String): String {
        return fileName.substringAfterLast('.', "").lowercase()
    }
    
    /**
     * Parse result sealed class
     */
    sealed class ParseResult {
        data class Success(
            val fileName: String,
            val fileType: String,
            val text: String
        ) : ParseResult()
        
        data class Error(val message: String) : ParseResult()
    }
}
