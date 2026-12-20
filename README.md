# W4code

A mobile-first AI coding-agent workspace for Android, built from the Pi-Bolt
screenshots and workflow: inspectable tool execution, resumable sessions, task
tracking, context visibility, project-aware instructions, background work,
previews and diff review.

## Contents

| Path | What it is |
|---|---|
| [`W4code_product_spec/`](W4code_product_spec/) | Product and UI specification — core principles, reference UI inventory, UX, architecture, security, roadmap and acceptance criteria. Start with [`docs/PRODUCT_AND_UI_SPEC.md`](W4code_product_spec/docs/PRODUCT_AND_UI_SPEC.md). |
| [`myagent/`](myagent/) | The Android app itself: Kotlin + Jetpack Compose scaffold (agent loop, LLM providers, tools, PRoot/Alpine runtime, GitHub sign-in, offline dictation). Build notes in its [`README.md`](myagent/README.md) and [`docs/RUNTIME.md`](myagent/docs/RUNTIME.md). |

## Status

`myagent/` has not been compiled yet; the CI workflow in
`myagent/.github/workflows/build.yml` builds a debug APK on every push and
uploads it as an Actions artifact. Getting that build green is the first step.