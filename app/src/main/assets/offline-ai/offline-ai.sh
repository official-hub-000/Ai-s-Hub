#!{{PREFIX}}/bin/bash
# offline-ai: use the offline model Ai'sHub runs on this phone (Settings → Offline AI), with no internet.
# Written by the Ai'sHub app (it rewrites this file after updates: changes here are lost).

STATE="$HOME/.aishub/offline-ai"
[ -f "$STATE/server.env" ] && . "$STATE/server.env"
PORT="${OFFLINE_AI_PORT:-8765}"
URL="http://127.0.0.1:$PORT"

usage() {
  cat <<'EOF'
offline-ai: the offline model running on this phone (start one in Ai'sHub: Settings → Offline AI)

  offline-ai status                      which model runs, and what it can do
  offline-ai ask "prompt"                ask it anything
  offline-ai see IMAGE ["question"]      describe / read / answer about a photo (vision models)
  offline-ai hear AUDIO ["instruction"]  transcribe or translate speech (audio models; any ffmpeg format)
  offline-ai watch VIDEO ["question"]    understand a video: frames (+ its sound with audio models)
  offline-ai say "text" [out.wav]        speak text offline (eSpeak), saves a WAV file

The model's API is OpenAI-compatible: http://127.0.0.1:PORT/v1 (port 8765 by default).
EOF
}

die() { echo "offline-ai: $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "'$1' is missing. Install the photo, video and audio tools in Ai'sHub: Settings → Offline AI."; }
up() { curl -sf "$URL/health" >/dev/null 2>&1 || { echo "offline-ai: no offline model is running. Start one in Ai'sHub: Settings → Offline AI." >&2; exit 2; }; }
has() { case ",${OFFLINE_AI_CAPS}," in *",$1,"*) return 0 ;; esac; return 1; }

TMP="${TMPDIR:-{{PREFIX}}/tmp}/offline-ai.$$"
mkdir -p "$TMP" || die "can't create $TMP"
trap 'rm -rf "$TMP"' EXIT
: > "$TMP/parts"

add_text() { jq -cn --arg t "$1" '{type:"text",text:$t}' >> "$TMP/parts"; }

add_image() {
  local f="$1" out="$TMP/img$RANDOM$RANDOM.jpg"
  if command -v magick >/dev/null 2>&1 && magick "$f[0]" -auto-orient -resize '1024x1024>' -quality 85 "$out" 2>/dev/null; then :
  else cp "$f" "$out" || die "can't read $f"; fi
  base64 -w0 "$out" > "$out.b64"
  jq -cn --rawfile b "$out.b64" '{type:"image_url",image_url:{url:("data:image/jpeg;base64," + $b)}}' >> "$TMP/parts"
}

# add_audio FILE [max seconds]
add_audio() {
  local f="$1" out="$TMP/a$RANDOM$RANDOM.wav" limit=()
  [ -n "$2" ] && limit=(-t "$2")
  need ffmpeg
  ffmpeg -nostdin -loglevel error -y -i "$f" "${limit[@]}" -vn -ac 1 -ar 16000 "$out" || die "ffmpeg couldn't read the audio of $f"
  base64 -w0 "$out" > "$out.b64"
  jq -cn --rawfile b "$out.b64" '{type:"input_audio",input_audio:{data:$b,format:"wav"}}' >> "$TMP/parts"
}

send() {
  jq -s --argjson max "${1:-1024}" '{messages:[{role:"user",content:.}], max_tokens:$max, stream:false}' "$TMP/parts" > "$TMP/req.json"
  curl -sS -X POST "$URL/v1/chat/completions" -H 'Content-Type: application/json' --data-binary "@$TMP/req.json" > "$TMP/res.json" \
    || die "the model didn't answer"
  jq -r '.choices[0].message.content // .error.message // .' "$TMP/res.json"
}

file_arg() { [ -n "$1" ] || { usage; exit 1; }; [ -f "$1" ] || die "no such file: $1"; }

cmd="${1:-help}"
[ $# -gt 0 ] && shift
case "$cmd" in
  status)
    if curl -sf "$URL/health" >/dev/null 2>&1; then
      echo "running: ${OFFLINE_AI_NAME:-?} (${OFFLINE_AI_MODEL:-?}) at $URL/v1"
      echo "can: ${OFFLINE_AI_CAPS:-chat}"
      echo "context: ${OFFLINE_AI_CONTEXT:-?} tokens"
    else
      echo "not running (start a model in Ai'sHub: Settings → Offline AI)"; exit 2
    fi ;;
  ask)
    [ $# -gt 0 ] || { usage; exit 1; }
    need jq; up
    add_text "$*"; send 2048 ;;
  see|image|photo)
    file_arg "$1"; f="$1"; shift
    need jq; up
    has vision || die "the running model (${OFFLINE_AI_NAME:-?}) can't see photos. Start a model marked Photos in Settings → Offline AI."
    add_image "$f"; add_text "${*:-Describe this image in detail. Read any text in it.}"; send 1536 ;;
  hear|transcribe|audio)
    file_arg "$1"; f="$1"; shift
    need jq; up
    has audio || die "the running model (${OFFLINE_AI_NAME:-?}) can't hear audio. Start a model marked Audio in Settings → Offline AI."
    add_audio "$f"; add_text "${*:-Transcribe this audio word for word.}"; send 4096 ;;
  watch|video)
    file_arg "$1"; f="$1"; shift
    need jq; need ffmpeg; up
    has vision || die "the running model (${OFFLINE_AI_NAME:-?}) can't see. Start a model marked Photos/Video in Settings → Offline AI."
    n="${OFFLINE_AI_FRAMES:-6}"
    dur=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$f" 2>/dev/null | cut -d. -f1)
    case "$dur" in ''|*[!0-9]*) dur=1 ;; esac
    [ "$dur" -lt 1 ] && dur=1
    ffmpeg -nostdin -loglevel error -i "$f" -vf "fps=$n/$dur,scale='min(768,iw)':-2" -frames:v "$n" "$TMP/frame%02d.jpg" \
      || die "ffmpeg couldn't read the video $f"
    for fr in "$TMP"/frame*.jpg; do [ -f "$fr" ] && add_image "$fr"; done
    if has audio && ffprobe -v error -select_streams a -show_entries stream=index -of csv=p=0 "$f" 2>/dev/null | grep -q .; then
      add_audio "$f" 120
      add_text "${*:-These are $n frames of a video in order, and its sound. Describe what happens and what is said.}"
    else
      add_text "${*:-These are $n frames of a video in order. Describe what happens.}"
    fi
    send 2048 ;;
  say|speak|tts)
    [ -n "$1" ] || { usage; exit 1; }
    out="${2:-$PWD/speech.wav}"
    if command -v espeak-ng >/dev/null 2>&1; then espeak-ng -w "$out" "$1" || exit 1
    else need espeak; espeak -w "$out" "$1" || exit 1; fi
    echo "$out" ;;
  help|-h|--help) usage ;;
  *) usage; exit 1 ;;
esac
