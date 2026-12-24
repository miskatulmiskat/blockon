# BlockOn — Break your addiction

Free Android app blocker + study tracker. No ads, no locked features, no account.

Current version: **3.0.0 — THE DEEP** (versionCode 302)

Download: https://github.com/miskatulmiskat/blockon/releases/download/v3.0.0/blockon.apk
Website: https://blockon.pages.dev

## Five sections

- **DIVE** — Focus/Pomodoro with submarine depth dial (drag ring or up/down, presets 25/45/60/90/120 unselected until you choose, exact minutes up to 8h), Hold to Dive (TalkBack tap works), Bag = Phone (real dialer icon, always open) + up to 4 chosen apps with search, pause/resume, skip break, end session.
- **STUDY** — Completely independent of Dive. Exam countdown (set/change/remove, no default), today/week/month/year summary, optional daily goal, 7-day chart, stopwatch/countdown/Pomodoro, manual entry with date + confirmation (labelled manual), monthly calendar with navigation and day detail (teal = studied, zero is never marked), landscape fullscreen flip clock HH:MM:SS with full date/weekday, controls auto-hide after 3s and tap to reveal, orientation restored on exit.
- **SHIELD** — Protection dashboard: daily time + open-count app limits, website blocking (add/edit/remove, best-effort detection), Reels/Shorts protection, routines (overnight, overlap-safe), configurable pause delay.
- **STATS** — Study and Focus analytics kept separate, period chart, streak, achievements from real data, most-blocked apps, session history with All/Study/Focus filter.
- **OCEAN** — Settings control centre: Permission Center, Calm Mode, haptics, Dive/Study/Shield settings, notifications, privacy, local backup export/import (validated, PIN never exported), settings PIN, About Developer, Donate.

Plus: cinematic splash, 5-page onboarding with Skip/Back/indicators, privacy introduction, progressive permission setup with Android 13+ restricted-settings guidance, Misku the panda mascot (separate from the official logo, which is preserved undistorted), guided tour, notification inbox (fetched only when you tap the bell), English only, Space Grotesk.

Donate: Send Money via bKash, Nagad or Rocket to **01788576615** (tap to copy in app).

Developer: Miskatul Islam Miskat — Student · Learner · Tech Enthusiast — https://miskatulmiskat.pages.dev · MCQix https://mcqix.pages.dev/ · WhatsApp Channel https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X

## Privacy & honesty

Offline-first; records stay on device. No analytics. The only network request is the announcement inbox when you tap the bell. Accessibility sees the foreground app and visible links for blocking; nothing is transmitted. Blocking is best-effort — Android always lets you revoke permissions, force-stop or uninstall. Calls, emergency dialling, notification shade, keyboard, share/picker and system screens are never blocked.

## Setup on phone

1. Install the APK.
2. Follow onboarding and allow each permission: Accessibility, Usage access, Display over apps, Notifications, Alarms & reminders, Battery Unrestricted.
3. Accessibility greyed out? Settings → Apps → BlockOn → ⋮ → Allow restricted settings, then enable BlockOn in Accessibility.
4. Choose your Bag and duration yourself — nothing is preselected.

## Build

GitHub Actions builds `blockon.apk` and publishes release **v3.0.0**. Optional same-key signing via `BLOCKON_KEYSTORE_BASE64`, `BLOCKON_KEYSTORE_PASSWORD`, `BLOCKON_KEY_ALIAS`, `BLOCKON_KEY_PASSWORD` secrets; otherwise debug-signed. Keep the keystore private.
