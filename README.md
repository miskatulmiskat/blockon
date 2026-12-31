# BlockOn — Break your addiction

Free native Android (Kotlin, Jetpack Compose) app blocker + study timer for students. No ads, no account, fully offline (no INTERNET permission).

Website: https://blockon.pages.dev · Download: https://github.com/miskatulmiskat/blockon/releases/latest/download/blockon.apk · Developer: Miskatul Islam Miskat (https://miskatulmiskat.pages.dev)

## Version 4.48.0

- **Habit Shield (new)** — quit any habit: streak timer (days + hours), badge levels (Start → Legend, 0/3/7/15/30/60/90 days), Urge button = 5-minute calm lock with breathing animation, daily check-in, relapse restart with trigger note + history, best/total streak, optional PIN. In the Task tab beside the report.
- **Language** — all UI English; motivational lines (prayer verses, habit urge) in Bengali + English.
- Theme unchanged (dark/orange), no INTERNET/ads/account.

## Version 4.35.1

Small fix, theme unchanged (same dark/orange). See `UPGRADE-NOTES.md`.

- **Task** — pinned Shower/Water reminders moved off Focus/home into the Task section, pinned separately at the top of the task list (same custom shower time, phone-lock duration default 10 min, 2 emergency keys/week, water +1). No pre-made tasks otherwise.
- **New task form** — one simple screen: name, time needed (25m/45m/60m/Custom), Repeat, Carry over, Date, Alert, Save. Type selector, "More options", reminder/lock toggles, Pin to Top 3 and Subtasks removed; existing tasks keep their saved values.
- **Bag (Focus)** — boxes a bit smaller (54dp, Phone + 4 in one equal row) and moved up with proper spacing, fully visible above HOLD TO FOCUS, no overlap.

## Version 4.35.0

Premium + user-friendly cleanup, theme unchanged (same dark/orange). See `UPGRADE-NOTES.md`.

- **Bag** — slots back to full comfortable size, never squashed.
- **Permissions** — essential first (Accessibility, Usage, overlay, alarms), optional later; optional permissions never nag or block the app — only that feature stays off.
- **Task lock (new)** — lock toggle beside a task; at its alert time the task holds the screen for 30 seconds.
- **Shield** — "Shield healthy" card and empty placeholder cards removed; smaller smart suggestion ("Not now" hides it for the day); Cycle Use/Pause on one line.
- **Stats** — Block attempts/Focus score/Streak cards removed; one Download option for weekly + monthly reports.
- **Settings** — compact grouped sections, permissions preview row.
- **Bug fix** — Study Table never blocked by BlockOn itself.
- **Task** — no pre-made tasks, empty start. Pinned Shower/Water (moved to Task in 4.35.1); shower time locks the phone (custom duration, default 10 min, 2 emergency keys/week).
- **Time pickers** — one consistent premium wheel sheet everywhere, presets + any custom time.

- **Task (new tab)** — Focus · Task · Shield · Stats. Study tasks start a strict Focus session from the play button and bank the studied minutes; life tasks (Shower, Coaching with leave-time reminder + bag checklist) tick off with reminders; count tasks (Drink water x/8, +1). Top 3 pin, subtasks, carry-over, Today/Upcoming/Done, morning/day/evening/night groups, swipe complete/delete with undo. Important tasks alert full-screen for 20 seconds (Done / Snooze 5 min / Skip), then fall back to a notification; alert level is per task and never breaks a Focus/Shield lock. Study tasks create 1/3/7-day revision tasks.
- **Also new** — block-attempts stats, Quick Settings tile, Shield health check, revision + morning report notifications, monthly report, smart limit suggestion, flip-to-focus, focus score, monthly streak freeze, offline friend challenge code.

- **Focus (one section)** — Timer / Pomodoro / Stopwatch, always strict, no pause, no early end. Only Bag apps (Phone + up to 4) open during a session; Home/Back/Recents/split-screen return to the focus page, with a floating back-to-focus pill over Bag apps
- **Start Study** — permanent focus page until Stop studying; study keeps counting across kill/reboot (timestamp-based), floating time pill over other apps
- **Study Table** — full-screen landscape flip timer: fitted digits, date/weekday pills, orange seconds, 60-tick seconds line, and only one control — Stop & Save
- **Shield** — routines (overnight, days, explicit Sleep toggle, overlap warning), app limits (time + open count, fully off when reached), Cycle joined to Apps and to Reels separately (unlimited hour+minute Use/Pause/Daily, big wheel), website blocking only on real web surfaces (never blocks WhatsApp), Reels/Shorts blocking, 10-second pause. Turning a blocker off waits 5 minutes (not Routine). Emergency key is press-and-hold: 1 key/week 15 min free; Sleeping keys 2/week 30 min (Reels/Website stay blocked); BlockOn cannot be uninstalled during a lock or emergency. Calls receivable from notifications in any blocked state. Stats opens on Day. Shield and Settings data edits lock while a routine/focus/study session runs
- **Stats** — opens on Day; Day/Week/Month study totals, compact screen time (top apps, See all apps), chart, compact calendar, one streak chip, weekly report preview then download/share, Meet the creator + Support at the bottom
- **Header** — Support, Exam days pill (tap = exam details), notification bell. Nav: Focus · Task · Shield · Stats
- **Permissions** — Accessibility, Usage access, Display over other apps, Notifications, Alarms, Battery, optional Device Admin uninstall protection; missing essential permissions show one slim dismissible note on Focus
- **Support** — bKash / Nagad / Rocket Send Money 01788576615 (copy, open app, or dial the USSD code)
- Package `com.miskatul.blockon`, English only, Android 8+, data on device (SharedPreferences, no cloud backup)

## Build

GitHub Actions (`.github/workflows/build-apk.yml`) builds the minified release APK on every push to `main` and publishes it as the `v<versionName>` GitHub release (version read from `app/build.gradle`). Release signing uses the `BLOCKON_KEYSTORE_BASE64` (or legacy `BLOCKON_KEYSTORE_FILE`), `BLOCKON_KEYSTORE_PASSWORD`, `BLOCKON_KEY_ALIAS` and `BLOCKON_KEY_PASSWORD` secrets; if signing secrets are partly set the build fails instead of publishing unsigned, and with no secrets the APK is debug-signed with a loud warning.

## Privacy

Accessibility is used only to see which app or website address is on screen to block distractions. Nothing is collected or sent anywhere. Phone calls always work; BlockOn is never the Home launcher or the dialer.

## Honest limits

Website and Reels/Shorts detection is accessibility best-effort: it reads address-bar-like URL nodes in known browsers, custom tabs and WebViews, so a browser or app that exposes no URL node cannot be matched, and a page that only mentions a blocked site in its text is deliberately not blocked. Blocking needs Accessibility (and, for limits, Usage access) to stay enabled; Android does not let any app block Settings or the power menu, so strict mode is strong friction, not a device-owner lock. Session timing uses wall-clock timestamps, so changing the phone clock changes the remaining time.
