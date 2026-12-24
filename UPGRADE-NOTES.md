# BlockOn 4.1.0 — separate Study section

Removed all Study UI from Dive/Home (Study/Focus switch, subjects, streak/exam chips). Added STUDY tab: Dive · Study · Shield · Stats · Ocean. Study has subjects, goal, exam countdown, today/week, manual add, Depth Dial Timer/Pomodoro, Bag, Normal/Strict, sounds, table timer; sessions tagged Study only from Study, Dive sessions tagged Focus. Existing data/keys preserved. versionCode 401.

# BlockOn 4.0.0 — fresh rebuild notes

Built fresh per the v4 master prompt (phases 1–8), native Kotlin + Jetpack Compose, package com.miskatul.blockon, versionCode 400.

Implemented: splash, onboarding (welcome, 3 slides, 6 permission screens, bag, goal/exam, first dive), Dive/Shield/Stats/Ocean liquid-pill nav, Depth Dial, subjects, Pomodoro, Bag Phone+4, Normal/Strict, generated focus sounds (off by default), session + call guard, block/pause screens, Shield limits/routines/websites/Reels/pause, Stats + calendar + manual + weekly report share, Ocean creatures, Support (Rocket hidden, no number), About, Settings (permissions, PIN + 24h forgot reset, reminders, feel, backup export/import, hold-to-reset, guide, version), table timer, Misku moods.

Known limitations: website/Reels detection is accessibility best-effort; focus sounds are synthesized noise, not recordings; not compiled locally (no Android SDK on VM) — first compile is GitHub Actions; phone test pending (Huawei Y9s Android 10 target).
