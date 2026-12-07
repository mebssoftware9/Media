#!/usr/bin/env python3
"""
Get a level ready to go online: check its folder, then say what to upload
to Supabase Storage and print the catalogue row to run in the SQL Editor.

  python3 tools/pack_level.py <level folder> --unlock complete:2 [--publish]

The folder is what LevelMaker writes: level.json, chart-easy|normal|hard.json,
bands.bin and the song. Every file level.json names must be there with the
size and sha256 it promises; that is what the game checks after download.

--unlock says how the level opens: complete:N (finish Level N), stars:N:S
(S stars in Level N) or three_stars (3 stars in any level).
Without --publish the row goes in hidden (is_published false), so the files
can be uploaded and checked first; --publish makes it live for every game.

See supabase/README.md.
"""
import argparse
import hashlib
import json
import os
import re
import sys

WORLDS = {"deep-impact", "void", "overload", "frostline", "aftershock", "mirage", "reactor", "eclipse", "riptide", "skyline", "redline"}
UNLOCK = re.compile(r"^(complete:[0-9]+|stars:[0-9]+:[1-3]|three_stars)$")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def q(s):
    """A SQL string literal."""
    return "'" + str(s).replace("'", "''") + "'"


COLUMNS = ["level_number", "song_id", "title", "world_id", "song_title", "artist", "folder",
           "manifest_sha256", "total_bytes", "asset_version", "minimum_client_version", "unlock",
           "is_published"]


def check(folder, unlock):
    """The level in [folder], checked: (manifest, file names, total bytes, problems)."""
    folder = os.path.abspath(folder)
    problems = []
    m = json.load(open(os.path.join(folder, "level.json")))
    n = int(m["level_number"])
    name = os.path.basename(folder.rstrip("/"))
    want = "level-%02d" % n
    if name != want:
        problems.append(f"the folder is {name}; Level {n:02d}'s must be called {want}")
    if m["song_id"] != "level_%02d" % n:
        problems.append(f"song_id {m['song_id']} does not match level {n}")
    if m["world_id"] not in WORLDS:
        problems.append(f"world_id {m['world_id']} is not a world the game has: {sorted(WORLDS)}")
    if not UNLOCK.match(unlock):
        problems.append(f"unlock {unlock}: use complete:N, stars:N:S or three_stars")

    files = [m["audio"], m["bands"]] + [m["charts"][d] for d in ("easy", "normal", "hard")]
    total = os.path.getsize(os.path.join(folder, "level.json"))
    for f in files:
        p = os.path.join(folder, f["path"])
        if not os.path.exists(p):
            problems.append(f"{f['path']} is missing")
            continue
        size = os.path.getsize(p)
        total += size
        if size != f["size_bytes"]:
            problems.append(f"{f['path']} is {size} bytes; level.json says {f['size_bytes']}")
        if sha256(p) != f["sha256"]:
            problems.append(f"{f['path']} does not match its sha256 in level.json")
    named = sorted({"level.json"} | {f["path"] for f in files})
    return m, named, total, problems


def row(folder, m, total, unlock, publish, asset_version=None, min_client=1):
    """The level's catalogue row, as a dict of COLUMNS."""
    n = int(m["level_number"])
    return {
        "level_number": n, "song_id": m["song_id"], "title": m["title"], "world_id": m["world_id"],
        "song_title": m["song_title"], "artist": m["artist"], "folder": "levels/level-%02d" % n,
        "manifest_sha256": sha256(os.path.join(os.path.abspath(folder), "level.json")), "total_bytes": total,
        "asset_version": asset_version or int(m.get("asset_version", 1)), "minimum_client_version": min_client,
        "unlock": unlock, "is_published": bool(publish),
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("folder")
    ap.add_argument("--unlock", required=True)
    ap.add_argument("--publish", action="store_true")
    ap.add_argument("--asset-version", type=int, default=None,
                    help="defaults to the asset_version in level.json")
    ap.add_argument("--min-client", type=int, default=1,
                    help="the oldest game versionCode that can play it")
    a = ap.parse_args()

    m, named, total, problems = check(a.folder, a.unlock)
    if problems:
        print("Not ready:")
        for p in problems:
            print("  - " + p)
        sys.exit(1)
    folder = os.path.abspath(a.folder)
    want = "level-%02d" % int(m["level_number"])
    extra = sorted(set(os.listdir(folder)) - set(named) - {"publish.json"})
    r = row(folder, m, total, a.unlock, a.publish, a.asset_version, a.min_client)
    print(f"Level {r['level_number']:02d} \"{m['title']}\": {m['song_title']} by {m['artist']}, world {m['world_id']}")
    print(f"  {len(named)} files, {total / 1e6:.1f} MB, all match level.json")
    if extra:
        print(f"  (not uploaded, level.json does not name them: {', '.join(extra)})")
    print()
    print(f"1. Storage > game-assets > levels > {want}: upload these {len(named)} files, names unchanged:")
    for f in named:
        print(f"     {f}")
    print()
    print("2. SQL Editor > New query: paste this, then Run.")
    print()
    cols = COLUMNS + ["published_at"]
    vals = []
    for c in COLUMNS:
        v = r[c]
        vals.append(("true" if v else "false") if isinstance(v, bool) else str(v) if isinstance(v, int) else q(v))
    vals.append("now()" if a.publish else "null")
    print("insert into public.levels (" + ", ".join(cols) + ")")
    print("values (" + ", ".join(vals) + ")")
    print("on conflict (level_number) do update set")
    print("  " + ",\n  ".join(f"{c} = excluded.{c}" for c in cols[1:]) + ",")
    print("  updated_at = now();")
    if not a.publish:
        print()
        print(f"3. Once the files are up, make it live:")
        print()
        print(f"update public.levels set is_published = true, published_at = now() where level_number = {r['level_number']};")


if __name__ == "__main__":
    main()
