---
paths:
  - "android/**"
---

# Android front end

## Module layout

Gradle multi-module project:
- **`app/`**: Activity, Service, AccessibilityService, setup wizard
- **`backend/`**: Go backend loader (switches between the Embedded and Termux versions)
- **`core/`**: shared core (data / domain / ui layers)
- **`feature/`**: feature modules (chat)

## Build flavors

- `embedded`: includes the Go backend in jniLibs as `libpixdroid.so`
- `termux`: no backend (the Go binary runs separately in Termux)

## Tech stack

- Kotlin + Jetpack Compose (UI)
- Room (local DB, chat history)
- Koin (DI), defined in `app/src/main/java/io/pixdroid/di/AppModule.kt`
- kotlinx.serialization
- KSP (Kotlin Symbol Processing)
- Coroutines + StateFlow (async and reactive)

## Design patterns

### Clean Architecture layers
- **Domain** (`core/domain`): no Android dependencies. Interfaces, use cases, domain models
- **Data** (`core/data`): repository implementations, Room DAOs, WebSocket client, mappers
- **Presentation** (`feature/`, `app/`): Compose UI, ViewModels

### MVI/MVVM hybrid (ViewModel + StateFlow + sealed event)
- The `ChatUiState` data class is the single source of UI state
- `sealed interface ChatEvent` describes user actions in a type-safe way
- The ViewModel holds a `MutableStateFlow` and handles events in `onEvent()`

### Repository pattern
- `ChatRepository` interface (domain layer) → `ChatRepositoryImpl` (data layer)
- Exposes `StateFlow<List<ChatMessage>>` and `StateFlow<ConnectionState>` reactively
- Writes are `suspend fun`

### UseCase pattern
- Thin wrappers, called with `operator fun invoke()`
- Injected by Koin as `factory {}` (a new instance every time)

### Data mapping (three layers)
- **Entity** (Room DB) ↔ **DTO** (WebSocket) ↔ **Domain model**
- The `MessageMapper` object does all conversions in one place

### Backend lifecycle abstraction
- `BackendLifecycle` interface + `StateFlow<BackendState>` (STOPPED/STARTING/RUNNING/ERROR)
- `embedded` flavor: `EmbeddedBackendLifecycle` (starts Go inside the app)
- `termux` flavor: `NoopBackendLifecycle` (runs outside the app)

### Sealed interfaces
- `SttResult`, `ListState`, `SaveState` and others, for exhaustive pattern matching

### WebSocket communication
- `WebSocketClient` exposes `StateFlow<ConnectionState>` and `SharedFlow<WsOutgoing>`
- Automatic reconnect with exponential backoff
- Branches on message type (`status`, `tool_request`, `exit`, and so on)

## Development workflow

After changing code, run these to check it:
1. `cd android && ./gradlew lint`: lint checks
2. `cd android && ./gradlew test`: unit tests
3. `cd android && ./gradlew assembleEmbeddedDebug`: build check

When you change code, also update or add the related tests.
