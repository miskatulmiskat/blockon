# BlockOn — Break your addiction

Free Android app blocker. No payment, no locked features.

Current version: **v1.4.1**

Download: https://github.com/miskatulmiskat/blockon/releases/download/v1.4.1/blockon.apk
Website: https://blockon.pages.dev

## Features

Four simple tabs: **Home · Limit · Routine · Stats**

- **Timer** — wheel picker (hour + minute) in a bottom sheet, up to 8 hours; last choice remembered
- **Design** — dark brown + orange, fewer cards, bottom sheets everywhere, grouped settings with an icon feature list
- **Bag** — Phone always stays open, plus up to 4 apps you choose (Messages only if chosen); Bag apps are fully usable — keyboard, share/picker screens and Back inside them never trigger the lock
- **Pomodoro** — your focus / rest / cycles on wheels, remembered
- **Routines** — up to 5 routines that auto-start on schedule, including routines that cross midnight
- **Daily limits** — daily time and open-count limit for each app
- **5 second pause** — chosen apps wait before opening
- **Reels / Shorts block** — best-effort short-video blocking, works even without a focus session
- **Growing tree + badge** — tree grows during a session; badges for streak/sessions
- **Fixed look** — dark brown + orange, no color choices; dark mode toggle on Home, font, font size, motivation line, settings PIN lock
- **Notifications are never blocked**
- **Website blocking** — listed sites always blocked in browsers when the toggle is on, even without a session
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

Accessibility is used only to see which app is open and the browser address bar for website blocking. Nothing is collected or sent anywhere.

## Build

GitHub Actions builds `blockon.apk` and publishes release **v1.4.1**.

Optional signing: if these repository secrets are set, the build is signed with that key (so updates install over the previous version); otherwise a debug-signed APK is produced.

- `BLOCKON_KEYSTORE_BASE64`
- `BLOCKON_KEYSTORE_PASSWORD`
- `BLOCKON_KEY_ALIAS`
- `BLOCKON_KEY_PASSWORD`

Keep the keystore and its passwords private — never commit them to the repo.
