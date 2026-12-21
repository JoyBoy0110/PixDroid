---
paths:
  - "cmd/**"
  - "pkg/**"
  - "Makefile"
  - "go.mod"
  - "go.sum"
---

# Go backend

## Architecture

- **Entry point**: `cmd/pixdroid/main.go` embeds the workspace files with `//go:embed`, then initializes and starts each service
- **`pkg/agent/`**: agent loop (call the LLM, run tools, repeat), context building, session management
- **`pkg/tools/`**: tool registry and every tool. Registered in `registry.go`, looped in `toolloop.go`; the `Tool` interface is in `types.go`
- **`pkg/bus/`**: message bus (routes messages between the Inbound and Outbound channels)
- **`pkg/channels/`**: messaging adapters (WebSocket, Telegram, Discord, Slack, WhatsApp, LINE)
- **`pkg/config/`**: JSON config plus environment binding with `caarlos0/env`. `migration.go` migrates the schema between versions
- **`pkg/providers/`**: LLM provider abstraction built on `any-llm-go`
- **`pkg/mcp/`**: Model Context Protocol client management

## Design patterns

### Tool interface hierarchy (Strategy pattern)
- `Tool`: base interface (`Name()`, `Description()`, `Parameters()`, `Execute()`)
- `ContextualTool`: for tools that receive the channel / chat ID (`SetContext()`)
- `ActivatableTool`: can be switched on or off by a condition (`IsActive()`)
- `AsyncTool`: runs asynchronously with a callback (`SetCallback()`)
- Go's implicit interfaces let each tool opt in to the features it needs

### ToolRegistry (Registry pattern)
- `map[string]Tool` + `sync.RWMutex` for thread safety
- `ExecuteWithContext()` tells ContextualTool and AsyncTool apart with type assertions

### ToolResult (result type)
- The `ForLLM` / `ForUser` / `Silent` / `IsError` / `Async` / `Media` fields control the output
- Constructors: `ErrorResult()`, `SilentResult()`, `AsyncResult()`, `UserResult()`
- Method chaining: `ErrorResult("msg").WithError(err)`

### Message bus (pub/sub)
- Buffered channels (capacity 100) route Inbound and Outbound messages
- `select` + `ctx.Done()` handles context cancellation

### Channel adapters
- `Channel` interface (`Start`, `Stop`, `Send`, `IsRunning`, `IsAllowed`)
- `Manager` creates them conditionally from the config (Factory pattern)
- A background goroutine dispatches Outbound messages

### State persistence (atomic write)
- Write a temp file, then replace with `os.Rename()` (crash safe)
- Both Session and State use this pattern

### Concurrency
- `sync.RWMutex`: protects reads and writes of Registry, Config, Session and State
- `atomic.Bool`: lock-free check of the AgentLoop's running state
- `sync.Map`: tracks per-session summarization
- `context.Context` for cascading cancellation, plus signal handling for graceful shutdown

### Three-layer config override
- Defaults → JSON file → environment variables (`caarlos0/env`), each overriding the last

### CGO_ENABLED=0
- Static linking keeps the binary portable everywhere, Android included

### Workspace limits
- File tools are restricted to `workspace_path` (security)

## Workspace files (`workspace/`)

Templates embedded in the binary with `//go:embed`:
- `IDENTITY.md`, `SOUL.md`, `AGENT.md`: the bot's personality and behavior guidelines
- `HEARTBEAT.md`: the heartbeat prompt

## Config migration

`pkg/config/migration.go` manages version-based schema migration.

- If `Config.Version` (the `config_version` JSON field) is lower than the `ConfigVersion` constant, migration runs automatically at startup
- Migration functions `migrateV0ToV1`, `migrateV1ToV2`, ... live in a slice and are applied in order
- To add a new field: (1) add it to `config.go`, (2) increment `ConfigVersion`, (3) set the default in a `migrateVxToVy` function
- The current version is the `ConfigVersion` constant in `pkg/config/migration.go`

## Development workflow

After changing code, run these to check it:
1. `make fmt`: format code
2. `make vet`: static analysis
3. `make test`: run tests (uses `testify`, many are table-driven)
4. `make build`: build check

When you change code, also update or add the related tests (`*_test.go`).
