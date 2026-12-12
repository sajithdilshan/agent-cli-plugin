# Agent CLI public API

This package is the only part of Agent CLI that other plugins may compile against. Everything outside `org.sajith.agentcli.plugin.api` is internal and can change in any release. Design: `docs/review_comments_markit_plan.md` §4.2–4.3.

## Compatibility

- Stable from Agent CLI **1.4.0**. Later versions only add to it (new methods, new optional parameters with defaults, new types).
- Removing or changing anything here needs a new major version and a matching release of every plugin that uses it (today: Markit Editor).
- The API uses only plain Kotlin types and IntelliJ Platform types (`Document`, `VirtualFile`, `RelativePoint`, `Disposable`, `TextRange`, `DataKey`). Agent CLI's own models (`ReviewComment`, `ReviewRange`, store events) never appear in it.
- `<depends>` can't require a minimum version, so callers check the installed version (≥ 1.4.0) before touching any class in this package.

## Contents

| Type | Purpose |
|---|---|
| `AgentReviewApi` | Project service. `isCommentable(file)`, `track(document, disposable, onChange)`, `showAddCommentPopup(file, start, end, location)`, `showEditCommentPopup(id, location)`. EDT only. |
| `TrackedReviewComments` | Returned by `track`: the document's current `comments`, ordered by position. |
| `AgentReviewComment` | `id`, `text`, `startOffset`, `endOffset` (0-based, end exclusive), `orphaned`. |
| `AgentReviewPopup` | An open Add / Edit popup: `moveTo(location)`, `saveAndClose()`, `whenClosed(listener)`, `isOpen`. Returned by the `show…Popup` methods and passed to `ReviewTarget.popupOpened`. |
| `ReviewTarget` | Implemented by non-text file editors so the **Add Agent Comment** action (`AgentCli.AddReviewComment`) can comment on their selection. |
| `AgentReviewDataKeys.REVIEW_TARGET` | Data key under which a file editor provides its `ReviewTarget`. |

## Typical use (a custom file editor)

1. If `isCommentable(file)` is false, do nothing.
2. Call `track(document, editorDisposable) { redraw() }` and draw `comments` whenever `onChange` fires. Offsets refer to the Document, so make sure the view and the Document agree before using them.
3. Provide a `ReviewTarget` through the editor component's `UiDataProvider`, so the action and its shortcut work in the editor.
4. On a click on a drawn comment, call `showEditCommentPopup(id, location)`.
5. Keep open popups next to their text while the view scrolls (`AgentReviewPopup.moveTo`), and call `saveAndClose()` when the text scrolls out of view, as the code editor does.

Agent CLI stores, anchors and submits the comments; the caller only draws them and reports selections.
