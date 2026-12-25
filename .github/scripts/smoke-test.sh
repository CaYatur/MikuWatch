#!/usr/bin/env bash
# Installs the APK on the running emulator and checks the Miku on/off switch end to end.
# Usage: smoke-test.sh <apk> <phone|watch>
set -u
APK=$1
KIND=$2
PKG=com.cayadev.mikuwatch
SVC=$PKG/$PKG.MikuAccessibilityService
OUT=smoke
FAILED=0
mkdir -p "$OUT"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

# no single adb call may hang the whole check
adb() { timeout 60 "$ANDROID_HOME/platform-tools/adb" "$@"; }

pass() { echo "::notice title=$KIND::OK   $1"; }
fail() { echo "::error title=$KIND::FAIL $1"; FAILED=1; }
check() { if [ "$2" = "$3" ]; then pass "$1 ($3)"; else fail "$1: expected $2, got $3"; diag; fi; }
# what the app and the system think, printed next to a failed check
diag() {
  echo "::group::state after the failure"
  adb shell settings get secure enabled_accessibility_services
  adb shell run-as $PKG sh -c "'grep -E \"miku_enabled|seq|cmd_\" shared_prefs/*.xml'"
  adb shell dumpsys window windows | grep -E "Window #.*(MikuWatch overlay|cayadev)|mCurrentFocus|mFocusedApp" | head -12
  adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" | head -4
  adb shell dumpsys power | grep -E "mWakefulness=" | head -2
  echo "- crashes:"
  adb logcat -b crash -d -v brief | tail -30 | cut -c1-200
  echo "- log:"
  adb logcat -d -v time | grep -E "MikuWatch|MikuSwitch|ActivityTaskManager.*cayadev|WindowLeaked|Force finishing" | tail -20 | cut -c1-230
  echo "::endgroup::"
}
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

boot() {
  for _ in $(seq 1 10); do adb wait-for-device && break; done
  for _ in $(seq 1 150); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    sleep 3
  done
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { fail "emulator did not boot"; exit 1; }
  sleep 25
  adb shell svc power stayon true
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  sleep 2
}

# number of Miku windows the window manager knows about
windows() { adb shell dumpsys window windows | grep -c "Window #.*MikuWatch overlay" ; }
# number of Miku windows that are actually on screen
shown() { adb shell dumpsys window windows | awk '/Window #/{m=/MikuWatch overlay/} m&&/isOnScreen=true/{a=1} m&&/isVisible=true/{n++} END{print n+0}'; }
sensors() { adb shell dumpsys sensorservice | sed -n '/active connections/,$p' | grep -c "$PKG" ; }
# prints the texts on screen with their position, so a clipped or missing label shows up in the log
texts() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/$1.xml"
  echo "--- texts: $1"
  grep -o 'text="[^"]\+"[^>]*' "$OUT/$1.xml" | sed -E 's/text="([^"]*)".*bounds="([^"]*)".*/\2 \1/'
}
# is this one window (miku, clock, effects, ...) on screen?
visible() { adb shell dumpsys window windows | awk -v n="MikuWatch overlay $1" '/Window #/{m=index($0,n)>0} m&&/isVisible=true/{f=1} END{print f?"yes":"no"}'; }
# prints "left top right bottom" of the first element whose text (or other attribute) starts like this
bounds() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep "${2:-text}=\"$1" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '
}
# scrolls down until the element is well inside the screen, then taps it. Taps left of the centre:
# reading the screen restarts the service, so Miku stands at her start position in the middle.
find_tap() {
  local l t r b y i
  for i in $(seq 1 15); do
    read -r l t r b < <(bounds "$1" "${2:-text}")
    if [ -n "${b:-}" ]; then
      y=$(((t + b) / 2))
      if [ $y -gt $((H / 12)) ] && [ $y -lt $((H * 4 / 5)) ]; then
        sleep 2 # accessibility services need a moment after the screen was read
        adb shell input tap $((l + (r - l) / 6)) $y
        return
      fi
    fi
    adb shell input swipe $((W / 2)) $((H * 72 / 100)) $((W / 2)) $((H * 35 / 100)) 500; sleep 2
  done
  fail "no element called $1 after scrolling"
}
alive() { adb shell pidof $PKG >/dev/null && echo yes || echo no; }
toggle() { adb shell am start -n $PKG/.ToggleActivity -a "$PKG.action.$1" >/dev/null; sleep 4; }
home() {
  adb shell input keyevent KEYCODE_HOME; sleep 4
  # on a watch HOME opens the app list when the watch face is already there
  if adb shell dumpsys window | grep mCurrentFocus | grep -q AllAppsLauncher; then
    adb shell input keyevent KEYCODE_HOME; sleep 4
  fi
}
bool() { [ "$1" -gt 0 ] && echo yes || echo no; }

boot
read -r W H < <(adb shell wm size | tail -1 | grep -o '[0-9]*x[0-9]*' | tr 'x' ' ')
adb logcat -c
adb install -r -g "$APK" || { fail "install"; exit 1; }
adb shell settings put secure enabled_accessibility_services $SVC
adb shell settings put secure accessibility_enabled 1
sleep 6
home
shot 01-on
check "Miku shows after the service is enabled" yes "$(bool "$(shown)")"

toggle HIDE
home
shot 02-off
check "no overlay window is left while off" 0 "$(windows)"
check "no sensor is in use while off" 0 "$(sensors)"
check "service stays alive while off" yes "$(alive)"
adb shell dumpsys accessibility | grep -i -A12 "mikuwatch" > "$OUT/accessibility-off.txt"

adb shell input keyevent KEYCODE_SLEEP; sleep 3
adb shell input keyevent KEYCODE_WAKEUP; sleep 4
adb shell wm dismiss-keyguard; sleep 3
check "still off after the screen wakes" 0 "$(windows)"

# like the system does when memory runs low; Android then starts the service again by itself
OLDPID=$(adb shell pidof $PKG | tr -d '\r')
adb root >/dev/null 2>&1; sleep 4; adb wait-for-device
adb shell kill -9 "$OLDPID"
sleep 12
check "the app was really killed" yes "$([ "$(adb shell pidof $PKG | tr -d '\r')" != "$OLDPID" ] && echo yes || echo no)"
home
check "service comes back after the app was killed" yes "$(alive)"
check "still off after the app was killed" 0 "$(windows)"

toggle SHOW
home
shot 03-on-again
check "Miku is back without visiting the settings" yes "$(bool "$(shown)")"

for _ in 1 2 3 4 5 6; do toggle TOGGLE; done
home
check "six quick toggles end where they started" yes "$(bool "$(shown)")"

adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
shot 04-settings
texts settings-top
adb shell cmd locale set-app-locales $PKG --locales tr-TR 2>/dev/null; sleep 4
texts settings-turkish
adb shell cmd locale set-app-locales $PKG --locales en-US 2>/dev/null; sleep 3
adb shell input keyevent KEYCODE_BACK; sleep 2

if [ "$KIND" = watch ]; then
  adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER > "$OUT/launchers.txt"
  check "app list has the Miku On/Off entry" yes "$(bool "$(grep -c "$PKG/.ToggleLauncher" "$OUT/launchers.txt")")"
  adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile \
    --ecn component $PKG/.MikuTileService > "$OUT/tile.txt"
  sleep 5
  adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SYSUI --es operation show-tile --ei index 0 >> "$OUT/tile.txt"
  sleep 8
  shot 05-tile
  texts tile
  cat "$OUT/tile.txt"
else
  adb shell cmd statusbar add-tile $PKG/.MikuQuickSettingsTile; sleep 3
  adb shell cmd statusbar click-tile $PKG/.MikuQuickSettingsTile; sleep 5
  check "Quick Settings tile switches Miku off" 0 "$(windows)"
  adb shell cmd statusbar expand-settings; sleep 4
  shot 05-quick-settings
  texts quick-settings | grep -i miku
  adb shell cmd statusbar collapse; sleep 2
  adb shell cmd statusbar click-tile $PKG/.MikuQuickSettingsTile; sleep 5
  check "Quick Settings tile switches Miku on" yes "$(bool "$(windows)")"
fi

# dress Miku up in the settings
pref() { adb shell run-as $PKG cat shared_prefs/miku_watch_prefs.xml | grep -o "name=\"$1\"[^/]*" | sed -E 's/.*>([^<]*)<.*/\1/'; }
adb shell am start --activity-clear-task -n $PKG/.MainActivity >/dev/null; sleep 3
find_tap "Cosmetics"; sleep 3
shot wardrobe
texts wardrobe
find_tap "Hair clip"; sleep 3
find_tap "Sakura flower" content-desc; sleep 2
shot wardrobe-sakura
check "sakura flower is picked" sakura "$(pref cos_hair)"
adb shell input keyevent KEYCODE_BACK; sleep 2
find_tap "Back"; sleep 3
find_tap "Angel wings" content-desc; sleep 2
check "a second slot can be combined" "sakura angel" "$(pref cos_hair) $(pref cos_back)"
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1
home
shot dressed
check "Miku is on screen with her new clothes" yes "$(visible miku)"

# size: slider, buttons and named steps
size_row() { adb shell am start --activity-clear-task -n $PKG/.MainActivity >/dev/null; sleep 3; find_tap "Size"; sleep 3; }
# taps the middle of an element, where a big Miku would be in the way
centre_tap() {
  local l t r b
  read -r l t r b < <(bounds "$1" "${2:-text}")
  [ -n "${b:-}" ] || { fail "no element called $1 on screen"; return; }
  sleep 4 # she is back on top of the settings by then
  adb shell input tap $(((l + r) / 2)) $(((t + b) / 2)); sleep 2
}
frame() { adb shell dumpsys window windows | awk -v n="MikuWatch overlay $1" '/Window #/{m=index($0,n)>0} m&&/Requested w=/{print $2,$3; exit}'; }
size_row
texts size
shot size
if [ "$KIND" = watch ]; then
  centre_tap "Bigger" content-desc
  check "the + button makes her bigger" yes "$(pref miku_size | grep -qE '^p3[0-9]$' && echo yes || echo no)"
  find_tap "Medium"; sleep 2
  check "back to medium" medium "$(pref miku_size)"
else
  find_tap "Fill the screen"; sleep 2
  check "largest size is saved" p120 "$(pref miku_size)"
  shot size-largest
  home
  sleep 6
  shot largest-home
  check "largest Miku is on screen" yes "$(visible miku)"
  check "her body has its own touch window" yes "$(visible touch)"
  echo "miku window: $(frame miku), touch window: $(frame touch)"
  adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|Graphics:|Native Heap:"
  adb shell input swipe $((W / 2)) $((H * 6 / 10)) $((W / 2 + 200)) $((H * 4 / 10)) 200; sleep 4
  shot largest-thrown
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1; sleep 4
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
  shot largest-landscape
  check "still running after turning the phone" yes "$(alive)"
  adb shell settings put system user_rotation 0; sleep 4
  size_row
  centre_tap "Medium"
  check "a huge Miku can be made small again from the settings" medium "$(pref miku_size)"
  home
  shot medium-home
fi

CRASHES=$(adb logcat -b crash -d | grep -c "$PKG")
check "no crash before the reboot" 0 "$CRASHES"

# play from the settings screen like a user does
for game in "Leek Rain" "Hide and Seek" "Hoop Throw" "Tap to the Beat"; do
  adb shell am start --activity-clear-task -n $PKG/.MainActivity >/dev/null; sleep 3
  find_tap "Games"; sleep 2
  find_tap "$game"; sleep 1
  home
  check "$game is on screen" yes "$(visible effects)"
  shot "game-$(echo "$game" | tr ' ' '-')"
done
adb shell am start --activity-clear-task -n $PKG/.MainActivity >/dev/null; sleep 3
adb shell input keyevent KEYCODE_BACK; sleep 2

toggle HIDE
adb reboot
sleep 20
boot
sleep 10
home
shot 06-off-after-reboot
check "still off after a reboot" 0 "$(windows)"
check "service is running after the reboot" yes "$(alive)"
toggle SHOW
home
shot 07-on-after-reboot
check "can be switched on after a reboot" yes "$(bool "$(shown)")"

adb logcat -d > "$OUT/logcat.txt"
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "$PKG"; then
  fail "crash: $(grep -A6 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -A4 "$PKG" | cut -c1-160 | tr '\n' ' ')"
else
  pass "no crash"
fi
echo "--- app warnings"
grep -E "MikuWatch|MikuSwitch|MikuNotif" "$OUT/logcat.txt" | grep -E " [WE] " | cut -c20-220 | sort | uniq -c | head -20 | tee "$OUT/warnings.txt"
exit $FAILED
