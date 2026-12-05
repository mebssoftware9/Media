# Via

**A rhythm game made of your own music.**

Every song on your phone is a level. Via listens to a song once, finds its
kicks, snares and hi-hats and the beat they sit on, and charts it. The notes
pour out of the song's cover; behind the lanes is the song's own Living
World, lit by how well you play. Nothing is uploaded or downloaded: songs
are read where they are.

Three songs of Via's own (Via Originals) are composed on the phone, so there
is always something to play, with no music files and no permission asked.

---

## How it plays

- **Four lanes.** Tap a lane as its note reaches the line; hold the long
  ones. Kicks come down the middle, snares the outside, hi-hats (Hard)
  anywhere. Lanes follow the beat's place in the bar, so a groove that
  repeats in the music repeats under your fingers.
- **Judging.** Perfect within 50 ms, Great 100, Good 150 (15% wider on
  Easy). A tap that finds no note costs nothing. Holds are judged on the
  press; letting go early only stops their points.
- **Light.** Your health and the world's brightness at once: hits raise it,
  misses dim the world. On Hard, running out ends the run.
- **Surge.** Perfects and Greats fill the lanes' edges; full, Surge burns for
  eight beats at double points.
- **The world plays with you.** It hears the song's bass, mids and hats, but
  its hits are yours: a note played strikes it, a note missed leaves it
  still, and the music dips for a moment.
- **Pace.** On a song you have cleared, your score is raced against your
  best at the same point.

## Why you come back

- **Today's song**, the same all day, at double XP.
- **A daily streak that forgives**: a freeze is earned every seven days in a
  row and covers one missed day.
- **Levels and XP** for every run, more for harder, bonuses for a new best or
  a full combo.
- **Grades** (SS to D) and full-combo badges on every song, per difficulty.
- **Play again** is the biggest button on the results.

## Timing

Bluetooth headphones play everything a little late. Options > Timing sets an
offset; the tap test measures it by ear (nothing on screen moves with the
beat), leaving out the first taps and any far from the rest. After a run
whose hits lean one way, the results offer to fix it in one tap.

---

## Code

Kotlin, Jetpack Compose, Media3 ExoPlayer. Single activity, minSdk 24,
target 36. Application id `app.devbangs.media`, namespace `com.media.app`.

| File | What it does |
| --- | --- |
| `SoundShape.kt`, `BeatGrid.kt` | The analysis: three bands at 50 Hz, onsets, tempo, beat tracking, the moments |
| `EnvelopeAnalyzer.kt` | Decodes a song (MediaCodec) into its SoundShape |
| `Chart.kt` | Notes for Easy, Normal, Hard from the analysis |
| `Run.kt` | Judging, combo, Surge, Light, pace |
| `GameAudio.kt` | ExoPlayer and the clock notes are judged against |
| `PlayBoard.kt`, `PlayScreen.kt` | The board, its feedback, the run from count-in to results |
| `LivingWorld.kt`, `GameWorld.kt` | The seven worlds, and drawing them with Compose |
| `Songs.kt`, `Levels.kt`, `Covers.kt` | The phone's music, the analysis cache, covers and their worlds |
| `Synth.kt` | Via Originals, composed and rendered on the phone |
| `Progress.kt` | Bests, XP, streak, daily song, settings (on the phone only) |
| `HomeScreen.kt`, `ResultsScreen.kt`, `OptionsScreen.kt` | The other screens, and the tap test |

`Chart.kt`, `Run.kt`, `Synth.kt` and the analysis are plain Kotlin:
`worlds-preview` compiles them on the JVM, and `GameTest` composes each
Original, charts it at every difficulty and plays it perfectly and badly.

```bash
./gradlew :worlds-preview:test
```

## Builds

Everything builds in GitHub Actions:

- **Release check** (every push): release (R8) and debug compile, and the
  DEX register check.
- **Game check** (pushes to `claude/**`): the JVM tests, and the game on an
  Android emulator, a whole song played by the debug build's autoplay,
  kept as screenshots and a recording.
- **Release** (by hand, a `v*` tag, or `feature/via-free-no-ads`): signed
  APKs and the Play bundle, kept on the run page.

The web prototype the game started from is in `prototypes/via-play`.
