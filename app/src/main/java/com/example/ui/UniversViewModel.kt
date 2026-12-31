package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.ImageUtils
import com.example.data.ai.UniversAiService
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudChatSession
import com.example.data.remote.FirestoreChatRepository
import com.example.domain.AssistantMode
import com.example.ui.theme.ThemePreference
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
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
    val sessionId: String,
    val promptText: String,
    val imagePath: String?,
    val mode: AssistantMode,
)

class UniversViewModel(
    private val repository: FirestoreChatRepository,
    private val aiService: UniversAiService,
    val currentUserId: String,
    val userDisplayName: String?,
    val userEmail: String?,
) : ViewModel() {

    private val _themePreference = MutableStateFlow(ThemePreference.DARK)
    val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _defaultMode = MutableStateFlow(AssistantMode.UNIVERSAL)
    val defaultMode: StateFlow<AssistantMode> = _defaultMode.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _activeMode = MutableStateFlow(AssistantMode.UNIVERSAL)
    val activeMode: StateFlow<AssistantMode> = _activeMode.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _pendingImagePath = MutableStateFlow<String?>(null)
    val pendingImagePath: StateFlow<String?> = _pendingImagePath.asStateFlow()

    private val _isAttachingImage = MutableStateFlow(false)
    val isAttachingImage: StateFlow<Boolean> = _isAttachingImage.asStateFlow()

    private val _localMessageImages = MutableStateFlow<Map<String, String>>(emptyMap())
    val localMessageImages: StateFlow<Map<String, String>> = _localMessageImages.asStateFlow()

    val filteredSessions: StateFlow<List<CloudChatSession>> =
        combine(
            repository.observeSessions(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(TAG, "Error observing sessions", root)
                    _generationState.value = GenerationUiState.Error(
                        message = root.message ?: "Не удалось загрузить историю чатов.",
                        canRetry = false,
                    )
                    emit(emptyList())
                },
            _searchQuery,
        ) { sessions, query ->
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

    @Suppress("OPT_IN_USAGE")
    val messages: StateFlow<List<CloudChatMessage>> =
        _activeSessionId
            .flatMapLatest { sessionId ->
                if (sessionId == null) {
                    flowOf(emptyList())
                } else {
                    repository.observeMessages(currentUserId, sessionId)
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Error observing messages", root)
                            _generationState.value = GenerationUiState.Error(
                                message = root.message ?: "Не удалось загрузить сообщения.",
                                canRetry = false,
                            )
                            emit(emptyList())
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    private var activeGenerationJob: Job? = null
    private var pendingRetry: PendingRetry? = null

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(
                displayName = userDisplayName,
                themePreference = _themePreference.value,
                defaultMode = _defaultMode.value,
            )
            repository.observeUserProfile(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing user profile", firestoreError ?: error)
                }
                .collect { profile ->
                    if (profile != null) {
                        val theme = ThemePreference.entries.firstOrNull {
                            it.name == profile.themePreference
                        } ?: ThemePreference.DARK
                        val mode = AssistantMode.fromKey(profile.defaultMode)
                        _themePreference.value = theme
                        _defaultMode.value = mode
                        if (_activeSessionId.value == null) {
                            _activeMode.value = mode
                        }
                    }
                }
        }
    }

    fun onInputChange(text: String) {
        _inputText.value = text
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun setThemePreference(theme: ThemePreference) {
        _themePreference.value = theme
        viewModelScope.launch {
            repository.updateUserPreferences(themePreference = theme)
                .onFailure { e ->
                    _generationState.value = GenerationUiState.Error(
                        message = e.localizedMessage ?: "Не удалось сохранить тему.",
                        canRetry = false,
                    )
                }
        }
    }

    fun setDefaultMode(mode: AssistantMode) {
        _defaultMode.value = mode
        if (_activeSessionId.value == null) {
            _activeMode.value = mode
        }
        viewModelScope.launch {
            repository.updateUserPreferences(defaultMode = mode)
                .onFailure { e ->
                    _generationState.value = GenerationUiState.Error(
                        message = e.localizedMessage ?: "Не удалось сохранить режим.",
                        canRetry = false,
                    )
                }
        }
    }

    fun selectMode(mode: AssistantMode) {
        _activeMode.value = mode
        val sessionId = _activeSessionId.value
        if (sessionId != null) {
            viewModelScope.launch {
                repository.updateSessionMode(sessionId, mode)
                    .onFailure { e ->
                        _generationState.value = GenerationUiState.Error(
                            message = e.localizedMessage ?: "Не удалось обновить режим чата.",
                            canRetry = false,
                        )
                    }
            }
        }
    }

    fun startNewChat() {
        stopGeneration()
        clearPendingImage()
        _activeSessionId.value = null
        _activeMode.value = _defaultMode.value
        _generationState.value = GenerationUiState.Idle
        _inputText.value = ""
        pendingRetry = null
    }

    fun openSession(session: CloudChatSession) {
        stopGeneration()
        clearPendingImage()
        _activeSessionId.value = session.id
        _activeMode.value = AssistantMode.fromKey(session.modeKey)
        _generationState.value = GenerationUiState.Idle
        pendingRetry = null
    }

    fun attachImage(context: Context, uri: Uri) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            _isAttachingImage.value = true
            val previous = _pendingImagePath.value
            val savedPath = ImageUtils.copyAndCompressToInternalStorage(appContext, uri)
            if (savedPath != null) {
                if (previous != null && previous != savedPath) {
                    ImageUtils.deleteLocalImage(previous)
                }
                _pendingImagePath.value = savedPath
            } else {
                _generationState.value = GenerationUiState.Error(
                    message = appContext.getString(R.string.error_image_load),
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

    fun sendStarterPrompt(context: Context, prompt: String, mode: AssistantMode) {
        _activeMode.value = mode
        sendMessage(context = context, overridePrompt = prompt, overrideMode = mode)
    }

    fun sendMessage(
        context: Context,
        overridePrompt: String? = null,
        overrideMode: AssistantMode? = null,
    ) {
        val appContext = context.applicationContext
        val rawText = (overridePrompt ?: _inputText.value).trim()
        val imagePath = if (overridePrompt == null) _pendingImagePath.value else null
        if (rawText.isEmpty() && imagePath == null) return

        val finalPrompt = rawText.ifEmpty { appContext.getString(R.string.default_image_prompt) }
        val mode = overrideMode ?: _activeMode.value

        stopGeneration()
        _inputText.value = ""
        _pendingImagePath.value = null
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            var targetSessionId = _activeSessionId.value
            try {
                val historyBeforeSend: List<CloudChatMessage> = if (targetSessionId == null) {
                    val title = buildSessionTitle(finalPrompt)
                    val newId = repository.createSession(title = title, mode = mode).getOrThrow()
                    targetSessionId = newId
                    _activeSessionId.value = newId
                    emptyList()
                } else {
                    repository.getMessagesOnce(currentUserId, targetSessionId).getOrThrow()
                }

                val savedUserMessageId = repository.addMessage(
                    sessionId = targetSessionId,
                    role = "user",
                    content = finalPrompt,
                    hasImage = imagePath != null,
                ).getOrThrow()

                if (imagePath != null) {
                    _localMessageImages.value = _localMessageImages.value + (savedUserMessageId to imagePath)
                }

                pendingRetry = PendingRetry(
                    sessionId = targetSessionId,
                    promptText = finalPrompt,
                    imagePath = imagePath,
                    mode = mode,
                )

                executeStream(
                    appContext = appContext,
                    sessionId = targetSessionId,
                    history = sanitizeHistoryForChat(historyBeforeSend),
                    promptText = finalPrompt,
                    imagePath = imagePath,
                    mode = mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = appContext.getString(R.string.error_timeout),
                    canRetry = pendingRetry != null,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: appContext.getString(R.string.error_generic),
                    canRetry = pendingRetry != null,
                )
            }
        }
    }

    fun retryLastRequest(context: Context) {
        val appContext = context.applicationContext
        val retry = pendingRetry ?: return
        stopGeneration()
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            try {
                val allMessages = repository.getMessagesOnce(currentUserId, retry.sessionId).getOrThrow()
                val historyBeforeLastUser = if (allMessages.isNotEmpty() && allMessages.last().role == "user") {
                    allMessages.dropLast(1)
                } else {
                    allMessages
                }
                executeStream(
                    appContext = appContext,
                    sessionId = retry.sessionId,
                    history = sanitizeHistoryForChat(historyBeforeLastUser),
                    promptText = retry.promptText,
                    imagePath = retry.imagePath,
                    mode = retry.mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Retry timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = appContext.getString(R.string.error_timeout),
                    canRetry = true,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Retry failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: appContext.getString(R.string.error_generic),
                    canRetry = true,
                )
            }
        }
    }

    fun regenerateLastAssistantMessage(context: Context) {
        val appContext = context.applicationContext
        val sessionId = _activeSessionId.value ?: return
        stopGeneration()
        _generationState.value = GenerationUiState.Loading

        activeGenerationJob = viewModelScope.launch {
            try {
                val allMessages = repository.getMessagesOnce(currentUserId, sessionId).getOrThrow()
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
                val localImage = _localMessageImages.value[lastUser.id]

                repository.deleteMessage(sessionId, lastModel.id).getOrThrow()
                pendingRetry = PendingRetry(
                    sessionId = sessionId,
                    promptText = lastUser.content,
                    imagePath = localImage,
                    mode = mode,
                )

                executeStream(
                    appContext = appContext,
                    sessionId = sessionId,
                    history = sanitizeHistoryForChat(history),
                    promptText = lastUser.content,
                    imagePath = localImage,
                    mode = mode,
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Regenerate timed out", e)
                _generationState.value = GenerationUiState.Error(
                    message = appContext.getString(R.string.error_timeout),
                    canRetry = pendingRetry != null,
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Regenerate failed", e)
                _generationState.value = GenerationUiState.Error(
                    message = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: appContext.getString(R.string.error_generic),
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
                    hasImage = false,
                )
            }
        }
        if (_generationState.value !is GenerationUiState.Error) {
            _generationState.value = GenerationUiState.Idle
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                startNewChat()
            }
            repository.deleteSession(sessionId)
                .onFailure { e ->
                    _generationState.value = GenerationUiState.Error(
                        message = e.localizedMessage ?: "Не удалось удалить чат.",
                        canRetry = false,
                    )
                }
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            startNewChat()
            repository.clearAllSessions()
                .onFailure { e ->
                    _generationState.value = GenerationUiState.Error(
                        message = e.localizedMessage ?: "Не удалось очистить историю.",
                        canRetry = false,
                    )
                }
        }
    }

    fun dismissError() {
        if (_generationState.value is GenerationUiState.Error) {
            _generationState.value = GenerationUiState.Idle
        }
    }

    private suspend fun executeStream(
        appContext: Context,
        sessionId: String,
        history: List<CloudChatMessage>,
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
                    hasImage = false,
                ).getOrThrow()
                pendingRetry = null
                _generationState.value = GenerationUiState.Idle
            } else {
                _generationState.value = GenerationUiState.Error(
                    message = appContext.getString(R.string.error_empty_response),
                    canRetry = true,
                )
            }
        } finally {
            bitmap?.recycle()
        }
    }

    private fun sanitizeHistoryForChat(messages: List<CloudChatMessage>): List<CloudChatMessage> {
        val cleaned = mutableListOf<CloudChatMessage>()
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
