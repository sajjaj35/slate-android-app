package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.SlateAiService
import com.example.data.ChatMessage
import com.example.data.ChatSession
import com.example.data.MessageRole
import com.example.data.NoteSource
import com.example.data.SlateRepository
import com.example.data.ToolKind
import com.example.data.ToolOutput
import com.example.data.VaultNote
import com.example.data.WorkMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val TAG = "SlateViewModel"

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

sealed interface GenerationState {
    data object Idle : GenerationState
    data object Thinking : GenerationState
    data class Streaming(val partialText: String) : GenerationState
    data class Error(val message: String) : GenerationState
}

sealed interface ToolRunState {
    data object Idle : ToolRunState
    data object Running : ToolRunState
    data class Success(val kind: ToolKind, val output: ToolOutput) : ToolRunState
    data class Error(val message: String) : ToolRunState
}

@OptIn(ExperimentalCoroutinesApi::class)
class SlateViewModel(
    private val userId: String,
    private val repository: SlateRepository,
    private val aiService: SlateAiService,
) : ViewModel() {

    // --- Real-Time Firestore Streams (Two-Tier Cancellation-Safe Unwrapping) ---

    val sessionsState: StateFlow<DataUiState<List<ChatSession>>> = repository.observeSessions(userId)
        .map<List<ChatSession>, DataUiState<List<ChatSession>>> { DataUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(DataUiState.Error(root.message ?: "Unable to load chat history."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataUiState.Loading
        )

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    val messagesState: StateFlow<DataUiState<List<ChatMessage>>> = _activeSessionId
        .flatMapLatest { sessionId ->
            if (sessionId.isNullOrBlank()) {
                flowOf<DataUiState<List<ChatMessage>>>(DataUiState.Success(emptyList()))
            } else {
                repository.observeMessages(userId, sessionId)
                    .map<List<ChatMessage>, DataUiState<List<ChatMessage>>> { DataUiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val root = firestoreError ?: error
                        emit(DataUiState.Error(root.message ?: "Unable to load messages."))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataUiState.Success(emptyList())
        )

    val notesState: StateFlow<DataUiState<List<VaultNote>>> = repository.observeNotes(userId)
        .map<List<VaultNote>, DataUiState<List<VaultNote>>> { DataUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(DataUiState.Error(root.message ?: "Unable to load saved notes."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DataUiState.Loading
        )

    // --- Chat Composer & Mode State ---

    private val _selectedMode = MutableStateFlow(WorkMode.GENERAL)
    val selectedMode: StateFlow<WorkMode> = _selectedMode.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationState>(GenerationState.Idle)
    val generationState: StateFlow<GenerationState> = _generationState.asStateFlow()

    private val _attachedImageUri = MutableStateFlow<Uri?>(null)
    val attachedImageUri: StateFlow<Uri?> = _attachedImageUri.asStateFlow()

    private val _pendingUserPrompt = MutableStateFlow<String?>(null)
    val pendingUserPrompt: StateFlow<String?> = _pendingUserPrompt.asStateFlow()

    private var activeStreamJob: Job? = null

    // --- Tools Studio State ---

    private val _selectedTool = MutableStateFlow(ToolKind.SUMMARIZE)
    val selectedTool: StateFlow<ToolKind> = _selectedTool.asStateFlow()

    private val _toolInput = MutableStateFlow("")
    val toolInput: StateFlow<String> = _toolInput.asStateFlow()

    private val _rewriteTone = MutableStateFlow("Concise")
    val rewriteTone: StateFlow<String> = _rewriteTone.asStateFlow()

    private val _rewriteFormat = MutableStateFlow("Email")
    val rewriteFormat: StateFlow<String> = _rewriteFormat.asStateFlow()

    private val _toolRunState = MutableStateFlow<ToolRunState>(ToolRunState.Idle)
    val toolRunState: StateFlow<ToolRunState> = _toolRunState.asStateFlow()

    // --- Vault UI Notice / Snackbar ---

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    // --- Chat Actions ---

    fun selectMode(mode: WorkMode) {
        _selectedMode.value = mode
        val currentSessionId = _activeSessionId.value
        if (!currentSessionId.isNullOrBlank()) {
            viewModelScope.launch {
                repository.updateSessionMetadata(sessionId = currentSessionId, mode = mode)
            }
        }
    }

    fun startNewChat() {
        activeStreamJob?.cancel()
        _activeSessionId.value = null
        _generationState.value = GenerationState.Idle
        _pendingUserPrompt.value = null
        _attachedImageUri.value = null
    }

    fun openSession(session: ChatSession) {
        activeStreamJob?.cancel()
        _activeSessionId.value = session.id
        _selectedMode.value = session.workMode
        _generationState.value = GenerationState.Idle
        _pendingUserPrompt.value = null
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                startNewChat()
            }
            val result = repository.deleteSession(sessionId)
            result.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Couldn't delete chat."
            }
        }
    }

    fun attachImage(uri: Uri?) {
        _attachedImageUri.value = uri
    }

    fun stopGeneration() {
        activeStreamJob?.cancel()
        _generationState.value = GenerationState.Idle
        _pendingUserPrompt.value = null
    }

    fun dismissChatError() {
        if (_generationState.value is GenerationState.Error) {
            _generationState.value = GenerationState.Idle
        }
    }

    fun sendChatMessage(rawPrompt: String, context: Context) {
        val prompt = rawPrompt.trim()
        val imageUri = _attachedImageUri.value
        if (prompt.isEmpty() && imageUri == null) return
        if (_generationState.value is GenerationState.Thinking ||
            _generationState.value is GenerationState.Streaming
        ) return

        val effectivePrompt = prompt.ifEmpty { "Analyze this image and highlight the key details." }
        val mode = _selectedMode.value
        val existingHistory = (messagesState.value as? DataUiState.Success)?.data.orEmpty()
        val appContext = context.applicationContext

        _attachedImageUri.value = null
        _pendingUserPrompt.value = effectivePrompt
        _generationState.value = GenerationState.Thinking

        activeStreamJob = viewModelScope.launch {
            try {
                // Ensure a session exists
                var sessionId = _activeSessionId.value
                var isNewSession = false
                if (sessionId.isNullOrBlank()) {
                    val title = aiService.suggestSessionTitle(effectivePrompt)
                    val created = repository.createSession(title = title, mode = mode)
                    sessionId = created.getOrElse { err ->
                        _generationState.value = GenerationState.Error(
                            err.localizedMessage ?: "Couldn't start a new chat session."
                        )
                        _pendingUserPrompt.value = null
                        return@launch
                    }
                    isNewSession = true
                    _activeSessionId.value = sessionId
                }

                val bitmap = if (imageUri != null) {
                    decodeAndScaleBitmap(appContext, imageUri)
                } else {
                    null
                }

                // Persist user turn immediately
                repository.addMessage(
                    sessionId = sessionId,
                    role = MessageRole.USER,
                    text = effectivePrompt,
                    hasAttachment = bitmap != null,
                )

                val newCountAfterUser = existingHistory.size + 1L
                repository.updateSessionMetadata(
                    sessionId = sessionId,
                    title = if (isNewSession) aiService.suggestSessionTitle(effectivePrompt) else null,
                    mode = mode,
                    lastMessagePreview = effectivePrompt.take(240),
                    messageCount = newCountAfterUser,
                )

                // Clear pending bubble once persisted into Firestore flow
                _pendingUserPrompt.value = null

                val replyText = aiService.streamChatTurn(
                    historyMessages = existingHistory,
                    userPrompt = effectivePrompt,
                    attachedImage = bitmap,
                    mode = mode,
                    onPartialText = { partial ->
                        _generationState.value = GenerationState.Streaming(partial)
                    }
                )

                if (replyText.isNotBlank()) {
                    repository.addMessage(
                        sessionId = sessionId,
                        role = MessageRole.MODEL,
                        text = replyText,
                        hasAttachment = false,
                    )
                    repository.updateSessionMetadata(
                        sessionId = sessionId,
                        lastMessagePreview = replyText.replace('\n', ' ').trim().take(240),
                        messageCount = newCountAfterUser + 1L,
                    )
                    _generationState.value = GenerationState.Idle
                } else {
                    _generationState.value = GenerationState.Error("Model returned an empty response.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat streaming timed out", e)
                _pendingUserPrompt.value = null
                _generationState.value = GenerationState.Error(
                    "Response timed out. Please try again with a shorter prompt."
                )
            } catch (e: CancellationException) {
                _pendingUserPrompt.value = null
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat streaming failed", e)
                _pendingUserPrompt.value = null
                _generationState.value = GenerationState.Error(
                    e.localizedMessage ?: "Couldn't generate a response. Please try again."
                )
            }
        }
    }

    // --- Tools Studio Actions ---

    fun selectTool(tool: ToolKind) {
        if (_selectedTool.value != tool) {
            _selectedTool.value = tool
            _toolRunState.value = ToolRunState.Idle
        }
    }

    fun updateToolInput(value: String) {
        _toolInput.value = value
    }

    fun selectRewriteTone(tone: String) {
        _rewriteTone.value = tone
    }

    fun selectRewriteFormat(format: String) {
        _rewriteFormat.value = format
    }

    fun clearToolResult() {
        _toolRunState.value = ToolRunState.Idle
    }

    fun runActiveTool() {
        val input = _toolInput.value.trim()
        if (input.isEmpty()) {
            _toolRunState.value = ToolRunState.Error("Paste or write some input first.")
            return
        }
        val tool = _selectedTool.value
        val tone = _rewriteTone.value
        val format = _rewriteFormat.value

        _toolRunState.value = ToolRunState.Running
        viewModelScope.launch {
            try {
                val output: ToolOutput = when (tool) {
                    ToolKind.SUMMARIZE -> aiService.runSummarize(input)
                    ToolKind.REWRITE -> aiService.runRewrite(input, tone, format)
                    ToolKind.TASKS -> aiService.runTaskPlan(input)
                    ToolKind.IDEAS -> aiService.runIdeaLab(input)
                    ToolKind.CODE -> aiService.runCodeHelper(input)
                }
                _toolRunState.value = ToolRunState.Success(tool, output)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Tool run timed out", e)
                _toolRunState.value = ToolRunState.Error("That took too long. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tool run failed", e)
                _toolRunState.value = ToolRunState.Error(
                    e.localizedMessage ?: "Couldn't run ${tool.title}. Please try again."
                )
            }
        }
    }

    // --- Vault Note Actions ---

    fun saveToVault(
        title: String,
        content: String,
        source: NoteSource,
        tags: List<String> = listOf(source.label.lowercase()),
    ) {
        viewModelScope.launch {
            val result = repository.addNote(
                title = title,
                content = content,
                source = source,
                pinned = false,
                tags = tags,
            )
            _snackbarMessage.value = result.fold(
                onSuccess = { "Saved to Vault" },
                onFailure = { it.localizedMessage ?: "Couldn't save note." }
            )
        }
    }

    fun updateNote(
        noteId: String,
        title: String,
        content: String,
        pinned: Boolean,
        tags: List<String>,
    ) {
        viewModelScope.launch {
            val result = repository.updateNote(noteId, title, content, pinned, tags)
            _snackbarMessage.value = result.fold(
                onSuccess = { "Note updated" },
                onFailure = { it.localizedMessage ?: "Couldn't update note." }
            )
        }
    }

    fun togglePinned(note: VaultNote) {
        viewModelScope.launch {
            val result = repository.toggleNotePinned(note.id, !note.pinned)
            result.onFailure {
                _snackbarMessage.value = it.localizedMessage ?: "Couldn't update pin."
            }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            val result = repository.deleteNote(noteId)
            _snackbarMessage.value = result.fold(
                onSuccess = { "Note deleted" },
                onFailure = { it.localizedMessage ?: "Couldn't delete note." }
            )
        }
    }

    private suspend fun decodeAndScaleBitmap(context: Context, uri: Uri): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val maxDimension = 1280
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val largest = max(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (largest / sampleSize > maxDimension) {
                    sampleSize *= 2
                }
                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode attached image", e)
                null
            }
        }
}
