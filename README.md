# Agent CLI (IntelliJ Platform plugin)

An [IntelliJ Platform](https://plugins.jetbrains.com/docs/intellij/welcome.html) plugin that runs **AI agent CLI** sessions inside the IDE: a full **xterm.js** terminal in an embedded browser (**JCEF**), backed by a **PTY**, with a session sidebar, resume from local history, attention notifications, review comments you can send to an agent, and the option to host sessions in regular editor tabs.

Currently supported agents:

* **Claude Code** — Anthropic's CLI coding agent
* **Cursor** — Cursor's CLI agent
* **OpenAI Codex** — OpenAI's CLI coding agent
* **Sandbox** — a generic agent type for running any of the above through a wrapper command (e.g. a containerized, sandboxed runner). See [Sandbox agent](#sandbox-agent).

This is an independent, personally-developed project.

For a quick setup walkthrough, see [Getting Started](./GETTING_STARTED.md).

**Not Affiliated:** This plugin is not an official product of Anthropic PBC, Anysphere Inc., or OpenAI. It is not affiliated with, sponsored by, endorsed by, or in any way associated with any of them.

Trademarks: "Claude," "Claude Code," and the Claude logo are registered trademarks of Anthropic PBC. "Cursor" is a trademark of Anysphere Inc. "OpenAI" and "Codex" are trademarks of OpenAI. These terms are used here solely for descriptive purposes to indicate compatibility and help users find relevant tools.

No Warranty: This software is provided "as is," without warranty of any kind. Use of this plugin is at your own risk. You are responsible for complying with the respective terms of service and brand guidelines of any agent CLI you use.

## Screenshots

![Plugin tool window](docs/images/plugin.png)

## Features

* **Tool window** — "Agent CLI" docked on the right of the IDE with an embedded terminal and a collapsible session sidebar.
* **Multi-agent support** — launch sessions for Claude Code, Cursor, or Codex from the same tool window (pick the agent from the **+** menu). Enable/disable each agent independently in settings.
* **Multiple sessions** — create, switch, close, and delete sessions from the sidebar. Sessions auto-close when the agent process exits. Middle-click or the close affordance closes; right-click offers **Close Session** and **Delete Session** (which also removes local history).
* **Session history** — browse past sessions for the current project, grouped by date (**Today**, **Yesterday**, **This Week**, **Older**), and resume by session id when not already open. History is read from each agent's local data:
    * Claude Code — `~/.claude/projects/…`
    * Cursor — `~/.cursor/projects/…/agent-transcripts/…`
    * Codex — `~/.codex/sessions/…`
    * Sandbox — the configured history directory, parsed using the underlying agent's format (see [Sandbox agent](#sandbox-agent))
* **Open session in code editor** — right-click any active or historical session in the sidebar and pick **Open in Code Editor** to move the session into a regular editor tab. A **Return to plugin view** link at the top of the tab moves it back to the tool window. Each transition is a clean close + resume, so the sidebar's active-sessions list stays in sync regardless of where the session is displayed; closing the editor tab closes the session.
* **Attention notifications** — when an agent needs your input (permission prompt, idle confirmation, Codex permission request), the session row shows a red dot instead of the green play icon and an IDE balloon pops up (with an OS banner). Opt-in: install the hooks from **Settings → Tools → Agent CLI → Attention Notifications** and they merge idempotently into `~/.claude/settings.json` and `~/.codex/hooks.json` with `.bak` backups; Uninstall cleanly removes them. Windows is supported via a bundled PowerShell script. Agents launched outside the IDE are a no-op — the hook skips the HTTP call entirely.
* **Clickable file links (Claude Code mod)** — opt-in under **Settings → Tools → Agent CLI → Claude Code Mods**. Adds a link under each Claude Code tool call that touches a file; clicking it opens the file in the IDE at the changed line. Links are limited to the session's working directory and the project, and the file is refreshed from disk before opening.
* **Review comments** — leave Google-Docs-style comments on code or markdown files and send them all to a session as one prompt; the agent replies with a summary per comment. See [Review comments](#review-comments).
* **High-performance embedded terminal** — xterm.js-based with optional watermark flow control, clickable URL detection, UTF-8 encoding, and a 10,000-line scrollback buffer.
* **Theme sync** — terminal colors and scrollbars follow the IDE look-and-feel / editor colors and update dynamically when the theme changes.
* **Settings** — per-agent enable toggles and launch commands, terminal font size, and flow control toggle in **Settings → Tools → Agent CLI**.

## Requirements

* **IDE build** — compatible range is defined in `build.gradle.kts` (`sinceBuild` / `untilBuild`; currently **261–263.\***).
* **JCEF** — the embedded terminal needs a **JetBrains Runtime (JBR) with JCEF**. If JCEF is unavailable, the tool window shows a short fallback message instead of the terminal.
* **Agent CLI(s)** — install and authenticate the agent(s) you want to use:
    * [Claude Code](https://www.anthropic.com/claude-code) (default command: `claude`)
    * [Cursor](https://www.cursor.com/) (default command: `agent`)
    * [OpenAI Codex CLI](https://github.com/openai/codex) (default command: `codex`)
* **JDK 25** — used to compile the plugin to Java 17 bytecode (see `build.gradle.kts`).

## Configuration

![Settings dialog](docs/images/settings.png)

| Setting | Description |
| ------- | ----------- |
| **Enable Claude / Cursor / Codex / Sandbox** | Toggles each agent on or off. Disabled agents are hidden from the **+** menu and history list. |
| **Claude command** | Command used to start Claude Code (default: `claude`). |
| **Cursor command** | Command used to start Cursor agent (default: `agent`). |
| **Codex command** | Command used to start Codex CLI (default: `codex`). |
| **Sandbox command** | Command used to start the sandboxed agent. Use `{dir}` where the project path should be inserted (e.g. `claude-crate --workdir {dir}`); if omitted, the path is appended. Optionally use `{project_args}` for per-project arguments. |
| **Sandbox project args** | Per-project extra arguments substituted into the sandbox command's `{project_args}` placeholder (e.g. `--overlay my-project`). Set under **Settings → Tools → Agent CLI → Project**; stored in the project workspace file, not shared via VCS. If the placeholder is absent, the args are appended. |
| **Sandbox history dir** | Base directory where the sandbox stores agent history (e.g. `~/.claude-crate`). |
| **Sandbox runs as** | The agent running inside the sandbox (Claude / Cursor / Codex). Selects which history parser and resume syntax are used. |
| **Clickable file links** | Claude Code mod that adds an open-in-IDE link under each tool call that touches a file. Applies to Claude sessions started after the change. |
| **Terminal font size** | Font size for the embedded xterm (allowed range as in the settings UI). |
| **Enable flow control** | Throttle PTY output behind an xterm.js write-ack watermark. Leave off unless fast-output agents cause terminal stuttering. |
| **Always open new sessions in code editor** | When enabled, new sessions open as regular editor tabs instead of in the tool window. You can still open individual sessions in the editor on demand via the sidebar's right-click menu regardless of this setting. |
| **Always resume historical sessions in code editor** | When enabled, double-clicking a session in history resumes it as an editor tab instead of in the tool window. The sidebar's right-click menu then offers **Open in Plugin View** as the override. |
| **Attention Notifications** | Install / uninstall per-agent hook scripts that notify the IDE when an agent needs attention. |
| **Review prompt template** | Text sent around review comments. Placeholders: `{{comments}}` (always included; appended if missing), `{{count}}`, `{{files}}`, `{{reviewFile}}`. **Reset to default** restores the built-in template. |
| **Send review comments without preview** | Skips the Submit dialog when the target session is obvious (one open session, or the one you typed in last). |
| **Use a review file when comments exceed** | Above this many characters the prompt points the agent at the generated `.agent-cli/review/<id>.md` instead of pasting the comments (default 6000). |
| **Keep the last N submitted reviews** | Older review files in `.agent-cli/review/` are deleted after each submit (default 50). |

Persistent settings are stored in the application-level component configured in `plugin.xml`.

## Sandbox agent

The **Sandbox** agent type runs an agent CLI through a generic wrapper command instead of invoking the CLI directly. This is useful when you want the agent to run in an isolated environment — for example, inside a container where it can only touch the mounted project directory.

It is intentionally generic: the plugin doesn't know or care what the wrapper does. You configure it in **Settings → Tools → Agent CLI → Sandbox**:

* **Command** — the wrapper command, with `{dir}` marking where the project path goes (it is inserted quoted; if `{dir}` is absent the path is appended). Optionally add `{project_args}` to insert per-project arguments.
* **Project args** *(optional, per project)* — extra arguments for `{project_args}`, set under **Settings → Tools → Agent CLI → Project**. Useful when the wrapper needs a different flag per project (e.g. an overlay name).
* **History dir** — the base directory where the sandboxed agent writes its history (replaces the underlying agent's default home, e.g. `~/.claude-crate` in place of `~/.claude`).
* **Runs as** — which agent actually runs inside the sandbox. This selects the history parser, project-path encoding, and resume syntax.

Sandbox sessions are visually distinguished by a green gradient bar across the top of the terminal and a matching gradient label in the history list.

### Resuming

Resume reuses the underlying agent's syntax with the project path injected, e.g. `claude-crate --workdir "<project>" --resume <sessionId>`. The wrapper must forward trailing arguments through to the underlying CLI.

### Example: claude-crate

[claude-crate](https://github.com/sajithdilshan/claude-crate) is a containerized, sandboxed runner for Claude Code. To use it:

| Setting | Value |
| ------- | ----- |
| **Command** | `claude-crate --workdir {dir} {project_args}` |
| **History dir** | `~/.claude-crate` |
| **Runs as** | `Claude` |

This assumes the wrapper preserves the underlying agent's on-disk history layout under the configured history dir (just rooted at a different path). If a wrapper restructures the transcript layout, the underlying-agent parser won't find its sessions.

## Review comments

Instead of switching back to the terminal to describe what to change, comment directly on the files the agent produced and send everything in one go.

![Review comments](docs/images/review_comments.png)

### Workflow

1. **Comment.** Select code or text in any project file (or just put the caret on a line), then right-click → **Add Agent Comment** or press `Ctrl+Alt+Shift+M` (`⌘⌥⇧M` on macOS). Type the comment and save with `Ctrl+Enter` (`⌘↩`). The comment appears as a highlight, a gutter icon and a box under the code; click the icon or the box to edit or delete it.
2. **Review.** Click the **Review Comments** icon in the sidebar's icon strip (it shows a badge with the number of pending comments). Pending comments are listed by file; double-click one to jump to it, right-click to edit or delete it.
3. **Submit.** Press `Ctrl+Alt+Shift+Enter` (`⌘⌥⇧↩`), click **Submit** in the Review view, or use the editor's right-click menu or **Tools → Submit Review Comments…**. Pick the session and check (or edit) the prompt, then **Send**. All pending comments go to the session as one prompt.
4. **Read the summary.** The agent works through the comments and replies with one line per comment, e.g. `C2: done: reworded the intro.` Submitted comments disappear from the editor and move to **Sent** in the Review view.

Both shortcuts can be changed under **Settings → Keymap** (search for "Add Agent Comment" or "Submit Review Comments").

### What the agent receives

Comments are numbered C1, C2, … and grouped by file, each with the quoted code it refers to, so the agent can find the spot even if line numbers have shifted:

````
Address these review comments. Line numbers may be stale; find each spot by its quoted text. "(not found)" means the quoted text is gone; use judgement or say it no longer applies.
When done, reply one line per comment: C<n>: done | partial | skipped: what changed or why not.

## src/main/kotlin/com/example/SessionPanel.kt
C1 L42-48:
```kotlin
private fun createTerminal(
…
}
```
→ Extract this, it's duplicated in the editor tab.

## README.md
C2 L10: `The **ultimate** way to run agents in your IDE!`
→ Tone this down, keep it factual.
````

The text around the comments comes from a template you can edit under **Settings → Tools → Agent CLI → Review Comments** (see [Configuration](#configuration)). Large reviews are sent as a short prompt pointing the agent at the review file instead of pasting every comment.

### Comments follow your code

* Comments stay attached to their text while you or the agent edit the file, including when the agent rewrites the file on disk.
* If the commented text is removed, the comment shows a warning icon and is marked **(not found)**; it can still be edited, deleted or submitted.
* Renaming or moving a file keeps its comments. Pending comments survive IDE restarts.

### Where reviews are stored

Everything lives in the project under `.agent-cli/review/`:

* `pending.json` — comments not submitted yet.
* `<timestamp>.json` and `<timestamp>.md` — one pair per submitted review. The JSON drives the **Sent** list; the markdown is what the agent reads when a review is sent as a file.

The plugin writes `.agent-cli/.gitignore` so none of this is committed. Only the last 50 submitted reviews are kept (configurable). From **Sent** you can open a review file, delete a review, or **Re-add as Pending** a comment the agent skipped.

## Development

### Prerequisites

* JDK **25** (the plugin is compiled to Java 17 bytecode)
* Gradle (wrapper included: `./gradlew`)

### Common Gradle tasks

```bash
# Compile
./gradlew compileKotlin

# Build plugin distribution (ZIP under build/distributions/)
./gradlew buildPlugin

# Run a sandbox IDE with the plugin loaded
./gradlew runIde
```

Platform version is controlled via `gradle.properties` (`platformVersion`); the plugin targets IntelliJ IDEA by default via `build.gradle.kts`.

### Project layout (high level)

| Path | Role |
| ---- | ---- |
| `src/main/kotlin/.../toolwindow/` | Tool window factory, main panel, session sidebar |
| `src/main/kotlin/.../terminal/` | JCEF panel, PTY bridge, flow controller, HTML shell, theme JSON |
| `src/main/kotlin/.../session/` | Session manager, history readers (Claude / Cursor / Codex / Sandbox), command builder, history deleter |
| `src/main/kotlin/.../editor/` | Virtual file + FileEditor for hosting sessions in editor tabs |
| `src/main/kotlin/.../review/` | Review comments: models, storage, anchoring, prompt builder, editor decorations, submit flow |
| `src/main/kotlin/.../notify/` | Attention HTTP endpoint, balloon service, hook installer |
| `src/main/kotlin/.../settings/` | Persistent settings and configurable UI |
| `src/main/resources/META-INF/plugin.xml` | Plugin descriptor |
| `src/main/resources/META-INF/pluginIcon.svg` | Plugin logo (Plugins list / Marketplace) |
| `src/main/resources/icons/` | Tool window icon |
| `src/main/resources/terminal/` | Bundled xterm.js and addons |
| `src/main/resources/notify/` | Per-agent notification hook scripts (installed by the hook installer) |

## Troubleshooting

* **No embedded terminal / JCEF message** — use an IDE distribution that ships **JCEF** (typically recent JetBrains IDEs on supported OS/architectures).
* **CLI not found or wrong shell** — ensure `PATH` in the IDE environment includes the agent CLI binary; adjust the relevant command in **Settings → Tools → Agent CLI**.
* **History empty** — history is resolved from the agent's project folder under your home directory; paths must match how the agent encodes the project.
* **Terminal output looks laggy on huge paste-ins** — try enabling **Flow control** in settings. Disabled by default
    because it adds a small round-trip per \~200 KB of output.
* **Review prompt shows up in the agent but isn't submitted** — the plugin presses Enter shortly after pasting; press Enter yourself, and please open an issue naming the agent.
* **Add Agent Comment is greyed out** — comments can only be added to text files inside the project directory (not library sources, scratch files or files over 5 MB).
* **Attention balloon never fires** — re-install hooks from **Settings → Tools → Agent CLI → Attention Notifications** after upgrading the plugin or the agent CLI.

## Version

Plugin version is **`1.3.0`** (see `gradle.properties` and `plugin.xml`).

## License

This project is licensed under the Apache License 2.0. This license includes a specific "Limitation of Liability" and "Disclaimer of Warranty" to protect the contributors of this project. See the LICENSE file for full details.