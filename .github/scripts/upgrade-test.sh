#!/usr/bin/env bash
# Installs the last release on the running emulator, picks a setting, then installs the new APK over it.
# Usage: upgrade-test.sh <old apk> <new apk>
set -u
PKG=com.cayadev.mikuwatch
SVC=$PKG/$PKG.MikuAccessibilityService
FAILED=0
adb() { timeout 90 "$ANDROID_HOME/platform-tools/adb" "$@"; }
check() { if [ "$2" = "$3" ]; then echo "::notice title=upgrade::OK   $1 ($3)"; else echo "::error title=upgrade::FAIL $1: expected $2, got $3"; FAILED=1; fi; }
bounds() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "text=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '
}
# scrolls down until the text is there; prints its bounds
find() {
  local i b
  for i in $(seq 1 12); do
    b=$(bounds "$1")
    [ -n "$b" ] && { echo "$b"; return; }
    [ "$i" -gt 2 ] && adb shell input swipe 540 1700 540 1100 500
    sleep 2
  done
}
tap() {
  local l t r b
  read -r l t r b < <(find "$1")
  [ -n "${b:-}" ] || { echo "::error title=upgrade::no $1 on screen"; FAILED=1; return; }
  sleep 2; adb shell input tap $((l + (r - l) / 6)) $(((t + b) / 2)); sleep 3
}
version() { adb shell dumpsys package $PKG | grep -m1 -o 'versionName=[0-9.]*' | cut -d= -f2; }
app() { adb shell am start --activity-clear-task -n $PKG/.MainActivity >/dev/null; sleep 4; }

for _ in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done
sleep 25
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2

adb install -g "$1" # -g: no permission question over the settings
adb shell settings put secure enabled_accessibility_services $SVC
adb shell settings put secure accessibility_enabled 1; sleep 5
old=$(version)
app
tap Size
tap Giant
echo "installed $old, size Giant: $(find Giant)"

result=$(adb install -r -g "$2" 2>&1 | tail -1)
check "the new version installs over $old" Success "$result"
sleep 8
check "version changed" yes "$([ "$(version)" != "$old" ] && echo yes || echo no)"
app
kept=$([ -n "$(find Giant)" ] && echo yes || echo no)
check "the size picked in $old is still there" yes "$kept"
if [ "$kept" = no ]; then
  adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp"
  for _ in 1 2; do
    adb shell uiautomator dump /sdcard/ui.xml
    adb shell cat /sdcard/ui.xml | grep -o 'text="[^"]\+"[^>]*' | sed -E 's/text="([^"]*)".*bounds="([^"]*)".*/\2 \1/'
    app
  done
fi
adb shell input keyevent KEYCODE_HOME; sleep 6
check "Miku is on screen" yes "$(adb shell dumpsys window windows | awk '/Window #/{m=/MikuWatch overlay miku/} m&&/isVisible=true/{f=1} END{print f?"yes":"no"}')"
check "no crash" 0 "$(adb logcat -b crash -d | grep -c $PKG)"
exit $FAILED
