# Review Comments in Markit — Implementation Plan

## 0. Context for the implementing session

This plan is meant to be implemented in a fresh session. Everything needed is in this file plus the two repositories.

### 0.1 Repositories

| Plugin | Path | Plugin id | Current version | Role here |
|---|---|---|---|---|
| Agent CLI | `~/code/agent-cli-plugin` | `org.sajith.agentcli.plugin` | 1.3.0 (released) | Owns review comments; gains a public API (1.4.0). |
| Markit Editor | `~/code/markdown-plugin` | `org.sajith.markdown.plugin` | 1.2.0 | Typora-style markdown editor; gains review comment UI via that API. |

Both target IntelliJ Platform 2026.1, builds 261–263.*, Kotlin, JVM 17, Gradle Kotlin DSL. Both are developed on `main` directly (no feature branches).

### 0.2 How the existing review comments feature works (Agent CLI 1.3.0)

The original design is in `docs/review_comments_plan.md` (same folder as this file); read §3–§7 of it for details. In short:

- Comments are stored per project in `<project>/.agent-cli/review/pending.json` and, after Submit, as `<timestamp>.json` + `<timestamp>.md` per batch.
- Key code in `src/main/kotlin/org/sajith/agentcli/plugin/`:

| File | What it does today |
|---|---|
| `review/model/ReviewModels.kt` | `ReviewComment` (id, file, 1-based `ReviewRange`, snippet, contentHash, text, timestamps), `ReviewBatch`, `BatchComment`. |
| `review/ReviewStore.kt` | Project service; in-memory pending list + sent batches; `add/update/updateAll/remove/removeAll`, `commentsForFile(path)`, `orphanedIds`, `updateOrphaned(...)`, `commitBatch(...)`; fires `REVIEW_CHANGED_TOPIC` on the EDT; debounced save on a pooled thread. |
| `review/ReviewAnchorResolver.kt` | Pure: `resolveAll(text, comments)` → `Resolution(anchors: Map<id, Anchor.Found/Orphaned>, contentHash)`: hash match → stored range; else exact snippet nearest the stored line; else whitespace-insensitive; else orphaned. |
| `review/LineIndex.kt`, `ContentHash.kt`, `NormalizedText.kt` | Pure helpers (offset ↔ line/column, FNV-1a hash, whitespace collapsing). |
| `review/ReviewPaths.kt` | Project-relative paths; `isCommentable(project, file)` (in project, text, ≤ 5 MB, not under `.agent-cli/`). |
| `review/editor/EditorReviewDecorations.kt` | **Per IntelliJ editor**: diff-based drawing (highlighter, gutter icon, block inlay) **and** position tracking: anchors new comments in a non-blocking read action, re-anchors on `isWholeTextReplaced` or lost markers, writes range/snippet/hash back to the store after edits (500 ms debounce). Phase 1 splits this. |
| `review/editor/ReviewEditorDecorator.kt` | Project service; attaches decorations to every `EditorKind.MAIN_EDITOR` of a commentable file (via `EditorListener`, an `editorFactoryListener` in `plugin.xml`); `editComment(editor, id)` opens the popup. |
| `review/editor/ReviewCommentPopup.kt` | Add/edit popup (`show(editor, belowLine, initialText, onSave, onDelete)`); Ctrl/⌘+Enter saves. |
| `review/editor/ReviewCommentInlayRenderer.kt`, `ReviewGutterIconRenderer.kt`, `DocumentRanges.kt` | Rendering helpers; `Document.reviewRangeOf(start, end)`. |
| `review/editor/ReviewFileListener.kt` | Updates stored paths on rename/move. |
| `review/actions/AddReviewCommentAction.kt` | Needs `CommonDataKeys.EDITOR`; selection or caret line; 20,000-char limit; opens the popup; `store.add(...)`. Shortcut `ctrl alt shift M` (`$default`; ⌘⌥⇧M on macOS). |
| `review/actions/SubmitReviewAction.kt`, `review/submit/*` | Submit flow (unchanged by this plan). Shortcut `ctrl alt shift ENTER`. |
| `toolwindow/review/ReviewNodeActions.kt` | Review sidebar actions; **Go to Comment** uses `OpenFileDescriptor(project, file, line, column)` + `openTextEditor`. |

### 0.3 Facts about Markit that shape this plan

- Rendered view = CodeMirror 6 in JCEF. Web sources in `src/main/web/src/` (`index.js` exports `window.createMarkitEditor(options)`; extensions: `livePreview.js`, `reveal.js`, `tables.js`, `mermaid.js`, `images.js`, `widgets.js`, `frontmatter.js`, …). The bundle `src/main/resources/markit/markit-editor.js` is **committed** and rebuilt with `./gradlew buildWebEditor` (runs `npm ci && npm run build` in `src/main/web`).
- Kotlin side: `editor/MarkdownFileEditor.kt` (FileEditor; holds the `Document`; JS → Document writes debounced 300 ms in `onEditorContentChanged` via `writeAlarm`; Document → JS via `MarkdownDocumentChangeListener` → `panel.setContent(document.text)`), `editor/MarkdownPanel.kt` (JBCefBrowser; one `JBCefJSQuery` per callback: editorReady, contentChanged, focus, blur, image, script, cursor), `editor/web/MarkdownBridgeScriptBuilder.kt` (bootstrap JS that creates the editor and wires the queries into `options`), `MarkdownFileEditorProvider.kt` (`PLACE_BEFORE_DEFAULT_EDITOR`, so the IDE also creates the normal text editor tab for the same file; `.md`/`.markdown`, < 2 MB).
- **Important:** `onEditorContentChanged` writes with `document.setText(markdown)`, i.e. a **whole-text replace on every edit made in Markit**. With review comments this would invalidate range markers and force a snippet re-anchor after every keystroke batch. Phase 4 changes it to a minimal replace (`document.replaceString(start, oldEnd, inserted)`, computed like `minimalChange` in `index.js`), which also keeps the code editor's caret and folding stable.
- Markit has no unit tests yet and no JS test runner.

### 0.4 Working conventions (both repos)

- Work phase by phase (§10). At the end of each phase: write the tests, have a **Haiku subagent** run `./gradlew test ktlintCheck --continue` (Agent CLI; for Markit `./gradlew test` plus `npm test` in `src/main/web` once it exists) and report results, fix failures, then **commit to `main`** with a message like `review comments api: … (phase N)`.
- **Never launch the IDE** (`runIde`); the user tests manually at the end. Finish with a manual test checklist.
- Code must be easy for a human to review and maintain: small focused files, KDoc on every class explaining why, no clever tricks.
- Never block the EDT: no disk I/O, document hashing or anchoring on the EDT; use non-blocking read actions / pooled threads, as the existing code does.
- Log messages are prefixed `[AgentCLI]` (Agent CLI) and `[Markit]` (Markit).
- Output is limited to ~4096 tokens per response: write large files in several smaller steps.
- Agent CLI uses ktlint (`./gradlew ktlintFormat` before checking).

### 0.5 Releasing

- **Agent CLI:** add `changelog/<version>.md` (copy the format of `changelog/1.3.0.md`) in its own commit, then a final commit `release version 1.4.0` that updates `gradle.properties` (`pluginVersion`), `plugin.xml` (`<version>` and a new `<h3>1.4.0</h3>` change-notes block), `CLAUDE.md` and `README.md` version mentions. The version bump **must be the last commit**: `.github/workflows/publish.yml` only publishes when `pluginVersion` differs from `HEAD~1`. Don't push; the user pushes.
- **Markit:** follow `RELEASE_GUIDELINE.md` in that repo (version in `gradle.properties`, `changelog/<version>.md`, `<h3>` block in `plugin.xml` change-notes; its CI uses the same `HEAD~1` check, so the bump is the last commit there too). Don't push.

## 1. Goal

Make review comments work in the rendered (Typora-style) view of the **Markit Editor** plugin (`~/code/markdown-plugin`), with the same behaviour as in the code editor:

- Select text in the rendered view → **Add Agent Comment** (same action, same `⌘⌥⇧M` / `Ctrl+Alt+Shift+M` shortcut, also from the right-click menu).
- Comments are drawn in the rendered view: a highlight on the commented text, a small marker in the left margin, and a comment box below the block. Clicking the box or marker opens the same edit popup.
- Comments follow their text while the file changes, whether the edit happens in Markit, in the code editor, or on disk by the agent.
- The Review sidebar, Submit, history and the prompt sent to the agent work unchanged; they don't care which editor a comment was made in.
- Markit keeps working on its own: everything here is active only when Agent CLI is installed.

Non-goals: Markit gets no review logic of its own (no storage, anchoring, prompt building or submit). Agent CLI stays the single owner of review data.

## 2. Why this is feasible

Markit's rendered view is a CodeMirror 6 editor running in JCEF. Its text **is the markdown source**: live preview only hides syntax and replaces some blocks (tables, images, diagrams) with widgets. The IntelliJ `Document` and the CodeMirror document are kept in sync (JS → IDE: full text on change, debounced; IDE → JS: minimal diff). So a character offset means the same thing in both, once pending edits are flushed. Review comments are stored as source ranges, so no mapping layer between "rendered" and "source" positions is needed.

## 3. Architecture

```
              ┌──────────────────────── Agent CLI ────────────────────────┐
              │ ReviewStore (pending.json, batches)                        │
              │ DocumentReviewTracker  ← one per open Document             │
              │   RangeMarkers, re-anchoring, write-back of ranges         │
              │        ▲                       ▲                           │
              │ EditorReviewDecorations   AgentReviewApi (public)          │
              │ (code editor highlights)  comments(file), add/update/      │
              │                           remove, popups, change listener  │
              └──────────────────────────────────▲─────────────────────────┘
                                                 │ optional dependency
              ┌──────────────────────── Markit ──┴─────────────────────────┐
              │ AgentCliReviewIntegration (loaded only with Agent CLI)     │
              │   pushes comments to the page, provides REVIEW_TARGET,     │
              │   opens popups on click                                     │
              │        ▲  JCEF bridge (JSON)                               │
              │ CodeMirror review extension (highlight, marker, box)       │
              └────────────────────────────────────────────────────────────┘
```

Two rules keep this simple:

1. **Positions are tracked once, per document, in Agent CLI.** Today a comment's position is kept up to date by the IntelliJ editor that shows it. A markdown file open only in Markit has no IntelliJ editor, so tracking moves to the document level and every view (code editor, Markit) only draws what the tracker says.
2. **Markit only draws and reports selections.** It never computes anchors or writes review files.

## 4. Agent CLI changes (release 1.4.0)

### 4.1 Document-level tracking (`review/tracking/DocumentReviewTracker.kt`)

Moves the position logic that lives in `EditorReviewDecorations` today (anchoring, range markers, re-anchoring after the agent rewrites the file, writing ranges back to the store) into one object per `Document`.

- **Lifetime.** `ReviewTrackers` (project service) hands out trackers with reference counting: `acquire(document, disposable)`. Each code editor and each Markit editor acquires one; the tracker is disposed when the last user goes away. A file open in both views shares one tracker.
- **State.** For each pending comment of the file: a `RangeMarker` on the document (not on an editor), plus an orphaned flag. Orphaned comments keep the stored start line.
- **Anchoring.** Unchanged algorithm (`ReviewAnchorResolver`), still in a non-blocking read action on a pooled thread. New comments, and all comments after `isWholeTextReplaced`, are anchored by snippet.
- **Write-back.** On document changes (debounced 500 ms) the tracker writes the current range, snippet and content hash back to the store, exactly as `EditorReviewDecorations.syncAfterEdit` does now.
- **Notifications.** A tracker fires `TRACKER_CHANGED` (per-document listener list, EDT) whenever a comment's resolved range or orphaned state changes, so views can redraw without re-reading the store.

Sketch (names are suggestions):

```kotlin
/** Project service handing out one tracker per Document, shared by every view of that file. */
@Service(Service.Level.PROJECT)
class ReviewTrackers(project: Project) : Disposable {
    /** Returns the tracker for [document], creating it if needed; released when [user] is disposed. */
    fun acquire(document: Document, user: Disposable): DocumentReviewTracker
}

/** Positions of one file's pending comments, kept current as the document changes. EDT only. */
class DocumentReviewTracker : Disposable {
    data class Tracked(val comment: ReviewComment, val startOffset: Int, val endOffset: Int, val orphaned: Boolean)

    /** Comments that have been anchored so far, ordered by position. */
    val tracked: List<Tracked>

    fun addListener(listener: () -> Unit, disposable: Disposable)
}
```

- The tracker subscribes to `REVIEW_CHANGED_TOPIC`: new comment ids for its path are anchored, removed ids dropped, edited text propagated (no re-anchoring needed for text-only edits).
- `ReviewEditorDecorator.attach` acquires the tracker with the editor's decorations as `user`; Markit acquires it through the API (§4.2).
- Orphaned state still goes to `ReviewStore.updateOrphaned` so the Review sidebar keeps showing ⚠.
- *Implemented:* the tracker looks up the file's path on every sync instead of storing it, so renames and moves keep the markers (no re-attach). Views are also notified after every debounced edit sync, not only on range/orphaned changes; the code editor diffs (`DecorationDiff`) and redraws only what changed.
- Note: Markit uses `PLACE_BEFORE_DEFAULT_EDITOR`, so a markdown file open in Markit usually also has a (possibly hidden) code editor tab. Both share one tracker; that's the point of tracking per document.

`EditorReviewDecorations` becomes a pure renderer: on tracker change it diffs and (re)draws highlighters, gutter icons and inlays at the tracker's offsets. Its own document listener, alarm and anchoring code are deleted. Net effect on Agent CLI: less code in the editor layer, same behaviour.

### 4.2 Public API (`org.sajith.agentcli.plugin.api`)

A small, documented surface that other plugins compile against. Everything else in Agent CLI stays internal and can keep changing.

```kotlin
/** Entry point for other plugins. Project service; call from the EDT unless noted. */
@Service(Service.Level.PROJECT)
class AgentReviewApi(project: Project) {
    /** False for files that can't be commented on (outside the project, binary, > 5 MB, .agent-cli/). */
    fun isCommentable(file: VirtualFile): Boolean

    /**
     * Starts tracking [document]'s comments for as long as [disposable] lives, and calls [onChange]
     * (EDT) whenever they change. Returns the handle used to read them.
     */
    fun track(document: Document, disposable: Disposable, onChange: () -> Unit): TrackedReviewComments

    /** Opens the "Add Agent Comment" popup for [startOffset, endOffset) at [location]. */
    fun showAddCommentPopup(file: VirtualFile, startOffset: Int, endOffset: Int, location: RelativePoint)

    /** Opens the edit popup (Save / Cancel / Delete) for an existing comment at [location]. */
    fun showEditCommentPopup(commentId: String, location: RelativePoint)
}

interface TrackedReviewComments {
    /** Current comments of the document, ordered by position. Offsets are valid for the current text. */
    val comments: List<AgentReviewComment>
}

data class AgentReviewComment(
    val id: String,
    val text: String,
    /** 0-based, end exclusive. When orphaned both are the start of the stored line. */
    val startOffset: Int,
    val endOffset: Int,
    val orphaned: Boolean,
)
```

Rules:

- **Stable from 1.4.0.** Only additive changes in later versions; a breaking change needs a major version and a matching Markit release.
- Kept to plain Kotlin types plus `Document`, `VirtualFile`, `RelativePoint`, `Disposable`, so the API doesn't leak Agent CLI's models (`ReviewComment`, `ReviewRange`, store events).
- The package is excluded from internal refactors; a short `api/README.md` describes it.

### 4.3 Commenting from editors that aren't text editors

`AddReviewCommentAction` currently requires `CommonDataKeys.EDITOR`. It gains a second source:

```kotlin
/** Supplied by non-text file editors (e.g. Markit) through UiDataProvider. */
interface ReviewTarget {
    val file: VirtualFile
    /** Current selection as source offsets, or the caret line when nothing is selected; null if unknown. */
    fun selection(): TextRange?
    /** Where to open the popup for a range, in screen coordinates of the editor component. */
    fun popupLocation(startOffset: Int, endOffset: Int): RelativePoint?
}

object AgentReviewDataKeys {
    val REVIEW_TARGET: DataKey<ReviewTarget> = DataKey.create("AgentCli.ReviewTarget")
}
```

- `update`: enabled when there is an `EDITOR` (today's path) **or** a `REVIEW_TARGET` whose file is commentable.
- `actionPerformed`: with a `REVIEW_TARGET`, takes the selection from it and opens the popup at `popupLocation`. The 20,000-character limit and the snippet capture stay in the action.
- Both live in the `api` package, since Markit implements `ReviewTarget`.

### 4.4 Popup and navigation

- `ReviewCommentPopup.show` takes a `RelativePoint` instead of an `Editor` + line. The code-editor path computes the point as it does today (`ReviewCommentPopup.belowLine`).
- *Implemented:* `REVIEW_TARGET` wins over `EDITOR` when both are present. Go to Comment keeps a line/column `OpenFileDescriptor` (the tracker keeps the stored range current; no document loading on the EDT), so Markit's `navigateTo` must accept line/column descriptors. Edit Comment… with a non-text editor selected opens the popup centred on that editor.
- **Popups follow their text** (decided after the phase 6 prototype review). The Add / Edit popup moves with the commented text while the view scrolls, in both editors; when the text scrolls out of view the popup is saved (if anything was typed) and closed. Code editor: `EditorPopupFollower` (visible-area listener, anchor kept in a `RangeMarker`). Other editors: the API's `show…Popup` methods return an `AgentReviewPopup` (`moveTo`, `saveAndClose`, `whenClosed`, `isOpen`), and `ReviewTarget.popupOpened(popup, start, end)` hands the action's popup to the editor. An Edit popup also closes by itself when its comment is deleted or submitted elsewhere.
- **Go to Comment** in the Review view (`toolwindow/review/ReviewNodeActions.navigate`) changes from `openTextEditor(OpenFileDescriptor(project, file, line, column))` to `FileEditorManager.openEditor(OpenFileDescriptor(project, file, offset), true)`, where `offset` comes from the tracker if the file is open, else from the stored range via `LineIndex`. `openTextEditor` always picks the code editor; `openEditor` lets the selected editor (Markit, when it's the active tab) handle navigation. Markit's editor implements `NavigatableFileEditor` (§5.6). **Edit Comment…** from the sidebar keeps using the code editor when one is returned, and otherwise opens the popup through the API path.

### 4.5 Tests

- `DocumentReviewTracker` logic that doesn't need a running IDE stays in pure helpers (`ReviewAnchorResolver`, `LineIndex`, already tested).
- New unit tests for the action's target selection (`EDITOR` vs `REVIEW_TARGET`) via a small pure function that picks the source.
- API data mapping (`ReviewComment` + tracker state → `AgentReviewComment`) as a pure function with tests.

## 5. Markit changes (release after Agent CLI 1.4.0)

### 5.1 Optional dependency

`plugin.xml`:

```xml
<depends optional="true" config-file="markit-agentcli.xml">org.sajith.agentcli.plugin</depends>
```

`markit-agentcli.xml` registers the integration class through a Markit extension point (below). Classes that reference Agent CLI types live in their own package, `org.sajith.markdown.plugin.integration.agentcli`, and are only loaded through that file, so Markit never touches Agent CLI classes when it isn't installed.

`build.gradle.kts` compiles against Agent CLI:

```kotlin
intellijPlatform {
    intellijIdea(providers.gradleProperty("platformVersion"))
    plugin("org.sajith.agentcli.plugin:1.4.0") // from the Marketplace
}
```

During development, `localPlugin(file("../agent-cli-plugin/build/distributions/agent-cli-plugin-1.4.0.zip"))` can be used instead, so both can be changed together before Agent CLI 1.4.0 is published.

### 5.2 Markit's own integration point

So the editor code stays independent of Agent CLI, Markit gets a tiny extension point of its own:

```kotlin
/** Something that adds behaviour to a Markit editor (e.g. Agent CLI review comments). */
interface MarkitEditorExtension {
    fun attach(editor: MarkitEditorHandle, disposable: Disposable)
}

/** What an extension may use. Implemented by MarkdownFileEditor / MarkdownPanel. */
interface MarkitEditorHandle {
    val project: Project
    val file: VirtualFile
    val document: Document
    val component: JComponent

    /** Writes any pending page edits to the Document now, so page and Document offsets agree. */
    fun flushPendingEdits()

    /** Sends a JSON message to the page (delivered to window.markitEditor.onHostMessage). */
    fun postToPage(type: String, json: String)

    /** Receives JSON messages of [type] from the page. */
    fun onPageMessage(type: String, disposable: Disposable, handler: (json: String) -> Unit)

    /** Adds data (e.g. REVIEW_TARGET) to the editor's data context. */
    fun addDataProvider(provider: UiDataProvider, disposable: Disposable)

    /** Converts a page position (CSS pixels, from CodeMirror coordsAtPos) to a screen point. */
    fun pagePointToScreen(x: Int, y: Int): RelativePoint
}
```

- Extension point `org.sajith.markdown.plugin.editorExtension`. *Implemented:* one instance serves all editors (the platform default); `attach(handle, disposable)` is called once per opened Markit editor and everything is tied to that disposable.
- One generic JCEF query (`hostMessageQuery`) carries all page → IDE messages as `{type, payload}`; one JS entry point (`onHostMessage`) handles IDE → page. Existing queries stay as they are.
- `MarkdownFileEditor`'s wrapper panel implements `UiDataProvider` and forwards to registered providers.
- `flushPendingEdits()`: if `writeAlarm` has a pending request, cancel it and run the write immediately (same code path, so `isUpdatingFromJs` is honoured). The page's latest text is already known on the JVM side (it arrives with every `contentChanged` message), so no round trip to the page is needed.
- `pagePointToScreen(x, y)`: `MarkdownPanel` uses a plain `JBCefBrowser()` (windowed). CodeMirror's `coordsAtPos` returns CSS pixels relative to the page viewport; convert by the browser zoom (`browser.zoomLevel`, usually 0 → factor 1) and return `RelativePoint(browser.component, Point(x, y))`. Verify on a HiDPI screen during phase 7; if positions are off, the page can also send `window.devicePixelRatio` for comparison.

### 5.3 `AgentCliReviewIntegration` (in `integration/agentcli/`)

On `attach`:

1. If `AgentReviewApi.isCommentable(file)` is false, do nothing.
2. `api.track(document, disposable) { push() }`, and push once. `push()` sends `review:comments` with `[{id, text, from, to, orphaned}]`.
3. Provide `REVIEW_TARGET`:
   - `selection()` returns the last selection reported by the page (`review:selection`, sent on selection change, debounced 100 ms), after calling `flushPendingEdits()` so the offsets match the Document.
   - `popupLocation(start, end)` uses the last reported coordinates of the selection end (sent together with the selection), converted with `pagePointToScreen`.
4. Handle `review:open` (`{id, x, y}`) from a click on a comment box or margin marker → `api.showEditCommentPopup(id, point)`.
5. Handle `review:contextmenu` (`{x, y}`): Markit has no context menu of its own today (Chromium's default menu is shown), so the page sends this on right-click and the integration shows an IntelliJ action popup (`JBPopupFactory.createActionGroupPopup`) at that point with **Add Agent Comment** and **Submit Review Comments…** (looked up by id: `AgentCli.AddReviewComment`, `AgentCli.SubmitReview`), using the Markit component's data context so `REVIEW_TARGET` is available. The page calls `preventDefault()` only when the integration is active (it tells the page with a `review:enabled` message on attach); otherwise right-click behaves as today.

Class layout, so nothing touches Agent CLI classes before the version check passes:

- `AgentCliReviewExtension` (registered in `markit-agentcli.xml`, implements `MarkitEditorExtension`, uses platform APIs only): checks the installed Agent CLI version (§8) and, if ≥ 1.4.0, calls `AgentCliReviewIntegration.attach(handle, disposable)`.
- `AgentCliReviewIntegration`: everything that uses `org.sajith.agentcli.plugin.api.*`.

That is all the Kotlin: roughly 100–150 lines.

### 5.4 CodeMirror review extension (`web/src/reviewComments.js`)

A self-contained extension added to `createMarkitEditor`'s extension list:

- **State.** A `StateField` holding the comments as a `DecorationSet`. It is replaced when the IDE sends `review:comments`, and mapped through local edits (`decorations.map(tr.changes)`) in between, so highlights stay on the right text while the user types before the next sync.
- **Highlight.** `Decoration.mark` with class `cm-review-highlight` over `[from, to)`; skipped for orphaned comments.
- **Margin marker.** `Decoration.line` with class `cm-review-line` on the first line; CSS draws a small comment icon in the left margin (Markit has no gutter), with a warning variant for orphaned comments.
- **Comment box.** `Decoration.widget({ block: true, side: 1 })` at the end of the comment's last line: a rounded box with the comment text, styled from the theme CSS so it fits light and dark themes. Block widgets must come from a `StateField`, which is why the state lives there.
- **Replaced blocks.** See "Rendered content rules" below (result of §5.5); they take precedence over the bullets above.

#### Rendered content rules (phase 6, prototyped in a temporary `index-tmp.html`)

| Construct | Selecting | Highlight | Margin marker | Comment box |
|---|---|---|---|---|
| Plain text, headings, lists, quotes, inline code | Normal CodeMirror selection; offsets are source offsets. | `cm-review-highlight` mark (soft accent background, underline). | On the comment's first line. | Below the comment's last line. |
| Hidden syntax (`**`, `#`, links, list markers, checkboxes) | Kept exactly as selected, even if it starts or ends inside hidden markup (same as the code editor). | Mark over the source range; hidden characters simply aren't painted. | First line. | Last line. |
| Tables (rendered) | Not selectable as rendered: a click reveals the source (existing `TableWidget` behaviour), then the user selects source text. Dragging across a rendered table selects its whole source. | `TableWidget` gets the overlapping comments and tints the cells they touch (`lm-review-cell`); the table gets an outline. | Drawn on an unclipped outer block around the table (the scrolling wrapper would clip it). | Below the whole table. |
| Tables (revealed) | Source text, as normal. | Mark on the source. | On the commented row's line. | Still below the whole table, so it doesn't jump when the table reveals or collapses. |
| Mermaid diagrams | Same as tables: a click reveals the source to select in. | Rendered: the diagram block is outlined. Revealed: mark on the source. | Rendered: on the diagram block. Revealed: on the commented line. | Below the whole code fence, after the live diagram preview (`side: 2`). |
| Code fences, front matter | Source text (they render as text). | Mark. | First commented line. | Below the whole block, never inside it. |
| Images (rendered) | A click reveals the source; select `![alt](src)` there. | The picture is outlined (`lm-commented img`). | Line marker only (no second marker on the image). | Below the line. |

Mechanics:

- Widgets learn about comments through `commentsOverlapping(state, from, to)` exported by `reviewComments.js`; `tables.js`, `mermaid.js` and `livePreview.js` (images) include the overlapping ids in their widgets' `eq` and rebuild when `review:comments` arrives.
- Box position is computed by `boxPosition(state, comment)`: the end of the comment's last line (a whole-line selection ending at the next line start counts as the previous line), moved to the end of an enclosing `Table`, `FencedCode` or `Frontmatter` node.
- Margin-marker clicks are caught in a capture-phase `mousedown` on the editor (left of the line or widget box), before the widgets' own handlers reveal the source.
- **Reveal while a popup is open:** opening a popup moves focus out of the page, which collapses all revealed syntax and shifts the layout under the popup (§5.5 Q4, confirmed in the prototype). Fix: a `revealHold` flag in `reveal.js` that makes `revealContext` treat the editor as focused. The integration sends `review:hold {hold: true}` right before it opens a popup (Add via `ReviewTarget.popupLocation`, Edit via `review:open`); the page clears it when the editor regains focus (IntelliJ returns focus to the browser when the popup closes) or on the next mousedown. No Agent CLI API change needed.
- Decoration order: the review `StateField` composes with live preview, tables and mermaid without duplicated block widgets (checked in the prototype); the box uses `side: 2` so it comes after mermaid's live preview widget (`side: 1`) at the same position.
- Selection reports are debounced (100 ms) and flushed immediately before `review:contextmenu`.

New page message: `review:hold` (IDE → page, `{hold}`), added to §5.4.1.
- **Clicks.** Clicking the box or marker posts `review:open` with the comment id and the click position.
- **Right-click.** When review is enabled, a `contextmenu` DOM handler posts `review:contextmenu` with the position and prevents Chromium's default menu.
- **Selection.** An `updateListener` posts `review:selection` `{from, to, x, y}` (debounced) where `x, y` come from `coordsAtPos(to)`.
- **Shortcut fallback.** If testing shows that IDE shortcuts don't reach the action system while the page has focus, a keymap entry for `Mod-Alt-Shift-m` posts `review:add`, and the integration runs the Add Agent Comment action itself.

Styling: colours come from Markit's theme CSS variables (a soft accent background for the highlight and box, muted grey when orphaned), matching Agent CLI's editor look without copying its exact colours.

### 5.4.1 Page ↔ IDE messages

All carried by the generic channel from §5.2, JSON payloads:

| Direction | Type | Payload | When |
|---|---|---|---|
| IDE → page | `review:enabled` | `{}` | Integration attached (Agent CLI ≥ 1.4.0, file commentable). |
| IDE → page | `review:comments` | `[{id, text, from, to, orphaned}]` | On attach and whenever the tracker changes. Sent after any pending IDE → page text sync. |
| IDE → page | `review:hold` | `{hold}` | Right before the integration opens a popup; the page clears it itself when it regains focus. |
| IDE → page | `review:follow` | `{offset}` or `{offset: null}` | A popup opened for text ending at `offset` / it closed. |
| page → IDE | `review:anchor` | `{x, y, visible}` | While following: once per frame on scroll or layout change; `x, y` from `coordsAtPos(offset)`. The integration keeps the popup's initial offset from that point, or calls `saveAndClose()` when `visible` is false. |
| page → IDE | `review:selection` | `{from, to, x, y}` | Selection changed (debounced 100 ms); `x, y` from `coordsAtPos(to)`. |
| page → IDE | `review:open` | `{id, x, y}` | Click on a comment box or marker. |
| page → IDE | `review:contextmenu` | `{x, y}` | Right-click while review is enabled. |
| page → IDE | `review:add` | `{}` | Only if the shortcut fallback (§5.4) is needed. |

### 5.5 Investigation: comments on Typora-style rendered content (before §5.4 is built)

Markit renders markdown the Typora way: syntax is shown only where the caret is, and everywhere else it's hidden or replaced by rendered output. That is fine for plain text (the visible characters are the source characters), but some constructs are replaced wholesale by widgets that aren't part of CodeMirror's text:

| Construct | How Markit renders it (from the code) | Why it's tricky |
|---|---|---|
| Tables | `Decoration.replace({ widget: TableWidget, block: true })` over the whole table when the caret is outside (`tables.js`) | The rendered cells are DOM, not CodeMirror text, so a selection in a rendered table has no source offsets. |
| Mermaid diagrams | Replaced by `MermaidWidget`, or shown as source with the diagram as a block widget below when revealed (`mermaid.js`) | The diagram itself can't be selected; the source is only visible while revealed. |
| Images | `ImageWidget` replaces the `![alt](src)` syntax (`images.js`) | Same as above, inline. |
| Hidden syntax, bullets, checkboxes, rules | `Decoration.replace` of markers (`livePreview.js`) | Selections can start or end inside hidden markup. |
| Front matter | Block construct (`frontmatter.js`) | Usually collapsed. |

Also relevant: Markit freezes the reveal state during a mouse drag (`reveal.js`, `frozenSelection`), and decorations from several extensions overlap on the same ranges.

Questions the investigation answers, each with a small prototype in the page and a written decision added to this plan:

1. **Selecting.** What happens to `view.state.selection` when the user selects inside a rendered table or across a diagram? Options to compare: (a) comment on the whole block (the selection snaps to the widget's source range), (b) reveal the block while commenting so the user selects source text, (c) map a clicked table cell back to its source cell range (`TableWidget` knows the cell layout).
2. **Highlighting.** A mark decoration can't paint inside a replace widget. Options: outline or tint the whole widget when it has comments, or pass the comment ranges to `TableWidget` so it highlights cells itself.
3. **Placing the box.** For a block replaced by a widget, the box goes after the block. Check how that interacts with reveal: when the caret enters the table and the source appears, does the box jump, and is that acceptable?
4. **Reveal flicker.** Opening the comment popup moves focus out of the page. Does that change the reveal state (the `editorFocused` field) and shift the layout under the popup? If so, freeze the reveal state while a review popup is open.
5. **Hidden markup at the edges.** If a selection starts inside hidden syntax (e.g. inside `**`), should the comment range be trimmed to visible text or kept as selected? Keeping source offsets as-is is simplest and matches the code editor.
6. **Decoration order.** Confirm the review `StateField` composes with live preview, tables and mermaid (precedence, no duplicated block widgets).

Output: a short "Rendered content rules" subsection replacing the "Replaced blocks" bullet in §5.4 — for each construct, how selection, highlight and box work — reviewed with you before phase 6 starts.

### 5.6 Navigation

`MarkdownFileEditor` implements `NavigatableFileEditor`: `canNavigateTo` / `navigateTo` accept an `OpenFileDescriptor`, and `navigateTo` resolves the descriptor's offset (or line and column, as Go to Comment sends) and calls the page's `revealOffset(offset)` directly (general navigation, not a review message), which places the caret and scrolls it into view. This makes **Go to Comment** from the Review sidebar, and any other navigation to a markdown file, land in the right place in the rendered view.

## 6. Flows

**Add a comment in Markit.** User selects text → the page has already reported `{from, to, x, y}` → `⌘⌥⇧M` or right-click → Add Agent Comment → the action finds `REVIEW_TARGET` → `flushPendingEdits()` → selection offsets → popup at the selection → Save → `ReviewStore.add` → tracker anchors it → `onChange` → `review:comments` → the page draws it. If the same file is also open in the code editor, it appears there too.

**Edit in Markit.** Click the comment box → `review:open` → edit popup → Save or Delete → store → tracker → both views redraw.

**The agent rewrites the file.** The Document is reloaded (`isWholeTextReplaced`) → the tracker re-anchors by snippet → `onChange` → Markit receives the new offsets together with the new text (IDE → page sync) → comments are redrawn at the right place, or marked "(not found)".

**Typing in Markit.** Page decorations map through local edits immediately; after the debounced sync the Document changes, the tracker's range markers move, and the next `review:comments` confirms the positions.

**Submit.** Unchanged: the Review sidebar or `⌘⌥⇧↩` reads from the store. After submit, the tracker drops the comments and both views clear.

## 7. Performance

- Anchoring and hashing stay in Agent CLI's non-blocking read actions on pooled threads, shared between views through the per-document tracker (a file open in two views is anchored once).
- Page messages are small JSON payloads (comment ids, offsets, text), sent only when comments change, never with the document text.
- Selection reports are debounced and contain four numbers.
- CodeMirror maps decorations incrementally; rebuilding the `DecorationSet` from a message is linear in the number of comments of one file.

## 8. Edge cases

- **Agent CLI not installed or disabled:** the optional config isn't loaded; Markit behaves exactly as today.
- **Agent CLI older than 1.4.0:** `<depends>` can't express a minimum version, so the integration checks the installed version on attach (`PluginManagerCore.getPlugin(PluginId.getId("org.sajith.agentcli.plugin"))?.version`, compared with `VersionComparatorUtil.compare(version, "1.4.0") >= 0`) and stays off below 1.4.0, logging `[Markit]` once. The check must not touch any Agent CLI class before it passes, so it lives in a class that only uses platform APIs and loads `AgentCliReviewIntegration` afterwards.
- **Page and Document briefly out of sync:** selection offsets are only used after `flushPendingEdits()`; comment offsets from the IDE are applied after the IDE → page text sync, which `MarkdownFileEditor` already sends before any review message.
- **File not commentable** (outside the project, too large): no decorations, action disabled.
- **Comment inside front matter or a code fence:** works like any other text; the box is drawn after the block.
- **Very many comments in one file:** fine for the expected scale (tens); no virtualisation needed.

## 9. Testing

Agent CLI:

- Existing tests stay green; the tracker refactor keeps `ReviewAnchorResolver` and `LineIndex` as the tested core.
- New pure tests for the API mapping and the action's target selection (§4.5).

Markit:

- JUnit tests for the pure Kotlin parts: message (de)serialisation for `review:*` payloads, and the version check.
- JS: `reviewComments.js` keeps its decoration building in a pure function (`buildDecorations(comments, doc)`), tested with `node --test` against a CodeMirror `EditorState` (no browser needed). Adds a `test` script to `package.json`.

Manual (checklist in the final report):

- Add, edit, delete in Markit; same file open in the code editor shows the same comments.
- Agent rewrites a commented markdown file while it's open in Markit.
- Comments inside a table, image or mermaid block.
- Go to Comment from the Review sidebar lands in Markit.
- Light and dark themes.
- Markit with Agent CLI uninstalled: no errors, no review UI.

## 10. Phases and release order

Agent CLI (each phase committed, tests run by an agent, as before):

1. **Tracker refactor:** `DocumentReviewTracker` + `ReviewTrackers`; `EditorReviewDecorations` draws from the tracker. No visible change.
2. **Public API:** `AgentReviewApi`, `AgentReviewComment`, `TrackedReviewComments`, `ReviewTarget`, `AgentReviewDataKeys`; popup takes a `RelativePoint`; `AddReviewCommentAction` supports `REVIEW_TARGET`; `api/README.md`.
3. **Release 1.4.0** (changelog, then the version bump as the last commit).

Markit:

4. **Integration point:** replace `document.setText` with a minimal replace in `MarkdownFileEditor.onEditorContentChanged` (§0.3); `MarkitEditorExtension`, `MarkitEditorHandle`, the generic page message channel, `UiDataProvider` forwarding, `NavigatableFileEditor`; first unit tests (the minimal-diff helper).
5. **Agent CLI integration:** optional dependency, `markit-agentcli.xml`, `AgentCliReviewIntegration`, version check.
6. **Investigation (§5.5):** prototypes for selecting, highlighting and placing boxes on tables, diagrams, images and hidden syntax; write the "Rendered content rules" into §5.4. **Stop here and ask the user to review the rules before starting phase 7.** Throw-away prototype code is not committed; only the plan update is.
7. **Page rendering:** `reviewComments.js` (highlight, marker, box, clicks, selection, reveal), theme styles, JS tests; rebuild `markit-editor.js`.
8. **Release** Markit with a note that review comments need Agent CLI 1.4.0+.

Order of work: Agent CLI phases 1–2 first, then Markit phases 4–7 built against the local Agent CLI ZIP (`./gradlew buildPlugin` in Agent CLI, then `localPlugin(...)` in Markit, §5.1), then both releases (Agent CLI first). Phases 1–2 can also be developed alongside 4–7 by building Markit against the local Agent CLI ZIP (§5.1).

## 11. Decisions

1. **Comment box placement in Markit:** below the commented block, the same as in the code editor.
2. **Minimum Agent CLI version:** checked at runtime by Markit (§8), since `<depends>` can't express it.
3. **Plan location:** this file only (Agent CLI's `docs/`); no pointer file in Markit.

Still open, answered during implementation:

- Whether `⌘⌥⇧M` reaches the IDE action while the page has focus (phase 7; the page-side fallback in §5.4 is ready either way).
- The rendered content rules for tables, diagrams, images and hidden syntax (phase 6, §5.5).

## 12. Definition of done

- All phases committed on `main` in both repos, tests and ktlint green (as reported by the Haiku test runs).
- Agent CLI 1.4.0 and the next Markit version prepared per §0.5 (version bump last; nothing pushed).
- A final message to the user with: what changed in each repo, any deviations from this plan and why, and a manual test checklist (§9) to run in `runIde` for both plugins together.
