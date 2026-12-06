# Hopsody — Handoff

Hopsody (Via until 7.1) was a media player until 7.0, then a rhythm game over the phone's own
music. It is now a music campaign played as a hop (8.0): an orb lands on a tile
on every note and the player steers it across. Original levels with
authored charts, Level 01 "Deep Impact" and Level 02 "Void" bundled, later
levels downloaded from Supabase. README.md describes the game and maps the
code. The design source is the "Immersive Rhythm Game" blueprint.

## Shape of the app

One activity (`MainActivity.kt`), the blueprint's flow switched by one state
value: Home / Levels / Hub / Settings (tabs), a level's screen, Play,
Results, Tap test. No navigation library, no database. The network is
used for one thing: the online levels (`Online.kt`).

```
assets/levels/level-0N ─┐
filesDir/levels/level-NN (Online) ─> Levels ─> LevelData (manifest, charts, bands)
                                       └─> Chart ─> HopPath ─> Run (judging, score)
                                                      └─> Hopper (landings, the orb's flight)
GameAudio (ExoPlayer + clock) ─> PlayScreen ─> Board (WorldArt + path + orb) ─> Results
Progress (SharedPreferences "via_campaign"): records, XP, streak, challenges,
achievements, settings.  Campaign.kt: the rules.
```

## Things to know

- **The look.** `GameTheme.kt` holds the colours (`Ink`: `Glossy` is the
  PLAY button's blue to violet to magenta, `Edge` the neon border of every
  panel) and the type (`Type`: Exo 2 bold italic for titles, numbers and
  buttons; Inter for reading text). `Ui.kt` holds the parts: `Panel`
  (glass with a neon edge), `GlowButton`, `DifficultyPicker`, `Stars` (gold,
  or navy to earn), `Modifier.neonGlow`. The home's HOPSODY title is a
  picture painted by `tools/make_logo.py`; run it again to change it. The
  screens show song titles, never artists.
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
  Level 03's (90 BPM, so `LEVEL_BPM` steers the kick grid): `LEVEL_NUMBER=3
  LEVEL_TITLE=Overload LEVEL_SONG="Bounce Confident"
  LEVEL_ARTIST=unearthlychurchchoirs8420 LEVEL_WORLD=overload
  LEVEL_AUDIO=bounce-confident.mp3 LEVEL_BPM=90 LEVEL_PLAN="opening:0-7,
  build:8-11,groove:12-35,breather:36-38,groove:39-43,breather:44-45,
  advanced:46-51,finale:52-59"`, written to `online-levels/level-03`.
  Level 04's (a beat that speeds up from 477 to 474 ms through the song,
  and a kick whose sub swells in ~85 ms after its attack, so the beat is
  followed and notes go on the click): `LEVEL_NUMBER=4 LEVEL_TITLE=Frostline
  LEVEL_SONG="Punchy Four-on-the-Floor" LEVEL_ARTIST=secretsafe_cc
  LEVEL_WORLD=frostline LEVEL_AUDIO=punchy-four-on-the-floor.mp3
  LEVEL_BPM=126 LEVEL_GRID=track LEVEL_HIT=click LEVEL_PLAN="opening:0-8,
  groove:9-31,breather:32-32,groove:33-47,breather:48-48,groove:49-56,
  breather:57-63,build:64-66,advanced:67-80,groove:81-84,breather:85-87,
  finale:88-89"`, written to `online-levels/level-04`.
  Decode the WAV at the MP3's own rate (`ffmpeg -i x.mp3 -ac 1 -c:a
  pcm_s16le mono.wav`, no `-ar`): every level so far is 48 kHz. LEVEL_OUT
  should be an absolute path (Gradle runs the test in `worlds-preview/`), and
  pass `--rerun`: Gradle does not see the LEVEL_ variables change.
  Re-run `BundledLevelTest` and `HopTest` after any change to a chart.
- **Next levels (Supabase delivery).** Online levels live in
  `online-levels/level-NN/` with a `publish.json` (unlock, minimum app
  version, publish); the **Publish levels** workflow (`tools/publish_level.py`,
  secret `SUPABASE_SECRET_KEY`) uploads and catalogues them on push.
  `supabase/README.md` is the routine:
  `tools/pack_level.py` checks a level's folder and prints its catalogue
  row; the files go to the `game-assets` bucket. The app (`Online.kt`) reads
  the published rows with the publishable key (built in from the secrets
  `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY`; a build without them has no
  online levels), downloads into `filesDir/levels/level-NN.part`, checks
  every file's size and sha256, then renames the folder into place. A
  changed level.json (its sha256 in the row) shows as Update. A level needs
  a world the game has: a new world needs a game update first.
- **The hop.** `Hop.kt` (plain Kotlin): `HopPath.of(charts, diff)` makes the
  path from a level's beat grid: a tile on every beat its Hard chart has a
  note on (every difficulty lands on the audible beat), a lone quiet beat
  kept, every other beat where the music drops away, slabs from holds ridden
  for whole beats, and on Hard the chart's eighths. The difficulty's own
  chart only steers it (Easy one column at a time, Normal two, Hard as far
  as a thumb goes). `Hopper.step(now)` lands the tiles that are due (before
  `Run.update`), judged by distance from the tile's middle. `AutoSteer` is
  the debug autoplay. `HopTest` checks every heard beat is a landing.
- **Losing, and taking a run up again.** `Run` keeps a life (1 full): a
  missed tile drains `Run.drain(diff)` (Easy 0.12, Normal 0.16, Hard 0.2),
  landings refill it a little. At none the run is lost (`lostAtMs`), the orb
  falls (`Hopper.fall`), the song fades and the lose screen comes up
  (`LoseScreen.kt`): a timeline of the song with a handle snapped to the
  tiles a run can be taken up at (`Hopper.takeUpPoints`, first offered 5 s
  before the fall). Try again shows a rewarded ad, then `Run.rewind` brings
  back the score and combo the run had at that tile, `Hopper.resumeAt`
  carries the orb in, and the song starts four beats before the player has
  it again, with a 3-2-1-GO count (`Board.rewound`). Restart and Quit are
  free. The tiles land silently: the per-tile sounds fought the songs.
- **Ads.** `Ads.kt`: Google's consent form (UMP 4.0.0) at launch where the
  law asks for one, then the Mobile Ads SDK (play-services-ads 25.5.0) and
  one rewarded ad kept loaded. No ad to show (offline, no fill, no consent
  yet): Try again is free after up to 5 s. Settings > About shows Privacy
  choices when the consent form wants a way back. The IDs are in
  `app/build.gradle.kts`: the app's own (`ADMOB_APP`, `ADMOB_REWARDED`, the
  Try again unit) for a release, Google's test IDs for a debug build, which
  must never show live ads. `-PADMOB_APP_ID` / `-PADMOB_REWARDED_ID` (or the
  environment) override them. No Play Billing, ever: the Release workflow
  fails if it appears.
- **The worlds.** `tools/make_worlds.py` paints each world's four layers
  (sky, far, clouds, sides) on a 1080 x 2400 reference with the horizon at
  780; `WorldArt` loads them for the board and makes the menus' postcards.
- **Timing.** Song time comes from `GameAudio`: the frame clock between
  player readings, pulled 10% a frame towards ExoPlayer's position, never
  backwards. Touches are judged at their own event time
  (`PointerInputChange.uptimeMillis`), minus the player's offset. In the
  hop, landings happen at the tiles' own times; the offset shifts the clock.
- **Register limit.** A method over 255 Dalvik registers fails to verify at
  launch (it happened in 4.5). `tools/dex_registers.py` checks every build;
  keep composables small.
- **Pure Kotlin stays pure.** `Chart.kt`, `Run.kt`, `Hop.kt`, `LevelData.kt`
  and `Campaign.kt` are compiled by `worlds-preview` on the plain JVM: no
  Android imports in them.
- **Debug launches.** A debug build takes `--es screen home|levels|level|
  hub|settings|calibrate|play`, `--ei level 1`, `--es diff easy|normal|hard`,
  `--ez autoplay true`, `--ef pauseAt <ms>` and `--ef loseAt <ms>` (autoplay
  misses every tile from then until the run is lost). The Game check's emulator
  script walks every stage with them; release builds ignore them.
- **The app's log** (tag `Hopsody`): `ready:` when a level has loaded,
  `lost:` and `taken up:` for a lost run, `finished:` with its score. The emulator script waits on those lines;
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
