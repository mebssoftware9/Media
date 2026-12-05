#!/usr/bin/env bash
# Via, the game, on a real Android: installs the debug build on the emulator
# the workflow started, puts test songs in the phone's music, and keeps what
# the screen shows in screens/ - home, a whole song played by the debug
# autoplay (stills, a burst made into a GIF, a screen recording, the
# results), each Original's world, a song from the phone's own music played
# with taps, and the options. UI dumps and the log go to screens/debug/.
# Fails if the app crashed.
#
#   bash tools/game_screenshots.sh APK TRACKS_DIR
#
# Run by .github/workflows/game-check.yml inside android-emulator-runner.
set -u
APK="$1"
TRACKS="$2"
PKG=app.devbangs.media
ACT=com.media.app.MainActivity
OUT=screens
DBG=$OUT/debug
mkdir -p "$OUT" "$DBG"

# --compressed skips uiautomator's accessibility check, which crashes on
# some Compose screens. Tried twice.
dump() {
  local i
  rm -f "$DBG/ui.xml"
  for i in 1 2; do
    adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1
    adb shell uiautomator dump --compressed /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$DBG/ui.xml" >/dev/null 2>&1 && [ -s "$DBG/ui.xml" ] && return 0
    sleep 1
  done
  return 1
}

# Taps the first element showing LABEL. Returns 1 if there is none.
tap() {
  dump || return 1
  local xy
  xy=$(python3 tools/ui_tap.py "$DBG/ui.xml" "$1" "${2:-}")
  [ -z "$xy" ] && return 1
  echo "tap '$1' at $xy"
  adb shell input tap $xy
}

# A slow emulator's System UI can raise "isn't responding" over everything.
clear_dialogs() {
  local i
  for i in 1 2 3; do
    dump
    if grep -qiE "isn.t responding|keeps stopping|has stopped" "$DBG/ui.xml" 2>/dev/null; then
      echo "system dialog up, dismissing"
      tap "Wait" || tap "Close app" || tap "OK" || adb shell input keyevent 4
      sleep 2
    else
      return 0
    fi
  done
}

# A still. "fast" skips the dialog check (a UI dump takes seconds).
shot() {
  [ "${2:-}" = fast ] || clear_dialogs
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "shot $1 at $(date +%T)"
}

burst() {
  local name=$1 dir="$DBG/burst-$1" i
  mkdir -p "$dir"
  for i in $(seq -w 1 20); do
    adb exec-out screencap -p > "$dir/$i.png"
  done
  ffmpeg -y -v error -framerate 8 -i "$dir/%02d.png" \
    -vf "scale=360:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=192[p];[b][p]paletteuse=dither=sierra2_4a" \
    -loop 0 "$OUT/$name.gif" || echo "gif $name failed"
}

start() {
  adb shell am force-stop $PKG
  sleep 1
  adb shell am start -W -n $PKG/$ACT "$@" >/dev/null
}

echo "== install"
adb install -r -g "$APK" || { echo "::error::install failed"; exit 1; }
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true

echo "== songs into the phone's music"
adb shell mkdir -p /sdcard/Music/via-test
for f in "$TRACKS"/*.mp3; do
  adb push "$f" /sdcard/Music/via-test/ >/dev/null
done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
for f in "$TRACKS"/*.mp3; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///sdcard/Music/via-test/$(basename "$f")" >/dev/null 2>&1 || true
done
sleep 5
adb logcat -c

echo "== home"
start
sleep 10
shot 01-home
adb shell input swipe 540 1900 540 700 500
sleep 2
shot 02-home-scrolled

echo "== First Light, played by autoplay, start to finish"
start --es play first-light --ez autoplay true
T0=$(date +%s)
sleep 2
shot 03-loading fast
sleep 3
shot 04-ready fast
adb shell screenrecord --time-limit 40 --bit-rate 8000000 /sdcard/play.mp4 &
REC=$!
sleep 8
shot 05-play-verse fast
sleep 10
burst 06-play-burst
sleep 4
shot 07-play-build fast
sleep 8
shot 08-play-drop fast
wait $REC 2>/dev/null
adb pull /sdcard/play.mp4 "$OUT/09-play.mp4" >/dev/null 2>&1 || echo "no recording"
sleep 10
shot 10-play-break fast
# First Light is 82 seconds, after a two-second count-in; results follow.
NOW=$(date +%s)
LEFT=$(( 105 - (NOW - T0) ))
[ $LEFT -gt 0 ] && sleep $LEFT
shot 11-results
adb shell input swipe 540 1900 540 600 500
sleep 1
shot 12-results-scrolled

for slug in night-drive ember-run; do
  echo "== $slug"
  start --es play "$slug" --ez autoplay true
  sleep 24
  shot "13-$slug" fast
  sleep 6
  shot "14-$slug" fast
done

echo "== a song from the phone, played with taps"
start
sleep 8
if ! tap "Fireflies"; then
  adb shell input swipe 540 1900 540 600 500
  sleep 2
  tap "Fireflies" || echo "::warning::Fireflies not in the list"
fi
sleep 4
shot 15-library-loading fast
sleep 12
shot 16-library-play fast
# Tap the four lanes in turn at the line, roughly on the beat (120 BPM).
for i in $(seq 1 24); do
  case $((i % 4)) in 0) X=155;; 1) X=412;; 2) X=668;; 3) X=925;; esac
  adb shell input tap $X 2020 &
  sleep 0.5
done
wait
shot 17-library-taps fast
adb shell input keyevent 4
sleep 2
shot 18-paused
tap "Quit" || adb shell input keyevent 4
sleep 3

echo "== options and the tap test"
tap "Settings" && sleep 2 && shot 19-options
tap "Tap test" && sleep 2 && shot 20-tap-test
tap "Start" && sleep 3 && shot 21-tap-test-running fast

echo "== log"
adb logcat -d > "$DBG/logcat.txt"
grep -E "AndroidRuntime|FATAL|com.media.app|ExoPlayer|MediaCodec" "$DBG/logcat.txt" | tail -200 > "$DBG/logcat-app.txt" || true
if grep -q "FATAL EXCEPTION" "$DBG/logcat.txt"; then
  echo "::error::The app crashed"
  grep -A40 "FATAL EXCEPTION" "$DBG/logcat.txt" | head -120
  exit 1
fi
echo "no crash"
