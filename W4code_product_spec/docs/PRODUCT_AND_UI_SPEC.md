# W4code — Product, UX, and Technical Specification

**Document type:** Product requirements and implementation brief  
**Reference:** User-supplied Pi-Bolt mobile screenshots and short workflow video  
**Target:** Mobile-first coding-agent workspace, with responsive tablet/desktop adaptation

## 1. Product definition

W4code is a persistent workspace for directing an AI coding agent that can inspect a project, edit files, execute commands, run tests, manage background processes, and help review changes.

### Core loop
1. Select a project/workspace.
2. Start or resume an agent session.
3. Give a task or steer existing work.
4. Inspect progress through messages, tool events, and task state.
5. Review edits, tests, previews, jobs, and diffs.
6. Interrupt, redirect, approve, or continue.
7. Return later to durable session and project state.

**Positioning:** a mobile control plane for a real coding-agent runtime, not a chat UI with a code-themed skin.

### Product principles
- Execution is first-class.
- State must be truthful; do not show success before runtime confirmation.
- Sessions, tasks, and project configuration persist.
- Summaries first; details on demand.
- Human control is always available.
- Provider-specific metrics are optional and must never be fabricated.
- Touch-first mobile ergonomics.

## 2. What the reference screenshots establish

Visible interface patterns:
1. Dark Android shell with status bar and session header.
2. Session/project title such as Scratchpad or clips-factory.
3. Circular context indicator and percentage.
4. Back, search, and overflow controls.
5. Transcript mixing agent updates with compact tool-operation rows.
6. Tool rows such as Ran, Read, Edited, Wrote, with paths and optional change counts.
7. Expandable progress/status disclosures. W4code should show concise progress summaries, not private hidden reasoning.
8. Working indicator and elapsed time.
9. Task card with completed/active/pending rows and collapsed remainder.
10. Follow-up strip and bottom composer.
11. Model label near composer.
12. Session details sheet with context, token/cache statistics, model, thinking mode, folder, runtime version, Compact/Rename/Export.
13. Context compaction event.
14. Local preview chips such as localhost:5173.
15. Background-process summary.
16. Change summary with additions/deletions.

The reference does not establish its backend, storage, security model, runtime protocol, or reliability. Those are W4code design decisions.

## 3. Information architecture

Main areas:
- **Projects:** available workspaces and recent projects.
- **Sessions:** active and historical sessions grouped by project.
- **Session workspace:** primary transcript and controls.
- **Session details:** context, model, runtime, folder, and actions.
- **Project settings:** root directory, persistent instructions, environment, permissions, Git.

For the first milestone, prioritize Projects → Session Workspace. Avoid overbuilding navigation before the session experience works.

### Session workspace vertical layout
1. Native device status area.
2. Session header.
3. Scrollable transcript/activity timeline.
4. Task card, embedded or compact-expandable.
5. Preview/background/change chips.
6. Model/provider indicator.
7. Bottom composer.

The composer stays anchored above keyboard/safe area. Do not forcibly scroll to bottom while the user is reading older events; show a “new activity” affordance.

## 4. Screen specifications

### 4.1 Session workspace
**Header:** back, truncating session title, context ring/percentage if supported, search, overflow.

**Transcript event types:** user message, agent progress summary, tool invocation/result, file edit, terminal output, test summary, error/recovery, compaction, task card, preview/job chips, change summary.

**Tool row anatomy:** status icon; verb (Ran/Read/Edited/Wrote/Searched/Started); shortened path or command; optional duration/change stats; expand/collapse.

Expanded tool details show exact command/path and relevant output. Long output must have an explicit “show more” control.

**Working state:** running indicator, elapsed time, high-level activity label, stop action. Waiting for approval/input must not be mislabeled Working.

**Task card:** Todos title, completed/total count, expand/collapse, rows with pending/in-progress/completed/blocked/failed. Collapsed card summarizes hidden rows accurately.

**Composer:** add/attachment action, multiline input, optional voice input, send when idle, stop while running, queue follow-up during execution, visible removable/editable queued message, keyboard-safe layout.

### 4.2 Session details bottom sheet
- Context used / maximum, when provided.
- Progress bar.
- Input/output tokens.
- Cache read/write/hit ratio when available.
- Session statistics and cost clearly labelled as reported/estimated.
- Model/provider selector.
- Thinking mode when supported.
- Project folder and runtime version.
- Compact, Rename, Export; destructive actions require confirmation.

### 4.3 Project/workspace
- Recent projects, project name/root, last session.
- Git branch and dirty state if available.
- Open/resume session; start new session.
- Project instructions such as AGENTS.md.
- Environment/runtime status.
- Never run commands in an implicit or unexpected directory.

### 4.4 Activity/command detail
- Command/operation and working directory.
- Start time, duration, exit code, state.
- stdout/stderr distinction.
- Copy output, retry where safe, open related file/diff.
- Cancellation state.

### 4.5 Previews and background processes
Preview chip: running indicator, label, host/port, open action, stopped/error state.
Background chip: running/ended counts, process list, command, directory, job ID/PID where appropriate, duration, state, stop action.

### 4.6 Changes/diff
- Changed-file count, additions/deletions.
- File list and unified/split diff.
- Syntax highlighting, copy path, open file.
- Distinguish uncommitted from committed changes.

## 5. Visual language and design tokens

The reference uses near-black surfaces, restrained contrast, rounded cards, thin outlines, muted secondary text, and small green/gold status accents. Values below are initial design tokens, not claimed pixel measurements.

| Token | Value | Use |
|---|---|---|
| Background | #09090A | Main screen |
| Surface | #141416 | Cards/sheets |
| Elevated | #1C1C1F | Menus/selected rows |
| Border | #343438 | Subtle outlines |
| Primary text | #F1F1F2 | Main copy |
| Secondary | #A0A0A4 | Metadata |
| Tertiary | #707075 | Disabled/low priority |
| Success | #64C7A0 | Completed/healthy |
| Warning | #D5AD52 | Context warning |
| Error | #E27C7C | Failed/destructive |
| Accent | #B8A0FF | Optional highlight |

Typography:
- Sans-serif for UI; monospace for commands, paths, code, counters, terminal output.
- Medium/semibold session title; regular body; smaller muted metadata that remains legible.
- Avoid excessive bold.

Spacing and shape:
- Reference mobile frame: 390 px logical width.
- Main gutter: 16–20 px.
- Cards: 14–18 px radius.
- Header controls: about 44–48 px.
- 4 px spacing grid; common 8/12/16/24/32 px.
- Subtle borders; avoid heavy shadows.

Status must not rely on color alone:
- Success: check + Completed.
- Running: spinner + Running.
- Pending: hollow circle + Pending.
- Failed: error icon + Failed.
- Approval: lock/shield + Approval required.
- Cancelled: stop icon + Cancelled.

## 6. Reusable component inventory

1. SessionHeader
2. ContextRing
3. TranscriptList
4. UserMessage
5. AgentMessage
6. ProgressSummary
7. ToolCallRow
8. ToolResultPanel
9. CodeBlock
10. TerminalOutput
11. FileEditSummary
12. TaskChecklistCard
13. TaskRow
14. WorkingIndicator
15. QueuedFollowUpBanner
16. MessageComposer
17. ModelSelector
18. SessionDetailsSheet
19. ContextUsageCard
20. SessionMetricsGrid
21. PreviewChip
22. BackgroundJobsChip
23. BackgroundJobList
24. ChangeSummaryChip
25. DiffViewer
26. PermissionRequestCard
27. ErrorRecoveryCard
28. EmptyState
29. ConnectionStatusBanner
30. ConfirmationDialog

Use explicit idle/loading/running/success/error/disabled variants where relevant.

## 7. Interaction and state model

Session states:
`idle`, `queued`, `running`, `awaiting_input`, `awaiting_approval`, `cancelling`, `completed`, `failed`, `interrupted`, `reconnecting`.

Tool states:
`created`, `running`, `succeeded`, `failed`, `cancel_requested`, `cancelled`, `timed_out`.

Task states:
`pending`, `in_progress`, `completed`, `blocked`, `failed`, `cancelled`.

Composer rules:
- Idle + non-empty draft → Send.
- Running + non-empty draft → Queue follow-up (or explicitly support immediate steering).
- Stop tap → request cancellation; show cancelling until confirmed.
- Queued message is visible with edit/remove.
- Failed send preserves draft and offers retry.
- Reconnect preserves draft and reconciles server state before resend.

Session details:
- Compact requests runtime compaction; update metrics only after response.
- Rename validates and persists.
- Export includes transcript and relevant metadata.
- Model switch clarifies whether it affects current session or next turn.

Transcript:
- Append events; update status on existing event.
- Keep timestamps available.
- Copy output/paths.
- Preserve scroll when loading history.

## 8. Suggested technical architecture

Choose exact stack after inspecting the repository and deployment target. The screenshots do not reveal the original stack.

**Client UI:** responsive app shell, timeline renderer, composer, task controls, session details, previews/process surfaces.

**Application/API:** auth/workspace authorization, project/session CRUD, message submission/queue, event stream, approvals, export, diff metadata.

**Agent orchestration:** Pi or other runtime adapter, provider adapter, prompt/context assembly, event normalization, tool lifecycle, cancellation/timeouts, compaction.

**Execution:** isolated workspace, filesystem, command runner, background process manager, preview server manager, resource limits and cleanup.

**Persistence:** users/workspaces/projects, sessions/messages, structured tool events, task state, process metadata, project instructions, audit log.

### Normalized event contract

The UI should consume normalized events instead of coupling to raw model/provider output. Proposed TypeScript contract:

```ts
type AgentEvent =
  | { type: "assistant.message.delta"; sessionId: string; messageId: string; delta: string }
  | { type: "assistant.message.completed"; sessionId: string; messageId: string }
  | { type: "agent.status"; sessionId: string; status: SessionStatus; label?: string }
  | { type: "tool.started"; sessionId: string; toolCallId: string; tool: string; title: string }
  | { type: "tool.output"; sessionId: string; toolCallId: string; stream: "stdout" | "stderr"; chunk: string }
  | { type: "tool.completed"; sessionId: string; toolCallId: string; exitCode?: number; durationMs?: number }
  | { type: "tool.failed"; sessionId: string; toolCallId: string; error: string }
  | { type: "task.updated"; sessionId: string; taskId: string; status: TaskStatus; title: string }
  | { type: "context.updated"; sessionId: string; used?: number; limit?: number; metrics?: ContextMetrics }
  | { type: "preview.updated"; sessionId: string; previewId: string; status: string; url?: string }
  | { type: "background_job.updated"; sessionId: string; jobId: string; status: string }
  | { type: "changes.updated"; sessionId: string; additions: number; deletions: number; filesChanged?: number };
```

This is a W4code proposal, not Pi's claimed native schema. Map runtime events through an adapter.

Persistence must be server/runtime-owned for long-running work. Persist session identity, messages, tool events/status, tasks, context snapshots when available, jobs, previews, project root/instructions references, and permission audit events.

## 9. Security and reliability

A coding agent has filesystem and shell access. Treat it as privileged execution.

- Isolate workspaces and enforce project-root boundaries.
- Do not expose host secrets/environment variables in logs by default.
- Use scoped Git credentials.
- Define command/tool approval policies.
- Confirm destructive/high-impact operations.
- Audit approval decisions.
- Enforce process timeouts and CPU/memory/disk limits.
- Sanitize terminal output.
- Keep preview services private by default.
- Authorize every session/workspace API.
- Use secure transport and short-lived tokens.
- Make cancellation observable.
- Reconcile state after reconnect.
- Use idempotency keys to avoid duplicate sends/tool runs.
- Preserve drafts during network failures.

Clearly distinguish proposed action → approval requested → execution started → execution completed → result verified.

## 10. MVP milestones

### M1 — High-fidelity session UI
Dark shell, header/context ring, transcript/tool rows, expandable output, task card, status/error states, composer send/stop/queue, details sheet with clearly labelled fixture metrics.

**Exit:** deterministic fixtures drive UI; scrolling, expansion, keyboard and state transitions are tested.

### M2 — Durable sessions
Create/list/resume, persist messages/events, reconnect/replay, rename/export, project association, draft and queue persistence.

**Exit:** closing/reopening the client does not lose transcript or session state.

### M3 — Runtime integration
Runtime adapter, provider selection, tool streaming, stop/cancel, structured tasks, supported context metrics, compaction.

**Exit:** a real task can inspect, edit, run, test, and report results through the UI.

### M4 — Workspace features
Project instructions, Git status/diffs, preview lifecycle, background process list, file browser/diff viewer.

**Exit:** user can inspect actual project changes from phone.

### M5 — Hardening
Permissions, resource limits, recovery/reconnect, accessibility, observability, automated tests, deployment.

## 11. Acceptance criteria

**Workspace**
- Header truncates without overlapping actions.
- Context indicator is hidden or unavailable when metrics are absent.
- Long transcript does not render all history at once.
- Tool rows expand/collapse and output can be copied.
- New events do not steal scroll position.
- Running, failed, and cancelled states are distinct.

**Tasks**
- Counts match task states.
- Active task is clear.
- Collapsed summary is accurate.
- Updates do not duplicate tasks.

**Composer**
- Empty drafts cannot be sent.
- Running exposes stop/cancel.
- Queued follow-up is visible/removable.
- Network errors preserve draft.
- Keyboard does not cover input.

**Details**
- Context percentage uses real values.
- Unsupported metrics are omitted.
- Model/thinking configuration reflects effective settings.
- Compact/rename/export expose loading, success, and failure states.

**Jobs/previews**
- Counts match underlying process list.
- Stopped preview is not shown as live.
- Preview URL appears only after readiness.
- Stop action reports actual result.

**Persistence**
- Session survives app restart.
- Reconnect reconciles missed events.
- Retried send does not duplicate messages or tool execution.

## 12. Suggested repository structure

Adapt to existing stack; this is a logical suggestion:

```text
W4code/
├── README.md
├── docs/
│   ├── PRODUCT_AND_UI_SPEC.md
│   ├── ARCHITECTURE.md
│   ├── EVENT_CONTRACT.md
│   ├── SECURITY_MODEL.md
│   └── ROADMAP.md
├── apps/
│   └── mobile-or-web/
├── packages/
│   ├── ui/
│   ├── agent-contracts/
│   └── runtime-adapters/
├── services/
│   ├── sessions/
│   ├── orchestration/
│   └── execution/
└── tests/
    ├── fixtures/
    └── integration/
```

## 13. Open technical decisions

1. Android-only, mobile web/PWA, or responsive web?
2. Pi runtime local, remote, or per-workspace container?
3. Required model providers and auth?
4. Workspace mounting and isolation strategy?
5. Which tools require approval?
6. WebSocket, SSE, or other event transport?
7. Database and object storage?
8. Preview local-only, tunneled, or hosted?
9. Limits for concurrent jobs, CPU, memory, and disk?
10. Which features must work offline?

Do not block the UI milestone on all decisions. Use typed fixtures and a mock event stream while the runtime contract is finalized.

## 14. Instructions for the coding agent

- Read this spec before editing.
- Inspect the actual repository and report its current stack before suggesting migrations.
- Preserve existing working code; do not replace the project wholesale.
- Implement one milestone at a time.
- Use reusable components and typed state models.
- Keep provider-specific behavior behind adapters.
- Use deterministic fixtures for UI work.
- Test state transitions and event replay.
- Never fabricate execution success or token metrics.
- Do not expose hidden model reasoning; show concise summaries and observable tool activity.
- Run formatting, lint, tests, and production build where configured.
- Report changed files, commands, test results, limitations, and next task.

## 15. Reference-derived design summary

**Top:** session identity, context awareness, navigation/actions.  
**Middle:** readable activity timeline where natural language, tool calls, edits, and tasks coexist.  
**Bottom:** persistent steering composer that adapts to idle/running/awaiting-input states.  
**Supporting surfaces:** session metrics, project instructions, background jobs, previews, and diffs.

Reproduce the workflow and information hierarchy—not merely rounded cards and a black background.
