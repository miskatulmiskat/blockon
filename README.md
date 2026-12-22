# BlockOn — Break your addiction

Free Android app blocker. No payment, no locked features.

- Timer 15 / 45 min / 3 hours / custom, slide to start
- Pomodoro 25 + 5, cycles 2 / 4 / 6 / 8
- Bag: only 3 apps stay open, everything else blocked
- Website blocking in browsers
- Routines that start automatically (days + time, overnight supported)
- Stats: day / month / year, streak tower, last 7 days
- Parachute: limited emergency unlock (start 1, +1 every 3 finished sessions, max 3)

Download: https://blockon.pages.dev

## Setup on phone
1. Install the APK (allow install from browser if asked).
2. Open BlockOn → Open Accessibility Settings → turn on BlockOn.
3. Pick 3 bag apps, slide to start.

Accessibility is used only to see which app is open and the browser address bar during a session. Nothing is collected or sent anywhere.

## Build
GitHub Actions builds `blockon.apk` on every push to `main` and publishes release `v1.0.0`.
