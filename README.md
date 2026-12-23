# BlockOn — Break your addiction

Free Android app blocker. No payment, no locked features.

Current version: **v3.0.0-phase1** (THE DEEP — Phase 1: design foundation + Home)

Download: https://github.com/miskatulmiskat/blockon/releases/download/v3.0-phase1/blockon.apk
Website: https://blockon.pages.dev

## Features

Five simple tabs: **Home · Study · Limit · Routine · Stats**

- **Study** — its own section, no subject select: exam countdown on top (tap to set the date), separate Study switch (blocking alone does not count as study), stopwatch, manual time, this month's dates at the bottom with studied days in dark blue, and a landscape full-screen flip clock (date + weekday on the cards, seconds bottom-right, play/pause) with countdown and Pomodoro
- **Timer** — vertical drag bar on Home, up to 8 hours; last choice remembered
- **Design** — dark brown + orange, fewer cards, bottom sheets everywhere, clean section-by-section settings
- **Bag** — Phone (☎) always stays open, tap + on an empty slot to add an app, plus up to 4 apps you choose (Messages only if chosen); Bag apps are fully usable — keyboard, share/picker screens and Back inside them never trigger the lock
- **Pomodoro** — your focus / rest / cycles on wheels, remembered
- **Routines** — up to 5 routines that auto-start on schedule, including routines that cross midnight
- **Daily limits** — daily time and open-count limit for each app
- **5-second pause** — chosen apps wait before opening
- **Reels / Shorts block** — best-effort short-video blocking, works even without a focus session
- **Growing tree + badge** — tree grows during a session; badges for streak/sessions
- **Fixed look** — dark brown + orange, no color choices; original theme only, motivation line, reminders, settings PIN lock
- **Guided tour** — first-time interactive highlight tour (tap here, Next) across every section; replay from Settings → App guide. All app text is in English
- **About Developer** — in Settings (photo, website, socials, MCQix) and from the small ⓘ icon on every section header
- **Donate** — small ❤️ Donate button in the corner of every page (also in Settings → About Developer): tap for why to donate and Send Money via bKash, Nagad or Rocket to 01788576615 (tap to copy)
- **Updates** — join the WhatsApp Channel for BlockOn updates, new features and release news (About Developer, Donate sheet and the download page): https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X
- **Notification inbox** — bell on every page with unread count, preview and full read with clickable links; announcements come from `site/notifications.json` (https://blockon.pages.dev/notifications.json) — edit that file in the repo to send a new update, no app release needed. Notifications are never blocked
- **Website blocking** — listed sites blocked everywhere when the toggle is on — browsers, in-app links and popups (e.g. a Facebook link inside Messenger) — even without a session; best-effort detection
- **Stats** — today/week/month charts, streak, achievements, most-blocked apps and real session history (analytics live in Stats, not Home)
- **Lock screen** — full lock screen during a session, with no pause and no end button

BlockOn puts a firm lock screen between you and your apps during a session. Like any Android blocker, it can still be turned off by changing permissions in Settings — it helps you stick to your decision, it doesn't make bypassing impossible.

## Setup on phone

1. Install the APK (allow install from browser if asked).
2. Open BlockOn and allow each permission it asks for:
   - Accessibility
   - Usage access
   - Display over apps
   - Notifications
   - Alarms & reminders
   - Battery set to Unrestricted
3. Accessibility greyed out as a "Restricted setting"? Go to Settings → Apps → BlockOn → ⋮ (top right) → Allow restricted settings, then come back to BlockOn and turn Accessibility on.
4. Pick your bag apps, choose a time, and start.

Accessibility is used only to see which app is open and the visible links/address bars for website blocking. Nothing is collected or sent anywhere.

## Build

GitHub Actions builds `blockon.apk` and publishes release **v3.0.0-phase1** (THE DEEP — Phase 1: design foundation + Home).

Optional signing: if these repository secrets are set, the build is signed with that key (so updates install over the previous version); otherwise a debug-signed APK is produced.

- `BLOCKON_KEYSTORE_BASE64`
- `BLOCKON_KEYSTORE_PASSWORD`
- `BLOCKON_KEY_ALIAS`
- `BLOCKON_KEY_PASSWORD`

Keep the keystore and its passwords private — never commit them to the repo.
