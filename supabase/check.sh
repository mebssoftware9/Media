#!/usr/bin/env bash
# Is the Supabase project ready for the game? Run by .github/workflows/
# supabase-check.yml with the repository's two secrets:
#
#   SUPABASE_URL                the Project URL, https://<ref>.supabase.co
#   SUPABASE_PUBLISHABLE_KEY    the publishable key, sb_publishable_...
#
# It reads exactly what the game will read, as the game will (the
# publishable key, nothing else), and checks the rules hold: the catalogue
# answers, the game cannot write to it, the files bucket is public, and every
# published level's level.json is there with the sha256 the catalogue says.
# Fails on anything the game would trip over. Never prints the URL or key.
set -u
URL="${SUPABASE_URL:-}"; URL="${URL%/}"
KEY="${SUPABASE_PUBLISHABLE_KEY:-}"
fail=0
ok()   { echo "  ok    $*"; }
bad()  { echo "  FAIL  $*"; echo "::error::$*"; fail=1; }
note() { echo "  note  $*"; }
TMP=$(mktemp -d)

echo "== the secrets"
[ -n "$URL" ] || bad "SUPABASE_URL is not set (Settings > Secrets and variables > Actions)"
[ -n "$KEY" ] || bad "SUPABASE_PUBLISHABLE_KEY is not set"
[ $fail = 0 ] || exit 1
case "$URL" in
  https://*.supabase.co) ok "SUPABASE_URL looks like a project URL" ;;
  *) bad "SUPABASE_URL should look like https://<project-ref>.supabase.co, with nothing after it" ;;
esac
case "$KEY" in
  sb_publishable_*) ok "SUPABASE_PUBLISHABLE_KEY is a publishable key" ;;
  sb_secret_*) bad "SUPABASE_PUBLISHABLE_KEY holds a SECRET key: replace it with the publishable one, then rotate the secret key in Supabase (Settings > API Keys)"; exit 1 ;;
  eyJ*) note "SUPABASE_PUBLISHABLE_KEY is a legacy JWT key: works if it is the anon one; the publishable key (sb_publishable_...) is preferred"
        if echo "$KEY" | cut -d. -f2 | tr '_-' '/+' | base64 -d 2>/dev/null | grep -q service_role; then
          bad "that JWT is the service_role key, which can do anything: use the anon or publishable key, then rotate it"; exit 1
        fi ;;
  *) bad "SUPABASE_PUBLISHABLE_KEY does not look like a Supabase key" ;;
esac
[ $fail = 0 ] || exit 1

H=(-H "apikey: $KEY")
case "$KEY" in eyJ*) H+=(-H "Authorization: Bearer $KEY") ;; esac
get() { rm -f "$TMP/body"; : > "$TMP/body"; curl -sS -o "$TMP/body" -w '%{http_code}' --max-time 30 "${H[@]}" "$@" 2>"$TMP/err" || true; }
msg() { python3 -c 'import json,sys
try:
  d=json.load(open(sys.argv[1])); print(d.get("message") or d.get("error") or d.get("msg") or "")
except Exception: print(open(sys.argv[1], errors="replace").read()[:200])' "$TMP/body"; }

echo "== the catalogue (public.levels)"
code=$(get "$URL/rest/v1/levels?select=level_number,title,folder,manifest_sha256,asset_version,is_published&order=level_number")
case "$code" in
  200) n=$(python3 -c 'import json,sys; print(len(json.load(open(sys.argv[1]))))' "$TMP/body")
       ok "the game can read it: $n published level(s)"
       cp "$TMP/body" "$TMP/levels.json" ;;
  000) bad "no answer from the project: is the URL right, and is the project paused? ($(cat "$TMP/err"))" ;;
  401) bad "the key was refused (401): copy the publishable key again from Settings > API Keys. $(msg)" ;;
  404) bad "no levels table yet: run supabase/schema.sql in the SQL Editor. $(msg)" ;;
  *)   bad "the catalogue answered $code: $(msg)" ;;
esac

echo "== the game cannot write"
code=$(get -X POST "$URL/rest/v1/levels" -H "Content-Type: application/json" -H "Prefer: return=minimal" \
  -d '{"level_number":999,"song_id":"level_999","title":"x","world_id":"void","song_title":"x","artist":"x","folder":"levels/level-999","manifest_sha256":"0000000000000000000000000000000000000000000000000000000000000000","total_bytes":1,"unlock":"three_stars","is_published":true}')
case "$code" in
  401|403) ok "a write with the game's key is refused ($code)" ;;
  201|200|204) bad "ANYONE CAN WRITE TO THE CATALOGUE: a test row (level 999) went in. Run supabase/schema.sql again, then delete level 999 in the Table Editor" ;;
  *) note "a write answered $code: $(msg)" ;;
esac

echo "== the files (Storage, bucket game-assets)"
code=$(get "$URL/storage/v1/object/public/game-assets/levels/level-02/level.json")
want=$(sha256sum app/src/main/assets/levels/level-02/level.json 2>/dev/null | cut -d' ' -f1)
case "$code" in
  200) if [ "$(sha256sum "$TMP/body" | cut -d' ' -f1)" = "$want" ]; then ok "public, and the practice upload (levels/level-02/level.json) matches the game's own"
       else bad "levels/level-02/level.json is there but differs from the game's own: upload it again, unchanged"; fi ;;
  400|404) m=$(msg)
       case "$m" in
         *ucket*) bad "no game-assets bucket: run supabase/schema.sql in the SQL Editor ($m)" ;;
         *) ok "the bucket answers; no practice upload yet (levels/level-02/ is optional)" ;;
       esac ;;
  000) bad "Storage did not answer: $(cat "$TMP/err")" ;;
  *) bad "Storage answered $code: $(msg)" ;;
esac
code=$(get -X POST "$URL/storage/v1/object/list/game-assets" -H "Content-Type: application/json" -d '{"prefix":"levels/","limit":5}')
if [ "$code" = 200 ] && [ "$(tr -d ' \n' < "$TMP/body")" != "[]" ]; then
  note "the bucket can be listed with the game's key; fine, but schema.sql adds no such rule: check Storage > Policies"
elif [ "$code" != 000 ]; then
  ok "the bucket cannot be listed: files are reached only by their exact path"
fi

if [ -s "$TMP/levels.json" ]; then
  echo "== every published level"
  python3 - "$TMP/levels.json" > "$TMP/rows" <<'EOF'
import json, sys
for r in json.load(open(sys.argv[1])):
    print(r["level_number"], r["folder"], r["manifest_sha256"], r["title"].replace(" ", "_"))
EOF
  [ -s "$TMP/rows" ] || note "none published yet"
  while read -r n folder sha title; do
    code=$(get "$URL/storage/v1/object/public/game-assets/$folder/level.json")
    if [ "$code" != 200 ]; then bad "Level $n ($title): $folder/level.json is not there ($code)"; continue; fi
    if [ "$(sha256sum "$TMP/body" | cut -d' ' -f1)" != "$sha" ]; then
      bad "Level $n ($title): its level.json differs from the catalogue's manifest_sha256: run its SQL from tools/pack_level.py again"; continue
    fi
    files=$(python3 -c 'import json,sys
m=json.load(open(sys.argv[1]))
for f in [m["audio"], m["bands"]] + [m["charts"][d] for d in ("easy","normal","hard")]:
    print(f["path"], f["size_bytes"], f["sha256"])' "$TMP/body")
    good=1
    while read -r p size fsha; do
      c=$(get "$URL/storage/v1/object/public/game-assets/$folder/$p")
      if [ "$c" != 200 ]; then bad "Level $n ($title): $p is missing ($c)"; good=0
      elif [ "$(sha256sum "$TMP/body" | cut -d' ' -f1)" != "$fsha" ]; then bad "Level $n ($title): $p differs from its level.json"; good=0; fi
    done <<< "$files"
    [ $good = 1 ] && ok "Level $n ($title): all its files are there and match"
  done < "$TMP/rows"
fi

rm -rf "$TMP"
echo
[ $fail = 0 ] && echo "The project is ready for the game." || echo "Fix the FAIL lines above (supabase/README.md has the steps)."
exit $fail
