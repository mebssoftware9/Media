#!/usr/bin/env python3
"""
Put the online levels in online-levels/ on Supabase: each level-NN folder
with a publish.json is checked (tools/pack_level.py), its files uploaded to
game-assets/levels/level-NN/, every file read back and compared, and its
catalogue row written. Then the catalogue and the files are read again the
way the game reads them (the publishable key, the public file URLs), so a
level is only reported live once a phone could download it.

Run by .github/workflows/publish-levels.yml whenever online-levels/ changes,
with three repository secrets:

  SUPABASE_URL              the Project URL, https://<ref>.supabase.co
  SUPABASE_SECRET_KEY       a secret key (sb_secret_...): it may write
  SUPABASE_PUBLISHABLE_KEY  the game's key, to check as the game

publish.json says how the level goes out:

  {"unlock": "stars:2:2", "minimum_client_version": 42, "publish": true}

A level already online with the same level.json (its sha256 in the row) and
the same settings is left alone. Never prints the URL or a key.
"""
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import pack_level  # noqa: E402

BUCKET = "game-assets"
TYPES = {".json": "application/json", ".mp3": "audio/mpeg", ".bin": "application/octet-stream"}


def fail(msg):
    print(f"::error::{msg}")
    sys.exit(1)


def request(method, url, key, body=None, headers=None, limit=64 << 20):
    h = {"apikey": key}
    # A legacy JWT key goes in Authorization too; the new keys only in apikey.
    if key.startswith("eyJ"):
        h["Authorization"] = "Bearer " + key
    h.update(headers or {})
    req = urllib.request.Request(url, data=body, headers=h, method=method)
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return r.status, r.read(limit)
        except urllib.error.HTTPError as e:
            text = e.read(4000).decode("utf-8", "replace")
            if e.code >= 500 and attempt < 3:
                time.sleep(2 ** attempt)
                continue
            return e.code, text.encode()
        except urllib.error.URLError as e:
            if attempt < 3:
                time.sleep(2 ** attempt)
                continue
            fail(f"could not reach the project: {e.reason}")
    return 0, b""


def main():
    url = os.environ.get("SUPABASE_URL", "").rstrip("/")
    secret = os.environ.get("SUPABASE_SECRET_KEY", "")
    public = os.environ.get("SUPABASE_PUBLISHABLE_KEY", "")
    if not secret:
        print("::warning::SUPABASE_SECRET_KEY is not set, so nothing was published. "
              "Add it in Settings > Secrets and variables > Actions (supabase/README.md, step 6).")
        return
    if not re.fullmatch(r"https://[a-z0-9-]+\.supabase\.co", url):
        fail("SUPABASE_URL should look like https://<project-ref>.supabase.co, with nothing after it")
    if secret.startswith("sb_publishable_"):
        fail("SUPABASE_SECRET_KEY holds the publishable key, which cannot write: use a secret key (sb_secret_...)")
    if not (secret.startswith("sb_secret_") or secret.startswith("eyJ")):
        fail("SUPABASE_SECRET_KEY does not look like a Supabase secret key")

    root = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "online-levels")
    folders = sorted(d for d in os.listdir(root) if re.fullmatch(r"level-[0-9]{2,3}", d)
                     and os.path.exists(os.path.join(root, d, "publish.json")))
    if not folders:
        print("No level in online-levels/ has a publish.json: nothing to do.")
        return

    for name in folders:
        folder = os.path.join(root, name)
        cfg = json.load(open(os.path.join(folder, "publish.json")))
        unlock = cfg["unlock"]
        publish = bool(cfg.get("publish", False))
        m, files, total, problems = pack_level.check(folder, unlock)
        if problems:
            fail(f"{name} is not ready: " + "; ".join(problems))
        row = pack_level.row(folder, m, total, unlock, publish, None, int(cfg.get("minimum_client_version", 1)))
        n = row["level_number"]
        print(f"== Level {n:02d} \"{m['title']}\" ({total / 1e6:.1f} MB, {len(files)} files)")

        # What is online now.
        code, body = request("GET", f"{url}/rest/v1/levels?select=*&level_number=eq.{n}", secret)
        if code == 401 or code == 403:
            fail(f"the project refused the secret key ({code}): check SUPABASE_SECRET_KEY")
        if code != 200:
            fail(f"could not read the catalogue ({code}): {body[:300].decode('utf-8', 'replace')}")
        have = (json.loads(body) or [None])[0]
        same = have is not None and all(have.get(c) == row[c] for c in pack_level.COLUMNS)

        if same:
            print("  already online as it is here: files and row left alone")
        else:
            # The files: uploaded (replacing any old ones), then read back and compared.
            for f in files:
                data = open(os.path.join(folder, f), "rb").read()
                path = f"levels/{name}/{f}"
                code, body = request("POST", f"{url}/storage/v1/object/{BUCKET}/{path}", secret, data, {
                    "Content-Type": TYPES.get(os.path.splitext(f)[1], "application/octet-stream"),
                    "x-upsert": "true",
                    "cache-control": "max-age=300",
                })
                if code not in (200, 201):
                    fail(f"upload of {f} failed ({code}): {body[:300].decode('utf-8', 'replace')}")
                code, back = request("GET", f"{url}/storage/v1/object/authenticated/{BUCKET}/{path}", secret)
                if code != 200 or hashlib.sha256(back).hexdigest() != hashlib.sha256(data).hexdigest():
                    fail(f"{f} did not read back as uploaded ({code})")
                print(f"  uploaded {f} ({len(data)} bytes), read back: same")
            # The row.
            out = dict(row)
            now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            out["updated_at"] = now
            out["published_at"] = (have or {}).get("published_at") or now if publish else None
            code, body = request("POST", f"{url}/rest/v1/levels?on_conflict=level_number", secret,
                                 json.dumps([out]).encode(), {
                                     "Content-Type": "application/json",
                                     "Prefer": "resolution=merge-duplicates,return=minimal",
                                 })
            if code not in (200, 201, 204):
                hint = " (run supabase/schema.sql again: it grants the catalogue to the secret key)" if code == 403 or b"permission denied" in body else ""
                fail(f"writing the catalogue row failed ({code}){hint}: {body[:300].decode('utf-8', 'replace')}")
            print(f"  catalogue row written: {'published' if publish else 'hidden (publish is false)'}, "
                  f"unlock {unlock}, needs app version {row['minimum_client_version']}+")

        # As the game sees it.
        if publish and public:
            code, body = request("GET", f"{url}/rest/v1/levels?select=level_number,manifest_sha256,folder&is_published=eq.true&level_number=eq.{n}", public)
            seen = json.loads(body) if code == 200 else []
            if not seen or seen[0]["manifest_sha256"] != row["manifest_sha256"]:
                fail(f"the game does not see Level {n:02d} in the catalogue yet ({code})")
            code, lj = request("GET", f"{url}/storage/v1/object/public/{BUCKET}/levels/{name}/level.json", public)
            if code != 200:
                fail(f"the game cannot fetch level.json ({code})")
            if hashlib.sha256(lj).hexdigest() != row["manifest_sha256"]:
                print("  note: the CDN still serves an older level.json; games will take the new one within minutes")
            else:
                print("  the game sees it: catalogue row and level.json both match")


if __name__ == "__main__":
    main()
