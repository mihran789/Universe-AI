package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudChatSession
import com.example.domain.AssistantMode
import com.example.domain.StarterPrompt
import com.example.ui.auth.signOutFromGoogle
import com.example.ui.components.AssistantMessageBlock
import com.example.ui.components.ChatComposer
import com.example.ui.components.ErrorBanner
import com.example.ui.components.HistoryDrawerContent
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.components.ThinkingIndicatorBlock
import com.example.ui.components.UserMessageBubble
import com.example.ui.components.WelcomeView
import com.example.ui.components.icon
import kotlinx.coroutines.launch

@Composable
fun UniversAppScreen(
    viewModel: UniversViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val sessions by viewModel.filteredSessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val activeMode by viewModel.activeMode.collectAsStateWithLifecycle()
    val defaultMode by viewModel.defaultMode.collectAsStateWithLifecycle()
    val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val pendingImagePath by viewModel.pendingImagePath.collectAsStateWithLifecycle()
    val isAttachingImage by viewModel.isAttachingImage.collectAsStateWithLifecycle()
    val localMessageImages by viewModel.localMessageImages.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val generationState by viewModel.generationState.collectAsStateWithLifecycle()

    var showSettings by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.attachImage(context, uri)
        }
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 840.dp

        if (!isExpandedLayout) {
            BackHandler(enabled = drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }
        }

        if (isExpandedLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                HistoryDrawerContent(
                    sessions = sessions,
                    activeSessionId = activeSessionId,
                    searchQuery = searchQuery,
                    onSearchQueryChange = viewModel::onSearchQueryChange,
                    onNewChatClick = viewModel::startNewChat,
                    onSessionClick = viewModel::openSession,
                    onDeleteSession = viewModel::deleteSession,
                    modifier = Modifier.width(296.dp),
                )
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ChatWorkspace(
                    showMenuButton = false,
                    messages = messages,
                    localMessageImages = localMessageImages,
                    activeMode = activeMode,
                    inputText = inputText,
                    pendingImagePath = pendingImagePath,
                    isAttachingImage = isAttachingImage,
                    generationState = generationState,
                    onMenuClick = {},
                    onNewChatClick = viewModel::startNewChat,
                    onSettingsClick = { showSettings = true },
                    onSelectMode = viewModel::selectMode,
                    onStarterClick = { viewModel.sendStarterPrompt(context, it.prompt, it.mode) },
                    onInputChange = viewModel::onInputChange,
                    onPickImageClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRemoveImageClick = viewModel::clearPendingImage,
                    onSendClick = { viewModel.sendMessage(context) },
                    onStopClick = viewModel::stopGeneration,
                    onRetryClick = { viewModel.retryLastRequest(context) },
                    onDismissError = viewModel::dismissError,
                    onRegenerateClick = { viewModel.regenerateLastAssistantMessage(context) },
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.widthIn(max = 310.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        HistoryDrawerContent(
                            sessions = sessions,
                            activeSessionId = activeSessionId,
                            searchQuery = searchQuery,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onNewChatClick = {
                                viewModel.startNewChat()
                                scope.launch { drawerState.close() }
                            },
                            onSessionClick = { session: CloudChatSession ->
                                viewModel.openSession(session)
                                scope.launch { drawerState.close() }
                            },
                            onDeleteSession = viewModel::deleteSession,
                        )
                    }
                },
            ) {
                ChatWorkspace(
                    showMenuButton = true,
                    messages = messages,
                    localMessageImages = localMessageImages,
                    activeMode = activeMode,
                    inputText = inputText,
                    pendingImagePath = pendingImagePath,
                    isAttachingImage = isAttachingImage,
                    generationState = generationState,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onNewChatClick = viewModel::startNewChat,
                    onSettingsClick = { showSettings = true },
                    onSelectMode = viewModel::selectMode,
                    onStarterClick = { viewModel.sendStarterPrompt(context, it.prompt, it.mode) },
                    onInputChange = viewModel::onInputChange,
                    onPickImageClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRemoveImageClick = viewModel::clearPendingImage,
                    onSendClick = { viewModel.sendMessage(context) },
                    onStopClick = viewModel::stopGeneration,
                    onRetryClick = { viewModel.retryLastRequest(context) },
                    onDismissError = viewModel::dismissError,
                    onRegenerateClick = { viewModel.regenerateLastAssistantMessage(context) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (showSettings) {
        SettingsBottomSheet(
            userDisplayName = viewModel.userDisplayName,
            userEmail = viewModel.userEmail,
            themePreference = themePreference,
            defaultMode = defaultMode,
            onThemeChange = viewModel::setThemePreference,
            onDefaultModeChange = viewModel::setDefaultMode,
            onClearAllHistory = viewModel::clearAllHistory,
            onSignOutClick = {
                viewModel.stopGeneration()
                signOutFromGoogle(
                    credentialManager = credentialManager,
                    scope = scope,
                )
            },
            onDismiss = { showSettings = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatWorkspace(
    showMenuButton: Boolean,
    messages: List<CloudChatMessage>,
    localMessageImages: Map<String, String>,
    activeMode: AssistantMode,
    inputText: String,
    pendingImagePath: String?,
    isAttachingImage: Boolean,
    generationState: GenerationUiState,
    onMenuClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onSelectMode: (AssistantMode) -> Unit,
    onStarterClick: (StarterPrompt) -> Unit,
    onInputChange: (String) -> Unit,
    onPickImageClick: () -> Unit,
    onRemoveImageClick: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
    onRetryClick: () -> Unit,
    onDismissError: () -> Unit,
    onRegenerateClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isGenerating = generationState is GenerationUiState.Loading ||
        generationState is GenerationUiState.Streaming
    val showEmptyState = messages.isEmpty() && !isGenerating && generationState !is GenerationUiState.Error

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val showScrollToBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible < total - 1
        }
    }

    val streamingTextLength = (generationState as? GenerationUiState.Streaming)?.partialText?.length ?: 0
    LaunchedEffect(messages.size, streamingTextLength, generationState) {
        val totalItems = listState.layoutInfo.totalItemsCount
        if (totalItems > 0 && (isGenerating || messages.isNotEmpty())) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            UniversTopBar(
                showMenuButton = showMenuButton,
                activeMode = activeMode,
                hasMessages = messages.isNotEmpty(),
                onMenuClick = onMenuClick,
                onSelectMode = onSelectMode,
                onNewChatClick = onNewChatClick,
                onSettingsClick = onSettingsClick,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (showEmptyState) {
                    WelcomeView(
                        selectedMode = activeMode,
                        onSelectMode = onSelectMode,
                        onStarterClick = onStarterClick,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = 16.dp,
                            vertical = 14.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        itemsIndexed(
                            items = messages,
                            key = { _, msg -> msg.id },
                        ) { index, msg ->
                            val isLast = index == messages.lastIndex
                            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                                if (msg.role == "user") {
                                    UserMessageBubble(
                                        text = msg.content,
                                        imagePath = localMessageImages[msg.id],
                                        hasImage = msg.hasImage,
                                    )
                                } else {
                                    AssistantMessageBlock(
                                        text = msg.content,
                                        isStreaming = false,
                                        showRegenerate = isLast && !isGenerating,
                                        onRegenerate = onRegenerateClick,
                                    )
                                }
                            }
                        }

                        when (val state = generationState) {
                            is GenerationUiState.Loading -> {
                                item(key = "thinking_indicator") {
                                    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                                        ThinkingIndicatorBlock()
                                    }
                                }
                            }

                            is GenerationUiState.Streaming -> {
                                item(key = "streaming_bubble") {
                                    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                                        AssistantMessageBlock(
                                            text = state.partialText,
                                            isStreaming = true,
                                            showRegenerate = false,
                                            onRegenerate = {},
                                        )
                                    }
                                }
                            }

                            is GenerationUiState.Error -> {
                                item(key = "error_banner") {
                                    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                                        ErrorBanner(
                                            message = state.message,
                                            canRetry = state.canRetry,
                                            onRetry = onRetryClick,
                                            onDismiss = onDismissError,
                                        )
                                    }
                                }
                            }

                            GenerationUiState.Idle -> Unit
                        }

                        item(key = "bottom_spacer") {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showScrollToBottom && !showEmptyState,
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp),
                    ) {
                        SmallFloatingActionButton(
                            onClick = {
                                scope.launch {
                                    val count = listState.layoutInfo.totalItemsCount
                                    if (count > 0) listState.animateScrollToItem(count - 1)
                                }
                            },
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("scroll_to_bottom_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.scroll_to_bottom_desc),
                            )
                        }
                    }
                }
            }

            ChatComposer(
                text = inputText,
                attachedImagePath = pendingImagePath,
                isAttachingImage = isAttachingImage,
                isGenerating = isGenerating,
                onTextChange = onInputChange,
                onPickImageClick = onPickImageClick,
                onRemoveImageClick = onRemoveImageClick,
                onSendClick = onSendClick,
                onStopClick = onStopClick,
            )
        }
    }
}

@Composable
private fun UniversTopBar(
    showMenuButton: Boolean,
    activeMode: AssistantMode,
    hasMessages: Boolean,
    onMenuClick: () -> Unit,
    onSelectMode: (AssistantMode) -> Unit,
    onNewChatClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    var modeMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showMenuButton) {
                IconButton(
                    onClick = onMenuClick,
                    modifier = Modifier.testTag("open_history_drawer_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.open_menu_desc),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(12.dp))
            }

            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { modeMenuExpanded = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("mode_selector_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = activeMode.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.mode_selector_desc),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                DropdownMenu(
                    expanded = modeMenuExpanded,
                    onDismissRequest = { modeMenuExpanded = false },
                ) {
                    AssistantMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (mode == activeMode) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = mode.shortDescription,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = mode.icon(),
                                    contentDescription = null,
                                    tint = if (mode == activeMode) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            onClick = {
                                onSelectMode(mode)
                                modeMenuExpanded = false
                            },
                            modifier = Modifier.testTag("top_mode_item_${mode.name.lowercase()}"),
                        )
                    }
                }
            }

            if (hasMessages) {
                IconButton(
                    onClick = onNewChatClick,
                    modifier = Modifier.testTag("top_new_chat_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = stringResource(R.string.new_chat),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }

            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.testTag("open_settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.open_settings_desc),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    }
}
