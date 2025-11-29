package com.vyloedge.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vyloedge.app.audio.AcousticSceneService
import com.vyloedge.app.audio.AudioCaptureManager
import com.vyloedge.app.audio.ClassificationService
import com.vyloedge.app.context.ContextManager
import com.vyloedge.app.context.PromptBuilder
import com.vyloedge.app.data.Message
import com.vyloedge.app.data.MessageType
import com.vyloedge.app.ml.GemmaInferenceService
import com.vyloedge.app.ml.GemmaModel
import com.vyloedge.app.sensors.ActivityRecognitionService
import com.vyloedge.app.speech.VoskSpeechService
import com.vyloedge.app.speech.VoskRecognitionState
import com.vyloedge.app.rag.RAGRetriever
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for chat interface with multimodal context-aware prompting
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {
    
    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()
    
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val _isTrackingActivity = MutableStateFlow(false)
    val isTrackingActivity: StateFlow<Boolean> = _isTrackingActivity.asStateFlow()
    
    private val _isLlmReady = MutableStateFlow(false)
    val isLlmReady: StateFlow<Boolean> = _isLlmReady.asStateFlow()
    
    private val _llmError = MutableStateFlow<String?>(null)
    val llmError: StateFlow<String?> = _llmError.asStateFlow()
    
    // Vision context
    private val _detectedObjects = MutableStateFlow<List<String>>(emptyList())
    val detectedObjects: StateFlow<List<String>> = _detectedObjects.asStateFlow()
    
    private val _isVisionActive = MutableStateFlow(false)
    val isVisionActive: StateFlow<Boolean> = _isVisionActive.asStateFlow()
    
    // Speech recognition state
    private val _isSpeechRecognizing = MutableStateFlow(false)
    val isSpeechRecognizing: StateFlow<Boolean> = _isSpeechRecognizing.asStateFlow()
    
    private val _speechPartialResult = MutableStateFlow("")
    val speechPartialResult: StateFlow<String> = _speechPartialResult.asStateFlow()
    
    private val classificationService = ClassificationService(application)
    private val activityService = ActivityRecognitionService(application)
    private val gemmaService = GemmaInferenceService(application)
    private val speechService = VoskSpeechService(application)
    
    // Acoustic scene service (shares AudioCaptureManager with classificationService)
    private val acousticAudioManager = AudioCaptureManager(application)
    private val acousticSceneService = AcousticSceneService(application, acousticAudioManager)
    
    // Vosk model loading state
    val isVoskModelLoaded: StateFlow<Boolean> = speechService.isModelLoaded
    val isVoskModelLoading: StateFlow<Boolean> = speechService.isModelLoading
    
    // Context management
    private val contextManager = ContextManager(application)
    private val promptBuilder = PromptBuilder()
    
    // RAG system
    val ragRetriever = RAGRetriever(application)
    val ragProcessingState = ragRetriever.processingState
    val isRagInitialized = ragRetriever.isInitialized
    
    // Expose current activity for UI
    val currentActivity: StateFlow<String?> = contextManager.currentContext
        .map { it.currentActivity }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
    
    // Expose current audio for UI  
    val currentAudio: StateFlow<String?> = contextManager.currentContext
        .map { it.recentSounds.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
        
    // Expose current vision for UI (Single Source of Truth)
    val currentVisionContext: StateFlow<List<String>> = contextManager.currentContext
        .map { it.visibleObjects }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    
    // Expose current acoustic scene for UI
    val currentAcousticScene: StateFlow<String?> = contextManager.currentContext
        .map { it.acousticScene }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
    
    companion object {
        private const val TAG = "ChatViewModel"
    }
    
    init {
        // Initialize services
        classificationService.initialize()
        activityService.initialize()
        
        // Start acoustic scene detection
        initializeAcousticSceneService()
        
        // Initialize RAG system
        initializeRAG()
        
        // Check if LLM model is available
        initializeLlm()
    }
    
    /**
     * Initialize RAG system
     */
    private fun initializeRAG() {
        viewModelScope.launch {
            if (ragRetriever.areModelFilesAvailable()) {
                val success = ragRetriever.initialize()
                if (success) {
                    Log.i(TAG, "📚 RAG system initialized")
                } else {
                    Log.w(TAG, "📚 RAG initialization failed")
                }
            } else {
                Log.w(TAG, "📚 RAG model files not available")
            }
        }
    }
    
    /**
     * Add document to RAG system
     */
    fun addDocument(uri: Uri) {
        viewModelScope.launch {
            val result = ragRetriever.addDocument(uri)
            when (result) {
                is RAGRetriever.AddDocumentResult.Success -> {
                    Log.i(TAG, "📚 Document added: ${result.fileName}")
                }
                is RAGRetriever.AddDocumentResult.Error -> {
                    Log.e(TAG, "📚 Failed to add document: ${result.message}")
                }
            }
        }
    }
    
    /**
     * Initialize acoustic scene service and observe state changes
     */
    private fun initializeAcousticSceneService() {
        // Start the service if we have audio permission
        if (hasAudioPermission()) {
            acousticSceneService.start()
            Log.i(TAG, "🏠 Auto-started acoustic scene detection")
        } else {
            Log.w(TAG, "🏠 Acoustic scene: waiting for audio permission")
        }
        
        // Observe acoustic scene changes and update context
        viewModelScope.launch {
            acousticSceneService.currentScene.collect { sceneState ->
                when (sceneState) {
                    is AcousticSceneService.SceneState.Detected -> {
                        contextManager.updateAcousticScene(
                            sceneState.scene,
                            sceneState.confidence
                        )
                        Log.d(TAG, "🏠 Acoustic scene updated: ${sceneState.scene}")
                    }
                    is AcousticSceneService.SceneState.Unknown -> {
                        contextManager.updateAcousticScene(null, 0f)
                    }
                    is AcousticSceneService.SceneState.Error -> {
                        Log.e(TAG, "🏠 Acoustic scene error: ${sceneState.message}")
                    }
                    else -> { /* Detecting - no update */ }
                }
            }
        }
    }
    
    /**
     * Start acoustic scene detection
     */
    fun startAcousticSceneDetection() {
        if (hasAudioPermission()) {
            acousticSceneService.start()
            Log.i(TAG, "🏠 Started acoustic scene detection")
        }
    }
    
    /**
     * Stop acoustic scene detection
     */
    fun stopAcousticSceneDetection() {
        acousticSceneService.stop()
        Log.i(TAG, "🏠 Stopped acoustic scene detection")
    }
    
    /**
     * Initialize Gemma LLM if model is available
     */
    private fun initializeLlm() {
        viewModelScope.launch {
            try {
                val selectedModel = GemmaModel.selectedModel
                val modelExists = GemmaModel.modelExists(
                    getApplication<Application>().filesDir.absolutePath,
                    selectedModel
                )
                
                if (modelExists) {
                    Log.d(TAG, "Found model: ${selectedModel.modelName}, initializing...")
                    
                    // Clear any previous messages
                    _messages.value = emptyList()
                    
                    addMessage(
                        content = "🤖 Initializing AI model...",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                    
                    gemmaService.initialize(selectedModel)
                    _isLlmReady.value = true
                    
                    // Clear initialization message and show welcome
                    _messages.value = emptyList()
                    addMessage(
                        content = "Hello! I'm VyloEdge, your on-device AI assistant. I can understand your questions and the world around you. How can I help?",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                } else {
                    Log.w(TAG, "Model not found: ${selectedModel.modelName}")
                    addMessage(
                        content = "⚠️ AI model not installed. Please download a model from settings.",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize LLM: ${e.message}", e)
                _llmError.value = e.message
                _messages.value = emptyList()
                addMessage(
                    content = "❌ Failed to load AI model: ${e.message}",
                    isUser = false,
                    type = MessageType.SYSTEM
                )
            }
        }
    }
    
    /**
     * Check if microphone permission is granted
     */
    fun hasAudioPermission(): Boolean {
        return classificationService.hasPermission()
    }
    
    /**
     * Start listening for audio events
     */
    fun startListening() {
        if (_isListening.value) return
        
        if (!hasAudioPermission()) {
            // Don't spam chat - just silently fail or log
            return
        }
        
        _isListening.value = true
        // REMOVED: Chat message spam
        
        classificationService.start { label, confidence ->
            onAudioEventDetected(label, confidence)
        }
    }
    
    /**
     * Stop listening
     */
    fun stopListening() {
        if (!_isListening.value) return
        
        _isListening.value = false
        classificationService.stop()
        // REMOVED: Chat message spam
    }
    
    /**
     * Add a new message to the chat
     */
    fun addMessage(
        content: String,
        isUser: Boolean,
        type: MessageType = MessageType.TEXT
    ) {
        val message = Message(
            content = content,
            isUser = isUser,
            type = type
        )
        
        _messages.update { currentMessages ->
            currentMessages + message
        }
    }
    
    /**
     * Send a user message
     */
    fun sendMessage(text: String) {
        if (text.isBlank()) return
        
        val trimmedText = text.trim()
        
        // Add user message
        addMessage(
            content = trimmedText,
            isUser = true
        )
        
        // Check if LLM is ready
        if (!_isLlmReady.value) {
            addMessage(
                content = "⚠️ AI model not ready. Please wait for initialization or download a model.",
                isUser = false,
                type = MessageType.SYSTEM
            )
            return
        }
        
        // Generate response with LLM
        viewModelScope.launch {
            try {
                _isLoading.value = true
                
                // Build prompt (simple for now, will enhance in Phase 3)
                val prompt = buildPrompt(trimmedText)
                
                // Create empty assistant message for streaming
                val assistantMessage = Message(
                    content = "",
                    isUser = false
                )
                
                // Add to messages and get its index
                _messages.update { it + assistantMessage }
                val messageIndex = _messages.value.size - 1
                
                // Variable to accumulate the full response
                var fullResponse = ""
                
                // Generate response with streaming
                gemmaService.generateResponseStreaming(prompt) { partialResponse ->
                    // Accumulate the response
                    fullResponse += partialResponse
                    
                    // Update the message at the specific index
                    viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        _messages.update { messages ->
                            messages.toMutableList().apply {
                                if (size > messageIndex) {
                                    this[messageIndex] = this[messageIndex].copy(
                                        content = fullResponse
                                    )
                                }
                            }
                        }
                    }
                }
                
                Log.d(TAG, "Response generated successfully")
                
            } catch (e: Exception) {
                Log.e(TAG, "Error generating response: ${e.message}", e)
                addMessage(
                    content = "❌ Error: ${e.message}",
                    isUser = false,
                    type = MessageType.SYSTEM
                )
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Build prompt with context (audio, vision, activity, RAG)
     */
    private suspend fun buildPrompt(userMessage: String): String {
        // Update time context
        contextManager.updateTimeOfDay()
        
        // Get current aggregated context
        val context = contextManager.getCurrentContext()
        
        // Detect if this is a "point and ask" query
        val isPointingQuery = _isVisionActive.value && 
            promptBuilder.isPointingQuestion(userMessage) &&
            context.visibleObjects.isNotEmpty()
        
        // Check for RAG context if documents are indexed
        val ragResult = if (ragRetriever.getStats().chunkCount > 0) {
            ragRetriever.buildAugmentedPrompt(userMessage, topK = 3)
        } else null
        
        return when {
            isPointingQuery -> {
                promptBuilder.buildPointAndAskPrompt(userMessage, context.visibleObjects)
            }
            ragResult != null && ragResult.contexts.isNotEmpty() -> {
                // Use RAG-augmented prompt with sensor context
                buildRAGPromptWithContext(ragResult, context)
            }
            hasContext(context) -> {
                promptBuilder.buildContextualPrompt(userMessage, context)
            }
            else -> {
                promptBuilder.buildSimplePrompt(userMessage)
            }
        }
    }
    
    /**
     * Build RAG prompt with sensor context
     */
    private fun buildRAGPromptWithContext(
        ragResult: com.vyloedge.app.rag.RAGResult,
        context: com.vyloedge.app.context.UserContext
    ): String {
        val contextSection = promptBuilder.buildContextSection(context)
        
        return buildString {
            if (contextSection.isNotEmpty()) {
                appendLine("Current situation:")
                appendLine(contextSection)
                appendLine()
            }
            append(ragResult.augmentedPrompt)
        }
    }
    
    private fun hasContext(context: com.vyloedge.app.context.UserContext): Boolean {
        return context.currentActivity != null ||
               context.recentSounds.isNotEmpty() ||
               context.visibleObjects.isNotEmpty() ||
               context.timeOfDay.isNotEmpty()
    }
    
    /**
     * Update detected objects from vision pipeline
     */
    fun updateDetectedObjects(objects: List<String>) {
        _detectedObjects.value = objects
        contextManager.updateVisibleObjects(objects)
    }
    
    /**
     * Toggle vision detection
     */
    fun setVisionActive(active: Boolean) {
        _isVisionActive.value = active
    }
    
    /**
     * Handle audio event detection
     */
    private fun onAudioEventDetected(eventName: String, confidence: Float) {
        // Update context manager (no chat spam)
        val recentSounds = listOf(eventName)
        contextManager.updateSounds(recentSounds)
    }
    
    /**
     * Start activity recognition
     */
    fun startActivityTracking() {
        if (_isTrackingActivity.value) return
        
        _isTrackingActivity.value = true
        // No chat message - status shown in Context Bar
        
        activityService.start { activity, confidence ->
            onActivityDetected(activity, confidence)
        }
    }
    
    /**
     * Stop activity recognition
     */
    fun stopActivityTracking() {
        if (!_isTrackingActivity.value) return
        
        _isTrackingActivity.value = false
        activityService.stop()
        contextManager.updateActivity(null)
        // No chat message - status shown in Context Bar
    }
    
    /**
     * Handle activity detection
     */
    private fun onActivityDetected(activity: String, confidence: Float) {
        contextManager.updateActivity(activity)
        // No chat message - shown in Context Status Bar only
    }
    
    /**
     * Clear vision context (like stopActivityTracking)
     */
    fun clearVisionContext() {
        _detectedObjects.value = emptyList()
        _isVisionActive.value = false
        contextManager.updateVisibleObjects(emptyList())
    }
    
    /**
     * Clear audio context (like stopActivityTracking)
     */
    fun clearAudioContext() {
        contextManager.updateSounds(emptyList())
    }
    
    /**
     * Clear all messages
     */
    fun clearMessages() {
        _messages.value = emptyList()
    }
    
    /**
     * Retry LLM initialization
     */
    fun retryLlmInit() {
        initializeLlm()
    }
    
    // ==================== Speech Recognition (Vosk) ====================
    
    /**
     * Initialize Vosk speech model. Call this at app startup.
     */
    fun initializeVoskModel() {
        speechService.initializeModel(
            onComplete = {
                Log.i(TAG, "Vosk model ready for speech recognition")
            },
            onError = { error ->
                Log.e(TAG, "Vosk model failed: $error")
            }
        )
    }
    
    /**
     * Check if speech recognition is ready
     */
    fun isSpeechRecognitionReady(): Boolean {
        return speechService.isReady()
    }
    
    // Track if audio was listening before speech recognition started
    private var wasAudioListening = false
    
    /**
     * Start speech recognition (Vosk offline)
     * @param onResult Callback with transcribed text
     */
    fun startSpeechRecognition(onResult: (String) -> Unit) {
        if (_isSpeechRecognizing.value) {
            Log.w(TAG, "Speech recognition already active")
            return
        }
        
        // Check if Vosk model is loaded
        if (!speechService.isReady()) {
            Log.e(TAG, "Vosk model not ready")
            // Try to initialize if not already loading
            if (!speechService.isModelLoading.value) {
                initializeVoskModel()
            }
            return
        }
        
        // IMPORTANT: Stop Edge Impulse audio capture to free the microphone
        // Vosk and AudioRecord cannot use mic simultaneously
        wasAudioListening = _isListening.value
        if (wasAudioListening) {
            Log.i(TAG, "Pausing audio classification for speech recognition")
            stopListening()
        }
        
        _isSpeechRecognizing.value = true
        _speechPartialResult.value = ""
        
        // Collect partial results from Vosk service
        viewModelScope.launch {
            speechService.partialResult.collect { partial ->
                if (partial.isNotBlank()) {
                    Log.d(TAG, "ViewModel received partial: $partial")
                    _speechPartialResult.value = partial
                }
            }
        }
        
        // Start Vosk listening
        speechService.startListening(
            onResult = { text ->
                Log.d(TAG, "Vosk result: $text")
                _isSpeechRecognizing.value = false
                _speechPartialResult.value = ""
                
                // Resume audio classification if it was running before
                if (wasAudioListening) {
                    Log.i(TAG, "Resuming audio classification")
                    startListening()
                }
                
                if (text.isNotBlank()) {
                    onResult(text)
                }
            },
            onError = { error ->
                Log.e(TAG, "Vosk error: $error")
                _isSpeechRecognizing.value = false
                _speechPartialResult.value = ""
                
                // Resume audio classification if it was running before
                if (wasAudioListening) {
                    Log.i(TAG, "Resuming audio classification after error")
                    startListening()
                }
            }
        )
    }
    
    /**
     * Stop speech recognition
     */
    fun stopSpeechRecognition() {
        speechService.stopListening()
        _isSpeechRecognizing.value = false
        
        // Resume audio classification if it was running before
        if (wasAudioListening) {
            Log.i(TAG, "Resuming audio classification after stop")
            startListening()
            wasAudioListening = false
        }
    }
    
    /**
     * Cancel speech recognition
     */
    fun cancelSpeechRecognition() {
        speechService.cancel()
        _isSpeechRecognizing.value = false
        _speechPartialResult.value = ""
        
        // Resume audio classification if it was running before
        if (wasAudioListening) {
            Log.i(TAG, "Resuming audio classification after cancel")
            startListening()
            wasAudioListening = false
        }
    }
    
    /**
     * Cancel ongoing LLM generation
     */
    fun cancelGeneration() {
        if (gemmaService.isCurrentlyGenerating()) {
            gemmaService.cancelGeneration()
            _isLoading.value = false
            Log.d(TAG, "LLM generation cancelled")
        }
    }
    
    override fun onCleared() {
        super.onCleared()
        // Cancel any ongoing generation
        gemmaService.cancelGeneration()
        classificationService.release()
        activityService.release()
        acousticSceneService.destroy()
        acousticAudioManager.release()
        gemmaService.close()
        speechService.release()
    }
}
