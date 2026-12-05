# Via Play: a playable game prototype

One web page, two games, both built from what Via already hears in a song.
Open `index.html` in a browser. It needs no build and no server, and nothing
leaves the device.

The game is chosen at the top of the start card.

- **Rhythm**: four lanes pour out of the cover. Kicks come down the middle
  lanes, snares (as "light") down the outside. Play with the keys D F J K
  (or the arrow keys), or tap the lanes.
- **Flight**: fly through the song. Each kick is a gate, each snare is a
  light to collect, and the floor and ceiling follow the bass and the mids.
  Steer with the mouse, a finger, or the up and down arrows.

Both games have Easy, Normal and Hard, a Watch mode (the song plays itself,
which shows how the chart lines up with the music), a headphone delay
setting for Bluetooth, and best scores kept in the browser. Use the demo
song (composed by the page) or load an MP3, M4A, FLAC or WAV. Its title and
cover are read from the file's tags.

## Ported from the app

The charts are made from Via's own analysis, ported line for line to
JavaScript, so a song plays the way its cover already moves:

| Prototype | Via |
| --- | --- |
| `measure`, `normalise` | `BandMeter` in `SoundShape.kt` (the three bands at 50 Hz) |
| `detect` | `Onsets.detect` in `SoundShape.kt` |
| `tempo`, `track`, `beatGrid` | `BeatGrid.kt` (tempo, Ellis beat tracker, moments) |
| `readCover`, `chooseWorld`, `worldPalette` | `LivingWorld.kt` |
| `hear`, the seven worlds | `WorldSignal` / `hear` and the scenes in `LivingWorld.kt`, drawn simpler |

How the moments become each game:

- **Normal** plays Via's moments exactly.
- **Easy** keeps the strongest of them, at most one per beat.
- **Hard** adds hi-hat hits and the other kicks and snares that land on a
  quarter-beat slot. It also adds two-lane chords on strong downbeat kicks.

Checked with `tools/make_world_tracks.py`: each of its seven covers chooses
its own world, every track reads as 120 BPM, and the demo song reads as
118 BPM, the tempo it was written at.

## Into the app

If it plays well, a "Play" mode in Via can reuse `SoundShape`, `BeatGrid`
and `LivingWorld` unchanged. Only the lanes, the flight, the judging and
scoring are new.
