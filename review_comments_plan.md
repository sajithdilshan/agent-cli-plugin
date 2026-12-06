# Review Comments — Implementation Plan

## 1. Goal

Let the user leave Google-Docs-style comments on any file in the editor (code or markdown), review them in one place, and submit them as a single batch to an active agent session. After the batch is submitted, the comments disappear from the editors and the batch is saved as read-only history. The agent is asked to reply with a short summary for each comment.

## 2. User flow

1. Select text in an editor (or just put the caret on a line) → right-click → **Add Agent Comment** (or press the shortcut). A small popup opens with a text area. `⌘↩` / `Ctrl+Enter` saves and `Esc` cancels.
2. The comment appears as a highlight on the selected range, a gutter icon, and an inlay below the range showing the comment text. Clicking the gutter icon or the inlay opens the same popup to edit or delete it.
3. The **Review** view in the Agent CLI sidebar lists every pending comment grouped by file. Clicking a comment navigates to it.
4. Click **Submit** (in the Review view, the editor right-click menu, or via shortcut) → the Submit dialog opens with a session picker and an editable, pre-filled prompt → **Send**.
5. On Send: the batch is written to `.agent-cli/review/<timestamp>.json` plus a generated `<timestamp>.md`, the prompt is pasted into the chosen session and submitted, all pending comments are cleared from the editors, and the batch appears under **Sent** in the Review view.
6. The agent addresses the comments and replies with a per-comment summary (C1, C2, …) in the terminal.

Cancelling the dialog changes nothing.

## 3. Storage

All review data lives in the opened project, under `.agent-cli/`:

```
<project>/.agent-cli/
  .gitignore                    # contains "*" — written once by the plugin, never overwritten if present
  review/
    pending.json                # unsent comments; the only source the editors render from
    2026-12-06_14-30-12.json    # one sent batch (source of truth for the Sent list and "re-add")
    2026-12-06_14-30-12.md      # generated from the batch JSON at submit time; the agent may be pointed at it
```

- JSON is the source of truth. Markdown is only ever generated from it, never parsed back.
- Paths inside the JSON are relative to the project base directory and use `/` separators.
- Lines and columns are 1-based (as shown in the IDE). Internally the code converts to 0-based offsets.
- Files are written atomically (write `*.tmp`, then move), reusing the pattern in `HookInstaller.writeAtomic`.
- Retention: after each submit, keep the newest `reviewHistoryLimit` batches (default 50). Older ones are deleted, removing the `.json` and `.md` together.
- `pending.json` writes are debounced (~500 ms) and flushed on project close.

### 3.1 `pending.json`

```json
{
  "version": 1,
  "comments": [
    {
      "id": "6f1c2a9e-3b7d-4c55-9a0e-2d8f1b7c4e11",
      "file": "src/main/kotlin/org/sajith/agentcli/plugin/toolwindow/AgentCliPanel.kt",
      "range": { "startLine": 42, "startColumn": 5, "endLine": 48, "endColumn": 6 },
      "snippet": "private fun resumeSessionInPluginView(\n    agentType: AgentType,\n ...\n}",
      "contentHash": "fnv64:9a3e…",
      "text": "Extract the terminal creation into its own function, it's duplicated in AgentCliSessionFileEditor.",
      "createdAt": "2026-12-06T14:21:03Z",
      "updatedAt": "2026-12-06T14:22:40Z"
    },
    {
      "id": "0b9d7e52-8a41-4f3c-b6d2-7e1a5c9f2d30",
      "file": "README.md",
      "range": { "startLine": 10, "startColumn": 1, "endLine": 10, "endColumn": 87 },
      "snippet": "Agent CLI is the **ultimate**, most powerful way to run AI agents in your IDE!",
      "contentHash": "fnv64:41bc…",
      "text": "Tone this down, keep it factual.",
      "createdAt": "2026-12-06T14:25:11Z",
      "updatedAt": "2026-12-06T14:25:11Z"
    }
  ]
}
```

| Field | Purpose |
|---|---|
| `id` | Stable UUID, used for edit/delete and to map highlighters back to comments. |
| `file` | Project-relative path. |
| `range` | Last known location. Updated from the live `RangeMarker` whenever the document changes (debounced). |
| `snippet` | The exact selected text at the time the comment was made (or the whole line if nothing was selected). Used to re-anchor the comment and quoted in the prompt. Stored in full; selections longer than 20,000 characters can't be commented on. Only the prompt trims long snippets (§4.2). |
| `contentHash` | FNV-1a 64-bit hash of the whole document (one pass, no allocation, ~1 ms per MB) when `range` was last written. If the file on open still has this hash, `range` is trusted as-is; otherwise the comment is re-anchored by snippet (see §5.3). |
| `text` | The comment, plain text (newlines allowed). |
| `createdAt` / `updatedAt` | ISO-8601 UTC. |

Not stored: orphaned state. It is computed when the file is opened and shown in the UI only.

### 3.2 Sent batch `<timestamp>.json`

```json
{
  "version": 1,
  "id": "2026-12-06_14-30-12",
  "submittedAt": "2026-12-06T14:30:12Z",
  "session": {
    "pluginSessionId": "1765031100000",
    "agentType": "CLAUDE",
    "name": "Refactor panel",
    "agentSessionId": "a1b2c3d4-…"
  },
  "deliveredVia": "INLINE",
  "prompt": "<the final prompt text exactly as pasted, after user edits>",
  "comments": [
    { "label": "C1", "id": "6f1c…", "file": "src/main/kotlin/…/AgentCliPanel.kt", "range": { "startLine": 42, "startColumn": 5, "endLine": 48, "endColumn": 6 }, "snippet": "…", "text": "Extract the terminal creation…", "orphaned": false },
    { "label": "C2", "id": "0b9d…", "file": "README.md", "range": { "startLine": 10, "startColumn": 1, "endLine": 10, "endColumn": 87 }, "snippet": "…", "text": "Tone this down, keep it factual.", "orphaned": false }
  ]
}
```

- `label`s are assigned at submit time, ordered by `file` and then `startLine`.
- `deliveredVia` is `INLINE` (the comments block was pasted into the prompt) or `FILE` (the prompt pointed the agent at the `.md`; see §6.3).
- `orphaned: true` means the snippet could not be found in the file at submit time. The comment is still sent, flagged as such.

## 4. Prompt and generated markdown

### 4.1 Template (editable in settings)

One Submit sends exactly one prompt to one session. That prompt holds every pending comment across all files, numbered C1…Cn, ordered by file and then line. Files are not sent separately. The prompt is built from a user-editable template. The comments block itself is always generated by the plugin, so numbering and formatting stay consistent.

| Placeholder | Replaced with |
|---|---|
| `{{comments}}` | The generated comments block (§4.2) for inline delivery, or a one-line pointer to the `.md` file for file delivery (§6.3). |
| `{{count}}` | Number of comments in the batch. |
| `{{files}}` | Comma-separated list of the files, e.g. `AgentCliPanel.kt, README.md`. |
| `{{reviewFile}}` | Project-relative path of the generated `.md`, e.g. `.agent-cli/review/2026-12-06_14-30-12.md`. |

Unknown placeholders are left untouched. If the template has no `{{comments}}`, the block is appended at the end, so a template can't accidentally drop the comments.

Default template:

```
Address these review comments. Line numbers may be stale; find each spot by its quoted text. "(not found)" means the quoted text is gone; use judgement or say it no longer applies.
When done, reply one line per comment: C<n>: done | partial | skipped: what changed or why not.

{{comments}}
```

`{{count}}` and `{{files}}` are not in the default (they duplicate what the block already shows) but stay available for custom templates.

### 4.2 Generated comments block

The block is designed to be short to read and cheap in tokens:

- **Grouped by file.** A `## <project-relative path>` heading appears once per file, followed by that file's comments in line order. No blank lines inside a group; one blank line between groups.
- **One header line per comment:** `C<n> L<start>[-<end>]:`, with ` (not found)` before the colon for orphaned comments.
- **Quote:**
  - A single-line snippet of 160 characters or fewer, with no backticks, goes inline on the header line in backticks: ``C2 L10: `text` ``.
  - Anything else goes in a fenced block on the following lines. The fence language comes from the file extension (`kotlin`, `markdown`, `ts`, …). The fence is one backtick longer than the longest backtick run inside the snippet, so markdown files containing ``` don't break it.
  - Snippets over 8 lines are trimmed to the first 4 lines, a `…` line, and the last 2 lines. This is enough to locate the spot, and the agent can read the file for the rest. The full snippet is still stored in the JSON.
- **Comment:** on the next line, prefixed with `→ `. A multi-line comment keeps its line breaks, with continuation lines indented two spaces.

The `.md` file written to `.agent-cli/review/` is a short header (`# Review <id>`, submitted time, session name) followed by this same block.

### 4.3 Sample prompt (inline delivery, default template)

````
Address these review comments. Line numbers may be stale; find each spot by its quoted text. "(not found)" means the quoted text is gone; use judgement or say it no longer applies.
When done, reply one line per comment: C<n>: done | partial | skipped: what changed or why not.

## src/main/kotlin/org/sajith/agentcli/plugin/toolwindow/AgentCliPanel.kt
C1 L215-236:
```kotlin
private fun resumeSessionInPluginView(
    agentType: AgentType,
    sessionId: String,
    title: String?,
…
    terminals[session.id] = terminal
}
```
→ Extract the terminal creation into its own function; it's duplicated in AgentCliSessionFileEditor.
C2 L340: `// terminals[activeSessionId] here — the closing session was already removed from the map.`
→ Reword this comment, it's hard to follow.

## README.md
C3 L10: `Agent CLI is the **ultimate**, most powerful way to run AI agents in your IDE!`
→ Tone this down, keep it factual.
C4 L88 (not found): `See the Ghostty section below.`
→ Outdated, remove.
````

Expected agent reply, for reference:

```
C1: done: moved terminal construction into EmbeddedAgentTerminal.create(); both callers use it.
C2: done: reworded to explain the session is removed before this runs.
C3: done: now "Agent CLI runs AI agent CLIs inside your JetBrains IDE."
C4: skipped: the Ghostty reference was already removed.
```

Compared with the earlier draft, the instructions shrink from roughly 110 words to 45, each file path appears once instead of once per comment, and short quotes take one line instead of four.

### 4.4 Sample prompt (file delivery)

Same template, but `{{comments}}` becomes:

```
Comments are in .agent-cli/review/2026-12-06_14-30-12.md
```

## 5. Editor comments

### 5.1 Adding and editing

- **Add Agent Comment** action, registered in `EditorPopupMenu` with a keyboard shortcut. With a selection, the comment covers the selection. Without one, it covers the caret line.
- It opens `ReviewCommentPopup`: a lightweight `JBPopup` anchored under the range, holding a multi-line `JBTextArea`, **Save** (`⌘↩` / `Ctrl+Enter`), **Cancel** (`Esc`) and, when editing, **Delete**.
- Comments can only be added to files inside the project base directory. Files outside it (library sources, scratch files) get the action disabled, with a tooltip explaining why.

### 5.2 Rendering

`ReviewEditorDecorator` listens for editors via an `editorFactoryListener` and subscribes to `REVIEW_CHANGED_TOPIC`. For each pending comment in an open file, it adds:

| Element | Implementation |
|---|---|
| Range highlight | `MarkupModel.addRangeHighlighter` at `HighlighterLayer.SELECTION - 1`, with a subtle background and an underline tinted from the current theme (light and dark variants). |
| Gutter icon | A `GutterIconRenderer` on the first line. Tooltip shows the comment, click opens the edit popup. Icon: `AllIcons.General.Balloon`, or `AllIcons.General.Warning` when orphaned. |
| Comment text | A block inlay below the last line (`InlayModel.addBlockElement`) using a custom `EditorCustomElementRenderer`: rounded box, the comment icon, comment text wrapped to the editor width in the editor's UI font. Clicking it opens the edit popup. |

Decorations are tied to the editor's disposable and rebuilt from the store whenever the topic fires. The store is the only state; decorations are just a view of it.

### 5.3 Anchoring

When a file is opened (or its comments change), each comment is resolved against the current document by `ReviewAnchorResolver`. This is a pure function, unit-tested:

1. If the document hash equals `contentHash`, use `range` as-is.
2. Otherwise, find every exact occurrence of `snippet` and pick the one closest to the stored `startLine`.
3. Otherwise, try again ignoring whitespace differences (collapse runs of whitespace on both sides, map the match back to real offsets), again picking the closest.
4. Otherwise, mark the comment **orphaned**. It is drawn at the stored line (clamped to the document) with the warning gutter icon and a dimmed inlay, and shown with ⚠ in the Review view.

While the file is open, a `RangeMarker` tracks edits. On document changes (debounced), the current range and `contentHash` are written back to the store. If the marker becomes invalid or empty (the text was deleted, or the agent rewrote the file on disk and the IDE reloaded it), the comment is re-resolved with steps 2–4.

### 5.4 File moves, renames and deletes

A `BulkFileListener` updates `file` when a commented file is moved or renamed. When a commented file is deleted, its comments stay in `pending.json` and are shown as orphaned ("file deleted") in the Review view, where they can be deleted or submitted.

## 6. Submitting

### 6.1 Submit dialog (`SubmitReviewDialog`, a `DialogWrapper`)

- **Session**: combo box of open sessions from `SessionManager`, both tool-window and editor-hosted, shown as agent icon + name. The default is the most recently focused session. If no session is open, Send is disabled and the dialog says "Start a session first".
- **Attention warning**: if the selected session has `needsAttention`, an inline warning is shown: "This session is waiting for input (<attentionMessage>). Sending now may answer that prompt." Sending is still allowed.
- **Delivery**: radio buttons for *Paste comments into prompt* or *Point agent to review file*. It is pre-selected by size: file delivery when the comments block exceeds `reviewInlineMaxChars` (default 6,000), or when the session doesn't support bracketed paste (§6.3). Changing the choice regenerates the prompt, but only if the user hasn't edited it yet. Otherwise a confirmation asks before replacing their edits.
- **Prompt**: an editable, monospace, multi-line text area pre-filled from the template.
- **Buttons**: Send and Cancel.

With **Skip preview and send directly** enabled in settings, the dialog is skipped when there is exactly one obvious target (a single open session, or a recently focused one). Otherwise it is still shown so a session can be picked.

### 6.2 Send sequence (`ReviewSubmitter`)

1. Look up the target terminal in `SessionTerminalRegistry`. If it's gone (the session closed while the dialog was open), show an error and stop. Nothing changes.
2. Assign labels, re-resolve each comment against the current file content on disk or in the open document (refreshing line numbers and the orphaned flag), and build the batch.
3. Write `<id>.json` and `<id>.md` atomically. If this fails, show an error and stop. Pending comments are kept.
4. Paste the prompt into the terminal and submit it (§6.3).
5. Clear `pending.json` and fire `REVIEW_CHANGED_TOPIC`. Editors drop their decorations, and the Review view moves the batch to Sent.
6. Apply retention (delete batches beyond `reviewHistoryLimit`).
7. Bring the target session to the front (tool-window tab or editor tab) and focus its terminal.

### 6.3 Delivery into the terminal

A new project service, `SessionTerminalRegistry`, maps `pluginSessionId → EmbeddedAgentTerminal`. `EmbeddedAgentTerminal` registers itself on start and unregisters on dispose. It also records the last-focused session, used as the default target. This is needed because terminals currently live in two places (`AgentCliPanel.terminals` and `AgentCliSessionFileEditor`).

`EmbeddedAgentTerminal.sendPrompt(text: String)`:

- If the agent has bracketed paste enabled, write `ESC[200~` + text + `ESC[201~` to the PTY. After a short delay (~150 ms, so the agent finishes processing the paste), write `\r` to submit.
- Bracketed-paste support is detected on the JVM side by `BracketedPasteTracker`, which watches PTY output in `PtyBridge`'s reader for `ESC[?2004h` / `ESC[?2004l`. It keeps a small tail buffer so a sequence split across reads is still caught.
- If bracketed paste is **not** enabled, a multi-line paste would submit on the first newline. In that case file delivery is forced, and the prompt is flattened to a single line (newlines → spaces) before being written, followed by `\r`.
- Any `ESC[201~` inside the text is stripped, so the content can't end the paste early.

Claude Code and Codex enable bracketed paste. Cursor's `agent` needs checking during implementation; detection covers it either way.

## 7. Review view in the sidebar

### 7.1 Placement

`SessionSidebarPanel` has a vertical icon strip (**New Session**, **Refresh History**, **Collapse**) next to the list area (Active Sessions + History). The changes:

- Add a **Review Comments** toggle action to the strip, below Refresh History. Icon: `AllIcons.Toolwindows.ToolWindowMessages` (the IDE's standard messages icon), not an emoji.
- When pending comments exist, the icon shows a count badge (or the existing overlay dot when the count is too wide), reusing the strip's current overlay-dot logic.
- The list area becomes a `CardLayout` with two cards, `sessions` (current content, unchanged) and `review` (the new `ReviewSidebarView`). The toggle switches between them. The terminal stays visible.
- If the sidebar is collapsed when Review is toggled on (from the editor menu, say), it expands first.

### 7.2 `ReviewSidebarView`

```
Review Comments                         [Submit] [⋯]
▾ Pending (3)
   ▾ AgentCliPanel.kt
       L42–48  Extract the terminal creation into…
   ▾ README.md
       L10     Tone this down, keep it factual.
       ⚠ L88   Outdated, remove.            (orphaned)
▸ Sent (12)
   ▸ Dec 6, 14:30 · Refactor panel · 2 comments
```

- Built as a `Tree` with a `ColoredTreeCellRenderer`, with the file-type icon on file nodes, matching the existing sidebar look.
- **Pending**:
  - Double-click or Enter navigates to the comment.
  - Context menu offers Navigate, Edit, Delete.
  - The header `⋯` menu has **Delete All Pending** (asks for confirmation).
- **Sent** (newest first):
  - A batch node's context menu offers **Open Review File** (opens the `.md`) and **Delete**.
  - A comment node under a batch offers **Re-add as Pending**: it copies the comment (new id, same file/snippet/text) into pending and anchors it by snippet. It's disabled if the file no longer exists.
- Empty state: "No comments yet. Select code in an editor and choose Add Agent Comment."
- **Submit** is disabled when nothing is pending.

## 8. Settings

New fields in `AgentCliSettings.State` (application level):

| Field | Default | UI |
|---|---|---|
| `reviewPromptTemplate` | the default template (§4.1) | Multi-line monospace editor, with a **Reset to Default** link and a help line listing the placeholders. |
| `reviewSkipPreview` | `false` | Checkbox: "Send review comments without showing the prompt preview". |
| `reviewInlineMaxChars` | `6000` | Spinner: "Use a review file when comments exceed N characters". |
| `reviewHistoryLimit` | `50` | Spinner: "Keep the last N submitted reviews per project" (range 1–500). |

These go in a new **Review Comments** group in `AgentCliSettingsConfigurable`, with matching accessors following the existing pattern. A template saved as blank falls back to the default.

## 9. Code layout

New package `org.sajith.agentcli.plugin.review`:

| File | Responsibility |
|---|---|
| `model/ReviewModels.kt` | `ReviewComment`, `ReviewRange`, `PendingFile`, `ReviewBatch`, `BatchComment`, `SessionRef`, `DeliveryMode`. Gson-friendly data classes. |
| `ReviewStore.kt` | Project service. Loads and saves `pending.json` and batches, applies retention, writes `.agent-cli/.gitignore`, publishes `REVIEW_CHANGED_TOPIC`. All disk I/O runs off the EDT. |
| `ReviewAnchorResolver.kt` | Pure anchoring logic (§5.3). |
| `ReviewPromptBuilder.kt` | Pure: labels, comments block, markdown file, template substitution (§4). |
| `editor/ReviewEditorDecorator.kt` | Editor listener that adds and removes highlighters, gutter icons and inlays. |
| `editor/ReviewCommentInlayRenderer.kt` | Block-inlay renderer. |
| `editor/ReviewCommentPopup.kt` | Add/edit/delete popup. |
| `editor/ReviewFileListener.kt` | Handles moves, renames and deletes (§5.4). |
| `actions/AddReviewCommentAction.kt` | Editor action. |
| `actions/SubmitReviewAction.kt` | Opens the submit flow. Available from the editor menu, the Review view and Tools ▸ Agent CLI. |
| `submit/SubmitReviewDialog.kt` | §6.1. |
| `submit/ReviewSubmitter.kt` | §6.2. |

Changes to existing code:

| File | Change |
|---|---|
| `terminal/SessionTerminalRegistry.kt` (new) | Session → terminal lookup, last-focused tracking. |
| `terminal/BracketedPasteTracker.kt` (new) | Detects `?2004h/l` in PTY output. |
| `terminal/PtyBridge.kt` | Feeds output bytes to the tracker. |
| `terminal/EmbeddedAgentTerminal.kt` | Registers with the registry; adds `sendPrompt()` and a focus callback. |
| `toolwindow/SessionSidebarPanel.kt` | Review toggle action and badge, `CardLayout` for the list area. |
| `toolwindow/ReviewSidebarView.kt` (new) | §7.2. |
| `settings/AgentCliSettings.kt`, `AgentCliSettingsConfigurable.kt` | §8. |
| `META-INF/plugin.xml` | Actions (`AgentCli.AddReviewComment`, `AgentCli.SubmitReview`) in `EditorPopupMenu` and `ToolsMenu`, `editorFactoryListener`, project services. |
| `README.md`, `CLAUDE.md` | Document the feature and the new `review/` package. |

Threading:

- Store mutations happen on the EDT, with disk writes on a pooled thread via a debounced `Alarm`.
- The anchor resolver runs in a read action.
- PTY writes happen off the EDT. `PtyBridge.write` gets a lock so a paste can't interleave with keystrokes from the CEF thread, and the delayed `\r` is scheduled on a pooled thread.

## 10. Edge cases

- **The agent edits a commented file while comments are pending.** The IDE reloads the document, markers are invalidated, and comments are re-resolved by snippet (§5.3). This is the common case and must work smoothly.
- **Two comments on the same range.** Both are allowed, rendered as two stacked inlays, with one gutter icon showing a count.
- **Very large selections.** Selections over 20,000 characters are rejected with a message (§3.1).
- **Binary, very large (>5 MB) or non-text files.** Commenting is disabled.
- **Project without a base path (rare, e.g. the default project).** The feature is disabled.
- **`.agent-cli/review/` deleted externally.** It is recreated on the next write. History simply shows empty.
- **Corrupted JSON.** Log `[AgentCLI]` with a warning, rename the file to `*.corrupt-<timestamp>`, and start fresh. Never crash or overwrite silently.
- **Multiple IDE windows on the same project.** Not supported. Last write wins (same as other per-project plugin state).
- **The session closes between dialog open and Send.** Handled in §6.2 step 1.

## 11. Tests (JUnit 5, no IDE fixture needed)

- `ReviewPromptBuilderTest`:
  - placeholder substitution, unknown placeholders left alone;
  - the comments block is appended when `{{comments}}` is missing;
  - label ordering by file, then line;
  - fence escalation when the snippet contains ``` or ````;
  - fence language from the file extension;
  - grouping by file (each path printed once);
  - inline quote vs fenced quote thresholds (length, backticks, multi-line);
  - snippet trimming above 8 lines;
  - `(not found)` marker for orphaned comments;
  - inline vs file delivery output.
- `ReviewAnchorResolverTest`:
  - hash match uses the stored range;
  - exact match, and the nearest of several matches;
  - whitespace-insensitive match maps back to correct offsets;
  - no match → orphaned;
  - stored line beyond end of document is clamped.
- `ReviewStoreFilesTest` (temp dir; the file I/O helpers are kept separate from the service):
  - pending round-trip;
  - batch write produces matching `.json` + `.md`;
  - retention deletes the oldest pairs only;
  - `.gitignore` is created once and never overwritten;
  - a corrupt file is renamed aside.
- `BracketedPasteTrackerTest`:
  - on/off sequences;
  - a sequence split across two chunks;
  - unrelated escape sequences are ignored.

The UI parts (decorator, popup, dialog, sidebar) are verified manually in `./gradlew runIde`, with a checklist in the PR description.

## 12. Implementation phases

Each phase compiles, passes `./gradlew test ktlintCheck`, and can be reviewed on its own.

1. **Model and pure logic**: `ReviewModels`, `ReviewPromptBuilder`, `ReviewAnchorResolver`, plus their tests.
2. **Store**: `ReviewStore` with pending, batches, retention, `.gitignore` and the change topic, plus the file tests.
3. **Terminal delivery**: `SessionTerminalRegistry`, `BracketedPasteTracker`, `EmbeddedAgentTerminal.sendPrompt`, plus the tracker test.
4. **Editor**: add/edit popup, decorator (highlight, gutter, inlay), anchoring on open and on change, file move/rename/delete listener, the Add Agent Comment action.
5. **Sidebar**: Review toggle and badge in the icon strip, `CardLayout`, `ReviewSidebarView` with Pending and Sent.
6. **Submit**: dialog, submitter, the Submit action in all three places, settings fields and UI.
7. **Polish**: empty states, re-add from history, README/CLAUDE.md updates, manual QA checklist.

## 13. Open questions

1. **Shortcuts.** Proposed: Add Agent Comment `Ctrl+Alt+Shift+C` on Windows/Linux and `⌃⌥⇧C` on macOS; Submit has no default shortcut. Both must be checked against the default keymaps for conflicts; if they conflict, they stay unassigned and can be set in Keymap.
2. **Template scope.** The template is application-wide. Should a project be able to override it in the existing project settings page (`AgentCliProjectConfigurable`)? This is easy to add later.
3. **No open session.** Version 1 disables Send. A later version could offer "Start new <agent> session and send" once the agent's prompt is ready. That needs a reliable "ready" signal, which we don't have today.
4. **Comment authoring format.** Plain text for v1. Markdown in comments would render as plain text in the inlay but be passed through as-is to the agent.
