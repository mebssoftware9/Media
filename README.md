# Hopsody

**A music campaign. Every level is a world and a performance.**

Hopsody (formerly Via) is a rhythm game built level by level. Each level is an
original track with its own hand-authored charts and its own arena that
plays with the music and with you. Level 01, **Deep Impact**, ships inside
the game and plays offline from the first launch; the next levels arrive as
downloads.

---

## How it plays

- **Four lanes, four colours.** Lane 1 electric blue, 2 violet, 3 amber,
  4 cyan: the lane, its notes and its target on the line, always. Tap a
  note as it crosses the line, hit both notes of a double together, hold
  the long ones to the end. Lanes 1-2 are the left thumb, 3-4 the right.
- **Judging** (the blueprint's): Perfect within 40 ms (1,000 points),
  Great 80 (700), Good 120 (400), anything else a Miss. Easy gives a
  quarter more room. A tap that finds no note costs nothing. Holds are
  judged on the press and score while held; letting go early only stops
  their points.
- **Combo.** Milestones at 10, 25, 50, 100, 200, 500 and 1,000 each raise
  the multiplier (up to x2) and the stage: a burst at the targets, the
  line pulsing, the arena waking, its lights intensifying, then gold.
- **Stars** from accuracy: 95% three, 85% two, 70% one. Every run plays to
  the end and the results; there is no failing out.
- **The arena** answers the actual track: its equalizer arch is the song's
  bass, mids and highs, its beams strike on the beat, its floor rolls a
  beat at a time. Playing well lights it; misses dim it. The level opens
  almost dark, the lanes light one by one, the count runs on the song's
  beat, and the last note sets off the stage's impact before the results.

## The campaign

| Level | Name | Unlock |
| --- | --- | --- |
| 01 | Deep Impact | In the game, offline |
| 02 | Void | Complete Level 01 |
| 03 | Overload | 2 stars in Level 02 |
| 04 | Frostline | Complete Level 03 |
| 05 | Aftershock | 3 stars in any level |

Each difficulty is its own chart with its own best. Daily challenges (three
a day from: 90% accuracy, a 100 combo, no misses, 50 Perfects, a Hard
clear), achievements (First Impact, Rhythm Starter, Precision, Unbroken,
Combo Hunter, Perfectionist, Music Explorer), player level and XP, and a
daily streak that forgives one missed day a week.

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
| `Levels.kt` | Finds a level's files (bundled assets today) |
| `Chart.kt`, `Run.kt` | Notes; judging, score, combo, milestones |
| `GameAudio.kt` | ExoPlayer and the clock notes are judged against |
| `Sfx.kt`, `MenuMusic.kt` | The game's sounds; the last level's song under the menus |
| `Arena.kt` | Each level's world, drawn live, and the art on every card |
| `PlayBoard.kt`, `PlayScreen.kt` | The lanes and their feedback; the run from preparing to results, HUD and pause |
| `HomeScreen.kt`, `LevelsScreen.kt`, `ResultsScreen.kt`, `HubScreen.kt`, `SettingsScreen.kt` | The other screens, and the tap test |
| `Progress.kt` | Records, stars, XP, streak, challenges, achievements, settings (on the phone) |
| `GameTheme.kt`, `Ui.kt` | Colours, type, and the parts every screen is made of |

`Chart.kt`, `Run.kt`, `LevelData.kt` and `Campaign.kt` are plain Kotlin:
`worlds-preview` compiles them on the JVM. `Level01Test` and `Level02Test`
read each bundled level exactly as the game does and check its files, its
timing, its two-thumb playability and its pacing, and play it perfectly and
badly; `CampaignTest` checks the rules.

```bash
./gradlew :worlds-preview:test
./gradlew :app:testDebugUnitTest -Pvia.shots=1   # every screen, as PNGs in app/build/shots
```

## Builds

Everything builds in GitHub Actions:

- **Release check** (every push): release (R8) and debug compile, and the
  DEX register check.
- **Game check** (pushes to `claude/**`): the JVM tests; every screen
  rendered with Robolectric; and the game on an Android emulator, Level 01
  played start to finish by the debug autoplay, kept as screenshots, a GIF
  and a recording.
- **Release** (by hand, a `v*` tag, or `feature/via-free-no-ads`): signed
  APKs and the Play bundle, kept on the run page.

The web prototype the game started from is in `prototypes/via-play`.
