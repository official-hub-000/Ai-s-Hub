#!/usr/bin/env bash
# Puts the three Linux distributions' root filesystems into app/src/main/assets/distros/ as .tar.xz (arm64 — the
# ABI phones run), so the APK ships them: the desktop installs them locally on first use instead of pulling each
# image from Docker Hub on the phone (scripts run by .github/workflows/build.yml, which caches this directory).
# Files already there are kept; delete them (or the cache) to rebuild.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="app/src/main/assets/distros"
mkdir -p "$OUT"

fetch() {
    # two statements: with set -u the dest word would expand $id before local assigns it
    local id="$1" image="$2"
    local dest="$OUT/$id.tar.xz"
    if [ -s "$dest" ]; then
        echo "$id: $(du -h "$dest" | cut -f1) (already present)"
        return 0
    fi
    echo "==> $id from $image (linux/arm64)"
    docker pull --platform linux/arm64 -q "$image" >/dev/null
    local cid
    cid=$(docker create --platform linux/arm64 "$image")
    # docker export is the plain root filesystem (no layers, nothing to run), so no emulator is needed for a
    # foreign CPU; xz -T0 uses every core of the runner
    docker export "$cid" | xz -T0 -6 > "$dest.tmp"
    docker rm -f "$cid" >/dev/null
    mv "$dest.tmp" "$dest"
    echo "    $(du -h "$dest" | cut -f1)"
}

fetch debian debian:stable
fetch kali kalilinux/kali-rolling
fetch ubuntu ubuntu:24.04

total=$(du -sm "$OUT" | cut -f1)
echo "distros total: ${total} MB"
# A rootfs that grew unexpectedly would silently bloat every APK download — fail loudly instead
if [ "$total" -gt 400 ]; then
    echo "::error::app/src/main/assets/distros is ${total} MB (> 400 MB); check the images before shipping this"
    exit 1
fi
ls -la "$OUT"
