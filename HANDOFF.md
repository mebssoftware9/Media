# Hopsody — Handoff

Hopsody (Via until 7.1) was a media player until 7.0, then a rhythm game over the phone's own
music. It is now a music campaign: original levels with authored charts,
Level 01 "Deep Impact" and Level 02 "Void" bundled. README.md describes the game and maps the
code. The design source is the "Immersive Rhythm Game" blueprint.

## Shape of the app

One activity (`MainActivity.kt`), the blueprint's flow switched by one state
value: Home / Levels / Hub / Settings (tabs), a level's screen, Play,
Results, Tap test. No navigation library, no database, no network yet.

```
assets/levels/level-0N ─> Levels ─> LevelData (manifest, charts, bands)
                                       └─> Chart ─> Run (judging, score)
GameAudio (ExoPlayer + clock) ─> PlayScreen ─> Board + Arena (drawing) ─> Results
Progress (SharedPreferences "via_campaign"): records, XP, streak, challenges,
achievements, settings.  Campaign.kt: the rules.
```

## Things to know

- **Making a level.** `LevelMaker` (worlds-preview tests) charts a track:
  `LEVEL_WAV` (mono WAV of the master), `LEVEL_MP3`, `LEVEL_OUT`, and
  `LEVEL_PLAN` ("opening:0-9,build:10-16,..." in bars) for an authored
  section plan. Level 01's: `opening:0-9,build:10-16,groove:17-40,
  breather:41-48,groove:49-64,breather:65-72,advanced:73-80,finale:81-89`.
  `TRACK_WAV` runs `TrackReport` for a look at a song first.
  Level 01 is the default; any other level names itself and says how its
  song is made (`LevelMaker.Meta`). Level 02's, from the stripped MP3 and a
  mono WAV decoded from it: `LEVEL_NUMBER=2 LEVEL_TITLE=Void
  LEVEL_SONG="Obsidian Impact" LEVEL_ARTIST=unearthlychurchchoirs8420
  LEVEL_WORLD=void LEVEL_AUDIO=obsidian-impact.mp3 LEVEL_GRID=track
  LEVEL_HIT=click LEVEL_BPM=104.5 LEVEL_DOWNBEAT=3 LEVEL_PLAN="opening:0-3,
  build:4-7,groove:8-39,breather:40-47,groove:48-63,advanced:64-79,
  finale:80-88"`. Both levels rebuild byte for byte.
  Re-run `Level01Test`/`Level02Test` after any change to a chart.
- **Next levels (Supabase delivery).** The manifest already carries sizes
  and sha256 for every file. `Levels.kt` is where downloaded levels plug
  in: fetch into local storage, verify, then read with the same
  `LevelData` parsers. Needs a Supabase project URL and anon key.
- **Timing.** Song time comes from `GameAudio`: the frame clock between
  player readings, pulled 10% a frame towards ExoPlayer's position, never
  backwards. Touches are judged at their own event time
  (`PointerInputChange.uptimeMillis`), minus the player's offset.
- **Register limit.** A method over 255 Dalvik registers fails to verify at
  launch (it happened in 4.5). `tools/dex_registers.py` checks every build;
  keep composables small.
- **Pure Kotlin stays pure.** `Chart.kt`, `Run.kt`, `LevelData.kt` and
  `Campaign.kt` are compiled by `worlds-preview` on the plain JVM: no
  Android imports in them.
- **Debug launches.** A debug build takes `--es screen home|levels|level|
  hub|settings|calibrate|play`, `--ei level 1`, `--es diff easy|normal|hard`,
  `--ez autoplay true` and `--ef pauseAt <ms>`. The Game check's emulator
  script walks every stage with them; release builds ignore them.
- **The app's log** (tag `Hopsody`): `ready:` when a level has loaded and
  `finished:` with its score. The emulator script waits on those lines;
  `adb logcat -s Hopsody` shows them.
- **The bars stay during play.** Hiding them made Android 14 lay its
  one-time "Viewing full screen" panel over the board in the first level
  (and it ate Back). The board lays out again whenever the insets change.
- **Screens on the JVM.** `ScreenShots` (app unit tests, Robolectric native
  graphics) renders every screen from the real composables and a real run
  of the bundled chart: `-Pvia.shots=1`. The Game check keeps them.

## Releasing

Release workflow (Actions > Release > Run workflow, or a `v*` tag): signed
APKs and AAB from the upload key in the repository secrets, kept 90 days on
the run page. It uploads nothing to Play by itself.
