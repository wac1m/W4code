# W4code

A mobile-first AI coding-agent workspace for Android, built from the Pi-Bolt
screenshots and workflow: inspectable tool execution, resumable sessions, task
tracking, context visibility, project-aware instructions, background work,
previews and diff review.

## Contents

| Path | What it is |
|---|---|
| [`W4code_product_spec/`](W4code_product_spec/) | Product and UI specification — core principles, reference UI inventory, UX, architecture, security, roadmap and acceptance criteria. Start with [`docs/PRODUCT_AND_UI_SPEC.md`](W4code_product_spec/docs/PRODUCT_AND_UI_SPEC.md). |
| [`myagent/`](myagent/) | The Android app itself: Kotlin + Jetpack Compose (streaming agent loop, OpenAI-compatible providers, file tools, PRoot/Alpine runtime, GitHub sign-in and push). Dictation and background service are planned. Build notes in its [`README.md`](myagent/README.md) and [`docs/RUNTIME.md`](myagent/docs/RUNTIME.md). |

## Quick start

Requires JDK 17 and Android SDK 35.

```bash
cd myagent
bash scripts/fetch-proot.sh
gradle testDebugUnitTest
gradle assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

The debug APK installs as `dev.myagent.app` (label `MyAgent`, version `0.1.0`).

## Status

`myagent/` compiles: `gradle assembleDebug` produces `app/build/outputs/apk/debug/app-debug.apk`
(the root workflow runs `scripts/fetch-proot.sh` first to bundle PRoot). Build-order steps 1-4 are done:

- **Providers + agent loop:** OpenAI-compatible streaming adapter (DeepSeek / OpenRouter / OpenAI
  presets), SSE parsing, tool-call round trips, token/cache usage when reported, transient-error
  retries, queue follow-up, stop, steer.
- **Tools:** `read_file`, `list_dir`, `grep`, `write_file`, `edit_file`, `update_todos` and
  `run_shell` (PRoot runtime), with project-root path guards and read-only enforcement in Plan/Review.
- **GitHub:** sign in with a personal access token or OAuth device flow (bring your own OAuth App
  client ID), encrypted token storage, per-project repo/branch targets, `github_push` /
  `github_create_repo` agent tools using the REST Git Data API (no `git` binary required), Push to
  GitHub from a project's Changes tab, and a Pulls tab listing your open pull requests.
- **UI:** dark token theme, live session transcript (streaming text, collapsible thought, expandable
  tool rows with copy, error cards), todo card, queued-message chips, mode switcher, composer
  send/stop/queue, session details sheet (rename/export, reported metrics only), Providers settings
  screen with the API key in encrypted storage.

Known gaps: sessions are in memory only (no persistence across restarts yet), no dictation or
background service, no context compaction, and the PRoot runtime has not been tested on a real arm64
phone. Run unit tests with `gradle testDebugUnitTest`.

## License

[MIT](LICENSE) — free to use, modify, distribute, or sell.
