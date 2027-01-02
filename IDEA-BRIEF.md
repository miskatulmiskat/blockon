# BlockOn — Idea Brief (v1.0.6, 2 Jan 2027)

Creator: Miskatul Miskat, Bangladesh. Student, designer, Android & web app developer with AI (নিজে Kotlin জানেন না, AI দিয়ে বানান)।
GitHub: miskatulmiskat/blockon · Website: blockon.pages.dev

## Idea
Free, offline, native Android (Kotlin/Jetpack Compose) app blocker + study timer।
মূল কথা: **মোবাইল হবে জেলখানা** — Focus/Routine চললে কোনোভাবেই বের হওয়া যাবে না, সবাই Focus mode-এ গিয়ে পড়াশোনা করবে।
No INTERNET permission, no ads, no account. Data শুধু ফোনে।

## Theme / UI নিয়ম (বদলানো যাবে না)
- Dark + orange premium identity — কখনো বদলাবে না
- Premium মানে: simple, compact, এক page-এ সব, minimal extra text, "More"-এর পেছনে কিছু লুকানো না, useless জিনিস delete, custom time সব জায়গায়
- Glow / gradient / clutter নয়
- সব UI English (বিদেশিরাও ব্যবহার করবে); motivational line শুধু দরকার হলে
- Timer / Pomodoro / Stopwatch — একই original premium ring, ছোট size, তিনটাতেই identical
- Bag: Phone + 4 app এক লাইনে, HOLD TO FOCUS-এর উপরে
- Study Table কখনো block হবে না
- Task শুরুতে খালি, কোনো pre-made task নয়
- Namaz/Habit card: on হলে শুধু green light, ON/OFF লেখা নয়; Namaz card-এ next prayer time
- Add task: floating premium pill, bottom-right
- Stats: একটা Download (weekly + monthly)
- Settings: compact, premium, organized; permissions compact preview
- Permission: essential আগে, optional পরে; একটা permission না দিলে শুধু ওই feature বন্ধ, বাকি সব চলবে, আর app দেখাবে কেন চলছে না

## Feature (বর্তমান)
Nav: **Focus · Task · Shield · Stats**

- **Focus:** Timer / Pomodoro / Stopwatch, Bag apps (Phone + 4), HOLD TO FOCUS, Start Study, Study Table flip timer
- **Emergency key:** শুধু Focus-এর জন্য, premium জায়গায়, **2 per week × 20 min, hold 3s**
- **Task:** Namaz / Habit / Water top cards, Report icon/page (Daily/Weekly/Monthly), Today/Upcoming/Done, New task Once/Daily/Select days, notification Done/Snooze, Task Lock option
- **Namaz:** 5 prayer, editable time, reminder Done/Snooze
- **Habit Shield:** cartoon knight armor stages Weak→Legend, mission 3/7/10/15/30/90 days, live streak, slip হলে mandatory reason note + History, timer শুধু Start চাপলে শুরু, 9 PM check-in, কোনো Urge button নয়
- **Water:** animated glass, +250ml/+500ml/+1L/custom, target-এ 100%, reminder interval
- **Shield:** Routines, App limits (daily total / session use / pause per app), Reels Cycle (4–5 chips, বদলাতে wait নয়), Websites, Adult Shield, Smart Break
  - Smart Break / Adult off করতে 5 min wait
  - **Sleeping routine-এ Bag নেই** (কিছুই usable নয়); normal routine-এ Bag আছে
  - Routine block screen-এ Bag apps row + Start Study button (v1.0.6-এ যোগ)
- **Stats / Settings / Widget / Quick Settings tile**

## Blocker ইতিহাস (গুরুত্বপূর্ণ)
- v4.32.0 blocker ফোনে কাজ করত। এরপর v4.53–v4.62 আর v1.0.0–v1.0.4 rewrite — সব ফোনে fail (Focus→Home→YouTube খুলে যেত, Routine-এ Instagram ঢুকত, cache/recents clear-এ বন্ধ)।
- Root cause ছিল: একাধিক blocker একই screen নিয়ে টানাটানি — একজন cover দিত, আরেকজন সরিয়ে দিত।
- **Claude v1.0.5 fix:** শুধু BlockerEngine cover দেখায়/সরায়, BlockPolicy.kt নতুন, floating/split-screen guard, Settings launcher ধরা হয় না, limit-এ চলমান সময়সহ হিসাব, Bag দিয়ে Routine/limit পার হওয়া বন্ধ। Policy test 49/49 pass।
- **v1.0.5 ফোনে test: Focus, Routine, Bag, split/floating, limit, Task Lock, Recents — সব working** (creator, 2 Jan 2027)।
- **v1.0.6:** Routine block screen-এ Bag + Start Study যোগ (শুধু BlockScreens.kt UI), Sleeping-এ Bag নেই। Blocker file (Services.kt / Data.kt / BlockerEngine.kt / BlockPolicy.kt) ছোঁয়া হয়নি।

## জানা সীমাবদ্ধতা
- Website / Adult blocker শুধু সতর্ক করে, hard block নয় (honest limit)
- EMUI/Huawei: Recents clear করলে পুরো app মেরে দিতে পারে — code দিয়ে পুরো আটকানো যায় না, phone setting লাগে (App launch manual, battery unrestricted, Recents lock)
- Accessibility বন্ধ করলে বা Safe mode-এ গেলে app আটকাতে পারে না
- Focus/Routine চলার সময় Task alert পরে আসে

## Creator যা চান না (আগে reject করেছেন)
Bangla UI, Exam Mode preset, daily plan, class template, auto DND, light theme, big-text mode, exam-countdown lock, streak freeze, focus score, per-app budget, night report, daily Quran/Hadith, friend accountability, Flip to focus, Friend challenge, Wind-down, Urge button। এগুলো আবার suggest কোরো না।

## Version
versionName 1.0.6, versionCode 484, package com.miskatul.blockon, minSdk 26, targetSdk 34।
Build: GitHub Actions (`.github/workflows/build-apk.yml`) main-এ push হলে APK build + release।
