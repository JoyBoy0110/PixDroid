<p align="center">
  <img src="assets/pixdroid.png" width="160" alt="PixDroid logo: a winking cyan droid">
</p>

<h1 align="center">PixDroid</h1>

<p align="center">
  One AI assistant for your Android phone: it controls the phone, knows you, and is a full chatbot too.<br>
  <a href="docs/REFERENCE.md">Reference</a> · <a href="../../releases">Download</a>
</p>

---

PixDroid is an Android app with a Go agent built in. Talk to it by typing or by voice, in any language your model speaks, and it uses real phone tools: calendar, alarms, calls, messages, navigation, music, notifications, the clipboard and any app through accessibility. Everything runs on the phone. Only the model call goes out, to the provider you choose.

## Vision

PixDroid aims to be a strong AI assistant that can do anything the phone, the web and your accounts make possible, and at the same time a full chatbot, so one app is your all-in-one tool: ask, write, research, plan, translate, read pictures and files, and act.

The rule behind every feature is **build the power first, then let the owner control it**. Every ability (a tool category, a brief card or a part of one, a model, a permission) is a switch you can turn off, so the same install can be a small quiet helper for one person and everything at once for another. New features arrive as options with sensible defaults, never as something forced.

## What it does

| | |
|---|---|
| **Talks and listens** | Chat UI plus hands-free voice mode with an on-screen overlay. Wake it by name ("Hey Pix"); you can set as many wake-up names as you like. |
| **Acts on your phone** | Creates calendar events, sets alarms, timers and reminders, calls and texts contacts, starts navigation, plays music, reads notifications, searches the web and drives other apps. |
| **Knows your defaults** | Saves events to your default calendar without asking and opens your preferred alarm, maps and music apps. If an event has no end time it asks instead of guessing. |
| **Remembers** | Say "remember that..." and it keeps the fact in a long-term memory you can read, edit and export. |
| **Daily brief** | A Now-Brief-style page and morning message: calendar, notifications, reminders, weather, what is playing. Each card is a switch, and the weather card has about twenty selectable parts (hourly, feels like, UV, wind, sun, moon, air quality and more). |
| **Reads pictures** | Send a screenshot or photo (a ticket, a poster) and it adds the event or answers about it. Pictures go only to models tagged Vision, each with a Test button. |
| **Any model, with fallback** | OpenAI, Anthropic, Gemini, Groq, OpenRouter and any OpenAI-compatible endpoint. Save several models and PixDroid swaps to the next one when one is down or rate limited, and tells you which one failed and why. |
| **Shows its work** | A thought-process line shows each step while it works and stays attached to the answer. Rate any answer 👍/👎; a 👎 builds a ready report you can hand to Claude. |
| **Fast** | Replies stream as they are written, independent tool calls run in parallel, the prompt is ordered for provider caching, and only the phone tools relevant to your request are sent. Simple commands (math, reminders, open chat) work offline. |
| **Yours to shape** | Personalities, themes, many chats with search, translate mode, offline speech models, and optional channels (Telegram, Discord, Slack, WhatsApp, LINE) and MCP servers. |
| **Many languages** | The app UI is in English and Japanese, and the assistant understands commands in the languages your speech engine and model support. |

## Install

1. Download the latest APK from the [Releases](../../releases) page, or build it yourself (see below). The app can show what changed between versions under Preferences → Updates.
2. If Play Protect blocks it: Play Store → profile → Play Protect → settings → turn off "Scan apps with Play Protect" while installing. On Samsung phones you may also need to allow restricted settings for the app.
3. Set the app's battery usage to **Unrestricted** (Settings → Apps → PixDroid → Battery), otherwise Android may stop the built-in backend and the app shows "Disconnected".
4. Open PixDroid and follow the setup wizard: choose a model, paste your API key, and for OpenAI-compatible providers set a Base URL.

### Picking a model

Type the model as `provider/model`, for example `anthropic/claude-sonnet-4-6` or `gemini/gemini-3.6-flash`. For an OpenAI-compatible service such as Groq, set the Base URL (`https://api.groq.com/openai/v1`) and use the provider's own model id, for example `openai/gpt-oss-120b`. PixDroid does not rewrite model names beyond the leading provider tag. Pictures go to the models tagged Vision under Preferences → Assistant → AI models.

## Make it yours

Open **Preferences** (the gear in the chat).

- **Assistant:** AI models, voice, personality, memory and wake-up names.
- **Features:** the daily brief cards and the weather parts, the pop-up when you unlock the phone, widgets, mail-to-calendar scanning and routines.
- **Tools:** a switch per ability. Contacts, calls and notifications are off by default because they touch private data; grant the matching Android permissions when asked. Notification reading also needs notification access in system settings.
- **Default apps and calendar:** choose where events are saved and which apps open for alarms, navigation and music.
- **Wake-up names:** add names, record voice samples, and switch listening on. English names can be matched fully offline with a small Vosk model (about 40 MB); other languages use Android's speech recognizer. Vosk models for more languages can be downloaded and removed in the app.
- **Storage folder:** wake-up samples and memory exports are written to the folder you pick.
- **Appearance:** light, dark or system, accent presets, wallpaper colours or your own colour.
- **Developer options:** debug log, gateway connection and self-tests.

## Examples

- "Add a meeting today at 9:15 that says stand-up."
- "What do I have on the 31st?"
- "Call dad."
- "Summarize my notifications from the last few hours."
- "Remember that I prefer short answers."
- "Give me my daily brief."
- "What song is playing?" (needs notification access)
- "Hey Pix, set a timer for ten minutes."
- Share a picture of a ticket: "Add this to my calendar."

## Google sign-in

"Connect Google" works once a Google Cloud project knows the app. Set it up once, separate from other apps:

1. Create a project in the [Google Cloud console](https://console.cloud.google.com) and enable the Gmail API and the Google Drive API. Under Data Access add the scopes `https://mail.google.com/`, `.../auth/drive.readonly`, `.../auth/drive.file` and `.../auth/drive.appdata` (all `https://www.googleapis.com/...`).
2. Set the audience to **External** and press **Publish app**, so any Google account can sign in. Without verification, each person sees an "unverified app" warning once (Advanced, then continue), and the project is limited to 100 people. Do not pick **Personal**: it allows one account only and can't be changed later.
3. Create an OAuth client of type "Android" with the package `io.pixdroid` and the SHA-1 `1E:F7:99:1D:F6:F9:4D:33:C2:7E:4B:8C:1B:EB:54:DE:E8:08:41:18`, the public fingerprint of the release key. Nothing goes into the code.

## Build from source

Requirements: Go 1.25.6+, JDK 21, Android SDK 36 (build-tools 36.0.0).

```bash
make generate                    # embed workspace files
make build-android-arm64         # Go backend → libpixdroid.so (arm64-v8a)
cd android
./gradlew assembleEmbeddedDebug  # APK with the backend inside
./gradlew test lint              # checks
```

Create `android/keystore.properties` and a keystore first (both are git-ignored). Go checks: `make check`. Before a release run `scripts/release-check.sh`, which re-checks every past fix listed in `tests/regressions.json`.

Flavors: `embedded` bundles the Go backend; `termux` expects the backend to run separately in Termux (see the [reference](docs/REFERENCE.md#termux-version)).

## How it fits together

```
Compose UI ──WebSocket 127.0.0.1:18793──▶ Go agent (libpixdroid.so)
     │                                       │  LLM · tools · memory · channels
     └─── HTTP config API 127.0.0.1:18790 ◀──┘
Android tools (calendar, alarms, calls...) run in the app and are called by the agent over the same socket.
```

More detail, every setting and the full tool list are in the [reference](docs/REFERENCE.md).

## Privacy

Chat history, memory, preferences and voice samples stay on your phone (in the folder you pick). Messages and the tool results the agent needs are sent to your chosen model provider. Weather uses Open-Meteo (and MET Norway for moon times) without a key. The Google speech option sends audio to Google; use the offline engine to avoid that for English names.

## Credits and license

PixDroid started as a fork of [ClawDroid](https://github.com/KarakuriAgent/clawdroid) (MIT), which itself builds on PicoClaw and nanobot. The mascot is original. MIT licensed, see [LICENSE](LICENSE).

### 2.4.0
- **Preferences → Tools**: a switch per ability (contacts, calls/SMS, calendar, notifications, …). Contacts, communication and notifications are off by default; turn them on to use "call dad".
- **Stop button**: while a reply is being produced the send button turns into Stop and cancels the request.
- **Debug on/off**: switch in Preferences → Debug (`debug_log` in the config).

### 2.5.0
- **Translate** (Preferences → Translate): pick two languages, tap a microphone to speak in one and hear the other. Text mode detects the source language. Uses your configured LLM through a short, history-free call (`POST /api/translate`), so it is fast and cheap.

### 2.6 – 2.9
- **Screen reading** (`read_screen`): "what is on my screen?" / summarize or translate this page. Turn on Tools → Screen reading and the accessibility service. Photos and screenshots use the optional **Vision Model** setting (LLM settings) when an image is in the conversation.
- **Email to calendar** (Preferences → Email to calendar, off by default): event-like email notifications become calendar events with a confirmation notification.
- **Routines** (Preferences → Routines): saved multi-step instructions triggered by a phrase, the Run button, or a daily time (`GET/PUT /api/routines`).
- **Assistant button**: PixDroid registers as a digital assistant (side-button long press / corner swipe).
- **Look**: a Siri-style living glow in the wake-up overlay and voice mode, and a slowly drifting aurora behind the settings screens.
- **Wake-up fix**: waking without "Display over other apps" used to crash; it now asks for the permission instead.

### 2.10.0
- **First-run setup screen** (also Preferences → Permissions and setup): every permission with a status tick and an Allow button, default assistant, battery, overlay, accessibility, and one button that turns on all abilities.
- **Wake phrase**: say "Hey <name>"; the phrase is configurable (blank = name only).
- **Assistant debug**: Debug → App events now logs the overlay, phases, what it heard and errors; "Test assistant overlay" button opens it without the wake word.
- **Chat look**: glassy gradient bubbles and a Siri-style glow along the bottom while the assistant works.
- **Faster actions**: the assistant no longer double-checks a successful action with extra tool calls.

### 2.10.3
- **Slow-call guard** (LLM settings → "Retry slow replies after", default 10 s, 0 = off): a model call that has produced nothing for that long is abandoned and asked again once. It wraps every model call (chat, summaries, translate, event extraction, sub-agents). Hosted models sometimes stall one request for 20 s+ that normally takes 0.5 s.

### 2.11.0
- **Preferences split into pages**: Get started, Assistant, Abilities, Defaults, Look, Data and help. The Preferences screen is now a short menu.
- **Wake word hears sound-alikes** ("Hey picks" = "Hey Pix") and logs what the recognizer heard, why the listener paused, and recognizer errors (Debug → App events).
- **Layout**: button and chip rows wrap instead of squeezing ("Clear", "App events"); the animated background is evenly tinted so no side looks washed out.

### 2.12.0
- **Saved models** (Preferences → Assistant → AI models): save several AI models (name, model, key, base URL, Vision tag), tap **Use** to switch instantly with no restart, and reorder them. With **Automatic swap** on, if the active model is rate limited, down, times out or rejects the key, PixDroid tries the next saved model on its own and skips the failed one for 5 minutes. It never swaps after text has started streaming, so replies are not duplicated. API keys are never sent back to the app.
- **Vision model now works**: the model chosen for turns with an image is really used (it was ignored before).
- **Clock app no longer takes over**: setting an alarm or timer always asks the clock to stay hidden, the model can no longer turn that off, `show_alarms` is only for when you ask to see alarms, and if a clock app still jumps to the front PixDroid brings itself back.
- **Seamless glow**: the animated glow and background loop with no jump where they restart.

### 2.13.0
- **Calendar day view in the chat**: when you ask about your events, the reply now shows a mini calendar: a card per day with the weekday and date, all-day events as chips, and an hour timeline with colored event blocks (overlapping events sit side by side, today shows a red "now" line). The text answer is shorter because the card carries the detail. The card is stripped from copied, rated and spoken text.

### 2.13.1
- **Calendar card restyled** like a timeline agenda: dated header with rules either side ("Tomorrow · Thu, Dec 17"), all-day events as white pills under "On this day", then each event as a white card with a colored edge, start time on the left joined by a vertical line, time range, place and duration ("3h"). Past events today are dimmed and the one in progress shows "now".
- **All-day events keep their date** (they showed as 02:00 to 02:00 and could appear on two days).
- Asking again about your calendar runs the lookup again so the card shows every time.

## 3.0.0 — new look and first-run setup
- **Calendar card fixed and redesigned**: it was never reaching the chat (the backend attached it on a path the app does not use); it now does. The card has a Monday to Sunday week strip (days with events filled in), a dated header per day, all-day events as white pills, timeline cards with a colored edge, start time and duration, and "1h 30m free" between events. Replies in other channels (Telegram, etc.) stay plain text.
- **First-run setup**: on first start PixDroid now walks you through choosing an AI model (Groq, OpenAI, Anthropic, Gemini or any OpenAI-compatible service, with presets) and the folder for recordings and memory exports, before the permissions screen. Both steps can be skipped and changed later (Preferences). Existing installs are not asked again.

### 3.0.1
- The Android version code now follows the version (3.0.1 = 30001) instead of staying at 5, so every release installs as an update.

## 3.1.0 — do things for me
- **Send email** (`send_email`): "send an email to X saying Y" is really sent from your own mail account over SMTP, with no screen opening. Set it up in Preferences → Abilities → Email (Gmail, Outlook, Yahoo or any SMTP server; for Gmail use an app password). The password is stored only on the phone and never returned by the API. A "Send me a test" button checks it.
- **Send WhatsApp** (`send_whatsapp`): opens the chat with the message filled in and presses Send through the accessibility service. Without accessibility it opens the chat and says plainly that it is not sent yet.
- **Add to my notes** (`add_note`): Preferences → Defaults → Notes picks the notes app (Samsung Notes, Keep, any notes app) or PixDroid's own notes (text files in your storage folder).
- "Send ..." sends right away; "write ..." drafts in the chat and asks whether to send it.

### 3.2.0
- Rich cards in chat: code blocks with language label and Copy button, email and message drafts (with Send / Edit buttons on the latest reply), numbered steps, tip and warning callouts, link cards. Code is never read aloud; the other cards are.

### 3.3.0
- Password and API-key fields now use the password keyboard (no suggestions or autocorrect) everywhere, including config screens; more secret keys are masked.
- Preferences → About you: tell the assistant what to call you. Used in its instructions and in greetings.
- Welcome message: time-of-day greeting in a new chat, and a "welcome back" bubble when you open a chat after 6+ hours away.

### 3.3.1
- Preferences → Connected accounts: pick Google, Microsoft, Samsung and other accounts already signed in on the phone (the phone's own sign-in screen, no passwords in PixDroid). The assistant learns which accounts you have and uses their apps for you.

### 3.4.0
- Preferences reorganized into smaller sections: You and accounts, Get started, Assistant, Voice and wake-up, Abilities, Automations, Defaults, Look, Data and help.
- Accounts: "Add account" lists the Google, Microsoft and Samsung accounts on the phone with their type; link the ones you want. Own SMTP server is now optional and tucked away.
- Email now sends through the Gmail or Outlook app signed in on the phone (compose_email with send=true, auto-presses Send), so no credentials are typed in PixDroid.
- First-run setup can add several models at once ("Add another model"); they are saved together with auto-swap.

### 3.4.1
- Removed the unused "Backend config" entry from Settings.
- The bad-answer report can include the debug log (backend log and app events) with one checkbox, shown only when debug is on, so you no longer copy them separately.

### 3.5.0
- Models guide: a "?" button (top right) in Models and in first-run setup lists free and paid AI services, example model names and where to get each API key; "Use" fills the form.
- In-app updates: Preferences → Data and help → App update checks GitHub Releases and installs the newer APK over the app, keeping your data (same signing key).
- Fresh start: one button wipes all app data like a new install, so you never need to uninstall for a clean slate.

### 3.5.1
- Fixed Groq "tool_use_failed" errors: gpt-oss sometimes leaks internal markers into the tool name (for example `android<|channel|>analysis`). The backend now cleans the name and runs the call instead of failing the whole request.
- Old-conversation summarizing starts later (after 40 messages instead of 20), so it no longer competes with your next question for the model's rate limit.

### 3.5.2
- Calendar lookups are answered right after the device returns the events: a one-line lead-in plus the day-view card, with no second model call (the log showed that call taking 20 to 40 seconds on Groq).
- Found from your debug log: the model was sending its answer through the `message` tool, which dropped the calendar card and added two more slow calls. The assistant is now told to just reply normally.

### 3.6.0
- Quiet microphone: the system "listening" beep is muted for the moment the recognizer opens the mic, then restored (music keeps playing; streams that were already silent are left alone).
- New overlay: just the glowing pixel character. When there is something to say, a card grows next to it and fits the text (no fixed box). Tap the character to stop speech or open its small controls (mic, camera, screen, move, close); long-press to dismiss.
- Customization (Preferences → Look): 7 character colours, 7 accessories (cap, glasses, antenna, headphones, crown, bow) and 10 launcher icons (7 colours plus cap, glasses and crown variants).

### 3.6.1
- Overlay is stable again: fixed-size window (no resizing), the character never moves, text card no longer flickers, controls appear above/below the character.
- Mic: the Hebrew wake-word listener (Android speech recognizer) restarted every few seconds, opening the mic and beeping each time. It now mutes the beep, waits longer for silence and restarts more slowly. Latin-script wake names use the silent offline Vosk engine.
- LLM errors are short: "Token limit reached. Switch model." / "API key rejected." / "Model not responding. Switch model."

### 3.6.2
- Auto model swap works again: Gemini 3 rejected tool history made by another model ("missing thought_signature"); the bundled client is patched to send Google's placeholder signature, and that error now triggers a swap to the next model.
- Email: if PixDroid's accessibility service is off it no longer just opens the mail app; it opens Accessibility settings and says so. With the service on, Send is pressed automatically.

### 3.6.3
- Crash detection: every crash is saved with its stack trace and shown at the top of Debug → Log (and in bad-answer reports with the debug log), until you press Clear. The trail of events before a crash now survives the restart, and overlay start/stop and errors are logged.

### 3.6.4
- Crash fixed: waking the assistant while the app was in the background made Android refuse the microphone service and kill the app. It now catches that, and shows a "Tap to talk" notification instead.
- Mic constantly opening: with no offline wake-word model installed, PixDroid listened through the phone's speech recognizer (always streaming to Google, with clicks and error 11 every few seconds). It now downloads the small offline model (~40 MB) by itself and switches to it, which is silent. Error 11 now backs off for 4 s.
- Debug log now says why a failed model call was not retried on another model (only one model saved / auto-swap off / none left).

### 3.6.5
- Ask "which model are you?" (or "what model", "current model") and PixDroid answers from the app itself: no LLM call, no tokens, works even when the model's quota is used up. Say "switch model" / "next model" to move to the next saved model the same way.

### 3.6.6
- Fix: a saved model whose name has no provider prefix (for example `gemini-4-hydrogen`) was silently dropped, so the app saw only one model and never swapped. Bare `gemini…` / `claude…` names are now recognised, a saved model that cannot be built is logged and refused with the reason, and it no longer disappears silently.

### 3.7.0
- Debug → Self-test: one tap checks accessibility, overlay, microphone, wake model, battery, crashes, backend, and whether every saved model is really usable. Costs no tokens.
- `tests/regressions.json` records every fixed bug with its cause and expected result; `scripts/release-check.sh` (or `make regress`) replays all of them against the real backend with a pretend phone, so a fixed bug cannot return unnoticed. `make regress-live` adds scenarios that need a real model.
- `/api/models` now reports how many saved models the backend can really use and why any were skipped.

### 3.7.1
- Accessibility could not be switched on ("App was denied access"): Android blocks it for apps installed from a file until "Allow restricted settings" is chosen in App info. PixDroid now detects this, opens App info (three dots → Allow restricted settings) from the permissions list, the screen-capture guide and the email Send flow, and Self-test names the cause.

### 3.7.2
- Email: subject and body now travel inside the mailto link as well as the extras (Gmail opened with them empty), the Send button search is wider, and Debug → App events logs every step (compose opened, screen seen, button found, click result) so a failure shows exactly where it stops.

### 3.7.3
- Email through the phone's mail app: if Android refuses to bring the mail app to the screen, PixDroid retries once after 3 s and logs it; if it still fails it says so and points to the silent background route (Preferences → Email → own mail account with a Gmail app password), which sends with no screen at all.

### 3.20.2
- **The idle heartbeat check stays out of your chat.** Its background check ran in your live chat, so "HEARTBEAT_OK", a Thinking line or thought steps could appear in the feed while you were not typing and only vanished when you asked something. It now works silently and only a real alert is shown.
- **A picture sent earlier no longer breaks later questions.** The chat kept the picture and re-sent it with every turn; text-only models (for example Groq gpt-oss) refused it with "content must be a string", so every later question in that chat answered "Model error". Only the newest messages now carry pictures.
- **Pick what the weather card shows.** Preferences → Features → Daily brief card now lists weather parts like the Samsung weather app: summary, feels like, tomorrow's outlook, rain chance, 48-hour hourly forecast, today vs yesterday, 7-day strip, 15-day list, running, UV, humidity, wind, dew point, pressure, visibility, sunrise and sunset, moon, air quality and pollen. Only the ones you switch on show, on the Brief page and in the widget and pop-up text. The card looks the same as before until you choose. Air quality, pollen and moon times come from two extra free services and are asked only when switched on; pollen is only measured in some regions (mostly Europe). The temperature map and videos are not included.
- **Clear message when a picture can't be read.** If every vision model fails, the reply now names each one and why, for example "Gemini – model not found (404), check the model name", instead of "Model error. Try again or switch model."
- **Test button on every vision model** (Preferences → Assistant → Vision model). It sends a tiny picture to that model and tells you whether it works, so a retired or wrong model name shows up right away.
- **Up-to-date vision examples.** "Use Gemini example" and the "?" guide now suggest `gemini-3.6-flash` and Groq `qwen/qwen3.8-27b` (the old names had been retired or renamed).
- **Mailbox scan no longer times out.** The app waited only 10 seconds for the scan; it now waits up to 5 minutes, so mails with pictures and files finish and their events are added.
- **No more invented event end times.** When you ask the assistant to add something without an end time: for a movie it searches the film's runtime and uses start + runtime (and writes which runtime in the notes); for a meeting or anything else it asks "No end time on it. Default to 1 hour, or give me an end time?" and adds it after your answer. Events read automatically from mail and pictures (nobody to ask) keep the 1 hour default.
- **No more base Settings screen.** The gear in chat opens Preferences directly. The voice settings (engine, voice, speed, pitch, test) moved to Preferences → Assistant → Voice, the gateway connection to Developer options, and Memory was already in Preferences.

### 3.20.1
- **HEARTBEAT_OK really gone.** 3.20.0 stopped teaching the model the word, but old HEARTBEAT_OK answers were still saved in your chat history and the model copied them (even doubled). They are now removed from everything the model reads, and any left in a reply are stripped.
- **Changelog in the Updates window.** After "Check for updates" it lists what changed in every version between yours and the new one (new features, fixes, changes), and a "Changelog" button shows the full history, with your installed version marked. The history ships inside the app, newer versions come from the GitHub release notes, which now carry the same text.
- **Vision model help fixed.** The "?" in Preferences → Assistant → Vision model now explains that the model must be able to look at pictures and lists only models that can (Gemini, the OpenRouter free router, Groq preview, OpenAI, Claude), with the right base URL, instead of the chat-only list from the General model screen.

### 3.20.0
- **General model and Vision model are separate (Preferences → Assistant).** Two independent sets: your General models for chat and everything written, and your Vision models used only when a picture is involved (tickets, screenshots, pictures in emails). Each has its own saved list, its own active model and its own automatic swap, with its own key and endpoint, and neither depends on the other. With no vision model saved, pictures go to the general model as before. The old per-model "Vision model" field is gone from the form (existing values keep working).
- **Thought process in chat, live thinking in the overlay.** While the assistant works, the chat shows a small line that keeps changing (Thinking, Analyzing, Working it out, or the real step such as "Searching... (weather)") with a timer; tap it to open the live list of steps. Every answer then keeps a collapsed "Thought process · N steps · 6.2 s" block above it that opens like in Claude chat: what it read, each tool it used (done or failed, with seconds), and when it wrote the answer. The overlay shows the same changing words plus the last finished steps. When you rate an answer bad, the report includes the thought process so the review can see what happened.
- **No more stray "HEARTBEAT_OK" in chat.** The instruction that explained it was in every chat's prompt, so models sometimes answered a normal message with it. It now only exists for scheduled checks, and a stray one is stripped from normal replies.
- **The daily brief is built from parts.** Each section is its own small job run side by side: calendar uses the calendar tool, weather uses the phone's location and the weather tool, notifications, reminders and music use theirs. A short model request writes each part (none at all when a source is simply empty), then the parts are joined under one greeting. It no longer waits for the model to fetch things one at a time, so it takes seconds, not 45, and no longer hits the "request too large" limit. A source that fails shows "not available right now" instead of stopping the brief. A custom brief prompt still runs the old way.

### 3.19.0
- **Ask the assistant to go through your mail.** "Check my emails and tell me what's important", "add the appointments in my mail to the calendar". It reads your inbox read-only (nothing is marked read or changed) using the mail account you saved under You and accounts (Gmail needs an app password and IMAP switched on). It can open a whole email, not just a snippet, rank what matters, and add appointments to your calendar. Email text is treated as data, never as instructions.
- **It opens attachments.** PDF, Word (.docx), text, web pages and calendar invites (.ics) are read; pictures are looked at. If it is an event (ticket, booking, appointment) it goes into your calendar.
- **A mail notification opens the whole mail.** With a mail account saved (and Email to calendar on), each new mail is opened in full on the server: its text, attached documents and pictures are checked for events (a movie ticket image, a PDF invitation) and they go into your calendar. "Check my mailbox now" tests it. Without a saved account it still reads only the notification text.
- **Share any file to PixDroid.** Share a PDF, Word file, text or invite (or use "Read a file" under Email to calendar) and the event in it is added to your calendar.

### 3.18.0
- **Calendar from a picture.** Share a ticket, booking screenshot or invitation to PixDroid (Share → "PixDroid: add to calendar"), or use Preferences → Features → Email to calendar → "Read a picture". The vision model reads the title, date, time, place and details (hall, row, seat) and adds the event.

### 3.17.1
- **Every brief section is a coloured card** (schedule, alarm, reminders, notifications, recap), in the style of the weather card: icon, white text, time chips. The home widget uses the same coloured cards.
- **"Daily brief" everywhere.** The daily report/review is now called the daily brief in the app, widget and prompts.
- **Wake-up moved into Assistant** settings (no separate "Voice and wake-up" menu).
- **Fixed: wake word broken in 3.17.0.** The smaller release build had removed the offline voice engine; it is kept now.
- The recap no longer shows the "Memory threshold reached" warning.

### 3.17.0
- **Much smaller updates.** The published APK is now the optimised release build, arm64 only, with the backend stripped: about 117 MB before, roughly a quarter of that now. It is signed with the same key, so it installs over the previous version.
- **Daily brief settings (Preferences → Features → Daily brief).** Switch each card on or off (weather, schedule, next alarm, reminders, notifications, quick actions, recap); the Brief page, the widget and the pop-up follow.
- **Daily brief pop-up.** Optionally, the first time you unlock your phone after the hour you pick, the brief appears over the screen once for the day. Afterwards it lives in the app and the widget. Developer options has "Test daily brief overlay".
- **"Show me my daily brief" now gives the real brief.** Typing that (or daily review / report / recap) in the Daily review chat runs the real review instead of an improvised summary; other messages there use every tool.

### 3.16.1
- **Timestamps on every message.** A small time sits in the bottom corner of each bubble: yours at the bottom right, the assistant's at the bottom left. Today shows "11:34", yesterday "Yesterday 23:59", this week "Mon 08:00", older "1 Dec 20:15".

### 3.16.0
- **Daily brief, in the spirit of Samsung's Now Brief.** A new page (Preferences → Daily brief, or tap the daily widget) with a big title that follows the time of day ("Good morning" … "Late night recap") and a cards-with-a-sentence layout: a **weather card** (current temperature, place, high/low, tomorrow's outlook, the rain chance for the next hours, and a 7-day forecast, blue by day and violet at night), your **schedule** (tomorrow's after 21:00), the **next alarm**, upcoming **reminders**, a **notifications digest**, **quick-action tiles** (Ask PixDroid, Set an alarm, Open calendar) and **PixDroid's recap** with a "New recap" button. Weather comes from Open-Meteo using your phone's last location; each card names its source. Without location or calendar permission the page offers an "Allow" button.
- **Widgets and the assistant overlay follow your design.** Both home screen widgets, the assistant's answer card and control row, and the reminder alert now use the chosen design (Classic, Refined, Liquid glass, Minimal), light or dark mode and accent colour, and update the moment you change them.
- **The daily widget is the brief.** Greeting, weather, schedule, next alarm, reminders, notifications and the recap, scrollable; ↻ refreshes the data (and asks for a new recap only if the last one is over 12 hours old).

### 3.15.0
- **A new look, with four designs to choose from** (Preferences → Display → Design). Each applies to every screen, the chat bubbles and the message bar, in light and dark:
  - **Classic**: the frosted cards you know.
  - **Refined**: inspired by Samsung's One UI and its AI features tabs. Calm grey surfaces, solid rounded cards, a big title under the back arrow, and menu rows with colour icon tiles.
  - **Liquid glass**: translucent panes with a bright rim, a soft sheen and shadow over a vivid colour backdrop; bubbles are glass too.
  - **Minimal**: black or white, no boxes, thin dividers; your messages get a whisper of colour and replies have no bubble.
  The menu rows in Preferences show colour icon tiles in every style except Classic.

### 3.14.1
- **Daily report in the style of Samsung's Now Brief.** The report now starts with a greeting and the one thing that matters today, then one card per source: ☀️ Weather, 📅 Today, 🔔 Notifications, ✅ Reminders, 🎵 Now playing (only the ones you switched on). On the home screen widget each card gets its own colour (blue, purple, amber, green, pink) with short lines under it; in the app chat it is the same text with headings.

### 3.14.0
- **Two home screen widgets** (long-press the home screen → Widgets → PixDroid).
  - **PixDroid chat (4×1):** the mini pixel character (in the colour and accessory you chose) and an "Ask PixDroid…" line. Tap the line or the character to type to the assistant, tap the mic to talk.
  - **PixDroid daily report (4×4, resizable):** your latest daily review, cleaned up (headings, bullets), scrollable. The ↻ button asks for a new report now, and the widget refreshes by itself when one arrives. Tap the header or the text to open the report's chat.

- **Daily report is a real report again.** When the AI providers were busy, the daily review was answered straight from the calendar lookup ("You have 3 events:" and nothing else). The review is now always written by the model from all its sources and starts fresh each time (old reports no longer pile up and trigger "request too large" on small plans).
- **Daily report: weather and the rest, once.** The review sent the model every tool plus the whole phone schema, which small plans refuse (413), so only the calendar came out. It now offers only calendar, notifications, location, music, reminders and weather. Starting a report by schedule, "Send now" and the widget's refresh within 90 seconds of each other produce one report, not several.
- **"The 31st of this month"** (or "on the 5th") now looks up exactly that date instead of today.

### 3.13.1
- **Preferences reordered.** Display (theme, character) → Chat (assistant overlay, read-aloud, ratings, review) → Assistant (models, personality, memory) → Voice and wake-up → Features (tools, translate, reminders, routines, email to calendar) → Defaults and storage (calendar, default apps, storage folder) → You and accounts → Permissions (setup, assistant button) → Developer options (app update, self-test, debug).

### 3.13.0
- **Email to calendar works for plain mails.** A mail saying "come to a meeting with me tomorrow at 5 pm" was ignored because it had no word like ticket or booking. A day word plus a time of day now counts, and the notification text is read in full (including the lines of inbox-style notifications). If the AI model fails (rate limit, offline), an offline reader understands dates and times by itself, in English and Hebrew: "tomorrow at 5 pm", weekdays, 18/12/2026, and cinema tickets (film, cinema, hall, row, seat, order number go into the event). All-day events from mail are stored correctly (no day-early shift).
- **Notification when it lands in the calendar.** "Added to calendar: …" now opens the event when tapped, and also says when the calendar refused it.
- **Easy to check.** Preferences → Email to calendar has **Test with a sample email**, and the self-test has a `mail_events` check (switch, notification access, calendar permission).
- **The mini week in calendar answers follows the days shown**: for next week it shows next week (Sunday to Saturday, or two or three weeks when the days span them).

### 3.12.3
- **"Next week" shows next week.** Asking for next week's calendar showed today's events. Two causes: the model asked for "the next 7 days from tomorrow", and Android's calendar also returns an all-day event of the previous day for phones east of UTC. A lookup for "next week" now covers Sunday to Saturday of next week, named weekdays give exactly those days, and all-day events that only touch the range through the time-zone offset are dropped.
- **Includes the "Wednesday and Thursday = two events" fix** from the previous push, which never reached the phone because the version number was not changed. The release check now fails if code changed under a version that is already out.

### 3.12.2
- **The weekdays you name decide the dates, in code.** When the busy model fell back to a small one, "two full days next week on Wednesday and Thursday" came out as Monday the 21st. Now, for a new all-day event, days joined by "and" ("Monday and Wednesday", "Wednesday and Thursday") become **separate events**, one per day, and a stretch ("from Wednesday to Friday", "Wed-Fri", and the same in other supported languages) is **one event** covering it. A single weekday the model got wrong is moved to the right day, and a duplicate call for the same event in one turn is skipped. Weeks start on Sunday; "next week", "this week" and the next occurrence are understood, in English and Hebrew. A `fix` line in the log says when this happened. Timed events with several days (different times) are still left to the model.
- **Self-test is easy to find.** Preferences → Data and help → Debug now has a **Run self-test** button that opens the Debug page straight on the Self-test tab (the plain log is still one tap away). It has a new `reminder_alert` check: it says whether "Display over other apps", full-screen notifications, the alarm notification channel and your chosen song are all in order.

### 3.12.1
- **All-day events land on the right day.** An all-day event was saved at local midnight, but Android stores all-day events as midnight UTC, so for you (UTC+2) it showed up one day early: "Monday" appeared on Sunday. They are now saved the way the calendar expects.
- **Dates are no longer guessed.** The model gets a list of the next 14 days with weekdays and was asked to use it ("next week Wednesday and Thursday" had been computed as Monday the 21st). All-day ranges are tidied up before saving: start at midnight of the first day, end at midnight after the last.
- **Honest confirmation.** After adding an event the reply now says what was added and when, for example "Added Vacation, Wed 23 Dec – Thu 24 Dec (all day).", instead of "Got it. Any more events?". It also skips a second model round trip (that one waited 37 s).

### 3.12.0
- **Customisable reminder alert.** Preferences → Automations → "Reminder alert": choose **Siri glow** (an animated rainbow edge that rotates around the screen) or a **static colour** (seven colours), and choose the sound: any of the phone's **alarm sounds** (same list as the Clock app) or **a song from your phone**. It loops at alarm volume until Done / Snooze, and falls back to the default alarm sound if the song is gone. **Test the alert** previews it.
- **Fits any screen.** The alert's card, text, buttons and glow scale with the screen and rotation: on a landscape phone the buttons sit side by side, on a tablet or foldable the card stays a comfortable width, and it keeps clear of the camera cut-out and system bars. It re-lays-out when you rotate or unfold.

### 3.11.0
- **Reminders pop up like an alarm.** When a reminder is due and the phone is unlocked, PixDroid draws a full-screen card over whatever you are doing (dimmed screen, big text, **Done** and **Snooze 10 min**), rings the alarm sound on a loop and vibrates, and wakes the screen. On the lock screen it still uses the full-screen alert from 3.10.0. If nobody answers for 2 minutes the noise stops and a quiet "Missed reminder" note stays. It needs the "Display over other apps" permission you already gave the assistant overlay.
- **On time.** Reminders now hold Android's alarm-clock permission, so they fire at the exact minute without you having to allow "Alarms & reminders".
- **Test the alert** button in Preferences → Reminders shows the pop-up right away so you can check it without waiting.

### 3.10.1
- **Stop always works.** If an answer never arrived (for example the model stayed silent) the app kept showing "busy" and Stop did nothing, because the backend had nothing to stop. Stop now ends the waiting state in the app immediately, and the wait gives up after 2 minutes instead of 5.
- **No more echoing yourself.** The long-press menu offered "Reuse" on the assistant's replies, which re-sent them as your own message. It now appears on your messages only.

### 3.10.0
- **Simple commands are instant.** Calculations ("what is 15% of 240", "12 times 7", "square root of 144", also in Hebrew), reminders, timers, alarms, the time and date, flashlight, do-not-disturb, ringer mode and opening an app are now handled by the app itself with no model call, so they answer in milliseconds instead of 5-12 seconds, and use no tokens. Anything unclear, or anything that fails, still goes to the model. Calls, navigation, calendar and "play X" are unchanged. Fast-lane commands are logged as `fast … handled without the model`.
- **Reminders ring like an alarm.** A reminder now uses the alarm sound and vibration, repeats until you press Done or Snooze, and opens a full-screen screen over the lock screen with big Done / Snooze 10 min buttons (like the Clock app). On Android 14+ allow "Full-screen notifications" for PixDroid if the screen does not pop up on its own. With no subject the reminder is simply called "Reminder".
- **Fixed:** Done and Snooze did nothing on a one-off reminder.

### 3.9.1
- **Wake word no longer fires on noise.** The silent offline engine now acts only on a finished phrase, needs every word of "hey pix" to be recognised with high confidence, and ignores sound that is too quiet to be speech. Its vocabulary also includes look-alike phrases, so background noise lands on those instead of on "hey pix". Rejected attempts are written to the log (`wake ignored: …`) so thresholds can be tuned.
- **Reminders without a subject work.** "Remind me in 1 minute" and "set a reminder for 3 pm" were rejected because a reminder needed text. They now become a reminder called "Reminder", and "set a reminder for/in/to …" is understood like "remind me …" (also offline).

### 3.9.0
- Reminders, like Siri and Bixby: "remind me to call mom at 5", "remind me in 20 minutes to take the food out", "remind me every day at 7:30 to feed the dog", "remind me every Friday at 4 to send the report" (English and Hebrew). A notification appears at the time with Done and Snooze 10 min; reminders survive a reboot. Ask "what are my reminders" or "delete the reminder about mom". They are listed (and can be deleted) in Preferences → Automations → Reminders, and also work with no model when you are out of tokens.
- For exact timing Android needs "Alarms & reminders" allowed for PixDroid (a button in the Reminders card; the Self-test shows it). Location reminders ("when I get home") are not included yet.

### 3.8.0
- New chat-style assistant overlay (like Siri, Bixby and Gemini): a panel over the current app with the whole conversation (markdown and calendar cards), a text box, a mic button and a button that continues in the full chat. Long answers stay readable; only the first sentences are read aloud, and only after you spoke (changeable).
- The mic is no longer forced open: in the chat panel it opens when the panel opens by voice or the side key, when you tap the mic, and not at all from the new Quick Settings tile "Ask Pix". The pixel character is still available and keeps listening. Pick style, mic behavior and read-aloud in Preferences → Voice and wake-up → Assistant overlay.
- The wake word can be limited to "only while the screen is on".
- An error answer from the backend (for example "Switch model") now shows at once in the overlay instead of after a 30 second wait.

### 3.7.7
- Fixed the mic opening again and again: the wake engine setting "Google" is gone (an old saved "Google" now counts as Auto). The silent offline model is used whenever it is installed.

### 3.7.6
- If a model runs out of tokens or is rate limited in the middle of a request, PixDroid now finishes from what the tools already did (for example "Email sent to ...") instead of saying the request failed.
- A sent email is confirmed straight from the send result, with no second model call (saves tokens, faster).

### 3.7.5
- Say "open chat" (or the same words in another language) to the overlay: it opens the chat app straight away on the phone, with no model call and no tokens. It also accepts what the recognizer tends to hear ("open your chest", "open the chip").
- Offline fail-safe: when every model fails (out of tokens, no internet, all providers down), simple commands still work in English and Hebrew: timer, alarm, flashlight, music, silent/vibrate, do not disturb, call, navigate, open an app, today's or tomorrow's calendar, the time and the date. Anything else still gets the short "Switch model" message.
- The wake listener waits longer after repeated recognizer errors (4 s up to 60 s) so a broken phone speech service cannot keep opening the mic, and the log now says why each wake engine was chosen.

### 3.7.4
- The overlay and voice now read out each calendar event with its time, length and place instead of only "You have 3 events".
- The overlay can open the full chat: tap the answer card or the new chat button in its controls.
- An empty reply from a model ("I've completed processing but have no response") now hands the turn to the next saved model instead of being shown.

### 4.1.0
- **New daily brief.** Page, pop-up and widgets in a Now Brief style: your appearance style, tinted by the time of day. A summary sentence under the greeting; at night the alarm and tomorrow come first.
- **Three new widgets.** A 4×2 brief, 2×2 weather and 2×2 next up.
- **Tidier weather card.** Rain chance is part of the hourly forecast, the long list replaces the 7-day strip, and humidity and dew point, sun and moon, and air quality and pollen share a box.
- **Test the pop-up** from the Daily brief settings.

### 4.2.0
- **The brief widget fits any size.** Resize it from 1×1 up to the full brief: it shows the next thing first, then the weather, then the rest of your day. A tall one scrolls.

### 4.4.1
- **Ignore app alerts in the daily brief.** Under Daily brief settings, "Ignore alerts from apps" lets you tick apps to leave out of the brief, its widgets and the recap. Chat questions about notifications still see everything.

### 4.5.0
- **Continue with Google**: sign in with Google's account picker (optional). Each account has its own chats, memory, settings and keys on the phone, and signing out hides them until it signs in again.
- Gmail and Drive are now separate switches you turn on after signing in.

### 4.6.0
- **Where chats are saved**: keep them on this phone, or also in your Google Drive (a hidden PixDroid folder). Chats and memory follow your account to another phone. Keys, passwords and pictures stay on the phone.

### 4.7.0
- **Tidier "You and accounts"**: your name, Google sign-in, one Gmail switch, one Drive switch and where chats are saved are in one card. The "Connected accounts" list is gone.
- **Faster mail**: the inbox list is read in one request instead of one per email.

### 4.12.1
- **"Reminder in 2 minutes saying ..." works**, and Pix no longer says something was set when nothing was done.
- **"Where do I hide the wake up notification?"** shows the right setting.
- **Better bug reports**: they list your latest requests, including ones from the side-button overlay.
- **Voice** retries quietly when the speech service drops.

### 4.12.0
- **Settings reordered**: every subject is one tap from Preferences in four groups, with a status card on top and the daily brief settings in one place.
- **Reminders keep their text.** "Remind me in two minutes to ..." showed only "Reminder".
- **Reminders ring on a locked phone** with the same alarm sound and vibration as when unlocked.

### 4.11.1
- **No background notification either.** With "Run without notifications (test)" on, the plain "PixDroid" notification goes too.

### 4.11.0
- **"Close yourself" works offline.** The phone closes the assistant itself, with no model call.
- **Ask where a setting is** ("where do I hide the background notification?") and get the exact screen, offline.
- **No more NO_REPLY** in the chat. If there is nothing to answer, Pix says it can't reply to that.
- **Listen without a notification can now work.** Android was rejecting PixDroid's assistant service, so the test never ran. Preferences now says when it is not active.
- **Recordings follow your storage choice**: with Google Drive chosen, wake-up voice samples move to a hidden PixDroid folder in your Drive.
- **Switching back to This phone** brings chats, memory and samples to the phone, then deletes them from Drive. Choosing Drive keeps your chats on the phone too, so the app can show them.

### 4.10.0
- **One model list**: the separate Vision model screen is gone. Tag models with Vision; pictures use them from the top of the list. Your old vision models moved to the top, tagged.

### 4.9.0
- **Export and import your models** as a file (General model screen), with a preview before anything is saved.
- **Vision tag**: pictures go only to models marked Vision, and you are told when none has a key. Models can be turned off without deleting them.

### 4.8.2
- **Saved API keys** show as dots when you edit a model, instead of an empty field.

### 4.8.1
- **Readable calendar answers** in the Glass style, and a holiday listed by two calendars shows once.
- **No raw calendar code** in notifications, the brief's Recap, the widget or bug reports. Recap shows real briefs only.
- **Fewer dead ends.** The brief counts notifications when the model fails, and the mode question never goes to the model.
- **Notifications.** Buttons in Preferences to hide the two background notifications, and a test option that listens for the wake word without one.

### 4.8.0
- **Fewer mistakes without the model.** "Did I set an alarm?" or "cancel the timer" now go to the model instead of running the wrong phone action.
- **Smaller requests.** Old tool results and history are trimmed, small talk carries fewer tools, and the daily brief lists your events without a model call.
- **Nothing lost quietly.** Missed reminders fire when the phone comes back, scheduled and background answers reach the chat, briefs arrive without opening the app, and a too-large request no longer deletes history.
- **Fixes.** Wake word after a reboot, the camera in the chat panel, typing into other apps, long spoken replies, photo format, search links and ticket mails.
- **Faster.** Replies appear in the overlay as they are written, and the app redraws less.
- **Privacy.** App data is left out of Android backups, and developer options are only for the owner's account.
- Releases now carry one APK, for arm64 phones.

### 4.4.0
- **Package tracking.** Ask where your parcels are. PixDroid reads your Shop account (ask it to connect Shop once), and also picks up shipping emails and notifications.

### 4.3.0
- **Connect Google** (Preferences → You and accounts): sign in once with Google's own dialog. Gmail needs no app password any more, and each service has its own switch.
- **Google Drive**: ask PixDroid to find a file, read it or save a new one.

### 4.1.1
- **Next alarm says which app set it.** Android reports alarms from any app, so the brief and its widgets now name the app, and the brief card has a button to open it. An alarm from an app that is not a clock is no longer called yours.

### 4.0.3
- **"What mode are you in?"** is answered at once: the mode that is on, or why none is.
- **Driving and Workout switch on automatically**. Android Auto, car mode or Bluetooth named "car" is enough for Driving; speed is no longer needed. Modes you edited stay as they were.
- **Mode shortcuts**: a Samsung routine can open "Workout mode" and, when it ends, "Automatic mode" (app action on PixDroid). This is how Workout switches on, since Samsung does not let apps read its modes.

### 4.0.2
- **Repeating meetings**: ask for "every Monday and Wednesday until 18.2" and PixDroid works out the dates itself, adding one event per date and reporting them in one line.
- Fixed: long tasks are no longer cut off by PixDroid's own limit of 30 actions a minute.
- Fixed: the last message covers the whole request, not only its last part.
- Fixed: "delete all ..." no longer ends by listing the events.
- Fixed: a short follow-up, or "calender", no longer sends every tool to the model, and one request that is too large no longer benches a model.
- Fixed: a stalled model is asked again instead of returning an empty answer.
- **Bug reports** show dates and leave out app events from before the last update.

### 4.0.1
- **Moving events**: PixDroid moves events to another calendar in one step. The original is removed only after the copy exists.
- **Choose the calendar**: name a calendar when adding an event.
- **Calendars PixDroid can use** (Preferences → Calendar): switch any calendar off; all are on by default.
- Fixed: a long task no longer stops after the first event it adds.
- **No more long silent waits**: when a model is at its limit, the next saved model answers right away. If all are busy, it waits once (up to 30 seconds) and tries again.
- **Tasks with many steps**: the model lists every change once, and PixDroid runs, checks and reports them. A failed step stops later deletions.
- **Handover**: if a model runs out mid-task, the next one is told what is done. If none is free, the reply says what was and wasn't done.
- **Smaller requests**: email, file, user and sub-agent tools are sent only when the task needs them.
- **Better bug reports**: they list failures you didn't notice, changes made on the phone, and whole turns of the log.

### 4.0.0
- **Softer accessories.** Curved, fitted to each character body.
- **A new look.** Redesigned chat and message box, grouped settings, overlay panel and character, and reminder alerts. Each appearance style keeps its own texture.
- **Safer.** The chat socket now needs the same key as the settings and refuses web pages. The raw "intent" tool can no longer call or message while Communication is off. Fetched pages can't reach this phone or your home network.
- **Reading web pages works.** The assistant now gets the page text, not only its size.
- **Long chats keep their memory** when a summary is made or fails, and replies no longer go to the wrong chat when two run at once.
- **Faster.** The app notices the backend is ready right away, a message sent while it starts is no longer lost, simple actions answer without a second model call (voice too), slow but working model calls are not restarted, and an empty heartbeat list costs no model calls.
- **Overlay.** Answers are no longer doubled, "hey Pix" is heard even when written as a sound-alike, and you can allow full-screen reminder alerts from the alert card.

### 3.22.0
- **New logo.** A winking droid with a dark visor, on the app icon and every icon colour.
- **Pick the character's body and colour separately** (Preferences → Display → Pixel character): nine bodies (Pix, Neko, Orbit, Sprout, Nimbus, Bolt, Helmet, Visor, Lifted) and eight colours, including the new White. Accessories are still there.
- **Ten animated expressions**: it winks while waiting, wakes up when you call it, and reacts while listening, thinking and speaking, when it is done, asks you something, fails, is interrupted, sleeps with the mic paused, or when you thank it. The full set shows with the overlay look "Pixel character".

### 3.21.1
- **New home for PixDroid.** The repository moved to PixonLabs. The update check, the changelog and the project links now point there.

### 3.21.0
- **Assistant modes** (Preferences → Assistant → Assistant modes). Driving and Workout come ready and you can add your own. A mode can read replies aloud in the voice overlay and voice mode, tell the model you can't look at the screen (short spoken answers, advice against screen tasks except maps and navigation), set a tone such as a professional coach, switch tool categories off, try one of your saved models first, and make answers shorter or longer. The chat title shows the active mode.
- **Rules like Samsung routines.** Switch a mode on by hand, or by rules combined with "all of" or "any of" plus an optional "at least one of" group: Android Auto or car mode, a Bluetooth audio device by name, GPS speed, a Samsung mode or routine, Do Not Disturb, charging, headphones, a time window. Automatic switching is off until you turn it on. For driving, set your car's Bluetooth name.
- **Samsung detection is experimental.** It uses an interface Samsung does not document: routines are read where the phone allows it, and modes through the notification Samsung shows (needs notification access). Debug → Self-test has a `mode_detection` line with what your phone reports. Speed uses the latest GPS fix and is most reliable while PixDroid is on screen.
