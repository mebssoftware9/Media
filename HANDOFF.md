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
  Levels 05 to 08 are all `LEVEL_ARTIST=Hopsody LEVEL_GRID=track
  LEVEL_HIT=click` (each beat followed, notes on the click), into
  `online-levels/level-0N`:
  Level 05: `LEVEL_NUMBER=5 LEVEL_TITLE=Aftershock LEVEL_SONG="Impact
  Groove" LEVEL_WORLD=aftershock LEVEL_AUDIO=impact-groove.mp3
  LEVEL_PLAN="opening:0-7,build:8-12,groove:13-27,build:28-31,groove:32-44,
  breather:45-47,groove:48-61,breather:62-65,groove:66-68,build:69-70,
  advanced:71-77,breather:78-79,advanced:80-83,breather:84-85,finale:86-96"`.
  Level 06 (96 BPM, a beatless intro before 7.6 s): `LEVEL_NUMBER=6
  LEVEL_TITLE=Mirage LEVEL_SONG="Bounce & Desire" LEVEL_WORLD=mirage
  LEVEL_AUDIO=bounce-and-desire.mp3 LEVEL_BPM=96 LEVEL_PLAN="opening:0-7,
  groove:8-18,breather:19-19,groove:20-26,breather:27-29,build:30-31,
  advanced:32-38,breather:39-39,groove:40-47,advanced:48-51,finale:52-55"`.
  Level 07 (144 BPM; its 3-3-2 bass reads as 96, so the tempo is given):
  `LEVEL_NUMBER=7 LEVEL_TITLE=Reactor LEVEL_SONG="Controlled Impact"
  LEVEL_WORLD=reactor LEVEL_AUDIO=controlled-impact.mp3 LEVEL_BPM=144
  LEVEL_PLAN="opening:0-6,build:7-14,groove:15-29,build:30-34,advanced:35-39,
  breather:40-44,groove:45-48,breather:49-51,groove:52-63,breather:64-66,
  build:67-71,advanced:72-79,groove:80-85,advanced:86-95,breather:96-98,
  finale:99-104"`.
  Level 08 (the song's second take, 155.5 BPM drifting up a little):
  `LEVEL_NUMBER=8 LEVEL_TITLE=Eclipse LEVEL_SONG="Controlled Impact"
  LEVEL_WORLD=eclipse LEVEL_AUDIO=controlled-impact-2.mp3 LEVEL_BPM=155.5
  LEVEL_PLAN="opening:0-6,build:7-13,groove:14-31,breather:32-34,
  groove:35-47,build:48-52,advanced:53-63,breather:64-71,groove:72-78,
  advanced:79-87,breather:88-89,advanced:90-95,groove:96-101,
  finale:102-104"`.
  Level 09 (Riptide, the song "Tidal Sway", 97 BPM dembow: its 3-3-2 low
  end reads as 129, so the tempo is given; tags stripped with
  `ffmpeg -map 0:a -map_metadata -1 -c:a copy`): `LEVEL_NUMBER=9
  LEVEL_TITLE=Riptide LEVEL_SONG="Tidal Sway" LEVEL_WORLD=riptide
  LEVEL_AUDIO=tidal-sway.mp3 LEVEL_BPM=97 LEVEL_PLAN="opening:0-2,build:3-6,
  groove:7-21,breather:22-23,groove:24-31,advanced:32-39,breather:40-43,
  build:44-49,advanced:50-61,groove:62-65,finale:66-70"`. Its world is new
  in 8.6.0 (`World.RIPTIDE`, make_worlds.py "riptide", `Board.drawTide`), so
  its publish.json asks for client 48.
  Level 10 (Skyline, the song "Chrome Bounce", slap house at 125.8 BPM, a
  short song of 1:30): `LEVEL_NUMBER=10 LEVEL_TITLE=Skyline LEVEL_SONG="Chrome
  Bounce" LEVEL_WORLD=skyline LEVEL_AUDIO=chrome-bounce.mp3 LEVEL_BPM=125.7
  LEVEL_PLAN="opening:0-3,build:4-7,groove:8-15,advanced:16-22,
  breather:23-27,build:28-31,advanced:32-39,finale:40-44"`, unlock
  `stars:9:2`.
  Level 11 (Redline, the song "Nitro Rush", Brazilian phonk at 130.5 BPM):
  the music is done at 171 s and a bass-only outro of 808 booms plays to
  188 s, so `LEVEL_LAST_BAR=93` puts the final hit on the boom at 173 s (the
  run ends two seconds after it, the song fading). `LEVEL_NUMBER=11
  LEVEL_TITLE=Redline LEVEL_SONG="Nitro Rush" LEVEL_WORLD=redline
  LEVEL_AUDIO=nitro-rush.mp3 LEVEL_BPM=130.5 LEVEL_LAST_BAR=93
  LEVEL_PLAN="opening:0-4,build:5-9,groove:10-22,build:23-25,groove:26-33,
  advanced:34-40,groove:41-49,breather:50-53,groove:54-57,advanced:58-67,
  groove:68-71,advanced:72-79,breather:80-81,advanced:82-89,finale:90-92"`,
  unlock `complete:10`. Both worlds are new in 8.7.0 (`World.SKYLINE`,
  `World.REDLINE`; `Board.drawChromeSun`, `Board.drawTach`), so their
  publish.json asks for client 49. On a floor of the world's own colour the
  tiles are cool and light (Skyline's blues and pink on gold, Redline's
  white, violet, amber and cyan on red): a tile the floor's colour is lost.
  Over ~135 BPM the orb crosses only one column an eighth, so Hard walks
  the columns there (`walkLanes`): the beats sweep across and each eighth
  steps towards the next. Slower songs keep the thumbs' kick lanes.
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
  one rewarded ad kept loaded. A failed consent update (offline at launch)
  is retried every 20 s, 40 s, ... up to 8 times while the app is open.
  No ad to show (offline, no fill, no consent yet): Try again is free after
  up to 5 s. The same rewarded unit serves the two coin videos (they show
  only when one is loaded, `Ads.offerable`): "Watch video: 2× coins" on
  Results (`Progress.addCoins`, the run's coins again) and "+40 free coins"
  in the orb shop (`Coins.PER_AD`, `Coins.ADS_PER_DAY` = 5 a day,
  `Progress.coinVideoWatched`). Separate AdMob units for them would only
  split the reporting. Settings > About shows Privacy
  choices when the consent form wants a way back. The IDs are in
  `app/build.gradle.kts`: the app's own (`ADMOB_APP`, `ADMOB_REWARDED`, the
  Try again unit) for a release, Google's test IDs for a debug build, which
  must never show live ads. `-PADMOB_APP_ID` / `-PADMOB_REWARDED_ID` /
  `-PADMOB_INTERSTITIAL_ID` (or the environment) override them. No Play
  Billing, ever: the Release workflow fails if it appears.
- **Interstitials.** `ADMOB_INTERSTITIAL` (ca-app-pub-9121922395304175/6500139673),
  shown only by `Ads.atBreak` at the game's breaks: leaving a results
  screen (Replay, Next, Levels) and the lose screen's Restart and Quit.
  `Breaks.due` decides: the second break or later, 90 s after any
  full-screen ad (rewarded too), 60 s after launch. Never waited for: none
  loaded, the game goes on. Off under a debug launch (the emulator
  workflow) and under Robolectric.
- **Power-ups.** In `Run` (plain Kotlin, PowerTest): `charge` filled by
  landings (`Run.chargeFor`: 30 Perfects, 45 Greats, 80 Goods; Easy x1.35),
  full gives a shield (`shields`, `MAX_SHIELDS` = 2) or, both held, fever
  (`FEVER_MS`, points x2, the meter resting). A shield takes a miss in
  `judge`: still counted a Miss (stars and full combo honest), but no life
  lost and the combo kept; `HitEvent.saved` and `Run.onPower` tell the
  board (`Board.powered`: banners, the bubble, the burst; cues SHIELD,
  FEVER, SAVED). Take-up restores meter, shields and fever from the mark.
  `Progress.shieldBoost` (rewarded "Start with 2 shields", `ShieldStart`
  by Play on Home and a level's screen) is spent by the next run.
- **Orbs and coins.** `OrbSkin` and `Coins` (Campaign.kt, plain Kotlin,
  tested in CampaignTest); `Progress.orb/owns/buy/select` and the `coins`
  pref (seeded once, `coinsGiven`, with `Coins.welcome`). `OrbArt.draw` is
  the one drawing of every orb, used by the board, Home's path and the
  collection; a new orb is an `OrbSkin` entry and a branch there. Orbs are
  coins only: never real money (no Billing).
- **In-app updates.** `Updates.kt` (Play Core app-update 2.1.0): checked at
  launch, flexible by default (asked at most once a version per three days;
  the menus show "Update ready" once downloaded), immediate when the release
  is given in-app update priority 4 or 5 (Play Developer API, `inAppUpdatePriority`).
  Only Play installs get updates; elsewhere the check fails quietly.
- **Store listing.** `StoreAssets` (app tests, `-Pvia.store=1`) and
  `tools/make_store_assets.py`: screenshots, feature graphic, the preview
  video (9:16 and 16:9) from the game's own renders. The video must be
  uploaded to YouTube; Play takes its URL.
- **The worlds.** `tools/make_worlds.py` paints each world's four layers
  (sky, far, clouds, sides) for a 1080 x 2400 reference with the horizon at
  780, at 4/3 of it (1440 wide); `WorldArt` decodes them down to the size
  the screen draws them at, places them by the reference (`refScale`) and
  makes the menus' postcards.
  A world is also a `World` entry (Campaign.kt), a `HopLook` and a
  centrepiece on the horizon (`Board.drawCentrepiece`, PlayBoard.kt: the
  portal unless it has its own) and a name in `tools/pack_level.py`. Deep
  Impact has a record, Mirage dunes and a slatted sun, Reactor a core in
  turning rings, Eclipse a black sun whose corona is the song. The `Arena`
  class (Arena.kt) is the old lane game's and is not drawn any more; the
  board uses that file's `ArenaSignal`, `Glows` and `lerp`. A new world needs a game
  update before a level in it is published: give that level the new
  version's `minimum_client_version`.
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
