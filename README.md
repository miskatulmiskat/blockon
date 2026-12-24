# BlockOn — Break your addiction

Free native Android (Kotlin, Jetpack Compose) app blocker + study timer for students. No ads, no account, offline-first.

Website: https://blockon.pages.dev · Developer: Miskatul Islam Miskat (https://miskatulmiskat.pages.dev)

## Version 4.1.0
- **Dive** — Focus only (no study UI): Timer/Pomodoro, Depth Dial (one turn = 60 min, up to 12h, Strict max 4h), presets, Bag Phone + 4, Normal/Strict, focus sounds, Hold to Dive
- **Study** — Separate section: subject chips + add, Timer/Pomodoro, Depth Dial, daily goal, exam countdown, today/week totals, manual add time, Bag, Normal/Strict, sounds, table timer. Only Study sessions count as study time
- **Misku** — original panda mascot with diving mask and orange snorkel
- **Shield** — app limits (time + open count), routines (overnight, overlap warning), website blocking, Reels/Shorts blocking, 5-second pause
- **Stats** — Day/Week/Month, goal ring, bars, subject split, calendar heatmap, manual time, weekly report card share
- **Ocean** — sea creatures unlock at 1/5/10/25/50/100 study hours, Meet the creator, Support
- **Table timer** — landscape Flip/Neon/Ocean/Pure black, auto-hide controls, dim, burn-in shift
- Splash, onboarding, per-permission setup with restricted-settings and OEM guidance
- Support: bKash/Nagad Send Money 01788576615 (tap to copy). Rocket card hidden (no number given)
- Package `com.miskatul.blockon`, English only, data on device (SharedPreferences)

## Build
GitHub Actions builds the release APK (`.github/workflows/build-apk.yml`). Optional same-key signing via `BLOCKON_KEYSTORE_*` secrets; without them the APK is debug-signed.

## Privacy
Accessibility is used only to see which app or website is on screen to block distractions. Nothing is collected or sent anywhere. Phone calls always work; BlockOn is never the dialer.
