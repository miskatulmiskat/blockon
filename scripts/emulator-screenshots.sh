#!/usr/bin/env bash
# Install BlockOn on the running emulator, walk the main screens and save
# PNG screenshots into screenshots/. Called by .github/workflows/emulator-test.yml
# inside reactivecircus/android-emulator-runner (adb is already connected).
set -u

PKG="com.miskatul.blockon"
APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
mkdir -p screenshots

shot() {
  adb exec-out screencap -p > "screenshots/$1.png"
  echo "screenshot: $1"
}

# Tap the centre of the on-screen element with this exact text (Compose
# semantics expose text to uiautomator). Missing text is not fatal: the
# screenshot still shows what was actually on screen.
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  local coords
  if coords="$(python3 scripts/tap_text.py /tmp/ui.xml "$1")"; then
    echo "tap '$1' at $coords"
    # shellcheck disable=SC2086
    adb shell input tap $coords
    sleep 2
  else
    echo "WARNING: text not found on screen: $1"
  fi
}

launch() {
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 5
}

echo "Installing $APK"
adb install -r "$APK"

# 1) First run: onboarding welcome screen.
launch
shot 01-onboarding

# Seed onboardDone so the walk reaches the main UI without tapping through
# the 6 permission steps. Debug builds are debuggable, so run-as can write
# the app's shared_prefs.
adb shell am force-stop "$PKG"
cat > /tmp/blockon.xml <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboardDone" value="true" />
</map>
XML
adb push /tmp/blockon.xml /data/local/tmp/blockon.xml >/dev/null
adb shell run-as "$PKG" mkdir -p shared_prefs
adb shell run-as "$PKG" cp /data/local/tmp/blockon.xml shared_prefs/blockon.xml

# Permissions that can be granted without a settings screen. Accessibility
# is deliberately not enabled: this is a UI walk, not a blocking test.
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell appops set --uid "$PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null || true
adb shell appops set --uid "$PKG" GET_USAGE_STATS allow 2>/dev/null || true

# 2) Main UI: Focus (Timer segment), then Pomodoro and Stopwatch segments.
launch
shot 02-focus-timer
tap_text "Pomodoro"
shot 03-focus-pomodoro
tap_text "Stopwatch"
shot 04-focus-stopwatch

# 3) Shield, scrolled once to show the lower sections.
tap_text "Shield"
shot 05-shield
SIZE="$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1)"
W="${SIZE%x*}"; H="${SIZE#*x}"
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 400
sleep 2
shot 06-shield-scroll

# 4) Stats and Achievement tabs.
tap_text "Stats"
shot 07-stats
tap_text "Achievement"
shot 08-achievement

# Evidence for crashes: full logcat next to the screenshots.
adb logcat -d > screenshots/logcat.txt 2>/dev/null || true

if adb shell pidof "$PKG" >/dev/null 2>&1; then
  echo "BlockOn still running at end of walk: OK"
else
  echo "ERROR: BlockOn is not running at end of walk (crash?). See screenshots/logcat.txt"
  exit 1
fi

ls -la screenshots/
