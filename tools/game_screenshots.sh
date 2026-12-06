#!/usr/bin/env bash
# Hopsody, the game, on a real Android: installs the debug build on the emulator
# the workflow started and keeps what the screen shows at every stage in
# screens/ - Home, the campaign's Levels, Level 01's own screen, Level 01
# played start to finish by the debug autoplay (preparing, the lanes lit one
# by one, the count-in, the opening, the drops, the final drop, the finale's
# impact; stills, a burst made into a GIF and a screen recording), the
# results, a pause, Home after the run, the Player Hub (challenges,
# achievements, leaderboards), the settings and the tap test, and a level
# steered with real drags. UI dumps and the log go to screens/debug/. Fails if
# the app crashed.
#
#   bash tools/game_screenshots.sh APK
#
# Run by .github/workflows/game-check.yml inside android-emulator-runner.
set -u
APK="$1"
# Every adb call gives up after a minute: an emulator that has gone must
# fail the run in seconds, not hang it for an hour. (The streamed log below
# calls adb directly.)
ADB=$(command -v adb)
adb() { timeout 60 "$ADB" "$@"; }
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

# The app logs "ready: <level>" when a level has loaded and "finished:
# <level>" when its results come up (tag Hopsody). The board is one canvas a UI dump
# cannot see into, so these lines are how the script knows where it is.
logcount() {
  adb logcat -d -s Hopsody:V 2>/dev/null | grep -c "$1"
}

# Waits up to SECONDS for more lines matching PATTERN than BEFORE.
wait_log() {
  local i
  for i in $(seq 1 "$3"); do
    [ "$(logcount "$1")" -gt "$2" ] && return 0
    sleep 1
  done
  return 1
}

# The emulator still there? If not: what the host and the phone said last,
# then fail. An emulator killed for memory says nothing itself; the kernel does.
alive() {
  [ "$(timeout 10 "$ADB" get-state 2>/dev/null)" = "device" ] && return 0
  echo "::error::The emulator went away during: $1"
  echo "--- host memory"; free -m || true
  echo "--- kernel"; sudo dmesg 2>/dev/null | grep -iE "out of memory|killed process|oom" | tail -20 || true
  echo "--- emulator processes"; pgrep -fa "qemu|emulator" | cut -c1-200 || true
  echo "--- the phone's last log"; tail -150 "$DBG/logcat-live.txt" 2>/dev/null || true
  exit 1
}

start() {
  clear_dialogs
  adb shell am force-stop $PKG
  sleep 1
  adb shell am start -W -n $PKG/$ACT "$@" >/dev/null
}

echo "== install"
adb install -r -g "$APK" || { echo "::error::install failed"; exit 1; }
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
# An overloaded CI emulator's launcher stops responding now and then, and its
# dialog covers the screenshots. Hidden; a crash of ours is still caught from
# the log, below.
adb shell settings put global hide_error_dialogs 1
adb logcat -c
# The phone's log, streamed as it happens: kept even if the emulator dies.
"$ADB" logcat -v threadtime > "$DBG/logcat-live.txt" 2>/dev/null &
WATCHERS=$!
# The host's memory every 15 s, for the same reason.
( while sleep 15; do echo "$(date +%T) $(free -m | awk '/Mem:/ {print "used " $3 " MB, free " $4 " MB, available " $7 " MB"}')"; done ) > "$DBG/host-memory.txt" 2>&1 &
WATCHERS="$WATCHERS $!"
# Both run until the script ends. Never a bare `wait` below: it would wait
# for them too, for ever (it held a run for an hour once).
trap 'kill $WATCHERS 2>/dev/null' EXIT

echo "== home, a first-time player"
start
sleep 10
shot 01-home
adb shell input swipe 540 1900 540 900 500
sleep 2
shot 02-home-scrolled

echo "== levels"
alive "levels"
tap "Levels" || echo "::warning::no Levels tab"
sleep 3
shot 03-levels
adb shell dumpsys meminfo $PKG | grep -E "TOTAL|Graphics|GL mtrack|Native Heap" | head -6 || true
alive "the Levels screen"
adb shell input swipe 540 1900 540 600 500
sleep 2
shot 04-levels-scrolled
alive "scrolling the Levels screen"

echo "== level 01's own screen"
alive "level 01's own screen"
start --es screen level --ei level 1
sleep 6
shot 05-level

echo "== level 01, Normal, played by autoplay, start to finish"
alive "level 01, Normal, played by autoplay, start to finish"
READY=$(logcount "ready:")
DONE=$(logcount "finished:")
start --es screen play --ei level 1 --es diff normal --ez autoplay true
T0=$(date +%s)
shot 06-preparing fast
wait_log "ready:" "$READY" 90 || echo "::warning::Level 01 did not load in 90 s"
T1=$(date +%s)
echo "Level 01 ready after $(( T1 - T0 )) s"
# From ready: about 2.4 s of lanes lighting one by one, the count on the
# beat, then the music; the first note at 3.9 s of the song.
at() { local w=$(( $1 - ($(date +%s) - T1) )); [ $w -gt 0 ] && sleep $w; }
at 1;   shot 07-reveal fast
at 3;   shot 08-count-in fast
at 12;  shot 09-opening fast
at 28;  shot 10-build fast
adb shell screenrecord --time-limit 30 --bit-rate 8000000 /sdcard/play.mp4 &
REC=$!
at 40;  shot 11-groove fast
at 48;  burst 12-groove-burst
wait $REC 2>/dev/null
adb pull /sdcard/play.mp4 "$OUT/13-play.mp4" >/dev/null 2>&1 || echo "no recording"
at 72;  shot 14-groove-late fast
at 88;  shot 15-breather fast
at 110; shot 16-drop-b fast
at 150; shot 17-final-drop fast
at 168; shot 18-finale fast
at 175; shot 19-impact fast
wait_log "finished:" "$DONE" 90 || echo "::warning::Level 01 did not finish"
sleep 5
shot 20-results
adb shell input swipe 540 1900 540 600 500
sleep 2
shot 21-results-scrolled

echo "== a pause"
alive "a pause"
READY=$(logcount "ready:")
start --es screen play --ei level 1 --es diff hard --ez autoplay true --ef pauseAt 42000
wait_log "ready:" "$READY" 90 || echo "::warning::Level 01 (Hard) did not load"
sleep 50
shot 22-pause

echo "== a lost run: the lose screen, then Try again (a rewarded test ad, or free if none loads)"
alive "a lost run"
READY=$(logcount "ready:")
LOST=$(logcount "lost:")
start --es screen play --ei level 1 --es diff normal --ez autoplay true --ef loseAt 30000
wait_log "ready:" "$READY" 90 || echo "::warning::Level 01 (lose) did not load"
wait_log "lost:" "$LOST" 90 || echo "::warning::the run was not lost"
sleep 3
shot 22b-lose
TAKEN=$(logcount "taken up:")
tap "Try again" || echo "::warning::no Try again on the lose screen"
sleep 7
shot 22c-try-again
# A test ad grants its reward in a few seconds: then Back (or its close
# button, top right) shuts it and the run is taken up again.
if [ "$(logcount "taken up:")" -le "$TAKEN" ]; then
  sleep 8
  adb shell input keyevent 4
  sleep 2
  [ "$(logcount "taken up:")" -le "$TAKEN" ] && adb shell input tap 1019 191
fi
if wait_log "taken up:" "$TAKEN" 20; then
  sleep 1; shot 22d-taken-up fast
  sleep 5; shot 22e-playing-again fast
else
  echo "::warning::the run was not taken up again"; shot 22d-not-taken-up
fi

echo "== home after the run"
alive "home after the run"
start
sleep 8
shot 23-home-after

echo "== level 02, Normal, played by autoplay: its first minute"
alive "level 02, Normal, played by autoplay"
READY=$(logcount "ready:")
start --es screen play --ei level 2 --es diff normal --ez autoplay true
wait_log "ready:" "$READY" 90 || echo "::warning::Level 02 did not load in 90 s"
T1=$(date +%s)
# Void, 104 BPM: the first note at 7.3 s, the kick in at 21 s.
at 12; shot 23b-void-opening fast
at 30; shot 23c-void-groove fast
at 62; shot 23d-void-groove-late fast

echo "== player hub"
alive "player hub"
start --es screen hub
sleep 5
shot 24-hub-challenges
tap "Achievements" && sleep 2 && shot 25-hub-achievements
adb shell input swipe 540 1900 540 700 500
sleep 2
shot 26-hub-achievements-scrolled
start --es screen hub
sleep 5
tap "Leaderboards" && sleep 2 && shot 27-hub-leaderboards

echo "== settings and the tap test"
alive "settings and the tap test"
start --es screen settings
sleep 5
shot 28-settings
# The tap test is below the first screenful.
adb shell input swipe 540 1900 540 700 400
sleep 2
tap "Measure with a tap test" && sleep 2 && shot 29-tap-test

echo "== level 01, Easy, steered with a finger"
alive "level 01, Easy, steered with a finger"
READY=$(logcount "ready:")
start --es screen play --ei level 1 --es diff easy
wait_log "ready:" "$READY" 90 || echo "::warning::Level 01 (Easy) did not load"
sleep 6
# Drag across the screen and back, about a beat each way (126 BPM): the orb follows.
SWIPES=""
for i in $(seq 1 12); do
  if [ $((i % 2)) = 0 ]; then adb shell input swipe 820 1800 260 1800 460 & else adb shell input swipe 260 1800 820 1800 460 & fi
  SWIPES="$SWIPES $!"
  sleep 0.5
done
wait $SWIPES
shot 30-steered fast
# Back pauses a run; Quit leaves it (a second Back would too).
adb shell input keyevent 4
sleep 2
shot 31-paused-by-back
tap "Quit level" || echo "::warning::no Quit on screen"
sleep 3
shot 32-after-quit

echo "== log"
alive "log"
adb logcat -d > "$DBG/logcat.txt"
adb logcat -d -s Hopsody:V > "$DBG/app-log.txt" 2>/dev/null
echo "What the app said (loading times, results):"
cat "$DBG/app-log.txt"
grep -E "AndroidRuntime|FATAL|com.media.app|ExoPlayer|MediaCodec" "$DBG/logcat.txt" | tail -200 > "$DBG/logcat-app.txt" || true
if grep -q "FATAL EXCEPTION" "$DBG/logcat.txt"; then
  echo "::error::The app crashed"
  grep -A40 "FATAL EXCEPTION" "$DBG/logcat.txt" | head -120
  exit 1
fi
echo "no crash"
