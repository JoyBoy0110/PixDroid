# PixDroid

Android AI assistant for my Galaxy S26 Ultra, a fork of ClawDroid. It replaces Bixby.

## Start of every session
- Read @.claude/lessons.md and follow it.
- If you can't read it, tell me.

## Rules
- Never push to main until I say "push". Finish, test, and commit locally.
- Releases go only through GitHub releases. Never send APK files in chat.
- Save versions as git tags (current builds are 1.1 to 1.3, no major version yet).
- Keep answers short and direct.
- End every report with the skills you actually used. If none, leave the line out.

## Models and delegation
You may delegate to subagents with a different model and effort when it helps. Assume I have budget unless I say otherwise.
- Hard debugging, architecture, or the 2.0 redesign: Opus, high effort.
- Simple or repetitive edits (renames, README, formatting, boilerplate): Haiku or Sonnet, low effort.
- Everything else: stay on the current model.

Before delegating, say in one line which model and effort you chose and why. Give subagents the full context they need, since they start fresh. If I say my usage is tight, stay on the cheaper model.

## Lessons
When you make a mistake or I correct you, add a short entry to .claude/lessons.md: what went wrong, the cause, and the rule for next time. Keep it short. Merge duplicates and delete outdated entries.

# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project overview

PixDroid is an Android AI assistant with a built-in Go backend. It has two parts: a single Go binary (agent loop, tool execution, LLM calls, messaging channels) and a Kotlin/Jetpack Compose front end (chat UI, voice mode, device automation).

## Vision

PixDroid is one strong AI assistant that can do anything the phone, the web and the owner's accounts make possible, and at the same time a full-featured chatbot (an all-in-one tool). The design principle is "build the capability first, then control it": provide every feature that could be wanted, and let the owner limit it by category, card, model and permission with on/off switches. New features are added as options with sensible defaults, never as something forced.

## Working rules

- Before changing code, always make a plan in plan mode and get the user's approval before implementing.
- When creating a PR, branch from the latest `main` and follow the template in `.github/pull_request_template.md`.
- When creating an issue, follow the templates in `.github/ISSUE_TEMPLATE/`.
- Everything written in the repository (code comments, documentation, commit messages) is in English. Other languages appear only where they are a feature of the app: translated UI strings, message catalogs, voice and wake-word matching, and test data for those.

## Build and test commands

### Go backend
```bash
make build          # build for the current platform
make build-all      # build for linux/{amd64,arm64,arm}
make test           # go test ./...
make check          # deps + fmt + vet + test
make vet            # static analysis
make fmt            # format code
make run            # build and run
```

Test one package: `go test ./pkg/tools/...`

### Android app
```bash
make build-android              # build the Go backend as jniLibs (all architectures)
make build-android-arm64        # arm64-v8a only
cd android && ./gradlew assembleEmbeddedDebug   # Embedded flavor (Go backend included)
cd android && ./gradlew assembleTermuxDebug      # Termux flavor (no backend)
```

## Communication

Android app ↔ Go backend: WebSocket (`ws://127.0.0.1:18793`)
Settings API: HTTP gateway (`127.0.0.1:18790`)

## Configuration

Config file: `~/.pixdroid/config.json`
Environment variables: override with the `PIXDROID_*` prefix (for example `PIXDROID_LLM_API_KEY`)
Versioning: the version string lives in the `/VERSION` file
Android tools: `tools.android.<category>.enabled` turns a whole category on or off (10 categories: alarm, calendar, contacts, communication, media, navigation, device_control, settings, web, clipboard)

## Localization (i18n)

Both the Go backend and the Android front end support English and Japanese.

### Go backend (`pkg/i18n/`)
- `i18n.T(locale, key)` / `i18n.Tf(locale, key, args...)` fetch a translation from the message catalog
- Fallback: the given locale → `"en"` → the key itself
- Messages: `messages_status.go` (status labels), `messages_config.go` (config schema labels), `messages_agent.go` (warnings and migrations)
- To add a language, add `register("xx", map[string]string{...})` to each message file

### How the locale travels
- Android → `locale` query parameter on the WebSocket connection → Go `metadata["locale"]` → read in the agent loop
- Android → `Accept-Language` header on the HTTP gateway → `handleGetSchema()` passes it to `BuildSchema(cfg, locale)`

### Android front end
- `app/src/main/res/values/strings.xml`: English (default)
- `app/src/main/res/values-ja/strings.xml`: Japanese
- `feature/chat/src/main/res/values/strings.xml`: English (chat module)
- `feature/chat/src/main/res/values-ja/strings.xml`: Japanese (chat module)
- In Compose use `stringResource(R.string.xxx)`; outside Composables use `context.getString(R.string.xxx)`

## GitHub templates and CI

### Issue templates (`.github/ISSUE_TEMPLATE/`)
- **Bug report** (`[BUG]` label): environment (PixDroid version, Go version, AI model, OS, channel) and steps to reproduce
- **Feature request** (`[Feature]` label): goal, proposal, impact (Core Feature / Nice-to-Have / Roadmap)
- **General Task** (`[Task]` label): purpose, to-do list, definition of done

### PR template (`.github/pull_request_template.md`)
- Type of Change: Bug fix / New feature / Documentation / Refactoring
- Linked Issue, Technical Context, Test Environment (hardware, OS, model, channel) and Proof of Work

### CI workflows (`.github/workflows/`)
- `pr.yml` / `go-build.yml`: Go build and test (on push and PR)
- `android-pr.yml` / `android-build.yml`: Android APK build
- `release.yml`: release automation with GoReleaser
- `version-bump.yml`: automatic PR that bumps the version number

## Regression ledger (never ship the same bug twice)

Every bug-fix or feature release must add an entry to `tests/regressions.json` (id / version / title / cause / expect, plus one way to reproduce it: `go_test`, `scenario` or `selftest`).
Add it with `./build/pixcheck add --id ... --version X.Y.Z --title ... --cause ... --expect ... [--send ... --reply-contains ... | --go-test TestName | --selftest name]`.
Before a release run `scripts/release-check.sh` (or `make regress`) to re-check every past fix. Scenarios that need a real model need `PIXCHECK_API_KEY` / `PIXCHECK_MODEL` / `PIXCHECK_BASE_URL` and the `--live` flag.
Items that can only be checked on a real phone are checked in the app under Debug > Self-test (the `selftest` name links them to the ledger).
