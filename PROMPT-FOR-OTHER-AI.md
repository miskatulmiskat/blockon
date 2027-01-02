# Prompt — অন্য AI-এর জন্য (BlockOn v1.0.6 review)

তুমি একজন senior Android/Kotlin engineer। এই zip-এ আমার app **BlockOn v1.0.6**-এর পুরো code + idea brief আছে।
আগে `IDEA-BRIEF.md` পুরো পড়ো, তারপর পুরো code পড়ো। তারপর নিচের কাজগুলো করো।

## সবচেয়ে বড় নিয়ম
1. **Blocker এখন ফোনে কাজ করছে। ওটা ভাঙা যাবে না।** কোনো feature blocker ভাঙার risk তৈরি করলে ওই feature বাদ দাও।
2. Theme বদলাবে না: dark + orange, simple, compact, minimal text, এক page-এ সব।
3. No INTERNET permission, no ads, no account — কখনো যোগ করবে না।
4. সব UI English।
5. Sleeping routine-এ Bag আসবে না; normal routine-এ Bag + Start Study থাকবে।
6. Emergency key: 2/week × 20 min, hold 3s, শুধু Focus-এর জন্য।
7. আমার GitHub password / login চাইবে না। আমি নিজে deploy করব।

## যা যা দেবে (এই order-এ)
### 1. Bug report (সবার আগে)
- পুরো code পড়ে সব bug খুঁজো — crash, silent bug, race condition, alarm/reboot-এ হারানো, data loss, wrong calculation।
- প্রতিটা bug: কোথায় (file + line), কেন হয় (root cause), কতটা serious, fix কী।
- Blocker bypass audit: Focus/Routine/App limit/Reels/Task Lock — Home, Recents, split-screen, floating window, notification, Settings, uninstall, cache clear, reboot, time change — কোনো পথে বের হওয়া যায় কিনা একটা একটা করে check করো।

### 2. Feature improvement
- বর্তমান feature গুলো আরও ভালো করার idea দাও — নতুন feature-এর চেয়ে পুরোনো ঠিক করা আগে।
- IDEA-BRIEF-এ reject করা list আবার suggest কোরো না।
- প্রতিটা idea: কী লাভ, কতটা কাজ, blocker-এর risk আছে কিনা। আমি বেছে নেব কোনটা করব।

### 3. UI/UX review
- কোন screen-এ clutter, খালি জায়গা, alignment/size অসামঞ্জস্য আছে বলো।
- Premium = simple + compact। Glow/gradient সাজেশন দিও না।

### 4. Code quality / performance
- বড় file ভাঙা, duplicate code, battery drain, memory leak — যা সত্যিই দরকার শুধু তাই।

### 5. Fix করে ফেরত দাও
- শুধু report নয় — bug fix গুলো code-এ করে **পুরো project-এর নতুন zip** ফেরত দাও।
- সাথে দাও: (ক) কোন কোন file বদলেছ তার list + কেন, (খ) version bump (versionName + versionCode দুটোই বাড়াবে), (গ) ফোনে test checklist — কোনটা pass হলে বুঝব ঠিক হয়েছে।
- Build করতে না পারলে সেটা সৎভাবে বলো; "final / 10/10" বলবে না — ফোনের test-ই আসল প্রমাণ।
- Policy test (`tests/PolicyTest.kt`) চালাতে পারলে চালাও, result জানাও।

## উত্তর দেওয়ার ভাষা
Report বাংলায় দাও (technical শব্দ English-এ থাকতে পারে)। ছোট, পরিষ্কার, extra কথা নয়।
