# MyAgent — Android AI coding-agent app (scaffold)

Kotlin + Jetpack Compose. Not yet compiled: the first CI run will show what needs fixing (ask your AI to fix build errors from the log).

## Layout
- `ui/` screens: Chats, Session, Settings (data-driven), Pulls, Usage — bottom tabs like the reference app
- `agent/` modes (Code/Plan/Review), session model, agent loop, tools, background service
- `providers/` LLM providers (OpenAI-compatible first)
- `data/Workspace.kt` projects in `Documents/MyAgent` (All-files access)
- `github/` GitHub-only sign-in + commit/push via REST (no git binary)
- `voice/` offline English dictation (Vosk)
- `.github/workflows/build.yml` builds a debug APK on every push -> Actions -> Artifacts

## Build order
1. Get the CI build green and install the APK.
2. Providers + AgentLoop streaming into SessionScreen (text only).
3. File tools + Documents access, then todos / tool rows / queue / stop.
4. GitHub sign-in, commit & push tool, Pulls tab.
5. Dictation, background service, settings persistence.
6. Last and hardest: on-device Node/Python/shell runtimes (Android blocks running downloaded binaries; needs a deliberate design).

## Runtime + ICM workspace (added)
- `runtime/` PRoot + Alpine shell runtime (see docs/RUNTIME.md). `scripts/fetch-proot.sh` runs in CI.
- `data/IcmWorkspace.kt` each project is an ICM-style folder: CONTEXT.md, STATE.md, numbered stages. Modes map to stages (Plan=10-plan, Code=20-build, Review=30-review) and only those files are loaded as context.
- `runtime/RuntimeManager.install()` is now real: latest Alpine arm64 minirootfs -> SHA-256 check -> unpack -> apk add. `ui/RuntimesScreen` and the 4-tab `ui/ProjectScreen` (Sessions, Files, Changes, Terminal) follow the Pi-Bolt screenshots. Settings > Runtimes / Projects open them.
