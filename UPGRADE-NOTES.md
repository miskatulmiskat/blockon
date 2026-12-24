# BlockOn 4.2.0 — always strict, stronger blocking (versionCode 402)

- Sessions are always strict: the stored strict preferences are ignored and forced on, sessions cannot be paused, strict cap 4h, only Bag apps plus Phone/calls open during a session, and Home/Back to the launcher (or Recents) relaunches the session screen. Focus sessions record no subject and never count as study.
- Session start/end wall-clock timestamps survive process death, reboot and the phone being off; an expired session finishes at its scheduled end and Pomodoro phases advance cycle by cycle to the correct phase. Reconciled on boot, unlock, clock change, alarm, accessibility connect/foreground and service start.
- Pomodoro break state is written to the new `pomodoroBreak` preference (kept in sync with the existing `pomoBreak` key) for the landscape overlay, with high-importance break and back-to-focus notifications. Break time is never recorded as focus/study.
- Website blocking reads only address-bar-like nodes (URL/address/omnibox view ids, editable fields in browsers/WebViews, toolbar and top-of-window URL nodes) across known browsers plus the default browser, custom tabs and in-app WebViews, including subdomain matching. Chat messages and page text that merely mention a site do not block. Short-video URLs (YouTube Shorts, Instagram/Facebook Reels, TikTok, Snapchat Spotlight) block in browsers too.
- Reels/Shorts detection requires a player surface or a selected tab in known short-video apps, avoiding tab-label false positives.
- Routine, time/open limits, website, Reels and 5-second pause enforcement re-check while staying inside an app, not only on app switch. Calls, shade, keyboard, Settings, permission dialogs and pickers are never blocked.
- Existing data keys preserved; support shows bKash/Nagad Send Money 01788576615 only.
- Known limits: accessibility detection is best-effort where an app exposes no URL node; Settings/power menu cannot be blocked without device-owner; wall-clock changes affect remaining time.

# BlockOn 4.1.0 — separate Study section

Removed all Study UI from Dive/Home (Study/Focus switch, subjects, streak/exam chips). Added STUDY tab: Dive · Study · Shield · Stats · Ocean. Study has subjects, goal, exam countdown, today/week, manual add, Depth Dial Timer/Pomodoro, Bag, table timer; sessions tagged Study only from Study, Dive sessions tagged Focus. Existing data/keys preserved. versionCode 401.

# BlockOn 4.0.0 — fresh rebuild notes

Built fresh per the v4 master prompt (phases 1–8), native Kotlin + Jetpack Compose, package com.miskatul.blockon, versionCode 400.

Implemented: splash, onboarding (welcome, 3 slides, 6 permission screens, bag, goal/exam, first dive), Dive/Shield/Stats/Ocean liquid-pill nav, Depth Dial, subjects, Pomodoro, Bag Phone+4, session + call guard, block/pause screens, Shield limits/routines/websites/Reels/pause, Stats + calendar + manual + weekly report share, Ocean creatures, Support, About, Settings (permissions, PIN + 24h forgot reset, reminders, feel, backup export/import, hold-to-reset, guide, version), table timer.

Known limitations: website/Reels detection is accessibility best-effort; not compiled locally (no Android SDK on VM) — first compile is GitHub Actions; phone test pending (Huawei Y9s Android 10 target).
