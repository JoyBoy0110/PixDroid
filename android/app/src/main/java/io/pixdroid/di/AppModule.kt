package io.pixdroid.di

import androidx.room.Room
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import io.pixdroid.core.data.local.AppDatabase
import io.pixdroid.assistant.AccessibilityScreenshotSource
import io.pixdroid.assistant.DeviceController
import io.pixdroid.core.data.local.ImageFileStorage
import io.pixdroid.feature.chat.voice.ScreenshotSource
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.assistant.ToolRequestHandler
import io.pixdroid.core.data.repository.ChatRepositoryImpl
import io.pixdroid.core.data.repository.TtsCatalogRepositoryImpl
import io.pixdroid.core.data.repository.TtsSettingsRepositoryImpl
import io.pixdroid.core.domain.repository.ChatRepository
import io.pixdroid.core.domain.repository.TtsCatalogRepository
import io.pixdroid.core.domain.repository.TtsSettingsRepository
import io.pixdroid.core.domain.usecase.ConnectChatUseCase
import io.pixdroid.core.domain.usecase.DisconnectChatUseCase
import io.pixdroid.core.domain.usecase.LoadMoreMessagesUseCase
import io.pixdroid.core.domain.usecase.ObserveConnectionUseCase
import io.pixdroid.core.domain.usecase.ObserveMessagesUseCase
import io.pixdroid.core.domain.usecase.ObserveStatusUseCase
import io.pixdroid.core.domain.usecase.SendMessageUseCase
import io.pixdroid.backend.api.GatewaySettingsStore
import io.pixdroid.feature.chat.ChatViewModel
import io.pixdroid.feature.chat.SettingsViewModel
import io.pixdroid.feature.chat.voice.SpeechRecognizerWrapper
import io.pixdroid.feature.chat.voice.TextToSpeechWrapper
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.VoiceModeManager
import io.pixdroid.settings.AppSettingsViewModel
import io.pixdroid.settings.GatewaySettingsStoreImpl
import io.pixdroid.setup.SetupApiClient
import io.pixdroid.setup.SetupViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import androidx.core.content.edit
import java.util.UUID
import java.util.concurrent.TimeUnit

val appModule = module {
    // CoroutineScope
    single { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    // GatewaySettingsStore
    single<GatewaySettingsStore> { GatewaySettingsStoreImpl(androidContext(), get()) }

    // Room
    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "pixdroid.db"
        )// Never drop tables on a missing migration: chats are people's data.
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).build()
    }
    single { get<AppDatabase>().messageDao() }
    single { get<AppDatabase>().conversationDao() }

    // Ktor HttpClient
    single {
        HttpClient(OkHttp) {
            install(WebSockets)
            engine {
                preconfigured = OkHttpClient.Builder()
                    .pingInterval(30, TimeUnit.SECONDS)
                    .build()
            }
        }
    }

    // WebSocketClient
    single {
        val prefs = androidContext().getSharedPreferences("pixdroid", android.content.Context.MODE_PRIVATE)
        val clientId = prefs.getString("client_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit { putString("client_id", it) }
        }
        WebSocketClient(get(), get(), clientId, context = androidContext())
    }

    // ImageFileStorage
    single { ImageFileStorage(androidContext()) }

    // Repository
    single<ChatRepository> {
        val repo = ChatRepositoryImpl(get(), get(), get(), get(), get())
        val handler = ToolRequestHandler(
            context = androidContext(),
            deviceController = get(),
            screenshotSource = get(),
            setOverlayVisibility = {},
            onAccessibilityNeeded = {}
        )
        repo.onToolRequest = { request ->
            val response = handler.handle(request)
            if (response.success) response.result ?: "" else response.error ?: "unknown error"
        }
        repo
    }
    single<TtsSettingsRepository> { TtsSettingsRepositoryImpl(androidContext()) }
    single<TtsCatalogRepository> {
        TtsCatalogRepositoryImpl(androidContext(), get<TtsSettingsRepository>().ttsConfig, get())
    }

    // UseCases
    factory { SendMessageUseCase(get()) }
    factory { ObserveMessagesUseCase(get()) }
    factory { ObserveConnectionUseCase(get()) }
    factory { ObserveStatusUseCase(get()) }
    factory { io.pixdroid.core.domain.usecase.ObserveStreamingUseCase(get()) }
    factory { io.pixdroid.core.domain.usecase.ManageConversationsUseCase(get()) }
    factory { LoadMoreMessagesUseCase(get()) }
    factory { ConnectChatUseCase(get()) }
    factory { DisconnectChatUseCase(get()) }

    // Screenshot
    single { AccessibilityScreenshotSource() }
    single<ScreenshotSource> { get<AccessibilityScreenshotSource>() }

    // Device Controller (for Android tool)
    single { DeviceController() }

    // Voice
    factory { SpeechRecognizerWrapper(androidContext()) }
    single { TextToSpeechWrapper(androidContext(), get<TtsSettingsRepository>().ttsConfig) }
    single { CameraCaptureManager(androidContext()) }
    single { VoiceModeManager(get(), get(), get(), get(), get(), get()) }

    // Setup
    single { SetupApiClient(get()) }

    // ViewModel
    viewModel { ChatViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get()) }
    viewModel { AppSettingsViewModel(get(), get(), get()) }
    viewModel { SetupViewModel(get(), get()) }
}
