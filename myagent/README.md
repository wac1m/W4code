# W4 (MyAgent) — Android AI coding-agent app

Kotlin + Jetpack Compose. Builds with `gradle assembleDebug` (JDK 17, Android SDK 35); CI builds a
debug APK on every push -> Actions -> Artifacts. The workflow lives at the repository root
(`.github/workflows/build.yml`) and runs in this directory.

## Layout
- `ui/` screens: Chats, Session, Settings (data-driven), Providers, Projects, Runtimes, Pulls, Usage — bottom tabs like the reference app
- `agent/` modes (Code/Plan/Review), session model, agent loop, tools, session manager
- `providers/` LLM providers (OpenAI-compatible first)
- `github/` GitHub sign-in, REST Git Data push, sync/ignore helpers (`GitHubApi`, `GitHubPusher`, `GitHubSync`)
- `data/Workspace.kt` projects in `Documents/W4` (All-files access)
- `runtime/` PRoot + Alpine shell runtime (see `docs/RUNTIME.md`)
- `scripts/fetch-proot.sh` fetches the arm64 PRoot binaries (run by CI before `assembleDebug`)
- `app/src/test/` JVM unit tests (`gradle testDebugUnitTest`)

## GitHub sign-in

Open Settings -> GitHub (or the Pulls tab while signed out) and pick one:

- **Personal access token:** classic token with `repo` + `workflow` scopes, or a fine-grained token
  with Contents read/write. Paste it and Connect.
- **OAuth device flow:** create a GitHub OAuth App (Settings -> Developer settings -> OAuth Apps),
  enable Device Flow, and paste its Client ID into the app. GitHub requires an app-specific client
  ID, so the app cannot ship one generically.

The token is stored in `EncryptedSharedPreferences`. On a project's Changes tab, choose
`owner/repo` and branch, then Push to GitHub (or ask the agent to use `github_push`). Pushing syncs
the project's `repo/` folder through the REST Git Data API, respects `.gitignore`, skips `.git`,
and refuses to wipe the remote if `repo/` is empty.

## Build order
1. [x] Get the CI build green and install the APK. (`gradle assembleDebug` + `testDebugUnitTest` pass locally and in CI; install on a device still to do.)
2. [x] Providers + AgentLoop streaming into SessionScreen (text only) -- done, plus tool calls.
3. [x] File tools + Documents access, then todos / tool rows / queue / stop -- tools, todos, tool rows, queue, stop and steer are implemented; path guards live in `Workspace.resolveWithin`.
4. [x] GitHub sign-in, commit & push tool, Pulls tab -- PAT or OAuth device-flow sign-in (needs your own OAuth App client ID), `github_push` / `github_create_repo` agent tools, and an open-PR Pulls tab.
5. [ ] Dictation, background service, settings persistence (provider settings + encrypted API key already persist; other settings and session persistence still TODO).
6. [ ] Last and hardest: on-device Node/Python/shell runtimes (Android blocks running downloaded binaries; needs a deliberate design).

## What exists now
- `providers/OpenAiCompatible.kt` -- SSE streaming adapter + `SseParser`; `Provider.kt` holds the normalized `ChatMessage`/`LlmEvent`/`ToolSpec` contract.
- `agent/AgentLoop.kt` -- streaming turn loop, tool execution, history repair after cancellation, retries (max 5), follow-up queue, stop, steer.
- `agent/FileTools.kt` + `agent/Tools.kt` -- file tools, `update_todos`, `ToolRegistry` (blocks writes in Plan/Review).
- `data/SettingsStore.kt` -- provider config in SharedPreferences; API key and GitHub token in EncryptedSharedPreferences; per-project GitHub repo/branch target.
- `github/` + `agent/GitHubTools.kt` -- GitHub auth (PAT validation + OAuth device flow), `github_push` (REST Git Data API: blobs -> tree -> commit -> ref, `.gitignore` aware, no `git` binary needed), `github_create_repo`, open-PR search.
- `ui/GitHubScreen.kt`, `ui/PullsScreen.kt` -- GitHub sign-in/management screen and open pull request list; project Changes tab has Push to GitHub.
- `ui/SessionScreen.kt`, `ui/ChatsScreen.kt`, `ui/ProvidersScreen.kt`, `ui/Theme.kt` -- live session UI wired to `SessionManager`.
- `app/src/test/...` -- JVM unit tests for the SSE parser, agent loop state transitions, file tools, and GitHub API/sync/push/tools.
