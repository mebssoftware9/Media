# Notes for Claude sessions

Read `HANDOFF.md` first (how the app is built and why), then `README.md`
(what the game is and where the code lives). This file is the short list of
things a session gets wrong when it guesses.

## The project

- **Hopsody**: an Android rhythm game (Kotlin, Jetpack Compose, Canvas).
  Package `com.media.app`, application id `app.devbangs.media`. It was a
  media player called Via before 7.x; old `feature/via-*` branches are that.
- `main` is the game. Work goes on a `claude/...` branch.
- Levels 01 and 02 are bundled in `app/src/main/assets/levels/`. Levels 03
  and up are **online**: published to Supabase from `online-levels/` and
  downloaded by the app (`Online.kt`).

## Builds come from GitHub Actions, not from the session's machine

The keys are GitHub repository secrets; the session's machine does not have
them. Never build an APK here and hand it to the user:

- Without `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` a build has **no
  online levels**: levels 03+ show "Coming soon", which looks like a broken
  game.
- A local debug APK has the same application id as the Play Store app but a
  different signature. It will not install over the Play version, and
  uninstalling that to try it loses the player's progress.

The workflows (`.github/workflows/`):

| Workflow | When it runs | What it gives |
| --- | --- | --- |
| **Game check** (`game-check.yml`) | every push to `claude/**` touching `app/**` or `worlds-preview/**`; or by hand | builds with the Supabase secrets; JVM tests; every screen rendered (artifact `game-screens`); the real app played on an emulator, screenshots, a GIF and a video (artifact `game-phone`) |
| **Release check** | every push | release and debug compile, DEX register check, translations |
| **Release** (`release.yml`) | by hand (Actions > Release > Run workflow) or a `v*` tag | signed APKs and the Play bundle (AAB) from the upload key; uploads nothing to Play by itself |
| **Publish levels** | push touching `online-levels/**` or the level tools, on `main` **and `claude/**`** | uploads and catalogues online levels on Supabase (live for players) |
| **Supabase check** | push touching `supabase/**` | checks the Supabase project |

So:

- **To see the game running** (in-game screenshots, the art on a real
  screen): push the branch and read the Game check artifacts:

  ```bash
  gh api "repos/mebssoftware9/Media/actions/runs?branch=<branch>&per_page=5" \
    --jq '.workflow_runs[] | [.id, .name, .head_sha[0:7], .status, .conclusion] | @tsv'
  gh api repos/mebssoftware9/Media/actions/runs/<run id>/artifacts --jq '.artifacts[] | [.id, .name] | @tsv'
  gh api repos/mebssoftware9/Media/actions/artifacts/<artifact id>/zip > game-phone.zip
  ```

  `game-phone` holds the emulator's screenshots (`11-groove.png` is
  Level 01 in play, `23c-void-groove.png` Level 02, `03-levels.png` the
  level list), `12-groove-burst.gif` and `13-play.mp4`.
- **To put a build on the user's phone**: the user runs the Release
  workflow on the branch and uploads the AAB to Play Console (internal
  testing), then installs from Play. Tell them that; do not send an APK.
- A push that touches `online-levels/` publishes levels to live players,
  from a `claude/` branch too. Only do it when that is the task.

## Working locally

- The Android SDK and `local.properties` may need setting up in a fresh
  container; `./gradlew :app:compileDebugKotlin` checks the code compiles.
- Robolectric screenshot tests (`-Pvia.shots=1`) download Android from
  Maven Central at run time, which often answers this machine with HTTP 429.
  Use the Game check artifacts instead of fighting it.
- The worlds' art is painted by `python3 tools/make_worlds.py [world]`
  (numpy, Pillow; about three minutes for all eleven on four cores). It
  writes `app/src/main/assets/worlds/<id>/*.webp` and previews in
  `art/worlds/`. Look at the previews, and at a full-size crop, before
  committing art.
