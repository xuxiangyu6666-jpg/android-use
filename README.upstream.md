# Android Use

"Computer use" for your Android phone. Type a task like

> Open Revolut, get my EUR balance and email it to me@example.com

and an agent drives the phone through the UI (screenshots + accessibility tree, taps, typing, swipes)
until the task is done. When it finishes, it messages **"Task done: …"** or **"Task failed: …"** to a
WhatsApp chat (default: the `Notes` group).

- **Device control: [Shizuku](https://shizuku.rikka.app/).** A Shizuku user service runs with the shell
  (adb) uid. It holds a UiAutomation connection for fast UI-tree reads, taps, swipes and text entry,
  and uses `screencap` and `am start` for screenshots and launches. No root and no accessibility
  service needed.
- **Model: your ChatGPT/Codex subscription.** The app signs in with the same OAuth flow as `codex login`
  and calls the Codex Responses endpoint (`chatgpt.com/backend-api/codex/responses`), so usage counts
  against your plan, not an API key.

## Install

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Pegoku/android-use)

[Obtainium](https://github.com/ImranR98/Obtainium) installs Android Use from this repository's
releases and keeps it updated. Tap the badge on your phone, or add
`https://github.com/Pegoku/android-use` in Obtainium manually.

- **Stable:** tagged `v*` releases. This is Obtainium's default.
- **Latest `main`:** every push publishes a fresh `nightly.N` pre-release. To follow it, open the
  app in Obtainium and turn on **Include prereleases**.

Every release is signed with the same key, so updates install over each other. You can also
download the APK straight from [Releases](https://github.com/Pegoku/android-use/releases) or build
it yourself with `./gradlew installDebug`.

## Setup

1. Install and start Shizuku (wireless debugging, `adb`, or root).
2. Install Android Use (see above).
3. Open **Android Use**:
   - **Grant Shizuku access.**
   - **Sign in with ChatGPT.** This opens the browser on `auth.openai.com`, and the app catches the
     `http://localhost:1455/auth/callback` redirect itself.
     Alternatively, **Import auth.json** from a desktop `~/.codex/auth.json`. Because refresh tokens rotate,
     the phone and the desktop may then sign each other out, so signing in on the phone is preferred.
4. Optional: in **Settings**, pick the models and reasoning effort, the step limit, and the WhatsApp
   report chat.

## The app

Android Use opens as a chat, like the Gemini and ChatGPT apps. Ask a question or say what to do
on the phone from the same input; the assistant answers directly or hands the task to the agent,
and the task's progress and outcome show inline in the conversation. The drawer (menu icon) lists
your recent chats and starts new ones; the avatar opens Settings, which also holds the setup
steps, Codex usage and the assistant options. A task shows up in the chat as a card with the step
it is on and the phone's screen; **Steps** on that card opens the agent's full step log.

Attach pictures and files with the paperclip, or share them to Android Use from another app.
Pictures and PDF pages go to the model as images and text files as text. Other files are passed by
name and type only.

To steer a running task, type into the chat, or tap the live update and use **Steer** to reply
from the notification. The agent reads your message before its next step and follows it over the
original task. When the task is waiting on a question, the same box answers it.

## Default assistant

Android Use can replace Gemini or Google Assistant as your **default digital assistant**. In the
app, tap **Make default assistant**. With Shizuku running this is a single tap; otherwise it opens
the system setting. After that, long-press Home (or the power button, if set up) to open the
assistant over whatever app you're in:

- **Chat:** answers stream in. It uses web search for current information such as weather, news
  and opening hours, and replies in the language you write in.
- **Do things:** ask it to act ("text Anna I'm late", "turn on dark mode", "start this timer").
  The overlay steps aside while the agent works, then comes back with the outcome.
- **Ask about the screen:** the screen is captured before the overlay draws. Tap **Ask about
  screen** (or **+**) to attach it to your next message, so you can say things like "what's this?"
  or "reply to her".
- **When a task ends:** the overlay comes back over whatever is on screen and says whether it worked;
  tap the task row for the agent's own account. The reply box is ready for follow-ups ("that's the
  wrong contact", "now do the same for Anna") and one-tap chips offer **Try again**, **What went
  wrong?** or **New chat**. If the overlay isn't open, a notification says what happened, with
  **Reply** (type a follow-up right there) and **New chat** actions. Chats in the app and in the
  overlay are the same conversation, and text shared from another app lands in it too.
- **Recent chats:** the last conversations are listed in the app's drawer and when you open a new
  chat in the overlay; tap one to pick it up where it left off (screenshots aren't kept). Delete
  any with the bin icon.
- **Voice input** works in chat and the overlay. Under **Settings > Voice input**, choose
  English (US or UK), Spanish (Spain or Mexico), Catalan, or leave **Automatic** selected.
  On Android 14 and later, Automatic asks the speech recognizer to detect and switch languages.
  Support varies by recognizer and may require language downloads. Older Android versions use
  the recognizer's default language in Automatic mode. This setting leaves read-aloud unchanged.
- **Other controls:** read-aloud, copy, new chat and minimize.

Chat replies use the fast model. Phone tasks use the
agent described below.

## Models

The initial budget is 60 model turns by default. In the last eight turns the agent can
request a specific number of extra turns. The reviewer checks progress and the remaining
plan. Only explicit approval adds those turns. Extensions combined can at most double the
initial budget for that run. Action approvals and loop detection still apply.

Routine steps run on a **fast model** (default `gpt-6.1-terra`). The **main model**
(default `gpt-6.1-sol`) takes over for a few turns when an action fails, the agent
repeats itself, or a turn changes nothing. Only the main model can end a task, so a "done" from the
fast model is always double-checked. Clear the fast model field to use the main model throughout.

You can also share text from any app to Android Use to prefill a task.

While a task runs, its progress shows in an ongoing notification. On Android 16 this becomes a
**Live Update**: a pill in the status bar shows the step and how much Codex usage is left (for
example `S4 · 70%`). Tap the pill to expand it: you see the task, the current action, a thumbnail
of the screen, both usage limits, and a **Stop** button. The app's Codex card shows the 5-hour and
weekly limits with their reset times. The app follows the system's light or dark theme with its own
colors; **Settings > Appearance** switches to the wallpaper's colors instead.

Keep the phone unlocked for foreground tasks. By default the agent works on the foreground display.
Tap **Stop** in the app or in the notification to abort.

### Run a task off-screen

Tasks use the main screen unless you ask for background operation in the current
message. On Android 14 or newer with a current Shizuku release, you can say
“Open Amazon and compare three USB-C hubs in the background.” For a direct
request that skips chat interpretation, start with `/background` or `/desktop`.

```text
/desktop Open Amazon in the browser, compare three USB-C hubs under €40 and report the prices. Do not buy anything.
```

Android Use creates a temporary 720 × 1280 virtual display. The agent starts with
a blank screen, launches apps there and uses that display for screenshots, accessibility,
touch and text input. You can use the main screen meanwhile. Questions and approvals
are available in notifications and chat. The display closes when the task ends or
you tap Stop. The result stays in chat. Ask for background operation again for
each new task. The lock-screen setting alone never selects the virtual desktop.

- If Android cannot grant independent focus, setup fails. The agent does not retry on
  the main screen. Some apps block secondary displays, reuse an existing instance
  or show protected content as black. Android may route system dialogs to the phone.
- The display shares accounts, files, notifications and app data with the phone.
  Actions have real effects. Use `au` for UI interaction inside scripts. Shell access
  is optional and still device-wide. The desktop provides no security sandbox.
- Direct commands take a self-contained text task. They do not import the current
  screen or attachments.
- By default a desktop task requires an unlocked phone and stops if the phone locks.
  To let new tasks use your apps while the phone stays locked, enable **Settings >
  Virtual desktop > Allow tasks while locked**. Turning it off stops any task using
  that permission. Android can refuse this display mode, and individual apps may
  still require authentication.

## Shell access and approvals

- **`shell_read`** is always available. It runs a fixed allowlist of read-only queries, such as
  `getprop`, `dumpsys battery`, `settings get`, `pm list` and `wm size`. Commands run directly, not
  through `sh -c`, so `;`, `|` and `$(…)` can't chain anything.
- **`shell`** is off by default; turn it on in **Settings**. It runs any other command, with a
  reason the agent must give. Every script goes through review as a whole. A pattern filter also
  rejects known destructive commands. Shell access grants broad device permissions and the filter
  cannot establish the safety of arbitrary programs.

Shell commands and messages to recipients that your task doesn't name are **sensitive actions**:

- **Auto-review** (the default): a reviewer model (`codex-auto-review`) sees your original task, the
  exact action, the agent's stated reason, the recent steps and the on-screen text. On-screen text
  is marked as untrusted. The reviewer approves actions that clearly serve the task, denies
  unrelated ones or ones prompted by on-screen content (prompt injection), and asks you when unsure.
- **Always ask me**: every sensitive action waits for you to tap **Approve** or **Deny**, either in
  the notification or in the app. Unanswered requests are denied after 3 minutes.

### Scripting the phone

Enable **Allow shell commands** to let the agent combine Android shell utilities with
the built-in `au` function. One script runs in one model turn. Each call gets a fresh
`sh` process with a 30-second default timeout (`timeout_seconds` up to 120). Use
portable shell syntax. Installed utilities vary by Android version. Check with
`command -v` or `toybox` before relying on an optional command.

For example, the agent can wait for an export and inspect its status file locally.

```sh
set -e
au tap-text Export
au wait text 'Export complete' 20
until grep -Fq -e ready /sdcard/Download/status.txt 2>/dev/null; do
    sleep 0.5
done
au key back
```

| Goal | Commands |
| --- | --- |
| Read live accessibility labels and positions | `au ui`, `au ui \| grep -F 'Export'` |
| Launch or identify an app | `au launch 'Maps'`, `au package`, `au wait package com.example.app 10` |
| Tap a unique, exact label or use screenshot coordinates | `au tap-text 'Open'`, `au tap 100 200`, `au hold 100 200` |
| Swipe, append to a focused field or press a key | `au swipe 200 800 200 300 250`, `au type 'hello'`, `au key back` |
| Wait for text, disappearance or a stable layout | `au wait text 'Ready' 10`, `au wait gone 'Loading' 10`, `au wait stable 5` |
| Compare a rectangle with the last model screenshot | `au wait region_changed 20,100,300,80 10` |
| Delay or check files | `sleep 5`, `test -f "$file"`, `grep -Fq -e ready "$file"` |

Use `&&`, `set -e` or explicit status checks to stop dependent actions after a failure.
Keep commands in the foreground and make one `au` call at a time. Arguments must be
single lines. File descriptors 3 and 4 are reserved. The shell returns an exit status
and up to 6,000 characters of combined output. The agent gets a fresh screenshot
after the turn. No extra software needs to be installed on the phone.

`au` uses the existing Shizuku automation connection. Coordinates refer to the
agent's scaled screenshot. Native `input` uses physical display coordinates.
Avoid starting a second `uiautomator dump` session while Android Use is connected.

## CI/CD

`.github/workflows/android.yml` runs on every push and pull request:

1. Lint and run unit tests.
2. Build debug and release APKs.
3. Upload the APKs as workflow artifacts.

Each push to `main` also publishes a new **nightly** pre-release (`nightly.N`, named after the
latest release, e.g. `0.5.1-nightly.15+45b7c4b`) with the signed APK, replacing the previous one. Pushing a
`v*` tag (for example `git tag v0.2.0 && git push origin v0.2.0`) publishes a versioned GitHub
release.

To give releases a stable signature, so that updates install over the previous version, add these
repository secrets:

| Secret | Value |
| --- | --- |
| `KEYSTORE_B64` | `base64 -w0 release.jks` |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias |
| `KEY_PASSWORD` | key password |

Without these secrets, the release APK is signed with a throwaway debug key, and it won't install
over a previous build. For local release builds, put `storeFile`, `storePassword`, `keyAlias` and
`keyPassword` in a git-ignored `keystore.properties` file.

## How it works

| Piece | File |
| --- | --- |
| Shell-uid service hosted by Shizuku | `shell/ShellService.kt`, `IShellService.aidl` |
| Screenshot / UI-tree capture, input actions | `device/Device.kt`, `device/UiTree.kt` |
| Codex OAuth (PKCE, refresh, auth.json import) | `auth/CodexAuth.kt` |
| Streaming Responses client | `llm/CodexClient.kt` |
| Observe → act loop, tools, prompt | `agent/Agent.kt`, `agent/Tools.kt` |
| Task + WhatsApp report orchestration | `agent/TaskRunner.kt`, `agent/AgentService.kt` |

On each turn, the model gets a downscaled screenshot plus a numbered list of on-screen elements
(including popups and dialogs), then calls one or more tools:

`batch`, `tap`, `type_text`, `fill_form`, `scroll`, `scroll_to`, `swipe`, `press_key`, `launch_app`,
`list_apps`, `open_uri`, `open_settings`, `compose_sms`, `compose_email`, `shell_read`, `shell`,
`wait`, `wait_for`, `save_note`, `finish`

The tools are designed to save model round trips:

- `batch` runs several actions in one turn. Element ids are re-mapped if the screen shifts, and the
  batch stops at the first failure.
- `fill_form` fills several fields in one call.
- `scroll_to` keeps swiping until the target text is on screen.

The agent checks for a stable layout after UI actions. Read-only calls skip this step.
Traces record `settleMs` separately from observation and model timings.

### Waiting inside a batch with shell access off

For example, the agent can tap Export, wait up to 30 seconds for "Export complete",
then press Back in a single turn. A timeout stops the sequence before Back. All waits
run locally and accept positive durations up to 120 seconds per action.

- `wait(seconds=5)` sleeps for the full five seconds.
- `wait_for(condition="text", text="Export complete", seconds=30)` checks visible
  accessibility text and labels. Use `gone` for disappearance, `package` for an exact
  foreground package name, or `stable` with null text for one second of unchanged layout.
- `wait_for(condition="region_changed", text="20,100,300,80", seconds=10)` compares
  a rectangle (x, y, width, height in screenshot pixels) with the last screenshot
  the agent saw. It triggers when at least 1% of pixels differ by 24 or more in any
  RGB channel. Animations can trigger it too.

UI actions, screenshots and accessibility reads use the display selected at task start.

For code and long text, focus the editor and use `read_editor(offset=0)`. On the phone,
this selects all and copies, replacing the shared clipboard and leaving the text selected.
The tool checks the copy timestamp and source app before returning text. It rejects
password fields and clips marked sensitive. On the virtual desktop it reads only the
focused accessible field, so editors that hide their contents may be unreadable there.
Each page includes a continuation offset when needed. The direct tool logs only the
result header. Approved scripts can use `au read-editor [OFFSET]` and pipe the result
through `grep` or `sed`. Script output is subject to normal shell logging and truncation.

Only the latest screenshot is sent in full, which keeps long tasks cheap. Text is set directly on
the focused field through accessibility. If that fails, the agent falls back to `input text` or a
clipboard paste.

## License

[GPL-3.0](LICENSE). Shizuku and the other dependencies use compatible licenses (Apache-2.0).
The bundled typefaces (Bricolage Grotesque, Instrument Sans, JetBrains Mono) are under the
[SIL Open Font License 1.1](https://openfontlicense.org).

## Exporting action traces

In **Settings > Diagnostics**, tap **Export chats and actions** to save a ZIP locally.
It contains saved conversations in `chats.json` and the last 30 task runs as
`runs/*.jsonl`. Detailed actions are recorded only after installing this version;
old chats contain outcomes, not recoverable action histories.

Each trace records ordered timestamps and elapsed time, the chat ID, task and model
settings, screen text and signatures, model calls and their duration, full tool
arguments and results (including batch sub-actions), retries, steering, questions,
approvals, and the final outcome. The task outcome and optional WhatsApp reporting
are separate events. Events are appended during the run, so stopped runs remain
inspectable. A run without `run_end` was interrupted, and a live export may have an
incomplete last line. Screen images and authentication files are not exported.
Exports can contain private screen text and entered values. Review them before sharing.

For navigation loops, compare repeated `observation` signatures with the intervening
`action_start` and `action_end` records, then check model switches and retries.
Current loop detection only warns about identical tool arguments within ten recent
actions, and unchanged consecutive screens. Changing element IDs or coordinates and
alternating between screens can evade it. Recovery switches to the main model for
three turns; it does not terminate a navigation cycle. Earlier screen details are
also removed from model context, making recovery harder. Traces now preserve that
evidence for diagnosing the actual sequence instead of guessing from a final summary.

Run the offline analyzer with Python 3 (no dependencies):

```sh
python3 scripts/analyze-traces.py /path/to/android-use-diagnostics.zip
```

It summarizes saved outcomes, model latency, retries, unchanged screens and repeated
screen sequences. Loop flags are review leads, since revisiting a screen can be intentional.
