package io.pixdroid.feature.chat.screen

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.feature.chat.component.EmptyChat
import io.pixdroid.feature.chat.FeedbackEntry
import io.pixdroid.feature.chat.FeedbackLog
import io.pixdroid.feature.chat.FeedbackStore
import io.pixdroid.feature.chat.HandOff
import androidx.compose.material3.SuggestionChip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import io.pixdroid.core.domain.model.ImageAttachment
import io.pixdroid.core.ui.theme.DeepBlack
import io.pixdroid.core.ui.component.pixBackdrop
import io.pixdroid.core.ui.theme.GradientCyan
import io.pixdroid.core.ui.theme.GradientPink
import io.pixdroid.core.ui.theme.GradientPurple
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.ChatEvent
import io.pixdroid.feature.chat.ChatViewModel
import io.pixdroid.feature.chat.R
import com.composables.icons.lucide.R as LucideR
import io.pixdroid.feature.chat.component.ConnectionBanner
import io.pixdroid.feature.chat.component.ImagePreviewRow
import io.pixdroid.feature.chat.component.MessageInput
import io.pixdroid.feature.chat.component.MessageList
import io.pixdroid.feature.chat.component.StatusIndicator
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.VoiceModeOverlay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onNavigateToSettings: () -> Unit = {},
    debugOn: suspend () -> Boolean = { false },
    debugText: suspend () -> String = { "" },
    viewModel: ChatViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val cameraCaptureManager: CameraCaptureManager = koinInject()

    var ratings by remember { mutableStateOf(FeedbackStore.load(context)) }
    var badRated by remember { mutableStateOf<io.pixdroid.core.domain.model.ChatMessage?>(null) }
    var showChats by remember { mutableStateOf(false) }
    var cameraImageUri by remember { mutableStateOf<Uri?>(null) }

    val voiceCameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onEvent(ChatEvent.OnVoiceCameraToggle)
        }
    }

    val onVoiceCameraToggle = {
        if (uiState.voiceModeState.isCameraActive) {
            viewModel.onEvent(ChatEvent.OnVoiceCameraToggle)
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) {
                viewModel.onEvent(ChatEvent.OnVoiceCameraToggle)
            } else {
                voiceCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            cameraImageUri?.let { uri ->
                viewModel.onEvent(
                    ChatEvent.OnImageAdded(ImageAttachment(uri = uri.toString()))
                )
            }
        }
    }

    val launchCamera = {
        val imagesDir = File(context.cacheDir, "images").apply { mkdirs() }
        val imageFile = File(imagesDir, "camera_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile
        )
        cameraImageUri = uri
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val mimeType = context.contentResolver.getType(it) ?: "image/jpeg"
            viewModel.onEvent(
                ChatEvent.OnImageAdded(ImageAttachment(uri = it.toString(), mimeType = mimeType))
            )
        }
    }

    var pendingVoiceStart by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onEvent(ChatEvent.OnVoiceModeStart)
        }
        pendingVoiceStart = false
    }

    val onMicClick = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.onEvent(ChatEvent.OnVoiceModeStart)
        } else {
            pendingVoiceStart = true
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler(enabled = uiState.voiceModeState.isActive) {
        viewModel.onEvent(ChatEvent.OnVoiceModeStop)
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisibleItem = listState.layoutInfo.visibleItemsInfo.lastOrNull()
            lastVisibleItem != null &&
                lastVisibleItem.index >= listState.layoutInfo.totalItemsCount - 5
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.onEvent(ChatEvent.OnLoadMore)
    }

    LaunchedEffect(Unit) {
        viewModel.scrollToBottom.collect {
            listState.animateScrollToItem(0)
        }
    }

    val isNearBottom by remember {
        derivedStateOf { listState.firstVisibleItemIndex <= 3 }
    }

    LaunchedEffect(uiState.messages.firstOrNull()?.id) {
        if (isNearBottom) {
            listState.animateScrollToItem(0)
        }
    }

    val orbCyan = GradientCyan
    val designStyle = io.pixdroid.core.ui.theme.LocalDesignStyle.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .then(
                if (designStyle == io.pixdroid.core.ui.theme.DesignStyle.GLASS)
                    Modifier.pixBackdrop(designStyle, orbCyan) else Modifier
            )
            .drawBehind {
                if (designStyle != io.pixdroid.core.ui.theme.DesignStyle.CLASSIC) return@drawBehind
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            orbCyan.copy(alpha = 0.07f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.15f, size.height * 0.1f),
                        radius = size.width * 0.8f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            GradientPurple.copy(alpha = 0.07f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.9f),
                        radius = size.width * 0.7f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            GradientPink.copy(alpha = 0.03f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.width * 0.5f
                    )
                )
            }
    ) {
        // Living glow along the bottom while the assistant works (Siri/Apple Intelligence style).
        val busyLevel = when {
            uiState.voiceModeState.isActive -> 0.9f
            uiState.waitingMs != null -> 0.7f
            else -> 0f
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = busyLevel > 0f,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(400)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(700)),
        ) {
            io.pixdroid.core.ui.component.SiriGlow(intensity = busyLevel)
        }
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                val activeMode by io.pixdroid.core.domain.AssistantModeStatus.activeName.collectAsState()
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PixMascot(
                                size = 34.dp,
                                mood = when {
                                    uiState.voiceModeState.isActive -> PixMood.Listening
                                    uiState.statusLabel != null -> PixMood.Thinking
                                    else -> PixMood.Idle
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    uiState.conversations.firstOrNull { it.id == uiState.currentConversationId }
                                        ?.title?.takeIf { it.isNotEmpty() }
                                        ?: stringResource(R.string.chat_title),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Text(
                                    uiState.statusLabel
                                        ?: uiState.lastResponseMs?.let {
                                            stringResource(R.string.chat_answered_in, it / 1000f)
                                        }
                                        ?: activeMode
                                        ?: stringResource(R.string.chat_tagline),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    ),
                    actions = {
                        TextButton(onClick = { showChats = true }) {
                            Text(stringResource(R.string.chats_open), color = TextSecondary)
                        }
                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                painter = painterResource(LucideR.drawable.lucide_ic_settings),
                                contentDescription = stringResource(R.string.chat_settings),
                                tint = TextSecondary
                            )
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                ConnectionBanner(connectionState = uiState.connectionState)

                Box(modifier = Modifier.weight(1f)) {
                    val callName = remember { io.pixdroid.feature.chat.UserProfile.callName(context) }
                    val openedAt = remember { System.currentTimeMillis() }
                    val welcome = if (io.pixdroid.feature.chat.shouldWelcomeBack(uiState.messages.firstOrNull()?.timestamp, openedAt))
                        io.pixdroid.feature.chat.component.welcomeBackText(callName) else null
                    MessageList(
                        welcome = welcome,
                        messages = uiState.messages,
                        listState = listState,
                        isLoadingMore = uiState.isLoadingMore,
                        streamingText = uiState.streamingText,
                        onEdit = { viewModel.onEvent(ChatEvent.OnMessageEdit(it)) },
                        onReuse = { viewModel.onEvent(ChatEvent.OnMessageReuse(it)) },
                        ratings = ratings,
                        onRate = { msg, value ->
                            ratings = (ratings + (msg.id to value)).filterValues { it != 0 }
                            FeedbackStore.save(context, ratings)
                            when (value) {
                                0 -> FeedbackLog.remove(context, msg.id)
                                1 -> FeedbackLog.record(context, feedbackEntryFor(msg, uiState.messages, 1, "", ""))
                                else -> badRated = msg
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.messages.isEmpty(),
                        enter = androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.fadeOut(),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        EmptyChat(onSuggestion = { viewModel.onEvent(ChatEvent.OnMessageReuse(it)) }, callName = io.pixdroid.feature.chat.UserProfile.callName(context))
                    }
                }

                if (showChats) {
                    ChatsSheet(
                        chats = uiState.conversations,
                        currentId = uiState.currentConversationId,
                        messageMatches = uiState.chatSearchMatches,
                        onSearch = { viewModel.onEvent(ChatEvent.OnChatSearch(it)) },
                        onNew = { viewModel.onEvent(ChatEvent.OnNewChat) },
                        onSelect = { viewModel.onEvent(ChatEvent.OnSelectChat(it)) },
                        onRename = { id, t -> viewModel.onEvent(ChatEvent.OnRenameChat(id, t)) },
                        onPin = { id, p -> viewModel.onEvent(ChatEvent.OnPinChat(id, p)) },
                        onDelete = { viewModel.onEvent(ChatEvent.OnDeleteChat(it)) },
                        onDismiss = { showChats = false; viewModel.onEvent(ChatEvent.OnChatSearch("")) }
                    )
                }

                badRated?.let { bad ->
                    var debugAvailable by remember(bad.id) { mutableStateOf(false) }
                    LaunchedEffect(bad.id) { debugAvailable = runCatching { debugOn() }.getOrDefault(false) }
                    FeedbackDialog(
                        debugAvailable = debugAvailable,
                        onDismiss = { badRated = null },
                        onSave = { reason, note ->
                            FeedbackLog.record(context, feedbackEntryFor(bad, uiState.messages, -1, reason, note))
                            badRated = null
                        },
                        onSend = { reason, note, includeDebug ->
                            FeedbackLog.record(context, feedbackEntryFor(bad, uiState.messages, -1, reason, note))
                            val msgs = uiState.messages
                            scope.launch {
                                val log = if (includeDebug) runCatching { debugText() }.getOrNull() else null
                                HandOff.share(context, HandOff.buildFeedbackText(reason, note, bad, msgs, log))
                            }
                            badRated = null
                        }
                    )
                }

                uiState.stuckReason?.let { reason ->
                    SuggestionChip(
                        onClick = {
                            val text = HandOff.buildText(reason, uiState.messages)
                            HandOff.share(context, text)
                        },
                        label = { Text(stringResource(R.string.chat_ask_claude), color = TextPrimary) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }

                val waiting = uiState.waitingMs
                StatusIndicator(
                    steps = uiState.thoughts,
                    thinkingWord = io.pixdroid.feature.chat.component.rememberThinkingWord(),
                    label = if (waiting != null) {
                        stringResource(
                            R.string.chat_thinking_timer,
                            uiState.statusLabel ?: stringResource(R.string.chat_thinking),
                            waiting / 1000f
                        )
                    } else {
                        uiState.statusLabel
                    }
                )

                ImagePreviewRow(
                    images = uiState.pendingImages,
                    onRemove = { viewModel.onEvent(ChatEvent.OnImageRemoved(it)) }
                )

                MessageInput(
                    text = uiState.inputText,
                    onTextChanged = { viewModel.onEvent(ChatEvent.OnInputChanged(it)) },
                    onSendClick = { viewModel.onEvent(ChatEvent.OnSendClick) },
                    isBusy = uiState.waitingMs != null,
                    onStopClick = { viewModel.onEvent(ChatEvent.OnStopClick) },
                    onCameraClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED
                        ) {
                            launchCamera()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onGalleryClick = {
                        galleryLauncher.launch("image/*")
                    },
                    onMicClick = onMicClick
                )
            }
        }

        VoiceModeOverlay(
            state = uiState.voiceModeState,
            onClose = { viewModel.onEvent(ChatEvent.OnVoiceModeStop) },
            onInterrupt = { viewModel.onEvent(ChatEvent.OnVoiceModeInterrupt) },
            onCameraToggle = onVoiceCameraToggle,
            cameraCaptureManager = cameraCaptureManager
        )
    }
}

/** Builds the log entry for a rated answer: the nearest earlier user message is the question. */
internal fun feedbackEntryFor(
    answer: io.pixdroid.core.domain.model.ChatMessage,
    messages: List<io.pixdroid.core.domain.model.ChatMessage>,
    rating: Int,
    reason: String,
    note: String
): FeedbackEntry {
    val idx = messages.indexOfFirst { it.id == answer.id }
    val question = if (idx >= 0) {
        messages.drop(idx + 1).firstOrNull { it.sender == io.pixdroid.core.domain.model.MessageSender.USER }?.content.orEmpty()
    } else ""
    return FeedbackEntry(answer.id, rating, reason, note, question, io.pixdroid.feature.chat.component.stripCalendarCard(answer.content), System.currentTimeMillis())
}
