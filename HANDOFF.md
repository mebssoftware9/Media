# Via — Handoff

Via was a media player until 7.0. From 7.0 it is a rhythm game: every song on
the phone is a level, charted from Via's own sound analysis, played over the
song's Living World. README.md describes the game and maps the code.

## Shape of the app

One activity (`MainActivity.kt`), five screens switched by one state value:
Home, Play, Results, Options, Tap test. No navigation library, no database,
no network.

```
MediaStore songs  ─┐
Via Originals ─────┼─> Song ─> Levels (analysis, cached in files/shapes)
 (Synth.kt)        │            └─> ChartMaker ─> Chart ─> Run (judging)
                   └─> Covers ─> Look (picture, world, palette)
GameAudio (ExoPlayer + clock) ─> PlayScreen ─> Board (drawing) ─> Results
Progress (SharedPreferences "via_game"): settings, bests, XP, streak, daily
```

## Things to know

- **Timing.** Song time comes from `GameAudio`: the frame clock between
  player readings, pulled 10% a frame towards ExoPlayer's position, never
  backwards. Touches are judged at their own event time
  (`PointerInputChange.uptimeMillis`), minus the player's offset.
- **Register limit.** A method over 255 Dalvik registers fails to verify at
  launch (it happened in 4.5). `tools/dex_registers.py` checks every build;
  keep composables small. Largest today: 166.
- **Pure Kotlin stays pure.** `LivingWorld.kt`, `SoundShape.kt`,
  `BeatGrid.kt`, `Chart.kt`, `Run.kt`, `Synth.kt`, `TagReader.kt` and
  `ChapterReader.kt` are compiled by `worlds-preview` on the plain JVM: no
  Android imports in them.
- **Debug autoplay.** A debug build started with
  `--es play first-light --ez autoplay true` opens that Original and plays it
  by itself. The Game check workflow uses it; release builds ignore it.
- **The app's log** (tag `Via`): how long a song took to compose or to hear,
  `ready:` when a song has loaded and `finished:` with its score. The
  emulator script waits on those lines; `adb logcat -s Via` shows them.
- **The bars stay during play.** Hiding them made Android 14 lay its
  one-time "Viewing full screen" panel over the board in the first song
  (and it ate Back). The board lays out again whenever the insets change:
  they arrive a frame after the first draw.
- **Strings** are English, in the Kotlin for now. Translations can come back
  through `res/values-*/strings.xml`; `tools/check_translations.py` checks
  them once there are any.

## Releasing

Release workflow (Actions > Release > Run workflow, or a `v*` tag): signed
APKs and AAB from the upload key in the repository secrets, kept 90 days on
the run page. It uploads nothing to Play by itself.
