# MyAgent — Android AI coding-agent app

Kotlin + Jetpack Compose. Builds with `gradle assembleDebug` (JDK 17, Android SDK 35); CI builds a
debug APK on every push -> Actions -> Artifacts. The workflow lives at the repository root
(`.github/workflows/build.yml`) and runs in this directory.

## Layout
- `ui/` screens: Chats, Session, Settings (data-driven), Providers, Projects, Runtimes, Pulls, Usage — bottom tabs like the reference app
- `agent/` modes (Code/Plan/Review), session model, agent loop, tools, session manager
- `providers/` LLM providers (OpenAI-compatible first)
- `data/Workspace.kt` projects in `Documents/MyAgent` (All-files access)
- `runtime/` PRoot + Alpine shell runtime (see `docs/RUNTIME.md`)
- `scripts/fetch-proot.sh` fetches the arm64 PRoot binaries (run by CI before `assembleDebug`)
- `app/src/test/` JVM unit tests (`gradle testDebugUnitTest`)

## Build order
1. [x] Get the CI build green and install the APK. (`gradle assembleDebug` + `testDebugUnitTest` pass locally and in CI; install on a device still to do.)
2. [x] Providers + AgentLoop streaming into SessionScreen (text only) -- done, plus tool calls.
3. [x] File tools + Documents access, then todos / tool rows / queue / stop -- tools, todos, tool rows, queue, stop and steer are implemented; path guards live in `Workspace.resolveWithin`.
4. [ ] GitHub sign-in, commit & push tool, Pulls tab. (The unused stub was removed from the tree; re-add it when starting this step.)
5. [ ] Dictation, background service, settings persistence (provider settings + encrypted API key already persist; other settings and session persistence still TODO).
6. [ ] Last and hardest: on-device Node/Python/shell runtimes (Android blocks running downloaded binaries; needs a deliberate design).

## What exists now
- `providers/OpenAiCompatible.kt` -- SSE streaming adapter + `SseParser`; `Provider.kt` holds the normalized `ChatMessage`/`LlmEvent`/`ToolSpec` contract.
- `agent/AgentLoop.kt` -- streaming turn loop, tool execution, history repair after cancellation, retries (max 5), follow-up queue, stop, steer.
- `agent/FileTools.kt` + `agent/Tools.kt` -- file tools, `update_todos`, `ToolRegistry` (blocks writes in Plan/Review).
- `data/SettingsStore.kt` -- provider config in SharedPreferences, API key in EncryptedSharedPreferences.
- `ui/SessionScreen.kt`, `ui/ChatsScreen.kt`, `ui/ProvidersScreen.kt`, `ui/Theme.kt` -- live session UI wired to `SessionManager`.
- `app/src/test/...` -- JVM unit tests for the SSE parser, agent loop state transitions, and file tools.
