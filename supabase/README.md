# Putting Hopsody's levels online with Supabase

Levels 01 and 02 ship inside the app. Every level after them lives in one
Supabase project:

- **Storage** holds each level's files: a bucket called `game-assets`, with
  one folder per level, `levels/level-03/`, `levels/level-04/`, and so on.
- **A table** called `levels` is the catalogue: one row per level, saying
  what it is, where its files are, how it unlocks and whether it is live yet.

The game reads the live rows, downloads a level's files once, checks every
file against the level's `level.json`, and plays it offline after that.

You do steps 1 to 3 once, in about 15 minutes. Step 4 is a practice run.
Step 5 is what happens for each new level; step 6 lets GitHub publish them
for you.

---

## 1. Create the project

1. Go to [supabase.com](https://supabase.com), sign in (GitHub sign-in is
   fine), and click **New project**.
2. **Organization:** your own, on the **Free** plan for now (see step 6).
3. **Project name:** `hopsody` (a project you already made under another
   name works just as well).
4. **Database password:** click **Generate a password** and save it in your
   password manager. The game never uses it. Don't send it to anyone, me
   included.
5. **Region:** the one closest to most of your players. You can't change it
   later, but it matters less than it sounds: the level files go out through
   Supabase's CDN.
6. If the form asks about the **Data API** or security options, leave the
   Data API **on**: the game reads the catalogue through it. "Automatically
   expose new tables" can be on or off, because the setup script grants
   access to its one table itself.
7. Click **Create new project** and wait a minute or two while it starts.

While you're there, turn on two-factor authentication for your Supabase
account (Account > Security). That account is what can change the levels
every player gets.

## 2. Run the setup script

1. In the project, open **SQL Editor** from the left menu, then start a
   **New query**.
2. Open `supabase/schema.sql` in this repository. On GitHub, go to branch
   `claude/blissful-johnson-ibvw34` and open `supabase/schema.sql`, then
   click **Copy raw file**. Paste all of it into the editor and click
   **Run**.
3. If Supabase warns about a *destructive operation*, that is the
   `drop policy if exists` line, which lets the script run a second time
   without errors. Confirm and run.
4. You should see **Success. No rows returned**.

Check that it worked:

- **Storage:** a bucket `game-assets` with a **Public** badge.
- **Table Editor:** a table `levels`, empty, with RLS enabled. There should
  be no red "Unrestricted" label.
- **Advisors > Security Advisor:** no errors about `levels`.

What the script sets up:

- The game can read only the **published** rows of `levels`, and fetch a
  file only when it knows its exact path.
- The game can't write, list, rename or delete anything.
- Only you can upload files and publish levels, from the dashboard.

## 3. Give the game the project's address and key

1. Click **Connect** at the top of the project, or open
   **Project Settings > API Keys**.
2. Copy two values:
   - the **Project URL**, which looks like `https://abcdefghijklm.supabase.co`;
   - the **publishable key**, which starts with `sb_publishable_`. If the page
     shows only the older keys, use the one labelled **anon public**.
3. **Never** put the **secret key** (`sb_secret_…`) or the **service_role**
   key in these two secrets. Either one can rewrite or delete everything.
   They never go into the app, the code or a chat. The one place a secret
   key may go is its own GitHub secret for the publishing workflow (step 6).
4. On GitHub, open the repository's **Settings > Secrets and variables >
   Actions > New repository secret** and add two secrets:
   - name `SUPABASE_URL`, value: the Project URL;
   - name `SUPABASE_PUBLISHABLE_KEY`, value: the publishable key.
5. Tell me "the Supabase secrets are in". I don't need to see the values:
   the release build reads them from GitHub and builds them into the app.

The publishable key is designed to sit inside an app that anyone can unpack.
The row rules from step 2 are what protect the data. Keeping both values in
GitHub secrets keeps them out of the source code, and lets you point the
game at another project without changing any code.

## 4. Practice run with Level 02

Level 02 is already in the app, so uploading it changes nothing for players.
It does let you rehearse step 5 once.

1. **Storage > game-assets**: create a folder `levels`. Inside it, create a
   folder `level-02`.
2. Open `level-02` and upload the six files from
   `app/src/main/assets/levels/level-02/` in this repository:
   `level.json`, `chart-easy.json`, `chart-normal.json`, `chart-hard.json`,
   `bands.bin` and `obsidian-impact.mp3`. Keep the names exactly as they are.
3. Open this address in a browser, with your project's URL at the start:
   `https://<your-project>.supabase.co/storage/v1/object/public/game-assets/levels/level-02/level.json`
   You should see the level's JSON. If you do, the files are reachable the
   way the game will reach them.
4. You can leave the folder there. Don't add a catalogue row for Level 02:
   the game already has it.

## 5. Each new level

**You send me** (in the chat, like Level 03's song):

- the song (a WAV master is best; a good MP3 is fine);
- its level number, title and world (`deep-impact`, `void`, `overload`,
  `frostline`, `aftershock`, `mirage`, `reactor` or `eclipse`);
- the artist credit;
- confirmation that you have the rights to use it in the game.

**I make the level:** Easy, Normal and Hard, tested the way Levels 01 to 03
are, in `online-levels/level-NN/` with a `publish.json` saying how it
unlocks. Once the publishing workflow is set up (step 6), pushing it
publishes it; nothing else for you to do. Without it, you publish it by
hand, as below.

The SQL from `pack_level.py` looks like this, for Level 03 unlocking after
Level 02:

```bash
python3 tools/pack_level.py path/to/level-03 --unlock complete:2
```

That checks every file against `level.json` and prints the upload list and
the SQL.

**Publishing by hand:**

1. **Storage > game-assets > levels**: create the folder `level-NN` (for
   example `level-03`). Upload every file from the folder, with the names
   unchanged.
2. **SQL Editor > New query**: paste the `insert … on conflict …` statement
   and run it. The level is now in the catalogue but **hidden**
   (`is_published = false`). No game sees it yet.
3. Check one file in the browser, as in step 4.
4. Run the one-line `update … set is_published = true …` statement. Every
   game sees the level the next time it checks the catalogue.

**Fixing a level after release.**

1. In its Storage folder, delete the old files and upload the new ones.
2. Re-run `pack_level.py` with `--asset-version 2` (then 3, 4, and so on)
   and `--publish`.
3. Run the SQL it prints.

Games that have the old version download the new one. On the Free plan,
the CDN can keep serving the old file for up to an hour. During that time
a game sees the mismatch, keeps its old copy and tries again later.

**Taking a level down.** Run:

```sql
update public.levels set is_published = false where level_number = 3;
```

New players stop seeing the level.

**Unlock rules,** given to `--unlock`:

- `complete:N`: finish Level N.
- `stars:N:S`: earn S stars (1 to 3) in Level N.
- `three_stars`: earn 3 stars in any level.

## 6. Publishing from GitHub (one secret, once)

With this, a level I push to `online-levels/` goes live by itself: the
**Publish levels** workflow uploads its files, reads each one back, writes
its catalogue row, then checks it the way a phone will. A level already
online as it is in the repository is left alone.

It needs a key that can write, kept only in GitHub's encrypted secrets:

1. In Supabase, open **Project Settings > API Keys**. Under **Secret keys**,
   add a new secret key, name it `github-publish`, and copy it
   (`sb_secret_…`). A key of its own can be revoked without touching
   anything else. (The `default` secret key works too.)
2. On GitHub: **Settings > Secrets and variables > Actions > New repository
   secret**, name `SUPABASE_SECRET_KEY`, value: that key. Save.
3. Tell me "the publish key is in". Don't paste it into the chat; I never
   need to see it.

The workflow only runs for changes to `online-levels/` on this
repository's own branches, and never prints the key. To stop it
publishing, delete the secret, or revoke the key in Supabase.

If the run says writing the catalogue was refused, run
`supabase/schema.sql` again (step 2): it grants the catalogue to the
secret key. Run it again too if a row "violates check constraint
levels_world_id_check": projects set up before 8.4.0 took only the first
five worlds, and the schema now takes any world the game names.

## 7. Costs and limits

A level is about 5 MB: a 3½-minute MP3 plus charts.

| | Free | Pro ($25 a month) |
| --- | --- | --- |
| Storage | 1 GB (about 190 levels) | 100 GB |
| Downloads a month | 5 GB cached + 5 GB uncached: about 2,000 level downloads | 250 GB + 250 GB: about 100,000 |
| Idle pausing | Pauses after about a week with little activity | Never |

- **Free plan:** right for building and testing. A paused project serves
  nothing, so downloads fail until you resume it from the dashboard. Levels
  01 and 02, and every level already downloaded, still play.
- **Pro plan:** move to it before a public launch. The usage page shows how
  close you are to each limit.

## 8. What the game does

- When the app starts and whenever the Levels screen opens (at most every
  ten minutes), it reads the published rows of the catalogue.
- A level that isn't on the phone yet shows an **Online** tag, its size and
  a **Download** button with a progress bar. A level whose
  `asset_version` went up shows **Update**.
- A level that needs a newer app than the player has says so, and a level
  number with no published row shows as coming soon.
- Files download to a temporary folder. Each file's size and sha256 are
  checked against `level.json`, and the whole level is moved into place in
  one step. A cut-off or corrupted download never leaves half a level
  behind; the button just offers to try again.
- Once a level is downloaded, it plays offline, exactly like the bundled
  ones, and unlocks by the rule in its row.
- Without a connection, nothing breaks: the game plays everything it
  already has.
- The app has the Internet permission for this. The game itself still
  collects nothing. Supabase sees each download's IP address, as any web
  server does; `docs/privacy.html` says so, and the Play Store data-safety
  form should too.
