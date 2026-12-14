#!{{PREFIX}}/bin/bash
# image-gen: make a picture, video or audio from chat (free models, or a ComfyUI hub model).
# Written by the Ai'sHub app (it rewrites this file after updates: changes here are lost).

STATE="$HOME/.aishub/image-studio"
OUT="$STATE/out"
mkdir -p "$OUT" 2>/dev/null || true
[ -f "$STATE/config" ] && . "$STATE/config"   # COMFY_KEY='...' when the user saved a key in the app
API="https://api.comfy.org"
FREE="https://image.pollinations.ai/prompt/"
T="${TMPDIR:-{{PREFIX}}/tmp}/image-gen.$$"
mkdir -p "${T%/*}" 2>/dev/null || T="$OUT/.image-gen.$$"
trap 'rm -f "$T".* 2>/dev/null' EXIT

usage() {
  cat <<'EOF'
image-gen: make a picture, video or audio (free models, or any ComfyUI hub model)

  image-gen "prompt"                     free picture (FLUX, 1024x1024), no key needed
  image-gen --video "prompt"             free video (Pollinations; may need a free key)
  image-gen --audio "prompt"             free audio / voice (Pollinations; may need a free key)
  image-gen --model <model-id> "prompt"  hub model (needs the API key saved in the app)
  image-gen models [image|video|audio]   list the model ids (from the app's catalog)
  image-gen status                       what is set up

Prints file://<path> of the media on stdout (everything else on stderr).
EOF
}

die() { echo "image-gen: $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "'$1' is missing — it installs automatically with Ai'sHub; try again in a moment."; }

# percent-encode for the URL path (pure bash, byte-wise: UTF-8 safe)
enc() {
  local LC_ALL=C s="$1" i c out="" hex
  for (( i = 0; i < ${#s}; i++ )); do
    c=${s:i:1}
    case "$c" in
      [a-zA-Z0-9.~_-]) out+="$c" ;;
      *) printf -v hex '%02X' "'$c"; out+="%$hex" ;;
    esac
  done
  printf '%s' "$out"
}

ext_for() { # $1 = content-type or URL → file extension
  case "$(printf '%s' "$1" | tr 'A-Z' 'a-z')" in
    *jpeg*|*jpg*) echo jpg ;;
    *png*) echo png ;;
    *webp*) echo webp ;;
    *gif*) echo gif ;;
    *mp4*) echo mp4 ;;
    *webm*) echo webm ;;
    *mp3*|*mpeg*) echo mp3 ;;
    *wav*) echo wav ;;
    *m4a*|*audio/mp4*) echo m4a ;;
    *ogg*|*opus*) echo ogg ;;
    *video*) echo mp4 ;;
    *audio*) echo mp3 ;;
    *) echo jpg ;;
  esac
}

prune() { # keep the newest 50 pictures
  ls -1t "$OUT" 2>/dev/null | tail -n +51 | while IFS= read -r f; do rm -f "$OUT/$f"; done
}

uuid() { cat /proc/sys/kernel/random/uuid 2>/dev/null || echo "$$-$(date +%s%N)-$RANDOM"; }

resp_detail() { jq -r '.error.message // .detail // .message // .error // empty' "$1" 2>/dev/null | head -c 300; }

free_pic() {
  need curl
  [ -n "$1" ] || { usage; exit 1; }
  local prompt="$1" seed=$RANDOM$RANDOM url code ctype ext out
  url="${FREE}$(enc "$prompt")?width=1024&height=1024&model=flux&seed=$seed&nologo=true"
  code=$(curl -sS -L --max-time 240 -D "$T.h" -o "$T.img" -w '%{http_code}' "$url" 2>"$T.err") \
    || die "no answer from the free image service$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
  ctype=$(grep -i '^content-type:' "$T.h" 2>/dev/null | tail -1 | tr -d '\r' | awk '{print tolower($2)}')
  if [ "$code" = 402 ]; then
    local ra
    ra=$(grep -i '^retry-after:' "$T.h" | tail -1 | tr -d '\r' | awk '{print $2}')
    die "the free image service is busy — wait ${ra:-45}s and retry"
  fi
  if [ "$code" != 200 ]; then
    die "the free image service answered HTTP ${code}$( [ -s "$T.img" ] && echo ": $(head -c 200 "$T.img" | tr -d '\n')")"
  fi
  case "$ctype" in
    image/*|"") ;;
    *) die "the free service sent ${ctype:-nothing} instead of a picture — try again" ;;
  esac
  ext=$(ext_for "${ctype:-jpg}")
  out="$OUT/$(date +%Y%m%d-%H%M%S)-$seed.$ext"
  mv "$T.img" "$out"
  prune
  printf '%s' "file://$out"   # no newline: the chat renders file:// images inline
}

# free video/audio via Pollinations gen (anonymous free models; 401/402 → free key or hub)
free_media() {
  need curl
  local kind="$1" prompt="$2"
  [ -n "$prompt" ] || { usage; exit 1; }
  case "$kind" in video|audio) ;; *) die "free_media: kind must be video or audio" ;; esac
  local seed=$RANDOM$RANDOM url code ctype ext out
  url="https://gen.pollinations.ai/${kind}/$(enc "$prompt")?seed=$seed"
  code=$(curl -sS -L --max-time 600 -D "$T.h" -o "$T.m" -w '%{http_code}' "$url" 2>"$T.err") \
    || die "no answer from the free ${kind} service$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
  ctype=$(grep -i '^content-type:' "$T.h" 2>/dev/null | tail -1 | tr -d '\r' | awk '{print tolower($2)}')
  if [ "$code" = 401 ]; then
    die "free ${kind} needs a free Pollinations key (enter.pollinations.ai), or use image-gen --model <id> with the hub key"
  fi
  if [ "$code" = 402 ]; then
    local ra
    ra=$(grep -i '^retry-after:' "$T.h" | tail -1 | tr -d '\r' | awk '{print $2}')
    die "the free ${kind} service is busy — wait ${ra:-45}s and retry"
  fi
  if [ "$code" != 200 ]; then
    die "the free ${kind} service answered HTTP ${code}$( [ -s "$T.m" ] && echo ": $(head -c 200 "$T.m" | tr -d '\n')")"
  fi
  case "$ctype" in
    video/*|audio/*) ;;
    application/json|"")
      # async job URL or error JSON — not a media file
      if grep -qi 'api.key\|unauthorized\|401' "$T.m" 2>/dev/null; then
        die "free ${kind} needs a free Pollinations key (enter.pollinations.ai), or use image-gen --model <id> with the hub key"
      fi
      die "the free ${kind} service sent JSON instead of a file — try again" ;;
    *) die "the free service sent ${ctype:-nothing} instead of ${kind} — try again" ;;
  esac
  ext=$(ext_for "${ctype:-$kind}")
  out="$OUT/$(date +%Y%m%d-%H%M%S)-$seed.$ext"
  mv "$T.m" "$out"
  prune
  printf '%s' "file://$out"
}

hub_pic() {
  need curl; need jq
  [ -n "${COMFY_KEY:-}" ] || die "no Comfy API key saved — free pictures still work without one: image-gen \"prompt\""
  local model="$1" prompt="$2"
  [ -n "$model" ] && [ -n "$prompt" ] || { usage; exit 1; }
  local body code idem rurl ctype ext out murl n=0

  # the model's input shape differs: try {"prompt": …} first, some want a content array instead
  idem=$(uuid)
  body=$(jq -cn --arg p "$prompt" '{prompt:$p}')
  code=$(curl -sS --max-time 60 -o "$T.resp" -w '%{http_code}' -X POST "$API/v2/models/$model/requests" \
    -H "X-API-Key: $COMFY_KEY" -H "Idempotency-Key: $idem" -H 'Content-Type: application/json' \
    -d "$body" 2>"$T.err") || die "no answer from the Comfy API$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
  if [ "$code" = 422 ]; then
    idem=$(uuid)
    body=$(jq -cn --arg p "$prompt" '{content:[{type:"text",text:$p}]}')
    code=$(curl -sS --max-time 60 -o "$T.resp" -w '%{http_code}' -X POST "$API/v2/models/$model/requests" \
      -H "X-API-Key: $COMFY_KEY" -H "Idempotency-Key: $idem" -H 'Content-Type: application/json' \
      -d "$body" 2>"$T.err") || die "no answer from the Comfy API$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
  fi
  case "$code" in
    201) ;;
    401) die "the Comfy API key was not accepted (401) — copy it again from platform.comfy.org" ;;
    402) die "your Comfy workspace has no credits (402) — add credits at platform.comfy.org/settings/billing" ;;
    422) die "the model rejected the input (422): $(resp_detail "$T.resp")" ;;
    *)   die "the Comfy API answered HTTP ${code}: $(resp_detail "$T.resp" | head -c 300)" ;;
  esac
  rurl=$(jq -r '.response_url // empty' "$T.resp" 2>/dev/null)
  [ -n "$rurl" ] || die "the Comfy API sent no response_url"
  case "$rurl" in http*) ;; *) rurl="$API$rurl" ;; esac
  rm -f "$T.resp"

  # queued run: poll until it finishes (202 = still running, 200 = done), max ~10 minutes
  while [ $n -lt 300 ]; do
    n=$((n + 1))
    code=$(curl -sS --max-time 60 -D "$T.h" -o "$T.out" -w '%{http_code}' -H "X-API-Key: $COMFY_KEY" "$rurl" 2>"$T.err") \
      || die "lost the connection while waiting for the model$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
    case "$code" in
      200) break ;;
      202) echo "image-gen: running… ${n}s" >&2; sleep 2; continue ;;
      401) die "the Comfy API key was not accepted (401)" ;;
      402) die "your Comfy workspace has no credits (402)" ;;
      *)   die "the model run failed (HTTP ${code}): $(head -c 300 "$T.out" 2>/dev/null | tr -d '\n')" ;;
    esac
  done
  [ "$code" = 200 ] || die "the model took too long (10 minutes) — try again or pick a faster model"

  ctype=$(grep -i '^content-type:' "$T.h" 2>/dev/null | tail -1 | tr -d '\r' | awk '{print tolower($2)}')
  case "$ctype" in
    image/*|video/*|audio/*)
      ext=$(ext_for "$ctype")
      out="$OUT/$(date +%Y%m%d-%H%M%S)-$RANDOM.$ext"
      mv "$T.out" "$out" ;;
    *)
      # JSON result: the first URL in it (signed, ~6 hours valid), else a data: URI
      murl=$(jq -r '[..|objects|to_entries[]|select(.key|test("url";"i"))|.value|select(type=="string" and (startswith("http") or startswith("data:")))][0] // [..|strings|select(startswith("http") or startswith("data:"))][0] // empty' "$T.out" 2>/dev/null)
      [ -n "$murl" ] || die "the model finished but sent no file back: $(head -c 300 "$T.out" | tr -d '\n')"
      case "$murl" in
        data:*)
          local mime b64
          mime=${murl#data:}; mime=${mime%%;*}
          b64=${murl#*,}
          printf '%s' "$b64" | base64 -d > "$T.img" 2>/dev/null || die "the model sent a broken data: result"
          ext=$(ext_for "$mime") ;;
        *)
          curl -sS -L --max-time 600 -o "$T.img" "$murl" 2>"$T.err" \
            || die "couldn't download the result$( [ -s "$T.err" ] && echo ": $(head -c 200 "$T.err" | tr -d '\n')")"
          ext=$(ext_for "$murl") ;;
      esac
      out="$OUT/$(date +%Y%m%d-%H%M%S)-$RANDOM.$ext"
      mv "$T.img" "$out" ;;
  esac
  prune
  printf '%s' "file://$out"   # no newline: the chat renders file:// images inline
}

models_list() {
  [ -f "$STATE/models.txt" ] || die "no model list yet — wait a moment for Ai'sHub to fetch it, then retry"
  if [ -n "$1" ]; then grep -i -- "$1" "$STATE/models.txt" || die "no model matches '$1'"; else cat "$STATE/models.txt"; fi
}

status_cmd() {
  if [ -n "${COMFY_KEY:-}" ]; then echo "Comfy API key: saved"; else echo "Comfy API key: not saved (free model only)"; fi
  if command -v curl >/dev/null 2>&1 && command -v jq >/dev/null 2>&1; then
    echo "command tools: ok (curl, jq)"
  else
    echo "command tools: MISSING — Ai'sHub installs them automatically; try again in a moment"
  fi
  echo "pictures: $OUT ($(ls -1 "$OUT" 2>/dev/null | wc -l) files)"
}

case "${1:-}" in
  help|-h|--help) usage ;;
  "") usage; exit 1 ;;
  status) status_cmd ;;
  models) shift; models_list "${1:-}" ;;
  --video|-v)
    shift
    [ $# -ge 1 ] || { usage; exit 1; }
    free_media video "$*" ;;
  --audio|-a)
    shift
    [ $# -ge 1 ] || { usage; exit 1; }
    free_media audio "$*" ;;
  --model|-m)
    shift
    [ $# -ge 2 ] || { usage; exit 1; }
    id="$1"; shift
    hub_pic "$id" "$*" ;;
  *) free_pic "$*" ;;
esac
