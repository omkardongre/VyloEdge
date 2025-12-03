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
import com.vyloedge.app.speech.VoiceCommandHandler
import com.vyloedge.app.rag.RAGRetriever
import com.vyloedge.app.functions.FunctionCallParser
import com.vyloedge.app.functions.FunctionExecutor
import com.vyloedge.app.functions.FunctionResult
import com.vyloedge.app.functions.LLMResponse
import com.vyloedge.app.sensors.GestureRecognitionService
import com.vyloedge.app.gesture.GestureActionMapper
import com.vyloedge.app.tts.TextToSpeechService
import com.vyloedge.app.intelligence.ContextFusionEngine
import com.vyloedge.app.intelligence.FusedContext
import com.vyloedge.app.intelligence.ProactiveAssistant
import com.vyloedge.app.intelligence.ProactiveSuggestion
import com.vyloedge.app.safety.EmergencyDetectionService
import com.vyloedge.app.safety.EmergencyState
import com.vyloedge.app.accessibility.VisualAccessibilityService
import com.vyloedge.app.accessibility.AccessibilityMode
import com.vyloedge.app.accessibility.DetectedObject
import com.vyloedge.app.accessibility.HearingAccessibilityService
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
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
    
    // Function calling system
    private val functionCallParser = FunctionCallParser()
    private val functionExecutor = FunctionExecutor(application)
    
    // Gesture recognition system
    private val gestureService = GestureRecognitionService(application)
    private val gestureActionMapper = GestureActionMapper()
    
    private val _isGestureActive = MutableStateFlow(false)
    val isGestureActive: StateFlow<Boolean> = _isGestureActive.asStateFlow()
    
    private val _lastGesture = MutableStateFlow<String?>(null)
    val lastGesture: StateFlow<String?> = _lastGesture.asStateFlow()
    
    // Text-to-Speech service
    private val ttsService = TextToSpeechService(application)
    val isTtsEnabled: StateFlow<Boolean> = ttsService.isEnabled
    val isTtsSpeaking: StateFlow<Boolean> = ttsService.isSpeaking
    
    // Proactive AI Assistant (contextual intelligence)
    private val proactiveAssistant = ProactiveAssistant(application)
    val currentSuggestion: StateFlow<ProactiveSuggestion?> = proactiveAssistant.currentSuggestion
    
    // Context Fusion Engine (combines all Edge Impulse models)
    private val contextFusionEngine = ContextFusionEngine(contextManager, proactiveAssistant)
    val fusedContext: StateFlow<FusedContext?> = contextFusionEngine.fusedContext
    
    // Voice Command Handler (wake word + commands)
    private val voiceCommandHandler = VoiceCommandHandler(
        contextManager, contextFusionEngine, gemmaService, ttsService
    )
    val isVoiceCommandActive: StateFlow<Boolean> = voiceCommandHandler.isActive
    val voiceCommandResponse: StateFlow<String?> = voiceCommandHandler.lastResponse
    
    // Emergency Detection Service (fall + distress)
    private val emergencyService = EmergencyDetectionService(application)
    val emergencyState: StateFlow<EmergencyState> = emergencyService.emergencyState
    val emergencyCountdown: StateFlow<Int> = emergencyService.countdownSeconds
    
    // Visual Accessibility Service
    private val visualAccessibility = VisualAccessibilityService(application, ttsService)
    val isVisualAccessibilityEnabled: StateFlow<Boolean> = visualAccessibility.isEnabled
    val accessibilityMode: StateFlow<AccessibilityMode> = visualAccessibility.currentMode
    
    // Hearing Accessibility Service
    private val hearingAccessibility = HearingAccessibilityService(application)
    val isHearingAccessibilityEnabled: StateFlow<Boolean> = hearingAccessibility.isEnabled
    val currentSoundAlert = hearingAccessibility.currentSound
    
    // Stress Detection Service (rPPG-based)
    private val stressDetectionService = com.vyloedge.app.health.StressDetectionService(application)
    private val stressAnalyzerListener = object : com.vyloedge.app.health.StressDetectionService.StressDetectionListener {
        override fun onStressResult(result: com.vyloedge.app.health.StressAnalyzer.StressResult) {
            viewModelScope.launch {
                _stressLevel.value = result.stressLevel.name.lowercase()
                _stressScore.value = result.stressScore
                _fatigueLevel.value = result.fatigueLevel.name.lowercase()
                _stressMessage.value = result.message
                _isStressCalibrating.value = false
                
                // Update ContextManager for voice commands
                contextManager.updateStressLevel(
                    stressLevel = result.stressLevel.name.lowercase(),
                    stressScore = result.stressScore,
                    fatigueLevel = result.fatigueLevel.name.lowercase(),
                    alertMessage = if (result.shouldAlert) result.message else null
                )
                
                Log.d(TAG, "💓 Stress updated: ${result.stressLevel} (${result.stressScore})")
            }
        }
        
        override fun onCalibrationProgress(progress: Float) {
            viewModelScope.launch {
                _stressCalibrationProgress.value = progress
                _isStressCalibrating.value = progress < 1.0f
            }
        }
        
        override fun onError(message: String) {
            Log.e(TAG, "💓 Stress detection error: $message")
        }
    }
    
    // Stress detection states
    private val _isStressDetectionActive = MutableStateFlow(false)
    val isStressDetectionActive: StateFlow<Boolean> = _isStressDetectionActive.asStateFlow()
    
    private val _stressLevel = MutableStateFlow<String?>(null)
    val stressLevel: StateFlow<String?> = _stressLevel.asStateFlow()
    
    private val _stressScore = MutableStateFlow(0)
    val stressScore: StateFlow<Int> = _stressScore.asStateFlow()
    
    private val _fatigueLevel = MutableStateFlow<String?>(null)
    val fatigueLevel: StateFlow<String?> = _fatigueLevel.asStateFlow()
    
    private val _stressMessage = MutableStateFlow("")
    val stressMessage: StateFlow<String> = _stressMessage.asStateFlow()
    
    private val _isStressCalibrating = MutableStateFlow(true)
    val isStressCalibrating: StateFlow<Boolean> = _isStressCalibrating.asStateFlow()
    
    private val _stressCalibrationProgress = MutableStateFlow(0f)
    val stressCalibrationProgress: StateFlow<Float> = _stressCalibrationProgress.asStateFlow()
    
    // Fall Detection Service
    private val fallDetectionService = com.vyloedge.app.safety.FallDetectionService(application)
    val isFallDetectionActive: StateFlow<Boolean> = fallDetectionService.isRunning
    val fallState: StateFlow<com.vyloedge.app.safety.FallState> = fallDetectionService.currentState
    val fallDetected: StateFlow<com.vyloedge.app.safety.FallEvent?> = fallDetectionService.fallDetected
    
    // Fall detection countdown
    private val _fallCountdown = MutableStateFlow(30)
    val fallCountdown: StateFlow<Int> = _fallCountdown.asStateFlow()
    
    private var fallCountdownJob: kotlinx.coroutines.Job? = null
    
    // Generation cancellation and tracking
    private var currentGenerationJob: kotlinx.coroutines.Job? = null
    @Volatile
    private var currentGenerationId: Long = 0  // Unique ID for each generation
    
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
        
        // Start context fusion engine
        contextFusionEngine.start()
        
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
        
        // Auto-enable hearing accessibility and emergency detection when audio starts
        if (!hearingAccessibility.isEnabled.value) {
            hearingAccessibility.setEnabled(true)
            Log.i(TAG, "Auto-enabled hearing accessibility with audio")
        }
        if (!emergencyService.isEnabled.value) {
            emergencyService.setEnabled(true)
            Log.i(TAG, "Auto-enabled emergency detection with audio")
        }
        
        classificationService.start(
            onResult = { label, confidence ->
                onAudioEventDetected(label, confidence)
            },
            onClear = {
                // Clear stale sound from context when no detection for a while
                contextManager.clearSounds()
                Log.d(TAG, "Cleared stale audio from context")
            }
        )
    }
    
    /**
     * Stop listening
     */
    fun stopListening() {
        if (!_isListening.value) return
        
        _isListening.value = false
        classificationService.stop()
        contextManager.clearSounds()  // Clear sounds when stopping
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
        
        // Cancel any existing generation
        currentGenerationJob?.cancel()
        
        // Generate response with LLM
        currentGenerationJob = viewModelScope.launch {
            generateResponseWithRetry(trimmedText)
        }
    }
    
    /**
     * Cancel ongoing generation immediately
     * Removes partial response and ensures next message starts fresh
     */
    fun cancelGeneration() {
        Log.d(TAG, "Cancel generation requested, generationId=$currentGenerationId")
        
        // Increment generation ID to invalidate any pending callbacks from old generation
        currentGenerationId++
        
        // Cancel at service level first (stops token generation and marks for session reset)
        gemmaService.cancelGeneration()
        
        // Cancel the coroutine job
        currentGenerationJob?.cancel()
        currentGenerationJob = null
        
        _isLoading.value = false
        
        // Remove the last assistant message (partial response) - keep user messages
        _messages.update { messages ->
            if (messages.isNotEmpty() && !messages.last().isUser) {
                // Remove the last assistant message (the partial/cancelled one)
                messages.dropLast(1)
            } else {
                messages
            }
        }
        
        Log.d(TAG, "Generation cancelled - partial response removed, generationId now=$currentGenerationId")
    }
    
    /**
     * Generate response with automatic retry on empty response
     */
    private suspend fun generateResponseWithRetry(userMessage: String, retryCount: Int = 0) {
        val maxRetries = 1
        var messageIndex = -1
        
        // Capture generation ID at start - if it changes, this generation is cancelled
        val myGenerationId = ++currentGenerationId
        Log.d(TAG, "Starting generation $myGenerationId for: $userMessage")
        
        try {
            _isLoading.value = true
            
            // Check if this looks like a function call request
            val isFunctionIntent = functionCallParser.isFunctionCallIntent(userMessage)
            
            // Build prompt with function calling instruction if needed
            val prompt = if (isFunctionIntent) {
                buildFunctionCallingPrompt(userMessage)
            } else {
                buildPrompt(userMessage)
            }
            
            // Create assistant message for streaming
            // For function calls, show "Processing..." instead of empty
            val assistantMessage = Message(
                content = if (isFunctionIntent) "⏳ Processing..." else "",
                isUser = false
            )
            
            // Add to messages and get its index
            _messages.update { it + assistantMessage }
            messageIndex = _messages.value.size - 1
            
            // Variable to accumulate the full response
            var fullResponse = ""
            
            // Generate response with streaming
            gemmaService.generateResponseStreaming(prompt) { partialResponse ->
                // CRITICAL: Check if this generation is still valid
                // If generation ID changed, this callback is from a cancelled generation
                if (myGenerationId != currentGenerationId) {
                    Log.d(TAG, "Ignoring callback from cancelled generation $myGenerationId (current=$currentGenerationId)")
                    return@generateResponseStreaming
                }
                
                // Accumulate the response
                fullResponse += partialResponse
                
                // Only show streaming for non-function calls
                // For function calls, we'll show the result after execution
                if (!isFunctionIntent) {
                    viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        // Double-check generation ID on main thread
                        if (myGenerationId != currentGenerationId) return@launch
                        
                        _messages.update { messages ->
                            messages.toMutableList().apply {
                                if (size > messageIndex && messageIndex >= 0) {
                                    this[messageIndex] = this[messageIndex].copy(
                                        content = fullResponse
                                    )
                                }
                            }
                        }
                    }
                }
            }
            
            Log.d(TAG, "Response generated, length: ${fullResponse.length}, retry: $retryCount, genId: $myGenerationId")
            
            // Check if this generation was cancelled while streaming
            if (myGenerationId != currentGenerationId) {
                Log.d(TAG, "Generation $myGenerationId was cancelled, ignoring result")
                return
            }
            
            // Clean up any accidental JSON in non-function responses
            if (!isFunctionIntent && fullResponse.contains("\"function\"")) {
                Log.w(TAG, "JSON detected in non-function response, cleaning up")
                val cleanedResponse = cleanJsonFromResponse(fullResponse)
                if (cleanedResponse.isNotBlank()) {
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        _messages.update { messages ->
                            messages.toMutableList().apply {
                                if (size > messageIndex && messageIndex >= 0) {
                                    this[messageIndex] = this[messageIndex].copy(content = cleanedResponse)
                                }
                            }
                        }
                    }
                }
            }
            
            // Handle empty response - retry automatically
            if (fullResponse.isBlank()) {
                Log.w(TAG, "Empty response received (retry $retryCount)")
                
                // Remove empty message
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    _messages.update { messages ->
                        messages.toMutableList().apply {
                            if (messageIndex >= 0 && size > messageIndex) {
                                removeAt(messageIndex)
                            }
                        }
                    }
                }
                
                // Retry if we haven't exceeded max retries
                if (retryCount < maxRetries) {
                    Log.d(TAG, "Retrying generation...")
                    // Small delay before retry
                    delay(100)
                    generateResponseWithRetry(userMessage, retryCount + 1)
                    return
                } else {
                    // Show error message after max retries
                    addMessage(
                        content = "I couldn't generate a response. Please try again.",
                        isUser = false,
                        type = MessageType.SYSTEM
                    )
                }
                return
            }
            
            // Check if response contains a function call
            if (isFunctionIntent) {
                handlePotentialFunctionCall(fullResponse, messageIndex)
            } else {
                // Speak the response if TTS is enabled
                speakResponse(fullResponse)
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error generating response: ${e.message}", e)
            // Remove empty message on error
            if (messageIndex >= 0) {
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    _messages.update { messages ->
                        messages.toMutableList().apply {
                            if (size > messageIndex && this[messageIndex].content.isBlank()) {
                                removeAt(messageIndex)
                            }
                        }
                    }
                }
            }
            
            // Retry on error if we haven't exceeded max retries
            if (retryCount < maxRetries) {
                Log.d(TAG, "Retrying after error...")
                kotlinx.coroutines.delay(100)
                generateResponseWithRetry(userMessage, retryCount + 1)
            }
        } finally {
            _isLoading.value = false
        }
    }
    
    /**
     * Build prompt with function calling instructions
     */
    private suspend fun buildFunctionCallingPrompt(userMessage: String): String {
        val basePrompt = buildPrompt(userMessage)
        return """
${functionCallParser.buildFunctionCallingInstruction()}

User request: $userMessage

$basePrompt
""".trimIndent()
    }
    
    /**
     * Handle potential function call in LLM response
     */
    private fun handlePotentialFunctionCall(response: String, messageIndex: Int) {
        val parsed = functionCallParser.parse(response)
        
        when (parsed) {
            is LLMResponse.FunctionCallResponse -> {
                Log.d(TAG, "Executing function: ${parsed.functionCall.functionName}")
                val result = functionExecutor.execute(parsed.functionCall)
                
                // Build clean user-friendly message (hide JSON)
                val resultMessage = when (result) {
                    is FunctionResult.Success -> "✅ ${result.message}"
                    is FunctionResult.Error -> "❌ ${result.message}"
                    is FunctionResult.PermissionRequired -> "⚠️ Permission required: ${result.message}"
                    is FunctionResult.Confirmation -> "🔄 ${result.message}"
                }
                
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    _messages.update { messages ->
                        messages.toMutableList().apply {
                            if (size > messageIndex) {
                                // Replace JSON with clean result message
                                this[messageIndex] = this[messageIndex].copy(
                                    content = resultMessage
                                )
                            }
                        }
                    }
                }
                
                // Reset session after function call to clear function-calling context
                // This prevents the LLM from outputting JSON for subsequent normal messages
                viewModelScope.launch {
                    try {
                        gemmaService.resetSession()
                        Log.d(TAG, "Session reset after function call")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to reset session: ${e.message}")
                    }
                }
            }
            is LLMResponse.TextResponse -> {
                // Normal text response, no action needed
                Log.d(TAG, "Text response, no function call detected")
            }
            is LLMResponse.Error -> {
                Log.e(TAG, "Function call parse error: ${parsed.message}")
            }
        }
    }
    
    /**
     * Clean JSON from response that was accidentally generated for non-function messages
     */
    private fun cleanJsonFromResponse(response: String): String {
        // Try to extract any text before or after the JSON
        val beforeJson = response.substringBefore("{").trim()
        val afterJson = response.substringAfterLast("}").trim()
        
        return when {
            beforeJson.isNotBlank() -> beforeJson
            afterJson.isNotBlank() -> afterJson
            else -> "Hello! How can I help you?" // Fallback for pure JSON responses
        }
    }
    
    /**
     * Build prompt with context (audio, vision, activity, RAG)
     * ALWAYS includes available context for multimodal awareness
     */
    private suspend fun buildPrompt(userMessage: String): String {
        // Update time context
        contextManager.updateTimeOfDay()
        
        // Get current aggregated context
        val context = contextManager.getCurrentContext()
        
        // Log context for debugging
        Log.d(TAG, "Building prompt with context: " +
            "activity=${context.currentActivity}, " +
            "sounds=${context.recentSounds}, " +
            "objects=${context.visibleObjects}, " +
            "acoustic=${context.acousticScene}, " +
            "time=${context.timeOfDay}")
        
        // Detect if this is a "point and ask" query
        val isPointingQuery = _isVisionActive.value && 
            promptBuilder.isPointingQuestion(userMessage) &&
            context.visibleObjects.isNotEmpty()
        
        // Check for RAG context if documents are indexed
        val ragResult = if (ragRetriever.getStats().chunkCount > 0) {
            ragRetriever.buildAugmentedPrompt(userMessage, topK = 3)
        } else null
        
        val prompt = when {
            isPointingQuery -> {
                Log.d(TAG, "Using point-and-ask prompt")
                promptBuilder.buildPointAndAskPrompt(userMessage, context.visibleObjects)
            }
            ragResult != null && ragResult.contexts.isNotEmpty() -> {
                Log.d(TAG, "Using RAG prompt with context")
                buildRAGPromptWithContext(ragResult, context)
            }
            hasContext(context) -> {
                Log.d(TAG, "Using contextual prompt")
                promptBuilder.buildContextualPrompt(userMessage, context)
            }
            else -> {
                Log.d(TAG, "Using simple prompt (no context available)")
                promptBuilder.buildSimplePrompt(userMessage)
            }
        }
        
        Log.d(TAG, "Final prompt length: ${prompt.length}")
        return prompt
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
        val hasActivity = context.currentActivity != null && context.currentActivity!!.isNotBlank()
        val hasSounds = context.recentSounds.isNotEmpty() && context.recentSounds.any { it.isNotBlank() }
        val hasObjects = context.visibleObjects.isNotEmpty() && context.visibleObjects.any { it.isNotBlank() }
        val hasAcoustic = context.acousticScene != null && context.acousticScene!!.isNotBlank()
        val hasTime = context.timeOfDay.isNotEmpty()
        
        val result = hasActivity || hasSounds || hasObjects || hasAcoustic || hasTime
        Log.d(TAG, "hasContext: activity=$hasActivity, sounds=$hasSounds, objects=$hasObjects, acoustic=$hasAcoustic, time=$hasTime -> $result")
        return result
    }
    
    /**
     * Update detected objects from vision pipeline
     */
    fun updateDetectedObjects(objects: List<String>) {
        if (objects != _detectedObjects.value) {
            Log.d(TAG, "Updating detected objects: $objects")
            _detectedObjects.value = objects
            contextManager.updateVisibleObjects(objects)
        }
    }
    
    /**
     * Toggle vision detection
     */
    fun setVisionActive(active: Boolean) {
        Log.d(TAG, "Vision active set to: $active")
        _isVisionActive.value = active
    }
    
    /**
     * Handle audio event detection
     */
    private fun onAudioEventDetected(eventName: String, confidence: Float) {
        // Update context manager (no chat spam)
        val recentSounds = listOf(eventName)
        contextManager.updateSounds(recentSounds)
        
        // Feed to emergency detection (distress sounds)
        emergencyService.processAudioClassification(eventName, confidence)
        
        // Feed to hearing accessibility (sound alerts)
        hearingAccessibility.processAudioClassification(eventName, confidence)
        
        // Update proactive context
        updateProactiveContext()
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
        
        // Update proactive context
        updateProactiveContext()
    }
    
    // ==================== Fall Detection Functions ====================
    
    /**
     * Start fall detection monitoring
     * Detects falls using accelerometer and shows alert with countdown
     */
    fun startFallDetection() {
        fallDetectionService.start(
            onFall = { event ->
                viewModelScope.launch {
                    Log.w(TAG, "⚠️ Fall detected! Impact: ${event.impactMagnitude}g")
                    // Start countdown
                    startFallCountdown()
                    // Vibrate alert
                    vibrateAlert()
                    // TTS alert
                    if (ttsService.isEnabled.value) {
                        ttsService.speak("Fall detected. Are you okay? Tap I'm OK to cancel emergency call.")
                    }
                }
            },
            onEmergency = {
                viewModelScope.launch {
                    Log.e(TAG, "🚨 EMERGENCY - No response after fall!")
                    if (ttsService.isEnabled.value) {
                        ttsService.speak("Emergency! Calling for help now.")
                    }
                    // Trigger emergency service
                    emergencyService.triggerManualEmergency()
                }
            }
        )
        Log.i(TAG, "🛡️ Fall detection started")
    }
    
    /**
     * Stop fall detection
     */
    fun stopFallDetection() {
        fallDetectionService.stop()
        cancelFallCountdown()
        Log.i(TAG, "🛡️ Fall detection stopped")
    }
    
    /**
     * User acknowledges they are OK after fall
     */
    fun acknowledgeFallOk() {
        fallDetectionService.acknowledgeOk()
        cancelFallCountdown()
        if (ttsService.isEnabled.value) {
            ttsService.speak("Good. Emergency cancelled.")
        }
        Log.i(TAG, "✅ User acknowledged OK after fall")
    }
    
    /**
     * Start countdown after fall detection
     */
    private fun startFallCountdown() {
        cancelFallCountdown()
        _fallCountdown.value = 30
        
        fallCountdownJob = viewModelScope.launch {
            while (_fallCountdown.value > 0 && fallDetectionService.currentState.value == com.vyloedge.app.safety.FallState.FALL_DETECTED) {
                delay(1000)
                _fallCountdown.value = _fallCountdown.value - 1
                
                // Announce every 10 seconds
                if (_fallCountdown.value % 10 == 0 && _fallCountdown.value > 0) {
                    if (ttsService.isEnabled.value) {
                        ttsService.speak("${_fallCountdown.value} seconds until emergency call.")
                    }
                }
            }
        }
    }
    
    /**
     * Cancel fall countdown
     */
    private fun cancelFallCountdown() {
        fallCountdownJob?.cancel()
        fallCountdownJob = null
        _fallCountdown.value = 30
    }
    
    /**
     * Vibrate for fall alert
     */
    private fun vibrateAlert() {
        try {
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val vibratorManager = getApplication<Application>().getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getApplication<Application>().getSystemService(android.content.Context.VIBRATOR_SERVICE) as android.os.Vibrator
            }
            
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                vibrator.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500), -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0, 500, 200, 500), -1)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration failed: ${e.message}")
        }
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
                
                // IMPORTANT: Stop speech recognition after receiving result
                // This ensures mic is released and UI state is correct
                speechService.stopListening()
                _isSpeechRecognizing.value = false
                _speechPartialResult.value = ""
                
                // Resume audio classification if it was running before
                if (wasAudioListening) {
                    Log.i(TAG, "Resuming audio classification")
                    startListening()
                    wasAudioListening = false
                }
                
                if (text.isNotBlank()) {
                    // Check for voice commands first (wake word + commands)
                    viewModelScope.launch {
                        val handled = voiceCommandHandler.processInput(text)
                        if (!handled) {
                            // Not a voice command, pass to chat
                            onResult(text)
                        }
                    }
                }
            },
            onError = { error ->
                Log.e(TAG, "Vosk error: $error")
                
                // Stop on error as well
                speechService.stopListening()
                _isSpeechRecognizing.value = false
                _speechPartialResult.value = ""
                
                // Resume audio classification if it was running before
                if (wasAudioListening) {
                    Log.i(TAG, "Resuming audio classification after error")
                    startListening()
                    wasAudioListening = false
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
    
    // ==================== Gesture Recognition ====================
    
    /**
     * Start gesture recognition
     * Detects gestures like wave, shake, tap, swipe and maps them to actions
     */
    fun startGestureRecognition() {
        if (_isGestureActive.value) {
            Log.w(TAG, "Gesture recognition already active")
            return
        }
        
        Log.i(TAG, "Starting gesture recognition")
        _isGestureActive.value = true
        
        gestureService.start { gesture, confidence ->
            onGestureDetected(gesture, confidence)
        }
    }
    
    /**
     * Stop gesture recognition
     */
    fun stopGestureRecognition() {
        Log.i(TAG, "Stopping gesture recognition")
        _isGestureActive.value = false
        _lastGesture.value = null
        gestureService.stop()
    }
    
    /**
     * Handle detected gesture and execute mapped action
     */
    private fun onGestureDetected(gesture: String, confidence: Float) {
        Log.d(TAG, "Gesture detected: $gesture (${(confidence * 100).toInt()}%)")
        _lastGesture.value = gesture
        
        // Map gesture to action
        val actionResult = gestureActionMapper.mapGestureToAction(gesture, confidence)
        
        // Execute action based on gesture
        when (actionResult.action) {
            GestureActionMapper.GestureAction.ACTIVATE_ASSISTANT -> {
                // Start speech recognition (wave gesture)
                Log.i(TAG, "🖐️ Wave gesture - Activating assistant")
                if (isSpeechRecognitionReady() && !_isSpeechRecognizing.value) {
                    startSpeechRecognition { transcribedText ->
                        if (transcribedText.isNotBlank()) {
                            sendMessage(transcribedText)
                        }
                    }
                }
                showGestureNotification(actionResult.message)
            }
            
            GestureActionMapper.GestureAction.CANCEL_OPERATION -> {
                // Cancel current operation (shake gesture)
                Log.i(TAG, "🛑 Shake gesture - Cancelling operation")
                if (_isLoading.value) {
                    cancelGeneration()
                } else if (_isSpeechRecognizing.value) {
                    cancelSpeechRecognition()
                }
                showGestureNotification(actionResult.message)
            }
            
            GestureActionMapper.GestureAction.CONFIRM_ACTION -> {
                // Confirm action (tap gesture)
                Log.i(TAG, "Tap gesture - Confirming")
                showGestureNotification(actionResult.message)
            }
            
            GestureActionMapper.GestureAction.NAVIGATE -> {
                // Navigate/scroll (snake gesture)
                Log.i(TAG, "Snake gesture - Navigate")
                showGestureNotification(actionResult.message)
            }
            
            GestureActionMapper.GestureAction.POSITIVE_FEEDBACK -> {
                // Thumbs up confirmation
                Log.i(TAG, "Thumbs up gesture - Positive feedback")
                showGestureNotification(actionResult.message)
            }
            
            GestureActionMapper.GestureAction.NONE -> {
                // No action for idle
            }
        }
    }
    
    /**
     * Show gesture notification (logged only, UI shows in top bar)
     */
    private fun showGestureNotification(message: String) {
        if (message.isNotBlank()) {
            Log.d(TAG, "Gesture: $message")
            // Gesture status shown in ContextStatusBar, no chat message needed
        }
    }
    
    // ==================== Stress Detection Functions ====================
    
    /**
     * Start stress detection using front camera
     * Uses rPPG to analyze heart rate variability from facial skin color changes
     * 
     * Note: This uses the front camera, separate from object detection (back camera)
     */
    @androidx.camera.core.ExperimentalGetImage
    fun startStressDetection(
        lifecycleOwner: androidx.lifecycle.LifecycleOwner,
        previewView: androidx.camera.view.PreviewView
    ) {
        if (_isStressDetectionActive.value) {
            Log.w(TAG, "💓 Stress detection already active")
            return
        }
        
        Log.i(TAG, "💓 Starting stress detection with front camera")
        
        // Set listener before starting
        stressDetectionService.setListener(stressAnalyzerListener)
        
        // Get camera provider and bind to lifecycle
        val cameraProviderFuture = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(getApplication())
        
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                
                // Setup preview
                val preview = androidx.camera.core.Preview.Builder()
                    .build()
                    .also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                
                // Setup image analysis for stress detection
                // Use default YUV_420_888 format (most compatible)
                val imageAnalysis = androidx.camera.core.ImageAnalysis.Builder()
                    .setTargetResolution(android.util.Size(640, 480))
                    .setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(
                            java.util.concurrent.Executors.newSingleThreadExecutor()
                        ) { imageProxy ->
                            stressDetectionService.processFrame(imageProxy)
                        }
                    }
                
                // Use FRONT camera for stress detection
                val cameraSelector = androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA
                
                // Unbind any existing use cases and rebind
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
                
                _isStressDetectionActive.value = true
                _isStressCalibrating.value = true
                _stressCalibrationProgress.value = 0f
                
                Log.i(TAG, "💓 Stress detection started - calibrating...")
                
            } catch (e: Exception) {
                Log.e(TAG, "💓 Failed to start stress detection: ${e.message}")
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(getApplication()))
    }
    
    /**
     * Stop stress detection and release camera
     */
    fun stopStressDetection() {
        if (!_isStressDetectionActive.value) return
        
        Log.i(TAG, "💓 Stopping stress detection")
        
        // Get camera provider and unbind
        val cameraProviderFuture = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(getApplication())
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                cameraProvider.unbindAll()
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping camera: ${e.message}")
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(getApplication()))
        
        // Reset stress detection service
        stressDetectionService.reset()
        
        // Reset states
        _isStressDetectionActive.value = false
        _isStressCalibrating.value = true
        _stressCalibrationProgress.value = 0f
        _stressLevel.value = null
        _stressScore.value = 0
        _fatigueLevel.value = null
        _stressMessage.value = ""
        
        // Clear from context
        contextManager.updateStressLevel(null, 0, null, null)
    }
    
    /**
     * Get stress level as readable string
     */
    fun getStressLevelDisplay(): String {
        return when (_stressLevel.value?.lowercase()) {
            "low" -> "Relaxed"
            "medium" -> "Normal"
            "high" -> "Stressed"
            else -> if (_isStressCalibrating.value) "Calibrating..." else "Unknown"
        }
    }
    
    /**
     * Get stress color for UI
     */
    fun getStressColor(): Long {
        return when (_stressLevel.value?.lowercase()) {
            "low" -> 0xFF4CAF50     // Green
            "medium" -> 0xFFFF9800  // Orange
            "high" -> 0xFFF44336    // Red
            else -> 0xFF9E9E9E      // Gray
        }
    }
    
    // ==================== TTS Functions ====================
    
    /**
     * Toggle text-to-speech
     */
    fun toggleTts() {
        val enabled = ttsService.toggle()
        Log.i(TAG, "TTS ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Speak a response using TTS
     */
    private fun speakResponse(text: String) {
        ttsService.speakResponse(text)
    }
    
    /**
     * Stop current TTS speech
     */
    fun stopTts() {
        ttsService.stop()
    }
    
    /**
     * Set TTS speech rate
     */
    fun setTtsSpeechRate(rate: Float) {
        ttsService.setSpeechRate(rate)
    }
    
    // ==================== Proactive Assistant Functions ====================
    
    /**
     * Dismiss current proactive suggestion
     */
    fun dismissSuggestion() {
        proactiveAssistant.dismissSuggestion()
    }
    
    /**
     * Execute proactive suggestion action
     */
    fun executeSuggestionAction(action: String) {
        val response = proactiveAssistant.executeSuggestionAction(action)
        addMessage(content = response, isUser = false, type = MessageType.SYSTEM)
        proactiveAssistant.dismissSuggestion()
    }
    
    /**
     * Update proactive context from all sensors
     */
    private fun updateProactiveContext() {
        val context = contextManager.currentContext.value
        proactiveAssistant.updateContext(
            activity = context.currentActivity,
            acousticScene = context.acousticScene,
            objects = context.visibleObjects,
            sounds = context.recentSounds
        )
    }
    
    // ==================== Emergency Detection Functions ====================
    
    /**
     * Enable/disable emergency detection
     */
    fun setEmergencyDetectionEnabled(enabled: Boolean) {
        emergencyService.setEnabled(enabled)
        Log.i(TAG, "Emergency detection ${if (enabled) "enabled" else "disabled"}")
    }
    
    /**
     * Cancel emergency alert
     */
    fun cancelEmergency() {
        Log.i(TAG, "🛑 cancelEmergency() called from UI")
        emergencyService.cancelEmergency()
        Log.i(TAG, "🛑 Emergency cancelled by user")
    }
    
    /**
     * Add emergency contact
     */
    fun addEmergencyContact(name: String, phone: String, relationship: String = "") {
        emergencyService.addEmergencyContact(name, phone, relationship)
    }
    
    /**
     * Trigger manual emergency (for testing or panic button)
     */
    fun triggerManualEmergency() {
        emergencyService.triggerManualEmergency()
    }
    
    // ==================== Visual Accessibility Functions ====================
    
    /**
     * Toggle visual accessibility mode
     */
    fun toggleVisualAccessibility() {
        val newState = !visualAccessibility.isEnabled.value
        visualAccessibility.setEnabled(newState)
        Log.i(TAG, "Visual accessibility ${if (newState) "enabled" else "disabled"}")
    }
    
    /**
     * Set accessibility mode
     */
    fun setAccessibilityMode(mode: AccessibilityMode) {
        visualAccessibility.setMode(mode)
    }
    
    /**
     * Process detected objects for accessibility
     */
    fun processObjectsForAccessibility(objects: List<DetectedObject>) {
        visualAccessibility.processDetectedObjects(objects)
    }
    
    // ==================== Hearing Accessibility Functions ====================
    
    /**
     * Toggle hearing accessibility mode
     */
    fun toggleHearingAccessibility() {
        val newState = !hearingAccessibility.isEnabled.value
        hearingAccessibility.setEnabled(newState)
        Log.i(TAG, "Hearing accessibility ${if (newState) "enabled" else "disabled"}")
    }
    
    override fun onCleared() {
        super.onCleared()
        // Cancel any ongoing generation
        gemmaService.cancelGeneration()
        classificationService.release()
        activityService.release()
        gestureService.release()
        acousticSceneService.destroy()
        acousticAudioManager.release()
        gemmaService.close()
        speechService.release()
        ttsService.release()
        voiceCommandHandler.deactivate()
        contextFusionEngine.stop()
        proactiveAssistant.release()
        emergencyService.release()
        visualAccessibility.release()
        hearingAccessibility.release()
    }
}
