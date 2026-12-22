# BlockOn — Break your addiction

Free Android app blocker. No payment, no locked features.

Current version: **v1.1.0**

Download: https://github.com/miskatulmiskat/blockon/releases/download/v1.1.0/blockon.apk
Website: https://blockon.pages.dev

## Features

Four simple tabs: **Home · Limit · Routine · Stats**

- **Timer** — presets 15 / 25 / 45 min and 3 hours, or custom up to 8 hours
- **Bag** — Phone + Messages always stay open, plus up to 5 apps you choose; everything else is blocked during a session
- **Pomodoro** — 25 min focus + 5 min break, 2–8 cycles
- **Routines** — up to 5 routines that auto-start on schedule, including routines that cross midnight
- **Daily limits** — set a daily time limit for each app
- **Website blocking** — block distracting sites in your browser
- **Stats** — streak, stats, and your most-blocked apps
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

Accessibility is used only to see which app is open and the browser address bar during a session. Nothing is collected or sent anywhere.

## Build

GitHub Actions builds `blockon.apk` and publishes release **v1.1.0**.

Optional signing: if these repository secrets are set, the build is signed with that key (so updates install over the previous version); otherwise a debug-signed APK is produced.

- `BLOCKON_KEYSTORE_BASE64`
- `BLOCKON_KEYSTORE_PASSWORD`
- `BLOCKON_KEY_ALIAS`
- `BLOCKON_KEY_PASSWORD`

Keep the keystore and its passwords private — never commit them to the repo.
