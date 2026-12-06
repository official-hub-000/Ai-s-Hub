#!/bin/bash
# Builds one Ai'sHub app from its rebranded source and packages it (used by .github/workflows/crafts.yml).
#
#   crafts/build.sh <app-id> <source-dir> <out-dir>
#
# Writes to <out-dir>:
#   aishub-<id>_<deb-arch>.deb            Debian / Ubuntu / Kali package "aishub-<id>" (command: aishub-<id>)
#   aishub-<id>-linux-<arch>.tar.gz       the same files as a plain archive (usr/…)
# The program goes to /usr/lib/aishub-<id>/ (with its command-line tool, when the app has one), /usr/bin/aishub-<id>
# starts it, and the menu entry, icons and file types are Ai'sHub's.
set -euo pipefail
ID="$1"; SRC="$(cd "$2" && pwd)"; OUT="$(mkdir -p "$3" && cd "$3" && pwd)"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
j() { python3 -c "import json,sys; a=[x for x in json.load(open('$HERE/apps.json'))['apps'] if x['id']=='$ID'][0]; print(a['$1'])"; }
PKG="$(j package)"; NAME="$(j name)"; CARGO_PKG="$(j cargo_package)"; APP_ID="$(j app_id)"
GENERIC="$(j generic)"; COMMENT="$(j comment)"; CATS="$(j categories)"; MIME="$(j mime)"; UP_ID="$(j upstream_app_id)"
ARCH="$(uname -m)"
case "$ARCH" in aarch64|arm64) ARCH=aarch64; DEB_ARCH=arm64 ;; x86_64) DEB_ARCH=amd64 ;; *) echo "unsupported $ARCH" >&2; exit 2 ;; esac

cd "$SRC"
VERSION="$(awk '/^\[(workspace\.package|package)\]/{f=1;next} /^\[/{f=0} f && /^version *=/{gsub(/.*= *"|".*/,"");print;exit}' Cargo.toml)"
VERSION="${VERSION:-0.0.0}"
echo "==> $NAME $VERSION ($CARGO_PKG) for $ARCH"

# the app and, when the workspace has it, its command-line tool
PKGS=(-p "$CARGO_PKG")
CLI=""
if cargo metadata --no-deps --format-version 1 --locked 2>/dev/null | python3 -c "import json,sys; sys.exit(0 if any(p['name']=='$CARGO_PKG-cli' for p in json.load(sys.stdin)['packages']) else 1)"; then
    PKGS+=(-p "$CARGO_PKG-cli"); CLI="$CARGO_PKG-cli"
fi
# The shared craft-libs dependency still carries "ArtCraft" inside (its folder constants and the texts around
# them): rewrite those exact strings in the checkout cargo fetched, so the agent folder and the library's own
# texts are Ai'sHub's too. Content-only — string literals and doc comments — so what compiles does not change.
cargo fetch --locked >/dev/null 2>&1 || true
CRAFT_LIBS_COUNT="$(find "${CARGO_HOME:-$HOME/.cargo}/git/checkouts" -path '*craft-libs-*' -name '*.rs' 2>/dev/null | wc -l)"
if [ "$CRAFT_LIBS_COUNT" -gt 0 ]; then
    # find -exec {} + batches the paths: a single sed with every checkout file can exceed ARG_MAX
    # (E2BIG -> exit 126) once a workspace pins more than one craft-libs revision.
    find "${CARGO_HOME:-$HOME/.cargo}/git/checkouts" -path '*craft-libs-*' -name '*.rs' -exec sed -i -e "s/\"ArtCraft\"/\"Ai'sHub\"/g" -e "s|Documents/ArtCraft/Agents|Documents/Ai'sHub/Agents|g" {} + 2>/dev/null
    echo "==> craft-libs: ArtCraft strings rewritten in $CRAFT_LIBS_COUNT files"
fi
cargo build --release --locked "${PKGS[@]}" --bins
BIN="${CARGO_TARGET_DIR:-$SRC/target}/release"

STAGE="$(mktemp -d)/root"
LIB="$STAGE/usr/lib/$PKG"
install -Dm755 "$BIN/$CARGO_PKG" "$LIB/$CARGO_PKG"
[ -n "$CLI" ] && [ -f "$BIN/$CLI" ] && install -Dm755 "$BIN/$CLI" "$LIB/$CLI"
# helper programs an app starts from its own folder (workers, servers, thumbnailers)
for b in "$BIN"/"$CARGO_PKG"-*; do
    [ -f "$b" ] && [ -x "$b" ] && case "$b" in *.d|*.so|*.rlib) ;; *) install -Dm755 "$b" "$LIB/$(basename "$b")" ;; esac
done
strip "$LIB"/* 2>/dev/null || true
mkdir -p "$STAGE/usr/bin"
printf '#!/bin/sh\n# %s (Ai'"'"'sHub)\nexec /usr/lib/%s/%s "$@"\n' "$NAME" "$PKG" "$CARGO_PKG" > "$STAGE/usr/bin/$PKG"
chmod 755 "$STAGE/usr/bin/$PKG"
if [ -f "$LIB/$CLI" ] && [ -n "$CLI" ]; then
    printf '#!/bin/sh\nexec /usr/lib/%s/%s "$@"\n' "$PKG" "$CLI" > "$STAGE/usr/bin/$PKG-cli"
    chmod 755 "$STAGE/usr/bin/$PKG-cli"
fi

# menu entry, icons and file types
mkdir -p "$STAGE/usr/share/applications"
{
    echo "[Desktop Entry]"
    echo "Type=Application"
    echo "Name=$NAME"
    echo "GenericName=$GENERIC"
    echo "Comment=$COMMENT"
    echo "Exec=$PKG %F"
    echo "TryExec=$PKG"
    echo "Icon=$PKG"
    echo "Terminal=false"
    echo "StartupNotify=false"
    echo "StartupWMClass=$APP_ID"
    echo "Categories=$CATS"
    [ -n "$MIME" ] && echo "MimeType=$MIME"
} > "$STAGE/usr/share/applications/$PKG.desktop"
install -Dm644 "$HERE/icons/$PKG.svg" "$STAGE/usr/share/icons/hicolor/scalable/apps/$PKG.svg"
if command -v rsvg-convert >/dev/null; then
    for s in 16 24 32 48 64 128 256 512; do
        mkdir -p "$STAGE/usr/share/icons/hicolor/${s}x${s}/apps"
        rsvg-convert -w "$s" -h "$s" "$HERE/icons/$PKG.svg" -o "$STAGE/usr/share/icons/hicolor/${s}x${s}/apps/$PKG.png"
    done
fi
# the window may still name the original app id: show Ai'sHub's icon for it too
install -Dm644 "$HERE/icons/$PKG.svg" "$STAGE/usr/share/icons/hicolor/scalable/apps/$APP_ID.svg"
MIMEXML="$(ls packaging/linux/*.mime.xml 2>/dev/null | head -1 || true)"
if [ -n "$MIMEXML" ]; then
    install -Dm644 "$MIMEXML" "$STAGE/usr/share/mime/packages/$PKG.xml"
    python3 -c "
import json, sys
a = [x for x in json.load(open(sys.argv[1]))['apps'] if x['id'] == sys.argv[2]][0]
p = sys.argv[3]; t = open(p).read()
for n in a['upstream_names']: t = t.replace(n, a['name'])
open(p, 'w').write(t.replace('ArtCraft', 'Ai\'sHub'))
" "$HERE/apps.json" "$ID" "$STAGE/usr/share/mime/packages/$PKG.xml"
fi
DOC="$STAGE/usr/share/doc/$PKG"
mkdir -p "$DOC"
for f in LICENSE* NOTICE* ATTRIBUTION* COPYRIGHT* REBRANDED.md THIRD_PARTY* licenses; do [ -e "$f" ] && cp -R "$f" "$DOC/"; done

# plain archive
mkdir -p "$OUT/tmp-tar/$PKG-$VERSION-linux-$ARCH"
cp -R "$STAGE/usr" "$OUT/tmp-tar/$PKG-$VERSION-linux-$ARCH/"
tar -C "$OUT/tmp-tar" -czf "$OUT/$PKG-linux-$ARCH.tar.gz" "$PKG-$VERSION-linux-$ARCH"
rm -rf "$OUT/tmp-tar"

# Debian package: libraries the program links (dpkg-shlibdeps) and the ones it opens while running (window system,
# GPU: Mesa's software Vulkan driver lets it run without a GPU, as on a phone's Linux)
mkdir -p "$STAGE/DEBIAN" "$STAGE/debian"
echo "Source: $PKG" > "$STAGE/debian/control"
SHLIBS="$(cd "$STAGE" && dpkg-shlibdeps -O "${LIB#"$STAGE"/}"/* 2>/dev/null | sed -n 's/^shlibs:Depends=//p' || true)"
rm -rf "$STAGE/debian"
DEPS="${SHLIBS:+$SHLIBS, }libxkbcommon0, libxkbcommon-x11-0, libwayland-client0, libx11-6, libx11-xcb1, libxcb1, libxcursor1, libxi6, libvulkan1, mesa-vulkan-drivers, libegl1, libegl-mesa0 | libegl1-mesa, libfontconfig1, xdg-utils"
SIZE="$(du -sk "$STAGE/usr" | cut -f1)"
DESC="$(j comment)"
cat > "$STAGE/DEBIAN/control" <<EOF
Package: $PKG
Version: $VERSION
Architecture: $DEB_ARCH
Maintainer: Ai'sHub <https://github.com/official-hub-000/Ai-s-Hub>
Installed-Size: $SIZE
Depends: $DEPS
Recommends: xdg-desktop-portal, fonts-dejavu-core
Section: misc
Priority: optional
Homepage: https://github.com/official-hub-000/Ai-s-Hub
Description: $NAME - $GENERIC (Ai'sHub)
 $DESC.
 Part of the Ai'sHub apps, installed from the Linux App Store of Ai'sHub's X11 desktop.
EOF
cat > "$STAGE/DEBIAN/postinst" <<'EOF'
#!/bin/sh
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database -q /usr/share/applications || true
command -v update-mime-database >/dev/null 2>&1 && update-mime-database /usr/share/mime || true
command -v gtk-update-icon-cache >/dev/null 2>&1 && gtk-update-icon-cache -q -t /usr/share/icons/hicolor || true
exit 0
EOF
cp "$STAGE/DEBIAN/postinst" "$STAGE/DEBIAN/postrm"
chmod 755 "$STAGE/DEBIAN/postinst" "$STAGE/DEBIAN/postrm"
dpkg-deb --root-owner-group -Zxz --build "$STAGE" "$OUT/${PKG}_${DEB_ARCH}.deb"
dpkg-deb -I "$OUT/${PKG}_${DEB_ARCH}.deb" | sed -n '/Package:/,$p'
echo "version=$VERSION" >> "${GITHUB_OUTPUT:-/dev/null}"
ls -la "$OUT"
