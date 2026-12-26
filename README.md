# BlockOn — Break your addiction

Free native Android (Kotlin, Jetpack Compose) app blocker + study timer for students. No ads, no account, offline-first.

Website: https://blockon.pages.dev · Developer: Miskatul Islam Miskat (https://miskatulmiskat.pages.dev)

## Version 4.27.0
- **In-app browser website block** — website/Reels URL scan now checks every node (prefiltered by blocked host, so still fast), window titles, and all focused/large windows; Messenger/Facebook/Instagram in-app browsers block like a real browser, and the watchdog re-scans for websites too, not only Reels apps. `m.`/`www.` prefixes are treated as the same site
- **Instant Home block + anti-uninstall** — pre-attached lock cover flips visible on Home before any icon tap, 5-second focus-page verification while Bag apps run smooth, optional Device Admin uninstall protection in Settings
- **Hard blocker** — during focus/sleep/routine, Settings/uninstaller/permission screens are covered instantly (Back cancels delete dialogs), Home/Recents get a full-screen lock overlay that consumes every touch and stays until BlockOn/Bag is really in front; 200ms watchdog, faster window guard. Only Bag/call/keyboard/shade/keyguard stay usable
- **Lock fix** — Home escape closed: 500ms watchdog + UsageStats foreground fallback + full-screen lock overlay; Dive/Pomodoro/Study start requires Accessibility, Usage access and Display over other apps. Reels/Website/routine/limit block screens show only the block (no Bag row)
- **Permanent focus** — Start Study opens the focus page (Bag apps only + Study Table); Stop studying is the only exit. Back/Home/Recents/split-screen return to the focus page, BlockOn itself shows only that page, leaving a Bag app returns to it, and a floating ◎ back-to-focus icon + time stays over Bag apps
- **Shield** — summary strip, icon section headers with counts, compact empty states; locked while routine/focus runs (website/pause edits too)
- **Table timer** — previous full-screen flip face: cards fill the screen, date/weekday pills inside the cards, huge digits, orange seconds pill, progress line
- **Focus (merged)** — Dive + Study in one section: Timer / Pomodoro (ring) / Stopwatch, 4-tab nav (Focus · Shield · Stats · Achievement). Header: Support (heart + text), small Exam days pill (tap = animated exam details), bell at far right — no settings/streak in header; streak + Settings live in Stats, Exam card removed from Stopwatch
- **Cycle joined** — no separate Cycle section: Cycle · Apps inside App limits and Cycle · Reels inside Reels/Shorts; type exact Use (max 30) / Pause (max 10), app limit default 1h, limit reached = fully off till tomorrow; exact minutes can be typed in time sheets too
- **Floating study timer** — while study runs, a small draggable pill with only the time stays on screen over other apps (dictionary, PDF reader…); tap opens BlockOn. Needs "Display over other apps"
- **Dive** — Focus only (never counted as study): Timer/Pomodoro, Depth Dial up to 4h, presets, Bag Phone + 4, Hold to Dive
- **Study** — Separate section: subject chips + add, Timer/Pomodoro, Depth Dial, daily goal, exam countdown, today/week totals, manual add time, Study Table button (landscape flip timer), Stop & Save. Only Study sessions count as study time
- **Always strict** — every session is strict: it cannot be paused or ended early, and only Bag apps (plus Phone/calls) open during it. Pressing Home or Back to the launcher returns to the session screen
- **Pomodoro** — break and back-to-focus notifications; break state is stored for the landscape table-timer overlay, and apps can open during breaks if that option is on
- **Shield** — app limits (time + open count), routines (overnight, overlap warning), website blocking in browsers, custom tabs and in-app WebViews, Reels/Shorts blocking, 5-second pause before chosen apps. A site merely mentioned in a chat sentence, with no web surface on screen, does not trigger a block — an address-bar/chrome-zone URL or a URL inside a WebView window does, including in-app browsers
- **Stats** — Day/Week/Month, goal ring, bars, subject split, calendar heatmap, manual time, weekly report card share
- **Ocean** — sea creatures unlock at 1/5/10/25/50/100 study hours, Meet the creator, Support
- **Landscape flip timer** — two charcoal flip cards (date inside the hour card, weekday and seconds inside the minute card, no subject text), tap-to-show controls that hide after 3 s: pause/resume, stop, subject switching that saves the finished segment, and Pomodoro (Focus/Break/Cycle) set and run inside the timer, with phase/cycle and the break rest animation only while a Pomodoro runs
- **Scroll-wheel pickers** — reusable hours/minutes wheel with a centred highlighted pill, snap and haptic ticks; cleaner equal-size bottom nav and balanced header (small Support pill, matching bell/settings icons)
- Sessions run from stored start/end timestamps, so they survive the app being killed, a reboot, or the phone being off past the end — an expired session is finished at its scheduled end, and Pomodoro phases advance to the correct cycle
- Calls, the notification shade and keyboard are never blocked; during a lock Settings/installers/pickers return to the focus page
- Splash, onboarding, per-permission setup with restricted-settings and OEM guidance
- Support: bKash/Nagad Send Money 01788576615 (tap to copy)
- Package `com.miskatul.blockon`, English only, data on device (SharedPreferences)

## Build
GitHub Actions builds the release APK (`.github/workflows/build-apk.yml`). Optional same-key signing via `BLOCKON_KEYSTORE_*` secrets; without them the APK is debug-signed.

## Privacy
Accessibility is used only to see which app or website address is on screen to block distractions. Nothing is collected or sent anywhere. Phone calls always work; BlockOn is never the dialer.

## Honest limits
Website and Reels/Shorts detection is accessibility best-effort: it reads address-bar-like URL nodes (view id, editable field, toolbar, top-of-window URL) in known browsers, custom tabs and WebViews, so a browser or app that exposes no URL node cannot be matched, and a page that only mentions a blocked site in its text is deliberately not blocked. Blocking needs Accessibility (and, for limits, Usage access) to stay enabled; Android does not let any app block Settings or the power menu, so strict mode is strong friction, not a device-owner lock. Session timing uses wall-clock timestamps, so changing the phone clock changes the remaining time.
