# BlockOn v1.1.0 — Upgrade Notes

## Phases

1. **Icons / theme** — new logo and app icons, warm dark theme
   (bg `#1D1917`, card `#322925`, orange `#FF8A2A`, cream `#FCEBDD`, muted `#B9A89C`).
2. **Permission gate** — setup flow that walks through each required permission
   before the app can be used: Accessibility, Usage access, Display over apps,
   Notifications, Alarms & reminders, Battery unrestricted — plus help for
   Android's "Restricted setting" block on Accessibility.
3. **Home / Bag / Lock** — Home tab with timer presets 15 / 25 / 45 min + 3h +
   custom up to 8h; Bag = Phone + Messages always open + up to 5 chosen apps;
   full lock screen during a session with no pause/end.
4. **Routine / Limit / Stats / Pomodoro** — up to 5 auto-start routines
   (including midnight-crossing), daily per-app limits, stats / streak /
   most-blocked, Pomodoro 25/5 with 2–8 cycles.
5. **Notifications / FGS / boot** — session notifications, foreground service
   keeping the session alive, and restore after reboot.

Website (`site/index.html`) and `README.md` updated to v1.1.0 with the new
feature list, setup steps, theme colors, `logo.png`, and the v1.1.0 download
link: https://github.com/miskatulmiskat/blockon/releases/download/v1.1.0/blockon.apk

## Changed files (summary by area)

> Placeholder — fill in the actual file list per area as each phase lands.

- Icons / theme: `res/drawable-nodpi/{ic_launcher_foreground,ic_stat_blockon,logo_flat}.png`, `res/mipmap-*/ic_launcher*.png`, `res/drawable/{ic_launcher_background,splash_background}.xml`, `res/values/themes.xml`, `Ui.kt`
- Permission gate: `Perms.kt`, `MainActivity.kt` (gate dialog + Settings), `AndroidManifest.xml`
- Home / Bag / Lock: `MainActivity.kt`, `BlockActivity.kt`, `Apps.kt`, `Prefs.kt`
- Routine / Limit / Stats / Pomodoro: `MainActivity.kt`, `Prefs.kt`, `BlockOnAccessibilityService.kt`
- Notifications / FGS / boot: `Notify.kt`, `FocusService.kt`, `BlockOnReceiver.kt`, `AndroidManifest.xml`, `app/build.gradle` (v1.1.0, optional signing), `.github/workflows/build-apk.yml` (release v1.1.0)
- Website / docs: `site/index.html`, `site/logo.png`, `README.md`, `UPGRADE-NOTES.md`

## Real-phone test checklist

Test on a real phone (not only an emulator), ideally a fresh install:

- [ ] Fresh install: app opens to the permission gate, not straight to Home
- [ ] Permission gate: Accessibility can be granted and is detected on return
- [ ] Permission gate: Usage access can be granted and is detected on return
- [ ] Permission gate: Display over apps can be granted and is detected on return
- [ ] Permission gate: Notifications can be granted and is detected on return
- [ ] Permission gate: Alarms & reminders can be granted and is detected on return
- [ ] Permission gate: Battery set to Unrestricted and is detected on return
- [ ] Restricted setting: with Accessibility greyed out, the help steps
      (Settings → Apps → BlockOn → ⋮ → Allow restricted settings) work and
      Accessibility can then be turned on
- [ ] Start a 15 min session: lock screen shows, timer counts down,
      no pause/end button anywhere
- [ ] Open a blocked app during the session: lock screen comes back immediately
- [ ] Press Home during the session: still locked / brought back to lock screen
- [ ] Press Back during the session: does not leave the lock screen
- [ ] Open a Bag app (Phone, Messages, and a chosen app): opens normally
- [ ] Incoming call during the session: call can be answered, lock returns after
- [ ] Force stop BlockOn during a session: note what happens on relaunch
      (session restored or ended cleanly — record actual behaviour)
- [ ] Reboot the phone during a session: session/lock restored after boot
      (or ended cleanly if it already expired — record actual behaviour)
- [ ] Routine crossing midnight (e.g. 23:30–00:30): starts before midnight,
      stays locked past 00:00, ends at the right time
- [ ] Daily limit reached: app locks when its daily limit is used up
- [ ] Pomodoro break: after 25 min focus, 5 min break unlocks, then next
      cycle locks again; session ends after the last cycle
- [ ] Permission revoked mid-session (e.g. turn Accessibility off in Settings):
      app notices and prompts to re-enable instead of silently failing
- [ ] Session end: "well done" screen shows, apps open normally again,
      streak/stats updated

## v1.2.0 redesign (2026-12-23)
- Compact Home: ring tap = wheel, Timer/🍅 Pomodoro toggle, Phone + 4 bag apps, START fixed above nav, no preset cards.
- Wheel bottom-sheet pickers everywhere for time (focus, limit, routine clock, pomodoro); routine days Sa Su Mo Tu We Th Fr.
- Permission one-line row (6/6 ✓ / red baki), expandable list; all popups bottom sheet.
- Customization: accent color, theme, font, motivation line; last choices remembered; 3-step first-run setup.
- 5-second pause for chosen apps; Reels/Shorts best-effort block; open-count daily limit; settings PIN lock.
- Tree grows slowly in block timer (lock + Home), badge in Stats/Well done.
- Notifications are NEVER blocked or paused.
- Bag chosen max changed 5 → 4 (Phone + 4). Existing 5th chosen app is dropped on upgrade.
- Test: wheel pickers, small phone Home fit, pause countdown, Reels/Shorts in YT/IG/FB, open limit, PIN lock, tree growth, notification shade during session.
