# W4code — Pi-Bolt-inspired Coding Agent

W4code is a mobile-first AI coding-agent workspace inspired by the Pi-Bolt screenshots and workflow video.

The goal is not another chat wrapper. W4code should feel like a persistent development environment: inspectable tool execution, resumable sessions, task tracking, context visibility, project-aware instructions, background work, previews, and diff review.

## Core principles
1. Agent-first: messages steer work; the workspace and agent execution are the product.
2. Visible execution: commands, file edits, tests, and background jobs are inspectable.
3. Persistent work: sessions, tasks, and project instructions survive restarts.
4. Honest state: distinguish queued, running, succeeded, failed, cancelled, and needs-input.
5. Context transparency: show context/token/cache metrics only when actually provided.
6. Mobile-native ergonomics: dense technical information remains readable on a phone.
7. Human steering: interrupt, redirect, approve, retry, and inspect without losing the session.

## Reference UI inventory
- Session header: back, title, context ring/percentage, search, overflow.
- Activity transcript: agent updates, tool rows, terminal output, file edits, tests.
- Task checklist: completed, active, pending, collapsed remaining tasks.
- Session details sheet: context, token/cache stats, model, thinking mode, folder, runtime version, compact/rename/export.
- Working indicator and elapsed time.
- Preview chips and background-process summary.
- Follow-up banner and persistent composer with send/stop/queue states.
- Change summary and diff entry point.

See [PRODUCT_AND_UI_SPEC.md](docs/PRODUCT_AND_UI_SPEC.md) for detailed UX, component, architecture, security, roadmap, and acceptance criteria.

## Implementation sequence
1. App shell, navigation, theme tokens, responsive layout.
2. Session transcript and typed tool-event rows.
3. Task checklist and execution states.
4. Composer: send, queue, stop, attachment affordances.
5. Session details and context metrics.
6. Project/workspace selection and persistence.
7. Agent runtime adapter and safe tool execution.
8. Previews, background jobs, diffs, and Git workflow.
9. Reconnect, cancellation, recovery, and hardening.

## Non-goals for the first UI milestone
- Do not present a static mockup as a functioning agent.
- Do not expose hidden chain-of-thought; show concise progress summaries and observable tool activity.
- Do not fabricate provider metrics.
- Do not run arbitrary commands without a permission model.

This document establishes product direction; it does not claim that the application has already been implemented.
