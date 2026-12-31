# BlockOn 4.38.0 (versionCode 445)

- Habit Shield in Task tab: multiple habits, custom name, streak timer, own badge levels/icons, urge 5-min lock (enforced like shower lock: floating/split/home relaunch, emergency key unified rule), check-in, relapse history with trigger, best/total, milestone celebration, optional PIN (hashed, excluded from backup).
- Language audit: every UI string English; prayer verses + habit motivational lines Bengali + English with English source.
- No INTERNET permission, no ads, no account. Existing data preserved.

# BlockOn 4.35.1 (versionCode 441)

Small fix, theme unchanged, minimal text:
- Pinned Shower/Water reminders moved OFF the Focus/home screen INTO the Task section, pinned separately at the top of the task list (visible even when the list is empty). Behaviour unchanged: custom shower time, custom phone-lock duration (default 10 min), 2 emergency keys per 7 days, water count +1. No pre-made/default tasks otherwise — empty start, user adds with +.
- New task form simplified to one screen, nothing hidden/collapsed: Task name, Time needed (25m/45m/60m/Custom), Repeat (Once/Daily/Weekly), Carry over if not done, Date, Alert (Full/Notify/Silent), Save. Deleted: Type selector (Study/Life/Count), the whole "More options" section (incl. Reminder time and Lock 30s toggles), Pin to Top 3, Subtasks and quick-add chips. New tasks use defaults (study type, no reminder time, unpinned, no subtasks, lock off); existing tasks keep type/reminder/pin/subtasks/lock/count/coaching values when edited — no crash, alerts unchanged.
- Focus bag: boxes a bit smaller (62dp -> 54dp; Phone + 4 slots = 5 in one equal row, fit width) and the bag row moved up — dial height now budgets for the ends line, presets, bag and a clear gap, so the bag is fully visible above HOLD TO FOCUS with no overlap. Pomodoro cards/total slightly more compact for the same fit.
- No INTERNET permission, no ads, no account — unchanged. Existing data/settings preserved.

# BlockOn 4.35.0 (versionCode 440)

Premium/user-friendly cleanup, theme unchanged, minimal text:
- Bag slots fixed at full size (62dp on Focus) with requiredSize so the no-scroll Focus page can never squash them into pills; dial shrinks instead.
- Permissions: essential first in onboarding + Settings (Accessibility, Usage, overlay, alarms), optional later (notifications, battery, device admin). Optional permissions missing/revoked never block or nag — only that feature is off (inexact-alarm fallback already existed). Focus permission note is one slim dismissible line, only when an essential permission is missing.
- Task: decluttered list/form; new per-task lock toggle — at the task alert time the task holds full screen for 30 seconds with countdown, Done/Snooze, never beyond 30s, emergency dialer never blocked.
- Shield: "Shield healthy" card deleted (fix info only when broken), empty "No routines/limits yet" cards removed, smart suggestion compact + "Not now" hides for the day, Cycle Use/Pause one line.
- Stats: Block attempts, Focus score and Streak cards deleted; Weekly/Monthly report rows replaced by one Download option containing both; extra duplicates removed.
- Settings: compact premium grouped sections; permissions as one summary preview row expanding to details; duplicates removed, all functions kept.
- Bug fix: Study Table never blocked by BlockOn itself (lock cover/block screen suppressed while TableTimerActivity is foreground).
- Task: no pre-made tasks — fresh install starts empty, user adds with +. Pinned Shower/Water reminders on Focus (user-enabled, custom time/interval; shower lock duration custom, default 10 min, whole-phone strict session + full-screen countdown, 2 emergency keys/week, emergency call always available).
- Time selection: one consistent premium wheel picker sheet everywhere (routine, cycle, app limit, task), presets + full custom, AM/PM where relevant.
- No INTERNET permission, no ads, no account — unchanged. Existing data/settings preserved.

# BlockOn 4.34.0 (versionCode 439)

Cleanup release, theme unchanged (same dark/orange), no feature removed except Wind-down:
- Wind-down deleted entirely (Shield card, routine-editor toggle, limit/open-count/cycle-pause tightening). Old `f433_windDown*` prefs are ignored (key kept in backup-import allowlist so old backups still import).
- Shield health "Uninstall protection" Fix now routes through the same device-admin flow as Settings/onboarding (`openPermission` index 6, Activity launch, Security-settings fallback); the old resolveActivity/NEW_TASK path could silently do nothing.
- Reels/Shorts Always block → Cycle is instant (mode switch, not protection off). Turning Reels blocking off, and all other blocker off-waits, unchanged.
- Declutter: Shield shows Routines + App limits first; Websites/Reels/10-second pause under expandable "More" (status shown on the header); summary card removed; health/smart-suggestion cards compact. Routine editor: compact Start/End buttons opening the hour/minute/AM-PM picker dialog (any custom time), Study/Sleep/Coaching name chips, total duration kept. Add app limit: 30m/1h/2h presets + Custom wheel (any time), open-count under "More options". New/edit task: name + type + time first; date/reminder/repeat/alert/pin/subtasks (bag/shield, count interval) under "More options" with a summary line; untouched defaults/existing values save exactly as before. App pickers (limit, pause, Bag) sort most-used-today first and show today's usage; alphabetical when Usage access is off.
- No INTERNET permission, no ads, no account — unchanged.

# BlockOn 4.33.0 (versionCode 437)

Boss-selected update 2026-12-31, theme unchanged (same dark background, flat cards, orange accent; no new colours, gradients or emoji UI):
- New Task tab (Focus · Task · Shield · Stats): study tasks linked to strict Focus sessions (play, estimate, studied minutes banked, "task finished?" after the session), life tasks (seeded Shower, Drink water count x/8, Coaching with days/leave-time/bag checklist/optional Shield routine; more templates in the add sheet), Top 3 pin, subtasks, carry-over, Today/Upcoming/Done, time-of-day groups, swipe complete/delete with undo, add/edit sheet. Revision tasks auto-created 1/3/7 days after a study task.
- Full-screen task alert for important tasks: 20-second countdown ring, Done / Snooze 5 min / Skip, then notification; one repeat after 10 minutes, max twice. Per-task alert level (Full screen / Notification / Silent); defaults Coaching leave = full screen, Shower/water = notification. Alerts defer during Focus/Shield locks and calls instead of breaking them.
- Selected features: block-attempts stats (deduped, per app/reason), Quick Settings tile (confirm sheet, no shade off-switch), Shield health check with Fix buttons, revision + morning report notifications, monthly report image, smart limit suggestion, wind-down (limits tighten 30 min before Sleep, per-routine toggle), flip-to-focus (face-up arm, stillness, screen-on and cooldown guards), focus score, monthly streak freeze, offline friend challenge share code.
- Task data rides the existing backup export/import (live alert/session state excluded); old backups still import. No INTERNET permission, no ads, no account — unchanged.
- Not locally compiled (no Java/Android SDK on the build machine); first compile is GitHub Actions.

# BlockOn 4.32.0 (versionCode 436)

Boss notes 2026-12-30 night, full section check:
- Routine blocker fix: empty My Why no longer crashes the block screen (infinite recursion removed, default "Stay focused"); guard service force-enforces routine on already-open apps; normal routine = Sleeping hard lock, only Bag + emergency differ.
- Emergency: ONE small corner key icon, hold 3s, no big button, never two buttons. Weekly 1 x 15 min all-open (daily removed); Sleeping 2/week x 30 min, Reels/Website stay blocked. Uninstall stays impossible during emergency.
- Split-screen/floating: divider/window detection, audio pause, toggle split off + Home, full-screen block page (no overlay cover).
- Uninstall protection: non-empty device-admin policy, security-settings fallback, boot/locked-boot receiver exported + direct-boot aware, lock relaunches after power off/restart.
- Widget: smaller, tap opens confirm (30m/45m/1h/2h), only OK starts focus, no accidental off.

# BlockOn 4.31.0 (versionCode 435)

Boss notes 2026-12-30, professional premium, no extra text / no emoji in changed UI:
- Stats: calendar (month) section + Weekly report hidden/collapsed by default; tap header to expand preview, tap again to hide. Selected-day detail shows only while calendar is open.
- Reels/Shorts: one toggle with Always block / Cycle mode inside (no duplicate Cycle toggle); broad detection (reel/shorts/clips/spotlight ids, active tab labels, player surfaces, short-video URLs), Always blocks instantly, Cycle Use/Pause/Daily cap enforced, Bag apps still scanned for Reels. Normal routine Bag usable; ONLY Sleeping routine has no Bag. Settings: My Why (big on block screens), Quick Focus widget, Backup / Restore.
- Achievement section/tab deleted entirely (UI, badge persistence, unlock notification, onboarding/guide/site/README). Bottom nav: Focus / Shield / Stats floating pill, selected orange. Meet the creator + Support card at the bottom of Stats.
- Stats: one small streak chip + Settings gear + bell top-right; duplicate streak removed from Study card; opens on Day. Compact Screen time card under Study (Day/Week/Month, total + top 3 apps with icon/bar/duration, See all apps sheet; real UsageEvents data, cached, computed off main thread; Usage access off shows Allow, never fake numbers). Calendar compact. Weekly report Download/Share show preview first; preview card has study/streak/best day, real screen-time change vs last week when available, and "by Miskatul Islam Miskat".
- Shield: Emergency key card removed from top; minimal helper text, no emoji; all controls kept (routines, Cycle Apps/Reels unlimited wheels, websites, 10-second pause, 5-minute off-wait, Sleeping editor).
- Emergency key is press-and-hold 2 seconds with fill animation + haptic; releasing early cancels without consuming. Daily 15 min / Sleeping 1h rules unchanged.
- Uninstall protection: escape surfaces (Settings, uninstaller, permission controllers, app-info) blocked during lock, routine, Bag use and emergency free windows; launcher long-press / Uninstall / App info taps hit the block; backup blocker and window guard enforce the same. Calls/keyboard/shade untouched.
- Restart: boot/quickboot/package-replaced re-arms guard and relaunches the lock screen at once; ended-while-off sessions reconcile to Congratulations as before.

# BlockOn 4.28.0 (versionCode 432)

- Full audit-fix round (Boss approved fixing every audit item + extra bug hunt). This entry covers the Shield/Stats/Settings/Table/site/build scope; core blocker fixes are in the same release.
- Shield/Settings lock: Reset and Import now lock during routine/focus/study (not only timed sessions), Pause-app edits, website field, limit Undo and sheet saves are guarded too; locked minute fields are not typable and show why.
- Routines: explicit 🌙 Sleep toggle in the editor (stored per routine id in `sleepRoutineIds` / `nonSleepRoutineIds`, legacy name check only until first toggle), overlap warning with Save anyway, start = end rejected inline, `rangesOverlap` is half-open (touching ends do not overlap) and now actually used.
- Typed values clamp with a hint instead of being silently ignored (Cycle Use max 30, Pause max 10, Reels/app limits, open-count). Reels Daily limit row shows whenever Reels blocking is on, not only with Cycle.
- PIN set/change now asks twice and rejects a mismatch. Exam days in Settings use the same calendar-day calc as the header pill (`examDaysLeft` in UiHelpers). Manual study time cannot be added to a future date (picker capped at today).
- Achievement badges persist once earned (`achievementUnlocked` ids), so rolling Daily/Weekly/Monthly windows cannot un-unlock them.
- Study Table: only Stop & Save remains — Pause/Save/Reset/Clock/Dim and the in-table Pomodoro panel are gone; flip face, fitted digits and 60-tick seconds line unchanged. Back still returns to the app with study counting.
- Donate: USSD codes are real Dial buttons; Rocket gets an Open app button (DBBL package). Calendar next-month is really disabled at the current month. Settings has no competing orange primary buttons. Shield/Settings/Achievement refresh on resume; missing Accessibility/Usage/Overlay warn in Shield and Settings, Device Admin row kept with plain explanations.
- Wheel haptics respect the Haptics setting; bigger touch targets (buttons, back arrows, day circles, table pill); PrimaryBtn no longer fires when a press is cancelled by scrolling; dead code removed (BagRow, Chip, SettingRow, hour/minute stepper picker, TableChip).
- Build: versionCode 432 / 4.28.0 single-sourced via BuildConfig; release minify + shrinkResources on (extended icons kept, R8 strips unused); APK always signed (real key from CI secrets, debug-key fallback, never unsigned); workflow reads the version from Gradle, decodes the keystore secret, verifies the APK signature, and publishes the correct v4.28.0 release instead of stale v4.2.0. `allowBackup` off (in-app Export is the backup route). Accessibility description now says what it does. Dead `site/notifications.json` deleted; site/README current (Focus merged, Rocket, direct APK link, Android 8+).
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.27.0 (versionCode 431)

- All-blockers audit fix ("app block kortece nh" during focus): watchdog no longer trusts the tracked foreground. If EMUI dropped the window-state event, tracked fg stayed "BlockOn/Bag" and the old watchdog verified only every 5s (window list only, which Huawei can return rootless) — a non-Bag app could stay open. Now every 500ms tick verifies against UsageStats + windows even when tracked fg looks safe; Bag UI is never scanned, so Bag stays smooth.
- Backup blocker: accessibility heartbeat; if EMUI kills/freezes the accessibility service mid-lock, FocusService / floating-pill service enforce from UsageStats (non-Bag, Home, Settings/uninstall) until it returns.
- Hot-path flood cut: routines/limits/open-limits/websites/Bag are cached by raw value (was JSON re-parse on nearly every accessibility event), background content-changed events no longer run the full guard, cycle tick no longer rewrites prefs sub-second, daily-usage query cached 4s. Less EMUI throttling, faster real block.
- Home pill: floating ◎ Focus pill service now runs for the whole lock and only hides its view over BlockOn — starting it on Home-press could be refused as a background FGS start, leaving Home with no pill.
- Routine/limit/cycle/Reels/website: no-session watchdog re-check now uses UsageStats foreground fallback (stale tracked fg missed an already-open app); watchdog runs 700ms when only routine/limits are configured; Reels detection also counts focused tab + more player ids.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.26.0 (versionCode 430)

- Home during focus: 1-second grace with the ◎ Focus pill (tap = back to focus page), then focus page returns automatically.
- App click or long-press on Home during focus: instant lock overlay, so apps cannot open and Uninstall cannot be reached. Bag apps still open smoothly.
- Settings / uninstall / permission surfaces during focus: instant cover + Back + focus page.
- Bag apps stay smooth: no constant window scans while a Bag app is in front.

# BlockOn 4.25.0 (versionCode 429)

- Blocker only: website block now works in in-app browsers (Messenger etc.), not only real browsers. Root cause: Messenger's address bar is a plain text node outside the WebView/toolbar, so the old address-bar-only scan missed it.
- URL scan checks ALL nodes' text/description (cheap blocked-host substring prefilter first, so it stays fast), extracts embedded URL tokens, checks window titles, and scans every focused/active/large application window (custom tabs / in-app browsers under another package included). A hit counts from an address-bar-like node, an exact/embedded URL in the top/bottom chrome zone of any app, or any URL in a window containing a WebView/browser chrome. A site merely mentioned in a chat sentence with no web surface on screen still does not block.
- Watchdog re-scan now runs for website blocking too (was Reels-apps only), so a site opened inside an app with no window-state event is still caught.
- `m.` prefix is normalised like `www.` (listing m.facebook.com blocks facebook.com and all its subdomains).
- Scan limits raised (1600 nodes, depth 24) for deep in-app hierarchies.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.24.0 (versionCode 428)

- Blocker only: lock cover is pre-attached (hidden) the moment a lock runs, so Home/Recents show it with an instant visibility flip — before any app icon can be tapped or long-press deleted. Home/Recents events no longer wait for a visible-window scan.
- Focus-page check: while a Bag/own/call app is in front the watchdog verifies every 5 seconds that the focus page is still underneath (Bag stays smooth, 1s ticks, no constant window scans); any other foreground is checked at once.
- Device Admin anti-uninstall: Settings > Permissions > Uninstall protection (Device Admin) Fix opens the system activate screen; while on, Android refuses to uninstall BlockOn, and switching it off needs Settings, which the lock guard covers during focus.
- Synced GitHub-main foreground-qualifier fixes into local Services.kt.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.23.0 (versionCode 427)

- Blocker + block page only, hard/smooth/fast: escape-surface guard runs first on every accessibility event — Settings, uninstallers, package installers, permission controllers and security centres during focus/sleep/routine are covered by the lock overlay at once, Back cancels the delete/permission dialog, and the focus/routine page relaunches. Works even if such an app is in the Bag.
- Home/Recents overlay is instant and permanent: it consumes every touch (no tap/long-press delete through a gap), no longer hides on tap or on stray background events — only when BlockOn/Bag/call is really in front. Shade over a non-Bag foreground also raises the cover.
- Faster, still smooth: watchdog 500ms -> 200ms during a lock, window-check throttle 60ms -> 30ms, relaunch throttle 250ms -> 120ms, block throttle tightened, UsageStats foreground query window 30s -> 4s so the faster watchdog stays cheap; routine parsing only for actual escape surfaces.
- Permission/credential/bluetooth/VPN dialogs are no longer exempt during a strict lock (routes to switching BlockOn off); only keyguard/emergency stay usable. Bag/call/keyboard/shade unchanged.
- Main-sync: local source already contains the v4.21.0 GitHub-main Services foreground-qualifier fix area (overlay no longer references the shadowed field); no main-only fix is reintroduced.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.22.0 (versionCode 426)

- Lock Home-escape fix: permanent focus now layers accessibility events, window guard, 500ms watchdog, UsageStats foreground fallback (launcher rootless-window hole), full-screen lock overlay over Home/other apps until BlockOn/Bag is in front, and relaunch always to the BlockActivity focus page. Starting Dive/Pomodoro/Study requires Accessibility + Usage access + Display over other apps — no fake lock without them.
- Reels/Website/routine/limit/cycle block screens: Bag row removed — only the block card shows. Bag stays on the permanent focus/study page.
- Synced v4.20.0 GitHub-main ShieldStats pair-precedence fixes into local source.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.20.0 (versionCode 424)

- Permanent focus: Start Study (Stopwatch/Pomodoro) opens the study focus page with Bag + Study Table; Stop studying saves and is the only exit (Pomodoro break included, Bag only). Back does nothing on focus/routine pages; Home/Recents/split/floating windows and Bag exit return to the focus page (accessibility guard + watchdog); MainActivity shows only the focus page while locked, no tabs/bottom bar. Floating pill is now a ◎ back-to-focus icon + time over Bag apps for study and timed sessions; tap returns to the focus page.
- Shield beautified/organised: at-a-glance summary, icon section headers with on/count pills, compact empty states, dividers in cycle rows; website add/delete and 5-second pause now respect the Shield lock.
- Table timer back to the previous face: full-height cards, date/weekday pills inside the cards, huge almost-touching digits, orange seconds pill, seconds progress line, small state pill on the seam; controls still overlay and auto-hide.

- Exam card removed from Stopwatch. Header cleaned: no settings icon, no streak pill. Focus header right side = Support (heart + "Support" text), small Exam days pill (📅 Nd / Today / Exam), bell at far right. Tapping the pill opens animated exam details (spring pop ring with days left, exam name/date, edit name, pick/change/remove date, save) — same saved exam data.
- Streak moved to Stats (prominent 🔥 day-streak pill at top, hero streak kept); Settings now opens from a Settings pill in Stats so it stays reachable.
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.19.0 (versionCode 423)

- Merged Dive + Study into one Focus section: Timer (Depth Dial dive, Bag, Hold to Dive) / Pomodoro (ring like the Study screenshot, cycle dots, Today/Goal, Focus/Break/Cycles, presets, Add time + Study Table, Start Study; study on = Focus mode) / Stopwatch (Exam before timer, ring, goal, Add time + Study Table, Stop & Save). One header (streak pill, Support heart, bell, settings), bottom nav now 4 tabs: Focus · Shield · Stats · Achievement.
- Cycle limit joined to its options: standalone Cycle section removed. Cycle · Apps inside App limits and Cycle · Reels inside Reels/Shorts, separate switches/settings (old shared values migrate). Use typed/custom max 30 min, Pause max 10 min; per-app daily limit (default 1h, type exact minutes in the limit sheet) or typed Reels daily limit reached = fully off till tomorrow.
- Time selection improved: type exact minutes in cycle rows, app-limit sheet and wave time sheets (drag/presets kept).
- Not locally compiled (no Java/Android SDK); first compile GitHub Actions, phone test pending.

# BlockOn 4.18.0 (versionCode 422)

- Floating study timer: while study is running, a small pill with only the time (MM:SS, H:MM:SS after an hour) stays always on screen over other apps such as a dictionary or PDF reader in the Bag. Drag to move (spot remembered), tap opens BlockOn. Hidden inside BlockOn itself, where the Study/Table face already shows the time; stops on Pause / Stop & Save.
- Permission: uses "Display over other apps" (SYSTEM_ALERT_WINDOW, already onboarding step 3). Starting Study without it now opens that permission screen with a toast instead of silently never showing the pill.
- 5-pass bug audit: (1) compile/syntax — brace/paren balance, duplicate declarations, unused Brush imports removed; (2) theme — no hard-coded colours outside ui/Theme.kt, pill uses theme card/orange/text; (3) version/numbers — 4.18.0/422 in gradle, Settings, site, README, donation 01788576615 only, wrong number absent; (4) notifications — notifications.json valid, still only 1 welcome with WhatsApp card, floating timer has its own low-priority ongoing notification; (5) state/lifecycle — own-foreground counter fixes Table->Main resume/pause race (pill never over BlockOn), reset on accessibility connect/boot, pill stops on Pause/Stop & Save and when overlay permission is revoked.

# BlockOn 4.17.0 (versionCode 421)

- Synced the 6 GitHub main-only v4.16.0 compile fixes into local source (extra parentheses, StudyRing size/Rect, fmtClockMinOfDay, limit block branch) so a zip deploy no longer regresses them.
- Sleep/Sleeping routine: no Bag, no Home — only calls, shade and the routine screen. Emergency keys: 2 per week, one key unlocks 15 minutes (shown on the sleep block screen and in Shield).
- Focus/Study: Home/Recents return at once, only Bag apps work. Study on = Focus mode (Bag only, no Home) until Pause/Stop & Save; Table timer stays the study face, Pomodoro break opens apps.
- Split-screen fix: BlockOn activities are non-resizeable (no split/PiP pane over the focus page) and the window guard now counts any visible split pane (>=12% of screen) even unfocused.
- Shield locked while a routine/focus/study session runs: routine/limit/website/Reels/cycle edit, delete and switches cannot be changed until it ends.
- Cycle limit (Shield, custom): limited apps + Reels usable X min (default 5), then blocked Y min (default 15), repeat; total cap per day (default 60 min) = full block till tomorrow. Cycle block screen shows opens-again time.
- Congratulations + Exit: session/routine finishing in Bag/Home shows once on next BlockOn/Table open (pending cleared, never stale); Pomodoro pending minutes = focus x cycles.
- Consistency: one filled orange button per Shield screen, danger only for delete/reset, Ocean.Aqua renamed DeepOrange, Table controls in reserved areas (never over cards/seconds), Study Today/Goal includes running elapsed, site Download links to releases/latest.

# BlockOn 4.16.0 (versionCode 420)

- One theme for the whole app (ui/Theme.kt, no hard-coded colours elsewhere): flat background #0C0A0A, card #171212 with 1dp #2C221E border, orange #FF8A2B (main button / selected tab & chip / active switch), deep orange #F4511E (progress rings, charts, water), text #FFF4EA, muted #A89B93, danger #FF4D5E for delete/reset only. Text on orange is dark #1A0E05; no brown/blue gradients, no orange borders on unselected cards. Splash, onboarding, sheets, dialogs, block screens, weekly report and download site follow it; landscape table timer is black #000000 with theme cards. Colours/styling only — features, layouts, tabs, data and logic unchanged except the Study/Table/block screens below.
- Study screen as supplied: Stopwatch and Pomodoro both use the big ring timer (deep-orange arc + water) with Today/Goal bar, "+ Add time" + "Study Table" side by side and one Start Study button. Exam card sits before the timer on Stopwatch. Pomodoro shows Focus time, cycle dots, Focus/Break/Cycles tiles and preset chips (selected chip filled orange).
- Table timer as supplied, in theme colours: black background, flat cards, header chips (date · Studying state · weekday), hours/minutes labels, deep-orange seconds and 60-tick line, split-flap seam. Pause / Reset / Clock / Dim nav auto-hides (tap to show); Pomodoro, Save and Exit stay at the edges. Clock shows the real time, Dim dims the face, Reset saves whole minutes then restarts the timer/phase.
- Routine block upgraded: routine name, time range, duration and blocked-until with a matching animated badge (sleep/study/work/etc.) and progress — no more dead 00:00:00 session card. Reels/Website and app-limit blocks get the same beautiful animated card (Reels/Website still no timer).
- Congratulations fix: when a routine or a focus session ends, Congratulations + Exit shows on the block screen — including a session that already finished before the screen opened (pending finish) and a routine that ended just before it opened.

# BlockOn 4.15.0 (versionCode 419)

- Study: Study Table tab deleted (Stopwatch / Pomodoro only). Study Table is now a button on the Stopwatch page between "+ Add time manually" and the big orange button; the rest of the page is unchanged. It opens the landscape flip timer, starting/resuming the count.
- Study Stopwatch: Pause replaced with "■ Stop & Save" — study fully stops, whole minutes are saved, any local Pomodoro is cleared, no Resume afterwards. (Study Pomodoro keeps Pause/Resume.)
- Landscape Study Table same-to-same as the demo: 12dp margins, 24dp card gap, cards fill the screen; digits measured from the demo (ink ~38% card width, ~71% card height, pair almost touching, heavy stroke via stroke+fill layers, tall condensed stretch); demo-size date/weekday/seconds pills, colon dots, solid seam, progress line at the very bottom. Controls overlay empty corners/centre (Exit top-centre, Save/Pause clear of the seconds pill, phase shown on the Pomodoro pill) and auto-hide — date/weekday/seconds never covered, no layout shift.

# BlockOn 4.14.0 (versionCode 418)

- Landscape timer hubhu demo2: digits stretched wide extra-bold (scaleX 1.30 / scaleY 1.25), centres 0.67em apart so 00 almost touches; pair fills ~79% card width / ~75% card height; taller demo cards (36dp reserved bars, 36dp controls, still no overlap with date/seconds); warmer ember card, bolder date pill, bigger seconds pill; split-flap flip on the middle seam unchanged.
- Study section: new Study Table mode (Stopwatch / Pomodoro / Study Table) — live preview of the landscape flip face with current study time, date/weekday/seconds; Open Study Table starts/resumes counting and opens the same fixed landscape timer; Pause shown while running.

# BlockOn 4.13.0 (versionCode 417)

- Final landscape timer (demo2): taller flip cards, condensed extra-bold digits fill the card almost touching, small seconds pill in the corner, split-flap flip on the middle seam; slim control bars never overlap date/seconds.
- Pomodoro icon imports synced (CenterFocusStrong, Repeat) from the main-branch build fix.
- Achievement badges: 4 equal smaller medals (48dp) in equal slots — no squeezed 4th badge.

# BlockOn 4.12.0 (versionCode 416)

- Pomodoro cards stay the same size (Home + Study); icons smaller and more meaningful: focus frame, coffee break, repeat cycles.
- Achievement: Yearly section deleted. Daily / Weekly / Monthly fill the full page; Meet the creator is the focus card (bigger photo, name, title), Support below it.
- Daily badges: the highest badge is exactly the daily target (1/4, 1/2, 3/4, 1x of the goal); Weekly (x7) and Monthly (x30) follow the same proportions.
- Landscape timer: 00 digits almost touching, black weight, bigger; split-flap flip folds on the middle seam line.

# BlockOn 4.11.0 (versionCode 415)

- Achievement beautiful compact redesign: summary hero with unlocked count/progress, Daily/Weekly/Monthly/Yearly medal badges (goal-based) with next-badge progress; About + Support one compact card on same page.
- Landscape digits close together as one pair, extra bold, bigger; GenericShape import synced.
- Pomodoro demo layout Home + Study: total box bigger with cycle dots, Focus/Break/Cycles big icon up top, value in the middle, pen corner.
- Study Pomodoro same demo size/layout as Home; Today's sessions removed below Study Pomodoro only (Stopwatch keeps sessions).
- Reels/Website block screen: no timer — "Reels blocked for focus" / "Website blocked" card with Bag.

# BlockOn 4.10.0 (versionCode 414)

- Landscape bug fix: digits were showing only in the top half — digit halves rebuilt with exact seam clipping, centred, sized to fit; flip from middle seam kept.
- Controls no longer overlap date/seconds: reserved top/bottom bars, progress line clear of buttons.
- Full bug revision pass.

# BlockOn 4.9.0 (versionCode 413)

- Pomodoro cards slightly bigger, gap filled; pen-only edit mark (Home + Study).
- Landscape: status bar hidden (full immersive), squarer spaced digits, split-flap flip from the middle seam.
- Download site upgraded.

# BlockOn 4.8.0 (versionCode 412)

- Study today/exam cards bigger, goal text not cut, Sessions scroll.
- Study Pomodoro cards normal height; Add/Start/Sessions visible.
- Routine boxes smaller and cleaner.
- Home Pomodoro text clean, one preset line, Bag at bottom.

# BlockOn 4.7.0 (versionCode 411)

- Bag sheet full-screen (top/Done/count fixed, no Bag/Sessions boxes); Home Pomodoro gap filled.
- Study goal progress visible, Sessions small scroll list, Add manually before Start, orange Study Cracker layout.
- Routine/App limit: wave removed, old scroll hours+minutes back.
- App icons correct per package (cache + row rebind fix).
- Landscape timer brand-new ember face, focus-first; Services isRinging removal synced.

# BlockOn 4.6.0 (versionCode 410)

- Session end Congratulations + Exit; Home/Recent/floating/Gallery instant return, Bag/Call only.
- Pomodoro total box, compact edit cards, Home/Study independent; Study compact, Sessions under Start Study, Study Pomodoro no block.
- Shield routine time only + total hours, wave selects; Stats Add/Sessions removed.
- Achievement Yearly, badges from daily target; About fixed; Donation compact why/how, Rocket added.
- Session Start Study landscape, Back Pause auto-save; scroll/wheel bugs fixed, full revision.

# BlockOn 4.6.0 — floating window fix (versionCode 409)

- Accessibility window scan: any visible non-bag application window during a strict session counts, even when neither focused nor active (OEM pop-up/floating view).
- Scan on every windows-changed event and at most every 300ms otherwise; session brought front with reorder-to-front and re-checked after 600ms until the floating window is gone.
- Bag, call, keyboard, shade and system windows untouched.

# BlockOn 4.5.0 — logo theme + Achievement (versionCode 408)

Orange logo theme, no green; Bag save fix; Study Start/Pause/Save landscape flip; Achievement Daily/Weekly/Monthly; Session page everywhere; no subjects.

# BlockOn 4.4.0 — final notes round (versionCode 407)

- Study Stopwatch first section: Study Cracker features in BlockOn theme — streak in the bell place, Studied today + goal progress, exam countdown, subjects, Timer paused row, Open timer (landscape flip), Add time manually. Pomodoro separate section (card/wave design from 4.3.3).
- Shield bigger clear sections; Ocean logo + bigger colourful creatures, no bottom gap; Settings clear rows, daily goal wave select, exam together, backup, small red hold-reset; Support one compact page with logo.
- Dive Bag below with aligned equal slots; Bag page Done button top + bottom, user friendly.
- Session + Block merged one design everywhere (logo, big countdown, locked-until, progress, Bag bottom).
- Landscape: only timer + flip, advanced BlockOn theme, controls hide/tap, date/day/seconds inside cards, one exit (X). Pomodoro extras hidden.
- Stats calendar GitHub-contribution small squares, aqua intensity by study time, Less→More legend.
- Fixed broken 4.3.3 inbox seed types. Not compiled locally; first compile GitHub Actions, phone test pending.

# BlockOn 4.3.3 — Pomodoro best design (versionCode 406)

- Pomodoro redesigned (Dive + Study): big Focus card, Break + Cycles cards, journey bar (25 · 5 · 25 · 5 …), total, HOLD — one page, no scroll wheels, no circle.
- Tapping a card opens a sheet: Custom first on an animated wave slider (drag; flowing wave, rising bubbles, glowing thumb, haptic ticks; no keyboard), suggestion presets below, Done. Break and Cycles work the same way.

- WheelPicker height capped at 180dp (was stretching to fill a fill-height parent, pushing cycles/total/long break/HOLD off-screen); DurationWheel wheels fixed 180dp, labels tightened. PomodoroSection compact spacers, custom-cycle wheel 64dp, HOLD pinned at bottom. Dive + Study Pomodoro now fit one page, no scroll.
- Site/notifications/inbox seed updated to 4.3.3. Not compiled locally; first compile is GitHub Actions, phone test pending.

# BlockOn 4.3.2 — weekly report card + fixes (versionCode 405)

- Weekly study report card redesigned: chart fills the card (gradient bars with values, gridlines, goal line, today highlighted), compact STUDY / STREAK / TOP SUBJECT stat cards, date range, rounded logo, ocean gradient with footer. Download + Share unchanged.
- WheelPicker compile fix synced from main: bare `launch` inside `pointerInput` changed to `scope.launch` (tap + vertical-drag gesture detectors).
- Includes 4.3.1: keyboard smoothness (no 1s global recomposition, cached app icons, debounced search, imePadding sheets, Done hides keyboard), onboarding final Continue / Skip setup fixed, block screen without "Go home", floating-window bypass guard, official orange logo everywhere.
- Site latest version and APK link point to v4.3.2; notifications.json and in-app inbox seed updated to the 4.3.2 note. Support number unchanged (bKash/Nagad Send Money 01788576615). Not compiled locally; first compile is GitHub Actions, phone test pending.

# BlockOn 4.3.1 — keyboard smoothness fix (versionCode 404)

- Onboarding finish fixed: completion is now Compose state in `App()` (was pref write + unread counter, so final Continue / Skip setup never navigated Home); last-step Continue/Skip always retryable.

- Removed 1s global recomposition tick (SessionScreen ticks itself); AppIcon drawable cached per package; search filtering debounced 180ms + remembered; sheets use imePadding/navigationBarsPadding + skipPartiallyExpanded, Routine sheet no fixed-height jump; all text fields singleLine with Done clearing focus; bottom bar hides while keyboard up; manifest adjustResize|stateHidden on all activities.

- `HoldButton` parameters reordered so `onComplete` is last and trailing-lambda call sites bind to it (`onShortTap` now sits before it with a default).
- New reusable `WheelPicker` / `DurationWheel` in `UiHelpers.kt`: vertical scroll wheel, selected value centred in a highlighted pill, drag or tap to choose, snap-to-nearest with a haptic tick per step, live `onSelect` while scrolling; the duration version pairs hours/minutes wheels with labels and both centre pills (and the colon) on one aligned row.
- Bottom nav: all five tabs the same size (Dive has no raised circle), shared 62 dp bar, 22 dp icons. Header: balanced 58 dp row, small 32 dp Support pill, bell and settings in matching 36 dp targets with 24 dp icons.
- Table timer rebuilt to the flip-clock reference: two charcoal cards on black, date inside the top of the hour card, weekday inside the top of the minute card, seconds small inside the minute card's bottom-right, bold condensed digits, thin seam, flip animation on minute change, and no subject text on the face. Controls (X top-left; Subject / Pomodoro / Stop bottom-left; green play-pause bottom-right) show on tap and hide after 3 s.
- Table timer controls now cover pause/resume, stop, subject change (the finished segment is saved first via `Prefs.addManual` + streak, leftover seconds carry into the next segment, study stopwatch recording otherwise unchanged), and a Pomodoro panel (Focus/Break/Cycle) to set and run a Pomodoro inside the timer. Breaks auto-pause the study stopwatch so break time is never recorded. Phase/cycle and the "It's break time" rest animation appear only while a Pomodoro (local or session) is running; the Pomodoro panel is hidden while a strict session runs.
- Developer photo replaced with the new picture, centre-square cropped to 512x512 in both the app (`developer_photo.png`) and the site (`developer.png`). Inbox seed updated to the 4.3.1 note; site latest version and APK link point to v4.3.1.
- English only, no panda, support number unchanged (bKash/Nagad Send Money 01788576615). Not compiled locally; first compile is GitHub Actions, phone test pending.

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

- Official supplied orange logo used undistorted everywhere: app/adaptive/round icon (green-screen chroma-keyed foreground), splash, header, onboarding permissions, empty states, block screen, Support, notification silhouette, site logo + favicon. Teal shield drawings removed.
