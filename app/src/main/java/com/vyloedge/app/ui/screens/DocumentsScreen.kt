package com.vyloedge.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vyloedge.app.rag.Document
import com.vyloedge.app.rag.RAGRetriever
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/**
 * Documents screen for RAG document management
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentsScreen(
    ragRetriever: RAGRetriever,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val processingState by ragRetriever.processingState.collectAsState()
    val isInitialized by ragRetriever.isInitialized.collectAsState()
    
    var documents by remember { mutableStateOf(ragRetriever.getDocuments()) }
    var showDeleteDialog by remember { mutableStateOf<Document?>(null) }
    val scope = rememberCoroutineScope()
    
    // File picker launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            scope.launch {
                ragRetriever.addDocument(selectedUri)
            }
        }
    }
    
    // Refresh documents list
    LaunchedEffect(processingState) {
        if (processingState is RAGRetriever.ProcessingState.Idle) {
            documents = ragRetriever.getDocuments()
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Documents") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            filePickerLauncher.launch(arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "text/plain"
                            ))
                        },
                        enabled = isInitialized && processingState is RAGRetriever.ProcessingState.Idle
                    ) {
                        Icon(Icons.Default.Add, "Add Document")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Processing indicator
            ProcessingIndicator(processingState)
            
            // Stats card
            StatsCard(ragRetriever.getStats())
            
            // Documents list
            if (documents.isEmpty()) {
                EmptyState(
                    onAddClick = {
                        filePickerLauncher.launch(arrayOf(
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "text/plain"
                        ))
                    },
                    isInitialized = isInitialized
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(documents, key = { it.id }) { document ->
                        DocumentCard(
                            document = document,
                            onDeleteClick = { showDeleteDialog = document }
                        )
                    }
                }
            }
        }
    }
    
    // Delete confirmation dialog
    showDeleteDialog?.let { document ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("Delete Document") },
            text = { Text("Delete '${document.fileName}'? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        ragRetriever.deleteDocument(document.id)
                        documents = ragRetriever.getDocuments()
                        showDeleteDialog = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ProcessingIndicator(state: RAGRetriever.ProcessingState) {
    when (state) {
        is RAGRetriever.ProcessingState.Idle -> {}
        is RAGRetriever.ProcessingState.Initializing -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Initializing embedding model...", modifier = Modifier.padding(16.dp))
        }
        is RAGRetriever.ProcessingState.Parsing -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Parsing document...", modifier = Modifier.padding(16.dp))
        }
        is RAGRetriever.ProcessingState.Chunking -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Splitting into chunks...", modifier = Modifier.padding(16.dp))
        }
        is RAGRetriever.ProcessingState.Embedding -> {
            Column(modifier = Modifier.padding(16.dp)) {
                LinearProgressIndicator(
                    progress = { state.current.toFloat() / state.total },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Embedding chunks: ${state.current}/${state.total}")
            }
        }
        is RAGRetriever.ProcessingState.Storing -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Storing in database...", modifier = Modifier.padding(16.dp))
        }
        is RAGRetriever.ProcessingState.Error -> {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = "Error: ${state.message}",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StatsCard(stats: RAGRetriever.RAGStats) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StatItem("Documents", stats.documentCount.toString())
            StatItem("Chunks", stats.chunkCount.toString())
            StatItem(
                "Status",
                if (stats.isInitialized) "Ready" else "Not Ready"
            )
        }
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmptyState(onAddClick: () -> Unit, isInitialized: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Description,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "No documents yet",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Upload PDF, DOCX, or TXT files to enable document Q&A",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onAddClick,
            enabled = isInitialized
        ) {
            Icon(Icons.Default.Add, null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Add Document")
        }
    }
}

@Composable
private fun DocumentCard(
    document: Document,
    onDeleteClick: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()) }
    
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // File type icon
            Icon(
                imageVector = when (document.fileType) {
                    "pdf" -> Icons.Default.PictureAsPdf
                    "docx" -> Icons.Default.Article
                    else -> Icons.Default.Description
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            
            Spacer(modifier = Modifier.width(16.dp))
            
            // Document info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${document.chunkCount} chunks • ${dateFormat.format(Date(document.addedTime))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // Delete button
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
