# BlockOn 3.0.0 — THE DEEP (2026-12-24)

Complete A-Z transformation of the existing native Kotlin app (programmatic Views, package com.miskatul.blockon preserved, English only, minSdk 26 / targetSdk 34).

- Five sections exactly: DIVE, STUDY, SHIELD, STATS, OCEAN. Study independent of Dive.
- Splash, 5-page onboarding, privacy intro, progressive permission setup + restricted-settings guidance.
- No-default config: duration/Pomodoro/Bag/limits/routines/goal/exam unconfigured until chosen.
- Dive depth dial (ring + vertical drag, presets, exact to 8h), full Pomodoro (short/long/interval/sound/vibration, pause/resume/skip/end), Bag Phone+4 search.
- Study summary/goal/chart/calendar nav/day detail/manual date entry/exam remove; landscape HH:MM:SS flip clock, 3s auto-hide, tap to show.
- Shield dashboard, limits/open-count, website edit, Reels/Shorts, routines, pause delay seconds.
- Stats separate study/focus, achievements, history filter.
- Ocean settings groups, Permission Center, Calm Mode, backup export/import validated (PIN excluded), PIN, About/Donate 01788576615 prominent.
- Misku panda Canvas mascot; official logo preserved. Inbox fetched only on bell tap.
- Removed: language gate/Bangla UI + Hind Siliguri/Sora fonts.
- Implemented, not built locally (no Java/Android SDK on VM), not phone-tested. First compile = GitHub Actions.

---

# BlockOn v3.0.0-phase2 (versionCode 301) — redesign Step 1+2 only

Implemented (not built locally — no Java/Android SDK on VM; first compile = GitHub Actions), not phone-tested.

- Step 1 header: one line BlockOn text + orange Donate pill + bell circle (unread badge) + settings circle; Info moved into Settings (About developer row + About card at bottom); streak left + exam countdown right on Home scene; "1 day" singular fixed.
- Step 2 time selector: submarine porthole Canvas — water rises with time, animated waves + bounded bubbles, glowing teal-to-orange ring, draggable knob 5-180 min in 5-min steps with haptic ticks + tick marks, centre big minutes / dive level (Shallow/Reef/Deep/Abyss) / Ends at, presets 25/45/90/120 labelled, -5/+5 circles, tap number to type exact minutes (5-480 keeps the old 8h ability), glowing HOLD TO DIVE, Timer/Pomodoro segmented (existing Pomodoro selector preserved), Home sized to fit one screen.
- Bag: "Your bag · Phone + 0/4", real dialer icon on teal tile, chosen app icons, dashed + empty slots, Edit kept.
- Theme: radial deep sea #123A63/#081633/#03060F, teal #3EF0D0, orange gradient #FFB36E-#F5761A, text #EAF6FF, Space Grotesk bundled (regular+bold, OFL license in assets/licenses; Bangla still Hind Siliguri). Study tab icon is now an open book.
- NOT done yet (next steps): Study tab redesign, landscape timer changes. All other tabs/features/blocking untouched.

Phone test: header one line, Donate/bell/settings tap, streak/exam row, drag knob (haptics, water, level, Ends at), presets/-5/+5, tap number exact, Pomodoro tap, Bag +/Edit, HOLD TO DIVE, other tabs unbroken.

---

# BlockOn 3.0.0-phase1 — THE DEEP (Phase 1)

Design foundation + Home only; all other tabs/features/blocking preserved.
Deep palette tokens, bundled Sora + Hind Siliguri (OFL licenses in assets),
custom vector dock/header icons, Sonar Dock, compact header, night-ocean
Home (lighthouse + exam countdown, geometric diver/lamp), hour/minute
wheels with no default, Timer/Pomodoro selector with no default until set,
Bag Phone+4, Hold to Dive (TalkBack tap works), labeled streak, readiness
light instead of Home permission grid, mandatory first-run English/
choice (Home/nav/header translated; other tabs still English — Phase 6),
Donate number corrected to 01788576615 everywhere.
versionCode 300. Not compiled locally (no Java/SDK); first compile = CI.
Phone test pending: language gate, wheels, hold, dock/header icons, exam tap.

## v2.2.0 (versionCode 15) — Clean Settings, permission boxes

- Settings section by section, clean: Permissions boxes, General
  (App guide, Haptic feedback, Motivation line), Focus, Blocked
  websites, Settings lock, Reminders, Privacy & data, and About
  Developer last (bigger photo, website button first).
- Removed from Settings: Font, Font size, Features list, App
  management shortcuts and extra explanatory lines. Fixed look:
  old saved font/size choices are ignored.
- Home always shows the full permission preview: 6 boxes in
  2 columns, orange tick when on, red circle when off, tap a box
  to open that permission. Same boxes in Setup and Settings.
- Guided tour: Back | Skip (middle) | Next on every step.
- Version 2.2.0 / versionCode 15; workflow release v2.2.0; site +
  notifications.json updated (new update-2-2-0 entry on top).

# BlockOn upgrade notes

## v2.1.0 (versionCode 14) — Next-level UI, new Study section
- Header: light, title always one line (BlockOn/Settings/Routines/
  Daily limit never wrap), big 48dp bell / i / settings icons;
  status pill + ❤️ Donate share a quiet second row on every page.
- Bag: Phone shown with a ☎ glyph and labelled Phone (never
  Contacts); empty slots are a big orange + Add that opens Bag edit.
- Home timer scale fixed: 15m/30m/45m/1h/2h/4h/8h (duplicate 1h
  from the 90m tick removed); bigger drag thumb, labels, preset chips.
- Study is its own section with NO subject select: exam countdown
  card on top (tap to set/change the exam date, days left big),
  study timer in the middle, this month's small date cells at the
  bottom — studied days filled dark blue (darker = more study),
  today in orange. Old per-subject totals still sum into the totals.
- Full-screen Study: landscape, Study Cracker style — two charcoal
  flip cards on black, date (yyyy/MM/dd) top of the left card,
  weekday top of the right card, thin seam through the middle of
  the condensed white digits with flip animation, small seconds
  bottom-right of the minute card, big Play/Pause + Reset below.
  Stopwatch / Countdown / Pomodoro kept; orientation restores after.
- Empty states (Limit/Routine), Stats card and block screen get a
  gentle entrance animation; block screen says FOCUS TIME; Stats
  shows a friendly empty hint. All text English.
- Version 2.1.0 / versionCode 14; workflow release v2.1.0; site +
  notifications.json updated.
- Phone test: header one line on all tabs, Donate tap, Bag + add,
  exam date pick + days left, month blue days after studying,
  landscape flip clock (date/day/seam/seconds/play-pause/exit
  returns to portrait).

## v2.0.5 (versionCode 12) — WhatsApp Channel for updates
- "Get updates" card: "Join our WhatsApp Channel for BlockOn updates,
  new features and release news." with a Join WhatsApp Channel button
  (https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X).
- Shown in Settings -> About Developer (and the i-icon About sheet;
  the old plain WhatsApp Channel button was removed to avoid a
  duplicate) and under the Donate card in the Donate sheet.
- Site: WhatsApp Channel link in the developer card, plus the same
  join-for-updates line and button in the Donate card. All-English,
  clean; all v2.0.4 features preserved.
- Phone test: About + Donate sheet Join button opens the channel,
  site links open the channel, About social rows still tidy.

## v2.0.4 (versionCode 11) — Donate button on every page
- Small orange "❤️ Donate" pill in the corner under the header of
  every page (header() is shared by Home/Study/Limit/Routine/Stats/
  Settings/Bag/etc.). Tap opens a bottom sheet "Help us keep BlockOn
  free" with English why-donate text: completely free, no ads, no
  locked features, helps break phone addiction; donation keeps it
  free and supports new features.
- Number 01788576615 is the focus: large tap-to-copy button plus
  bKash / Nagad / Rocket buttons (copy + toast). Same card remains in
  Settings -> About Developer and the i-icon sheet.
- Site: fixed ❤️ Donate button top-right corner jumping to the
  Donate card; same why-donate text. All v2.0.3 features preserved.
- Phone test: Donate pill visible on every tab, sheet opens, tap
  number/method copies 01788576615, Home still fits / Start reachable.

## v2.0.3 (versionCode 10) — Donate section
- Clean Donate card in Settings -> About Developer and in the i-icon
  About sheet (same block, so it appears in both): "Support BlockOn",
  English text, Send Money via bKash, Nagad or Rocket to 01788576615.
- Tap the number or a method button (bKash / Nagad / Rocket) to copy
  the number; a toast confirms which method to use. No popup, no ads,
  nothing else changed.
- Same Donate card on the site download page (tap to copy).
- All v2.0.2 features/theme preserved. Phone test: Settings -> About
  Developer Donate card, i-icon sheet, tap number/method copies
  01788576615, paste check in bKash/Nagad/Rocket Send Money.

## v2.0.2 (versionCode 9) — Interactive guided tour + all-English text
- First-time interactive highlight tour: 8 steps (Home timer drag bar, Bag,
  Study switch, Limit add button, Routine new button, Stats chart,
  Settings gear, START FOCUS). Each step opens the real section, dims the
  screen and rings the exact control with a pulsing orange outline and a
  "Tap here" label; the control stays tappable underneath. Skip/Back/Next
  in the guide bar. Shown after setup finishes and once for existing
  users updating; replay anytime from Settings -> App guide.
- All app text is now professional English: removed the last Bangla words
  (permission row, motivation hint, etc.) and polished labels
  (5-second pause, full-screen, capitalization).
- Fixed a local compile error left from v2.0.1 (rootView assignment inside
  apply block) so the repo source matches what was deployed.
- About Developer + i icon and all v2.0.1 features/theme preserved.
  Phone test: tour highlight lands on the right control on each step,
  Next/Back/Skip, tapping the highlighted control still works, tour does
  not repeat after Done/Skip, Settings -> App guide replays it.

## v2.0.1 (versionCode 8) — About Developer
- Full About Developer in Settings: developer photo (circular), Miskatul Islam Miskat, website/social buttons, quiet MCQix card (mcqix.pages.dev) — no popup/ads.
- Small "i" icon on every section header; tap = About Developer bottom sheet.
- Same developer + MCQix card on the site download page, clean.
- All v2.0.0 features/theme preserved. Phone test: i icon on Home/Study/Limit/Routine/Stats, Settings About links, MCQix button.

## v2.0.0 (versionCode 7) — Study Cracker merged into BlockOn

- Five tabs: Home · Study · Limit · Routine · Stats. Same original
  dark-brown + orange theme and components everywhere (Study and
  full-screen included) — no separate app look, no light/dark toggle,
  no theme/color choices.
- Study is separate from blocking: block != study. Study time counts
  only while the Study switch is on. Subjects, stopwatch
  start/pause/resume/stop, manual minutes, today total + per-subject.
- Full-screen study: two big HOUR | MINUTE boxes with flip animation,
  seconds, Stopwatch / Countdown / Pomodoro, screen stays on.
- Home focus time: vertical drag bar (drag up/down, 5m snap, presets
  25/45/60/90, exact -/+), not a wheel. Wheels remain for routine
  clock, Pomodoro, daily limit, PIN and manual study minutes.
- Bag Phone + 4 chosen apps in one line (5 equal cells), Edit in header.
- Routine next-level UI: summary strip, next-routine countdown, cleaner
  cards with Sa-Fr day chips. Logic unchanged (max 5, midnight, merged).
- Website block in Limit tab and everywhere: listed domains are
  detected in browsers, in-app WebViews/custom tabs/popups (e.g. a
  Facebook link opened inside Messenger), even without a session.
  Best-effort: if an in-app browser never exposes the domain in the
  accessibility tree it cannot be caught. Plain-word mentions and
  typing a domain in chat do not block. Notifications/shade, calls,
  keyboard and Bag normal use are never blocked.
- All v1.4.1 features kept: Pomodoro, tree, badge, 5s pause,
  Reels/Shorts, daily + open-count limits, PIN, stats/history,
  permission gate, reboot-safe sessions. Existing data preserved;
  study data is additive (blockon_study prefs, cleared by Reset).
- Site: clean download page, feature tiles with icons incl. Study.

Phone test: Study switch on/off vs block session; stopwatch +
fullscreen flip/countdown/Pomodoro; drag bar; Bag one line; blocked
facebook.com link inside Messenger; notification shade; call;
reboot mid-session; routine cards.

## v1.4.1 (versionCode 6) — fixed look, dark mode on Home

- Removed Accent color and Theme choices from Settings; the brown + orange
  look is fixed, orange is the same in both modes.
- Dark mode toggle added on Home only (not in Settings): on = dark brown,
  off = light cream. Choice is remembered and applies to lock/pause screens.
- Font, font size, motivation and all v1.4.0 features kept.
- Site/README feature list updated (Dark mode instead of Your look).

## v1.4.0 (versionCode 5) — redesign report

- Wheel pickers everywhere (bottom sheet, dark brown + orange, haptic tick):
  focus time hour+minute, daily limit hour+minute (+Off), routine
  hour+minute+AM/PM, Pomodoro focus/rest/cycles. No typing for time.
- Compact Home: ring tap = wheel, Timer | 🍅 Pomodoro, Phone | 4 bag apps,
  START FOCUS fixed above nav, small-phone ring.
- Bag = Phone + up to 4 chosen (Messages only if chosen). Bag apps fully
  usable: keyboard/IME, share sheet, file/photo picker and permission
  screens never trigger lock; Back/Home out of a Bag app has a 2.5s grace
  before the lock screen returns (opening a blocked app still locks at once).
- Permission row 6/6, Settings back arrow, plain Accessibility explanation.
- Customization: accent, theme, font, font size, motivation; last choices
  remembered; 3-step first setup.
- Tree grows in timer, 5s pause, badge, open-count + daily limits, routines
  (Sa Su Mo Tu We Th Fr, midnight, merged), stats/history.
- Reels/Shorts and listed websites block always when on, even without a
  focus session. Notifications/shade never blocked; calls always work;
  session end time stored (kill/reboot safe).
- Feature list with small icon per feature in app Settings and on the site.
- Honest limits: Reels/Shorts + website detection is heuristic (view ids /
  address bar); blocking can be turned off in Android Settings; force-stop
  disables Accessibility until reopened. Not bypass-proof.

Phone test: wheel pickers; Bag app keyboard + Back inside app; Back out of
Bag (grace, then lock); Reels/website with no session; notification shade;
incoming call; Pomodoro wheel; reboot mid-session.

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
- Permission one-line row (6/6 ✓ / red "left"), expandable list; all popups bottom sheet.
- Customization: accent color, theme, font, motivation line; last choices remembered; 3-step first-run setup.
- 5-second pause for chosen apps; Reels/Shorts best-effort block; open-count daily limit; settings PIN lock.
- Tree grows slowly in block timer (lock + Home), badge in Stats/Well done.
- Notifications are NEVER blocked or paused.
- Bag chosen max changed 5 → 4 (Phone + 4). Existing 5th chosen app is dropped on upgrade.
- Test: wheel pickers, small phone Home fit, pause countdown, Reels/Shorts in YT/IG/FB, open limit, PIN lock, tree growth, notification shade during session.

## v1.3.0 — Premium modernization (2026-12-23)

Existing app upgraded in place; no rewrite. All v1.2 features, blocking
logic, permissions and stored data (Bag, routines, limits, stats,
customization, PIN) are preserved. Notifications are never blocked.

### Changed
- Design system: deep black `#080808`, surfaces `#171717/#202020/#262626`,
  orange `#FF922E/#F47719/#FFB36F`, text `#FFF2E8/#AAA39D`, border
  `#303030`, success/warning/error colors. Stored theme/accent/font
  choices still apply ("Warm dark" now maps to the premium palette).
- Floating bottom navigation with icons + labels, selected pill,
  56dp targets, press feedback, page/bottom-sheet transitions.
- **Signature vertical drag timer** (`VerticalTimerView` in Ui.kt):
  drag up = more time, drag down = less; dynamic tick scale (major
  15 min, minor 5 min), orange selected region, chevron handle,
  velocity-sensitive gain, 5-min snap, haptics, presets 25/45/60/90,
  exact −5/−1/+1/+5 controls, Done applies / Cancel discards,
  TalkBack range + scroll actions. Used for focus time, setup time
  and daily-limit time (with Off). Clock/PIN/open-count keep wheels.
- Home: segmented Timer/Pomodoro control, bag count, active break/
  session status. No daily analytics on Home.
- Pomodoro setup: focus/rest/cycles steppers with total summary.
  (Long break is not part of the existing engine, so it is not faked.)
- Bag: category groups (Communication/Productivity/Entertainment/
  Education/Other via Android app category), search, Save/Cancel
  with snapshot revert.
- Limit: date header, empty state, approaching-limit warning,
  usage-unavailable state, remaining time, vertical time selector.
- Routine: next-routine card, illustrated empty state, active/off
  state, overlap warning (overlaps still merge), 48dp day chips.
- Stats: Today/Week/Month selector, interactive rounded bar chart
  (tap a bar for that day), streak/sessions/average cards,
  achievement + tree, most-blocked per period (blocked attempts,
  not usage), real focus history recorded from v1.3.0 onward
  (older sessions have no history entries; empty state says so).
- Settings groups: General (accent/theme/font/haptics/motivation),
  Focus (pause/Reels), blocked websites, settings PIN, App
  management, Notifications (routine/done toggles that really gate
  those alerts), Privacy & data (on-device note + reset with
  confirmation), About v1.3.0.
- Lock/blocked screen: BlockOn branding, "Stay focused", premium
  countdown; completion screen shows real summary + subtle animation.
- Onboarding welcome with brand line; existing users are not forced
  through setup again.
- Version 1.3.0 / versionCode 4; workflow release v1.3.0; site updated.

### Bug checks (3x)
1. All XML parses; manifest classes exist; drawable refs resolve;
   brace/paren/bracket balance clean in all Kotlin files; version
   consistent (gradle/workflow/site/README); old palette gone.
2. Logic review: fixed Float/Int canvas type errors in the new
   custom views; audited trailing lambdas, `Ui.dp(this,…)` scope,
   nested limit dialog, reset-during-session guard, history
   recording before session clear.
3. Simulations pass: selector snap/clamp/presets/exact, routine
   overlap incl. midnight, history trim to 100, stats totals,
   bag/routine caps unchanged, Home contains no analytics calls.

### Honest limits
- Not compiled locally (no Java/Android SDK on VM); first compile is
  GitHub Actions on deploy. Phone test not done.
- Signing unchanged: same-key only if BLOCKON_* secrets are set,
  otherwise debug-signed (uninstall previous version first).
- Reels/Shorts detection remains best-effort. Blocking can still be
  turned off via Android permission settings; not bypass-proof.

### Phone test checklist
1. Install over/uninstall-first, open: data (Bag/routines/limits) intact.
2. Home ring tap → vertical selector: drag up/down, presets, +/−, Cancel discards, Done applies.
3. Start 15-min session: lock screen, tree, notification shade opens, call works, ends at 00:00, completion summary.
4. Pomodoro steppers + break; Limit vertical selector + Off; Routine overlap warning.
5. Stats period switch, tap bars, history after a completed session.
6. Settings groups, haptics off, notification toggles, reset (only if intended).


## v2.0.6 — Notification bell inbox
- Bell with unread count in every page header; inbox sheet with preview
  (title + 2-line body + date), tap for full read, clickable links in
  the text and an Open link button; Mark all as read.
- Remote announcements: app fetches
  https://blockon.pages.dev/notifications.json on open (cached
  on-device, works offline after first fetch). To send an update, edit
  site/notifications.json in the repo and deploy the site — add an item
  with a new unique "id", "title", "body", optional "link" and "date".
- INTERNET permission added (only for this fetch; nothing collected).
- Version 2.0.6 / versionCode 13; workflow release v2.0.6; site updated.
- Phone test: bell badge, preview, full read, link tap, mark read,
  new item in notifications.json appears after reopening the app.
