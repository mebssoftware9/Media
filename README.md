# Hopsody

**Hop to the beat through living worlds.**

Hopsody (formerly Via) is a rhythm game built level by level. An orb hops
down a path of neon tiles, and every tile comes down on a note of the
song: land on each one, ride the long ones. Each level is an original track
with its own hand-authored charts and its own painted world. Levels 01,
**Deep Impact**, and 02, **Void**, ship inside the game and play offline
from the first launch; the next levels arrive as downloads.

---

## How it plays

- **The hop.** The orb lands on a tile on every note, by itself: every
  landing is on the music. The player steers it across, four columns wide,
  with a finger dragged anywhere on the screen. Two notes at once are two
  tiles side by side: either counts. A long note is a slab the orb rides
  to its end; slipping off it ends the ride.
- **Judging** by how near the tile's middle the orb comes down: Perfect
  within 0.17 of a tile (1,000 points), Great 0.30 (700), Good 0.50 (400),
  off the tile a Miss: the tile cracks and sinks and the orb dives under
  the path, back up for the next one. Easy gives a fifth more room.
  Landings make no sound of their own: the song is the sound.
- **Life.** The heart under the score drains on every miss (more on harder
  difficulties) and fills a little on every landing. Empty, the orb falls
  and the run is lost. The lose screen shows the song as a timeline: drag
  the handle to where to take the run up again, tap **Try again**, watch a
  rewarded ad, and the run goes on from there with the score it had, after
  a 3-2-1 count on the beat. With no ad to show it is free; Restart and
  Quit always are. No in-app purchases.
- **Power-ups** build up while playing (`Run.kt`): every landing charges
  the power meter under the combo (a Perfect most, Easy a third faster).
  Full, it gives a **Shield** (up to two held, a bubble round the orb):
  a shield takes a miss, the life and the combo as they were. With both
  held, a full meter starts **Fever**: points doubled for eight seconds.
  A rewarded video by Play can start the next run with both shields.
- **Orbs.** Eight orbs to hop with (Midnight, Saturn, Frost, Magma,
  Galaxy, Disco, Pulse, Golden Record), drawn in code (`OrbArt.kt`) and
  bought with coins earned in play: finishing songs (more on harder charts),
  stars, a clean run, the day's challenges and achievements. Every player
  starts with 100 (and 25 a star earned before coins came). The Orbs tab
  (and the coin chip in the top bar) opens the collection; the last three also want a player
  level. Nothing costs real money.
- **Ads.** Four rewarded videos, each one the player asks for: Try again
  on the lose screen, "Start with 2 shields" by Play, "2× coins" on a
  results screen, and "+40 free coins" in the orb shop (5 a day). An interstitial at the game's breaks: leaving
  a results screen (Replay, Next, Levels) and Restart or Quit on the lose
  screen; never during play, not before the second break, not in the first
  minute, 90 s or more after any full-screen ad (`Breaks` in Campaign.kt,
  `Ads.atBreak`). The consent form is asked again if the first launch was
  offline.
- **Updates.** Google Play's in-app updates (`Updates.kt`): a new release
  downloads in the background and the menus offer a restart; one given
  in-app update priority 4 or 5 in Play installs at once.
- **The path** comes from the level's chart (`Hop.kt`): one tile per
  moment, none closer than 110 ms, a slab ending in time to leave it, and no
  jump across more columns than a thumb can make in the time it has (5, 7
  and 9 columns a second on Easy, Normal and Hard).
- **Combo.** Milestones at 10, 25, 50, 100, 200, 500 and 1,000 each raise
  the multiplier (up to x2), and the world answers: beams, the orb's heart.
- **Stars** from accuracy: 95% three, 85% two, 70% one. The HUD's star bar
  fills with the run as it goes.
- **The worlds** are painted (`tools/make_worlds.py`, at 1440 wide for QHD
  screens): a night sky with a nebula, stars of every size and colour and
  its moon; the world's centrepiece on the horizon (Deep Impact's giant
  record, its rim the song's levels; Void's portal); a city of towers with
  lit floors and rooftop beacons, broken ruins or crystal peaks; a sea of
  cumulus banks, bigger as they come nearer, their crests catching the
  horizon's glow and light falling down the middle; floating islands of faceted rock with moss,
  hanging roots, crystals and trees in full leaf. The tiles are glass:
  a bevelled pane, a gloss streak, a blooming neon edge, a cut-gem
  diamond. **Deep Impact is open space, flown through** (`Space.kt`, no
  textures, all drawn): the record lies nearly edge-on at the end of the
  path like a galaxy, its heart the light the planets are lit by, nearer
  as the song goes on;
  stars all round stream past at the path's speed, drawing out into warp
  streaks in the drops; nebula clouds drift by; planets come up out of the
  dark and go by, lit from the record (a ringed giant in the opening, an
  ice moon in the first groove, a rose planet over the breather, a second
  giant for the finale); a ring of light round the path at each phrase,
  flown through on the downbeat; a comet as each drop comes in. They move with the
  music: islands bob on the beat, beams strike on the bars, stars glint,
  music notes float up, light streams past. The level opens dark and close,
  the world draws back, the orb bounces on its platform through the count
  (3 2 1 GO on the song's beat), and the last tile sets off the impact.

## The campaign

| Level | Name | Unlock |
| --- | --- | --- |
| 01 | Deep Impact | In the game, offline |
| 02 | Void | In the game; complete Level 01 |
| 03 | Overload | 2 stars in Level 02 |
| 04 | Frostline | Complete Level 03 |
| 05 | Aftershock | 3 stars in any level |
| 06 | Mirage | Complete Level 05 |
| 07 | Reactor | 2 stars in Level 06 |
| 08 | Eclipse | Complete Level 07 |
| 09 | Riptide | Complete Level 08 |
| 10 | Skyline | 2 stars in Level 09 |
| 11 | Redline | Complete Level 10 |

Each difficulty is its own chart with its own best. Daily challenges (three
a day from: 90% accuracy, a 100 combo, no misses, 50 Perfects, a Hard
clear), achievements (First Impact, Rhythm Starter, Precision, Unbroken,
Combo Hunter, Perfectionist, Music Explorer), player level and XP, and a
daily streak that forgives one missed day a week.

Levels after 02 come from the game's Supabase project (`Online.kt`): the
catalogue of published levels, then a level's files on request, each
checked against its manifest's sha256 before the level can be played.
`supabase/README.md` is how a level goes online.

## Level 01: Deep Impact

"Hypnotic Dark Beat" by secretsafe_cc, 126.07 BPM, 2:52. Charted by
`LevelMaker` (a JVM tool in `worlds-preview`) from the master itself: a
beat grid pulled to the kicks (11.8 ms mean), an authored section plan
(opening, build, three drops, two breathers, the final drop, the finale)
and patterns per difficulty made for two thumbs, every note on the attack
it sits on.

| | Notes | Holds | Doubles |
| --- | --- | --- | --- |
| Easy | 159 | 11 | 12 |
| Normal | 376 | 17 | 18 |
| Hard | 595 | 21 | 21 |

The files follow the blueprint: `levels/level-01/level.json` (manifest with
each file's size and sha256, sections, beats), `chart-easy|normal|hard.json`,
`bands.bin` (the song's three bands at 50 Hz, for the arena) and
`deep-impact.mp3`.

## Level 02: Void

"Obsidian Impact" by unearthlychurchchoirs8420, 104.47 BPM, 3:29, D minor,
in Void's purple world; it opens when Level 01 is finished. A generated
master joined from several takes: its beat wanders up to 110 ms from any
one tempo and jumps at a seam near 3:03, so `LevelMaker` follows it beat by
beat (563-596 ms apart) instead of fitting one grid. Its low end swells in
over 120 ms after each beat, so notes sit on the sharp click on the beat
(mids and highs), not on the bass. Opening, build, a long groove, a
breather, a second groove, 37 seconds of the loudest part as the advanced
section, and the heavy finale; the last note is the song's last hit, at
3:24.8. About as many notes a second as Level 01 at a slower tempo, so more
of them fall between the beats.

| | Notes | Holds | Doubles |
| --- | --- | --- | --- |
| Easy | 202 | 5 | 14 |
| Normal | 446 | 12 | 27 |
| Hard | 667 | 10 | 23 |

Its files are `levels/level-02/`, the same set, with `obsidian-impact.mp3`
(4.9 MB, the song as delivered, cover art taken out). The two levels put
about 9 MB of music in the app; everything after them is meant to arrive as
downloads (Supabase).

## Sound

The game's own sounds are made for Hopsody by `tools/make_sounds.py` (numpy and
ffmpeg, no samples): a hit for each judgement, a miss, a hold's end, the
count-in on the song's beat, combo milestones, the finale's impact and a full
combo, the results' count-up, stars, record and level up, button taps and the
Play rush. They are 17 small OGGs at 48 kHz in `res/raw` (about 330 KB), built
on A and E with no third so they sit over Level 01 (A minor) and Level 02
(D minor, where A and E are its fifth and ninth). `Sfx.kt` plays
them through a SoundPool, each at its own level.

In a run the song plays at 70%: the tracks are mastered to full scale, and the
hits and the finale need room on top. It steps back under the finale's impact.

The menus play the song of the level played last (Level 01 to begin with),
looping from its first groove (`MenuMusic.kt`), and a level's own screen plays
that level. They stay quiet when the player already has music on in another
app. Settings > Sound sets the music and effects volumes and the hit sounds.

```bash
python3 tools/make_sounds.py          # rewrites app/src/main/res/raw/sfx_*.ogg
```

## Timing

Bluetooth headphones play everything a little late. Settings > Audio timing
sets an offset; the tap test measures it by ear.

---

## Code

Kotlin, Jetpack Compose, Media3 ExoPlayer. Single activity, minSdk 24,
target 36. Application id `app.devbangs.media`, namespace `com.media.app`.

| File | What it does |
| --- | --- |
| `Campaign.kt` | Levels, worlds, unlocks, stars, challenges, achievements, XP |
| `LevelData.kt` | Reads a level's manifest, charts and bands |
| `Levels.kt` | Finds a level's files: the app's assets, or a download |
| `Online.kt` | The online catalogue and checked downloads |
| `Chart.kt`, `Run.kt` | Notes; judging, score, combo, milestones |
| `Hop.kt` | The path a chart makes, the orb's landings and its flight |
| `GameAudio.kt` | ExoPlayer and the clock notes are judged against |
| `Sfx.kt`, `MenuMusic.kt` | The game's sounds; the last level's song under the menus |
| `WorldArt.kt`, `Arena.kt` | The worlds' painted layers and postcards; glow sprites and the song's signal |
| `Space.kt` | A world built in 3D round the path (Deep Impact): stars, nebulae, planets, phrase rings, comets |
| `PlayBoard.kt`, `PlayScreen.kt` | The world, the path and the orb; the run from preparing to results, drag steering, HUD and pause |
| `HomeScreen.kt`, `LevelsScreen.kt`, `ResultsScreen.kt`, `HubScreen.kt`, `SettingsScreen.kt` | The other screens, and the tap test |
| `Progress.kt` | Records, stars, XP, coins, orbs, streak, challenges, achievements, settings (on the phone) |
| `OrbArt.kt`, `OrbsScreen.kt` | The eight orbs, drawn in code; the collection |
| `Ads.kt`, `Updates.kt` | Consent, the rewarded and interstitial ads; Play's in-app updates |
| `GameTheme.kt`, `Ui.kt` | Colours, type, and the parts every screen is made of |

`Chart.kt`, `Run.kt`, `Hop.kt`, `LevelData.kt` and `Campaign.kt` are plain
Kotlin: `worlds-preview` compiles them on the JVM. `BundledLevelTest` reads
each bundled level exactly as the game does and checks its files, timing
and pacing; `HopTest` checks every path follows its music and plays it
perfectly, a little off and standing still; `CampaignTest` checks the rules.

The worlds are painted with `python3 tools/make_worlds.py [world]` (numpy
and Pillow; colour, noise and light are in `tools/worldkit.py`, the islands
in `tools/worldkit_islands.py`) into `app/src/main/assets/worlds/<id>/`,
previews in `art/worlds/`. All eleven take about three minutes on four cores.

```bash
./gradlew :worlds-preview:test
./gradlew :app:testDebugUnitTest -Pvia.shots=1   # every screen, as PNGs in app/build/shots
```

The Play listing (`store/`) is drawn by the game too: `StoreAssets` renders
the screenshots (1080 x 1920), the feature graphic and the preview video's
frames with the real Board, HUD and menus, and
`tools/make_store_assets.py` (ffmpeg, Pillow) adds each level's song and
writes `store/screenshots/`, `store/feature_graphic.png` and
`store/video/` (9:16 and 16:9). The icon is `tools/make_icon.py`.
The listing's words are in `store/listing/en-US/` (title, short and full
description, release notes by version code).

```bash
./gradlew :app:testDebugUnitTest -Pvia.store=1 --tests '*StoreAssets*'
python3 tools/make_store_assets.py
```

## Builds

Everything builds in GitHub Actions:

- **Release check** (every push): release (R8) and debug compile, and the
  DEX register check.
- **Game check** (pushes to `claude/**`): the JVM tests; every screen
  rendered with Robolectric; and the game on an Android emulator, Level 01
  played start to finish by the debug autoplay and steered by real drags,
  kept as screenshots, a GIF and a recording.
- **Supabase check** (pushes touching `supabase/`, by hand, daily): the
  online project answers, refuses writes, and every published level's files
  are there and match.
- **Release** (by hand, a `v*` tag, or `feature/via-free-no-ads`): signed
  APKs and the Play bundle, kept on the run page. It fails if Play Billing
  is in the app. Releases carry the app's AdMob IDs (`app/build.gradle.kts`:
  app, rewarded and interstitial units); debug builds Google's test IDs.

The web prototype the game started from is in `prototypes/via-play`.
