package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.ImageUtils
import com.example.core.UserPreferences
import com.example.data.ChatRepository
import com.example.data.ai.UniversAiService
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.UniversDatabase
import com.example.domain.AssistantMode
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "UniversViewModel"

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data object Loading : GenerationUiState
    data class Streaming(val partialText: String) : GenerationUiState
    data class Error(val message: String, val canRetry: Boolean) : GenerationUiState
}

data class PendingRetry(
    val sessionId: Long,
    val promptText: String,
    val imagePath: String?,
    val mode: AssistantMode,
)

class UniversViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = UserPreferences(application)
    private val database = UniversDatabase.getInstance(application)
    private val repository = ChatRepository(database.chatDao())
    private val aiService = UniversAiService()

    val themePreference: StateFlow<ThemePreference> = preferences.themePreference
    val defaultMode: StateFlow<AssistantMode> = preferences.defaultMode

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredSessions: StateFlow<List<ChatSessionEntity>> =
        combine(repository.sessions, _searchQuery) { sessions, query ->
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                sessions
            } else {
                sessions.filter { it.title.contains(trimmed, ignoreCase = true) }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    @Suppress("OPT_IN_USAGE")
    val messages: StateFlow<List<ChatMessageEntity>> =
        _activeSessionId
            .flatMapLatest { sessionId ->
                if (sessionId == null) flowOf(emptyList())
                else repository.observeMessages(sessionId)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    private val _activeMode = MutableStateFlow(preferences.defaultMode.value)
    val activeMode: StateFlow<AssistantMode> = _activeMode.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _pendingImagePath = MutableStateFlow<String?>(null)
    val pendingImagePath: StateFlow<String?> = _pendingImagePath.asStateFlow()

    private val _isAttachingImage = MutableStateFlow(false)
    val isAttachingImage: StateFlow<Boolean> = _isAttachingImage.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var pendingRetry: PendingRetry? = null

    fun onInputChange(text: String) {
        _inputText.value = text
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun setThemePreference(theme: ThemePreference) {
        preferences.setThemePreference(theme)
    }

    fun setDefaultMode(mode: AssistantMode) {
        preferences.setDefaultMode(mode)
        if (_activeSessionId.value == null) {
            _activeMode.value = mode
        }
    }

    fun selectMode(mode: AssistantMode) {
        _activeMode.value = mode
        val sessionId = _activeSessionId.value
        if (sessionId != null) {
            viewModelScope.launch {
                repository.updateSessionMode(sessionId, mode)
            }
        }
    }

    fun startNewChat() {
        stopGeneration()
        clearPendingImage()
        _activeSessionId.value = null
        _activeMode.value = preferences.defaultMode.value
        _generationState.value = GenerationUiState.Idle
        _inputText.value = ""
        pendingRetry = null
    }

    fun openSession(session: ChatSessionEntity) {
        stopGeneration()
        clearPendingImage()
        _activeSessionId.value = session.id
        _activeMode.value = AssistantMode.fromKey(session.modeKey)
        _generationState.value = GenerationUiState.Idle
        pendingRetry = null
    }

    fun attachImage(uri: Uri) {
        viewModelScope.launch {
            _isAttachingImage.value = true
            val previous = _pendingImagePath.value
            val savedPath = ImageUtils.copyAndCompressToInternalStorage(getApplication(), uri)
            if (savedPath != null) {
                if (previous != null && previous != savedPath) {
                    ImageUtils.deleteLocalImage(previous)
                }
                _pendingImagePath.value = savedPath
            } else {
                _generationState.value = GenerationUiState.Error(
                    message = getApplication<Application>().getString(R.string.error_image_load),
                    canRetry = false,
                )
            }
            _isAttachingImage.value = false
        }
    }

    fun clearPendingImage() {
        val path = _pendingImagePath.value
        _pendingImagePath.value = null
        if (path != null) {
            viewModelScope.launch {
                ImageUtils.deleteLocalImage(path)
            }
        }
    }

    fun sendStarterPrompt(prompt: String, mode: AssistantMode) {
        _activeMode.value = mode
        sendMessage(overridePrompt = prompt, overrideMode = mode)
    }

    fun sendMessage(
        overridePrompt: String? = null,
        overrideMode: AssistantMode? = null,
    ) {
        val rawText = (overridePrompt ?: _inputText.value).trim()
        val imagePath = if (overridePrompt == null) _pendingImagePath.value else null
        if (rawText.isEmpty() && imagePath == null) return

        val app = getApplication<Application>()
        val finalPrompt = rawText.ifEmpty { app.getString(R.string.default_image_prompt) }
        val mode = overrideMode ?: _activeMode.value

        stopGeneration()
        _inputText.value = ""
        _pendingImagePath.value = null
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            var targetSessionId = _activeSessionId.value
            try {
                val historyBeforeSend = if (targetSessionId == null) {
                    val title = buildSessionTitle(finalPrompt)
                    val newId = repository.createSession(title = title, mode = mode)
                    targetSessionId = newId
                    _activeSessionId.value = newId
                    emptyList()
                } else {
                    repository.getMessagesOnce(targetSessionId)
                }

                repository.addMessage(
                    sessionId = targetSessionId,
                    role = "user",
                    content = finalPrompt,
                    imagePath = imagePath,
                )

                pendingRetry = PendingRetry(
                    sessionId = targetSessionId,
                    promptText = finalPrompt,
                    imagePath = imagePath,
                    mode = mode,
                )

                executeStream(
                    sessionId = targetSessionId,
                    history = sanitizeHistoryForChat(historyBeforeSend),
                    promptText = finalPrompt,
                    imagePath = imagePath,
                    mode = mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = app.getString(R.string.error_timeout),
                    canRetry = pendingRetry != null,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: app.getString(R.string.error_generic),
                    canRetry = pendingRetry != null,
                )
            }
        }
    }

    fun retryLastRequest() {
        val retry = pendingRetry ?: return
        stopGeneration()
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                val allMessages = repository.getMessagesOnce(retry.sessionId)
                val historyBeforeLastUser = if (allMessages.isNotEmpty() && allMessages.last().role == "user") {
                    allMessages.dropLast(1)
                } else {
                    allMessages
                }
                executeStream(
                    sessionId = retry.sessionId,
                    history = sanitizeHistoryForChat(historyBeforeLastUser),
                    promptText = retry.promptText,
                    imagePath = retry.imagePath,
                    mode = retry.mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Retry timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = app.getString(R.string.error_timeout),
                    canRetry = true,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Retry failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: app.getString(R.string.error_generic),
                    canRetry = true,
                )
            }
        }
    }

    fun regenerateLastAssistantMessage() {
        val sessionId = _activeSessionId.value ?: return
        stopGeneration()
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                val allMessages = repository.getMessagesOnce(sessionId)
                val lastModel = allMessages.lastOrNull()
                if (lastModel == null || lastModel.role != "model") {
                    _generationState.value = GenerationUiState.Idle
                    return@launch
                }
                val previousMessages = allMessages.dropLast(1)
                val lastUser = previousMessages.lastOrNull { it.role == "user" } ?: run {
                    _generationState.value = GenerationUiState.Idle
                    return@launch
                }
                val userIndex = previousMessages.lastIndexOf(lastUser)
                val history = previousMessages.take(userIndex)
                val mode = _activeMode.value

                repository.deleteMessage(lastModel.id)
                pendingRetry = PendingRetry(
                    sessionId = sessionId,
                    promptText = lastUser.content,
                    imagePath = lastUser.imagePath,
                    mode = mode,
                )

                executeStream(
                    sessionId = sessionId,
                    history = sanitizeHistoryForChat(history),
                    promptText = lastUser.content,
                    imagePath = lastUser.imagePath,
                    mode = mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Regenerate timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = app.getString(R.string.error_timeout),
                    canRetry = pendingRetry != null,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Regenerate failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: app.getString(R.string.error_generic),
                    canRetry = pendingRetry != null,
                )
            }
        }
    }

    fun stopGeneration() {
        val currentJob = activeGenerationJob
        activeGenerationJob = null
        val partial = (_generationState.value as? GenerationUiState.Streaming)?.partialText
        val sessionId = _activeSessionId.value
        currentJob?.cancel()
        if (!partial.isNullOrBlank() && sessionId != null) {
            viewModelScope.launch {
                repository.addMessage(
                    sessionId = sessionId,
                    role = "model",
                    content = partial,
                )
            }
        }
        if (_generationState.value !is GenerationUiState.Error) {
            _generationState.value = GenerationUiState.Idle
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                startNewChat()
            }
            repository.deleteSession(sessionId)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            startNewChat()
            repository.clearAllSessions()
        }
    }

    fun dismissError() {
        if (_generationState.value is GenerationUiState.Error) {
            _generationState.value = GenerationUiState.Idle
        }
    }

    private suspend fun executeStream(
        sessionId: Long,
        history: List<ChatMessageEntity>,
        promptText: String,
        imagePath: String?,
        mode: AssistantMode,
    ) {
        val bitmap = if (imagePath != null) ImageUtils.loadBitmapFromPath(imagePath) else null
        try {
            val fullText = aiService.streamReply(
                mode = mode,
                historyMessages = history,
                promptText = promptText,
                attachedBitmap = bitmap,
                onChunkAccumulated = { accumulated ->
                    _generationState.value = GenerationUiState.Streaming(accumulated)
                },
            )
            if (fullText.isNotBlank()) {
                repository.addMessage(
                    sessionId = sessionId,
                    role = "model",
                    content = fullText,
                )
                pendingRetry = null
                _generationState.value = GenerationUiState.Idle
            } else {
                _generationState.value = GenerationUiState.Error(
                    message = getApplication<Application>().getString(R.string.error_empty_response),
                    canRetry = true,
                )
            }
        } finally {
            bitmap?.recycle()
        }
    }

    private fun sanitizeHistoryForChat(messages: List<ChatMessageEntity>): List<ChatMessageEntity> {
        val cleaned = mutableListOf<ChatMessageEntity>()
        for (msg in messages) {
            if (msg.content.isBlank()) continue
            if (cleaned.isEmpty() && msg.role != "user") continue
            if (cleaned.isNotEmpty() && cleaned.last().role == msg.role) {
                cleaned[cleaned.lastIndex] = msg
            } else {
                cleaned.add(msg)
            }
        }
        if (cleaned.isNotEmpty() && cleaned.last().role == "user") {
            cleaned.removeAt(cleaned.lastIndex)
        }
        return cleaned
    }

    private fun buildSessionTitle(prompt: String): String {
        val singleLine = prompt.replace("\n", " ").trim()
        return if (singleLine.length <= 42) singleLine else singleLine.take(40).trimEnd() + "…"
    }

    override fun onCleared() {
        super.onCleared()
        activeGenerationJob?.cancel()
    }
}
