#!/bin/bash
# Ai'sHub Linux desktop toolkit: graphics drivers, the Linux App Store, Linux distributions without root, desktop
# snapshots, storage use and the touch-friendly desktop profile. Ai'sHub copies this file from its APK and runs it:
#   AISHUB_RUNTIME=termux  Ai'sHub's own Linux environment (Termux packages, $PREFIX), as the app's user
#   AISHUB_RUNTIME=chroot  Ai'sHub's Ubuntu chroot (rooted phones), as root or as the chroot's user (AISHUB_USER)
#   AISHUB_RUNTIME=distro  inside a Linux distribution that this script installed with proot-distro
# Machine-readable output: key=value lines, or tab-separated lines that start with a tag (PKG, APP, SNAP).
# Part of Ai'sHub (GPL-3.0-or-later). Parts of the approach follow DroidDesk (GPL-3.0); see THIRD_PARTY_NOTICES.md.
set -u
RUNTIME="${AISHUB_RUNTIME:-termux}"
KEEP="-o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold"
export DEBIAN_FRONTEND=noninteractive
SELF="$0"

if [ "$RUNTIME" = termux ]; then
    P="${PREFIX:?PREFIX is not set}"
    ADMIN="$P/var/lib/dpkg"
    LISTS="$P/var/lib/apt/lists"
    PD="$P/var/lib/proot-distro/containers"
    SH="$P/bin/sh"
else
    P=/usr
    ADMIN=/var/lib/dpkg
    LISTS=/var/lib/apt/lists
    PD=""
    SH=/bin/sh
fi
# the desktop user's home (in the chroot root runs this for them: AISHUB_USER names them)
UH="$HOME"
if [ "$RUNTIME" = chroot ] && [ -n "${AISHUB_USER:-}" ] && [ "$(id -u)" = 0 ]; then
    UH="$(getent passwd "$AISHUB_USER" 2>/dev/null | cut -d: -f6)"
    [ -n "$UH" ] || UH="/home/$AISHUB_USER"
fi
SNAP="$UH/.aishub-snapshots"

say() { printf '%s\n' "$*"; }
die() { printf '✗ %s\n' "$*"; exit 1; }
valid_pkg() { case "$1" in ''|*[!a-z0-9+.-]*|[!a-z0-9]*) die "Not a package name: $1" ;; esac; }

# ---------------- apt ----------------

APT_READY=""
apt_update() {
    [ -n "$APT_READY" ] && return 0
    dpkg --configure -a >/dev/null 2>&1   # finishes an install that was stopped half way
    apt-get update || die "apt-get update failed (check the internet connection)"
    APT_READY=1
}
lists_ready() { ls "$LISTS"/*_Packages >/dev/null 2>&1 || ls "$LISTS"/*Packages* >/dev/null 2>&1; }
apt_install() {
    apt_update
    # shellcheck disable=SC2086
    if [ "$RUNTIME" = termux ]; then
        apt-get install -y $KEEP "$@" || die "Could not install: $*"
    else
        apt-get install -y --no-install-recommends $KEEP "$@" || die "Could not install: $*"
    fi
}
installed() {
    case "$1" in
        omniroute) command -v omniroute >/dev/null 2>&1 ;; # installed from npm, no dpkg record (NPM_APPS)
        ghdeb:*) installed "${1##*/}" ;; # GitHub .deb apps: the package carries the repo's name
        *) [ "$(dpkg-query -W -f='${db:Status-Abbrev}' "$1" 2>/dev/null | cut -c1-2)" = ii ];;
    esac
}
# Termux: the X11 and user repositories most desktop apps come from
termux_repos() {
    [ "$RUNTIME" = termux ] || return 0
    if ! installed x11-repo || ! installed tur-repo; then
        apt_update
        # shellcheck disable=SC2086
        apt-get install -y $KEEP x11-repo tur-repo || die "Could not turn on the x11 and tur repositories"
        APT_READY=""
    fi
}

# ---------------- graphics (GPU) ----------------

cmd_gpu_status() {
    local adreno=no model=""
    [ -e /dev/kgsl-3d0 ] && adreno=yes
    model="$(cat /sys/class/kgsl/kgsl-3d0/gpu_model 2>/dev/null | head -n1)"
    say "adreno=$adreno"
    say "model=$model"
    if [ "$RUNTIME" = termux ]; then
        installed mesa && say mesa=yes || say mesa=no
        [ -f "$P/share/vulkan/icd.d/freedreno_icd.aarch64.json" ] && say turnip=yes || say turnip=no
        installed vulkan-loader-android && say vulkan=yes || say vulkan=no
    else
        installed libgl1-mesa-dri && say mesa=yes || say mesa=no
        say turnip=no
        installed mesa-vulkan-drivers && say vulkan=yes || say vulkan=no
    fi
    command -v glxinfo >/dev/null 2>&1 && say tools=yes || say tools=no
}

cmd_gpu_install() {
    if [ "$RUNTIME" = termux ]; then
        termux_repos
        # the old mesa-zink package of the tur repository replaces Mesa (and its software renderer) with an old copy
        installed mesa-zink && { say "Removing the old mesa-zink package…"; apt-get remove -y mesa-zink; }
        local pk="mesa libc++ vulkan-loader-android mesa-demos"
        if [ -e /dev/kgsl-3d0 ]; then
            say "Adreno GPU found: installing Mesa with the Turnip Vulkan driver (Zink runs OpenGL on it)…"
            pk="$pk mesa-vulkan-icd-freedreno"
        else
            say "No Adreno GPU: installing Mesa's fast software renderer (llvmpipe)…"
        fi
        # shellcheck disable=SC2086
        apt_install $pk
    else
        say "Installing Mesa (OpenGL and Vulkan) in Ubuntu…"
        apt_install mesa-utils libgl1-mesa-dri libglx-mesa0 mesa-vulkan-drivers
    fi
    say "✓ Graphics drivers installed. They are used the next time the desktop starts."
}

cmd_gpu_test() {
    command -v glxinfo >/dev/null 2>&1 || die "Install the graphics drivers first"
    DISPLAY="${DISPLAY:-:0}" timeout 25 glxinfo -B 2>&1 | grep -E 'OpenGL renderer|OpenGL version|Accelerated|Device:|Error|error' | head -n 8
    return 0
}

# ---------------- Linux App Store ----------------

cmd_store_search() {
    local q="$*" inst line n d i
    [ -n "$q" ] || die "Type what to search for"
    lists_ready || apt_update >/dev/null
    inst="$(mktemp)"
    dpkg-query -W -f='${Package}\t${db:Status-Abbrev}\n' 2>/dev/null | awk -F'\t' '$2 ~ /^ii/ {print $1}' | sort -u > "$inst"
    apt-cache search -- "$q" 2>/dev/null | head -n 120 | while IFS= read -r line; do
        n="${line%% - *}"; d="${line#* - }"
        if grep -qxF "$n" "$inst"; then i=1; else i=0; fi
        printf 'PKG\t%s\t%s\t%s\n' "$n" "$i" "$d"
    done
    rm -f "$inst"
}

# Installed apps: packages that put a launcher (.desktop file) in the menu, with its name and icon
cmd_store_installed() {
    local l pkg f name icon summary
    {
    for l in $(grep -l '/share/applications/[^/]*\.desktop$' "$ADMIN"/info/*.list 2>/dev/null); do
        pkg="$(basename "$l" .list)"; pkg="${pkg%%:*}"
        installed "$pkg" || continue
        f="$(grep -m1 '/share/applications/[^/]*\.desktop$' "$l")"
        [ -f "$f" ] || continue
        grep -qi '^NoDisplay=true' "$f" && continue
        name="$(sed -n 's/^Name=//p' "$f" | head -n1)"
        icon="$(sed -n 's/^Icon=//p' "$f" | head -n1)"
        summary="$(dpkg-query -W -f='${binary:Summary}' "$pkg" 2>/dev/null)"
        printf 'APP\t%s\t%s\t%s\t%s\n' "$pkg" "${name:-$pkg}" "$icon" "$summary"
    done
    # npm apps (OmniRoute) put no dpkg record: they are installed when their launcher is in the menu
    if installed omniroute; then
        printf 'APP\tomniroute\tOmniRoute\tnetwork-server\tAI gateway: one OpenAI-compatible endpoint for 375 providers and 1,400+ models\n'
    fi
    } | sort -t"$(printf '\t')" -k3,3f -u
}

cmd_store_status() {
    local p
    for p in "$@"; do
        installed "$p" && say "$p=yes" || say "$p=no"
    done
}

# Installed sizes of packages (KB) straight from the local apt lists: no network, nothing installed.
# One pkgsize_<name>=<KB> line per package apt knows; nothing for virtual or unknown names (no estimate shown).
cmd_pkg_size() {
    command -v apt-cache >/dev/null 2>&1 || return 0
    [ $# -gt 0 ] || return 0
    local p
    for p in "$@"; do valid_pkg "$p"; done
    apt-cache show "$@" 2>/dev/null | awk '
        /^Package: / { p = $2 }
        /^Installed-Size: / { if (p != "" && !(p in sz)) sz[p] = $2 }
        /^Size: / { if (p != "" && !(p in dl)) dl[p] = $2 }
        END {
            for (x in sz) printf "pkgsize_%s=%d\n", x, sz[x]
            for (x in dl) if (!(x in sz)) printf "pkgsize_%s=%d\n", x, dl[x]
        }'
}

cmd_store_install() {
    [ $# -gt 0 ] || die "No package given"
    local p apt_pk="" npm_pk=""
    for p in "$@"; do case "$p" in ghdeb:*) ;; *) valid_pkg "$p" ;; esac; done
    for p in "$@"; do
        if is_own_app "$p"; then own_app_install "$p"
        elif is_ghdeb "$p"; then ghdeb_install "$p"
        elif is_npm_app "$p"; then npm_pk="$npm_pk $p"
        else apt_pk="$apt_pk $p"; fi
    done
    if [ -n "$apt_pk" ]; then
        termux_repos
        for p in $apt_pk; do needs_root_repo "$p" && termux_root_repo; done
        say "Installing${apt_pk}…"
        # shellcheck disable=SC2086
        apt_install $apt_pk
        for p in $apt_pk; do after_install "$p"; done
    fi
    for p in $npm_pk; do npm_app_install "$p"; done
    say "✓ Installed $*"
}

# Ai'sHub's own apps (Ai'sHub Photo, Word, Sound…): Debian packages kept in Ai'sHub's GitHub release "crafts",
# built from crafts/ in the Ai'sHub repository. They are glibc programs: Debian, Kali, Ubuntu and the Ubuntu chroot.
OWN_APPS=" aishub-photo aishub-light aishub-vector aishub-fig aishub-design aishub-animate aishub-effects aishub-film aishub-sound aishub-word aishub-sheets aishub-slides aishub-pdf aishub-cad aishub-texture aishub-material aishub-craft "
OWN_RELEASE="https://github.com/official-hub-000/Ai-s-Hub/releases/download/crafts"
is_own_app() { case "$OWN_APPS" in *" $1 "*) return 0 ;; *) return 1 ;; esac; }
own_app_install() {
    local p="$1" arch f
    [ "$RUNTIME" = termux ] && die "$p runs in Debian, Kali or Ubuntu: install one in Linux distributions, then install it there"
    arch="$(dpkg --print-architecture)"
    case "$arch" in arm64|amd64) ;; *) die "$p is built for arm64 and amd64 only (this is $arch)" ;; esac
    if ! command -v curl >/dev/null 2>&1 && ! command -v wget >/dev/null 2>&1; then
        say "Installing curl…"
        apt_install curl ca-certificates
    fi
    f="$(mktemp -d /tmp/aishub-app.XXXXXX)/${p}_${arch}.deb"
    say "Downloading $p from Ai'sHub's releases…"
    if command -v curl >/dev/null 2>&1; then
        curl -fL --retry 3 --connect-timeout 30 -o "$f" "$OWN_RELEASE/${p}_${arch}.deb" || die "Could not download $p (check the internet connection)"
    else
        wget -q -O "$f" "$OWN_RELEASE/${p}_${arch}.deb" || die "Could not download $p (check the internet connection)"
    fi
    chmod 644 "$f"; chmod 755 "$(dirname "$f")"
    say "Installing $p and the libraries it needs…"
    apt_update
    # shellcheck disable=SC2086
    apt-get install -y --no-install-recommends $KEEP "$f" || { rm -rf "$(dirname "$f")"; die "Could not install $p"; }
    rm -rf "$(dirname "$f")"
}

# GitHub .deb apps with no apt package (airgorah): "ghdeb:owner/repo" installs that repo's newest release's
# .deb for this architecture, straight from its GitHub releases.
is_ghdeb() { case "$1" in ghdeb:*/*) return 0 ;; *) return 1 ;; esac; }
ghdeb_install() {
    local spec="$1" arch uarch f url json
    spec="${spec#ghdeb:}"
    [ "$RUNTIME" = termux ] && die "${spec##*/} runs in Debian, Kali or Ubuntu: install one in Linux distributions, then install it there"
    arch="$(dpkg --print-architecture)"
    case "$arch" in
        arm64) uarch="aarch64" ;; # release assets are named after `uname -m`
        amd64) uarch="x86_64" ;;
        *) die "${spec##*/} ships arm64 and amd64 builds only (this is $arch)" ;;
    esac
    if ! command -v curl >/dev/null 2>&1 && ! command -v wget >/dev/null 2>&1; then
        say "Installing curl…"
        apt_install curl ca-certificates
    fi
    say "Finding the newest ${spec##*/} release…"
    if command -v curl >/dev/null 2>&1; then
        json="$(curl -fsSL --retry 3 --connect-timeout 30 "https://api.github.com/repos/$spec/releases/latest")" || die "Could not reach GitHub for $spec"
    else
        json="$(wget -qO- "https://api.github.com/repos/$spec/releases/latest")" || die "Could not reach GitHub for $spec"
    fi
    url="$(printf '%s' "$json" | grep -o "https://github.com/${spec}/releases/download/[^\"]*_${uarch}\\.deb" | head -n1)"
    [ -n "$url" ] || die "The newest ${spec##*/} release has no $arch build"
    f="$(mktemp -d /tmp/aishub-app.XXXXXX)/${spec##*/}.deb"
    say "Downloading ${spec##*/}…"
    if command -v curl >/dev/null 2>&1; then
        curl -fL --retry 3 --connect-timeout 30 -o "$f" "$url" || die "Could not download ${spec##*/} (check the internet connection)"
    else
        wget -q -O "$f" "$url" || die "Could not download ${spec##*/} (check the internet connection)"
    fi
    say "Installing ${spec##*/} and the libraries it needs…"
    apt_update
    # shellcheck disable=SC2086
    apt-get install -y --no-install-recommends $KEEP "$f" || { rm -rf "$(dirname "$f")"; die "Could not install ${spec##*/}"; }
    rm -rf "$(dirname "$f")"
    after_install "${spec##*/}"
}

# Apps installed from npm instead of apt: OmniRoute, the AI gateway (github.com/cheaper-inference/OmniRoute).
# It needs Termux's current nodejs (22.x/24.x+, its native modules are compiled), Python and build tools; Debian's
# nodejs is too old for it, so it is offered in Ai'sHub's own Linux environment only.
NPM_APPS=" omniroute "
is_npm_app() { case "$NPM_APPS" in *" $1 "*) return 0 ;; *) return 1 ;; esac; }
npm_app_deps() { case "$1" in omniroute) echo "nodejs python build-essential git" ;; esac; }
npm_app_install() {
    local p="$1" deps
    [ "$RUNTIME" = termux ] || die "$p runs in Ai'sHub's own Linux environment (Termux), not in a distribution"
    deps="$(npm_app_deps "$p")"
    termux_repos
    say "Installing what $p needs: $deps…"
    # shellcheck disable=SC2086
    apt_install $deps
    command -v npm >/dev/null 2>&1 || die "npm is missing (install nodejs first)"
    say "Installing $p from npm (its native parts are compiled, this takes a minute or two)…"
    npm install -g "$p" || die "Could not install $p with npm (npm's own message above says why)"
    after_install "$p"
}
npm_app_remove() {
    local p="$1"
    say "Removing $p…"
    npm uninstall -g "$p" || die "Could not remove $p"
    after_remove "$p"
    say "✓ Removed $p"
}

# Termux's root repository: tools that are only useful on rooted phones (Frida) or that work with system images
needs_root_repo() { [ "$RUNTIME" = termux ] && case " frida frida-python erofs-utils " in *" $1 "*) return 0 ;; *) return 1 ;; esac; }
termux_root_repo() {
    installed root-repo && return 0
    apt_update
    # shellcheck disable=SC2086
    apt-get install -y $KEEP root-repo || die "Could not turn on the root repository"
    APT_READY=""
    apt_update
}

# Launchers some packages need to show up in the menu
after_install() {
    case "$RUNTIME:$1" in
        termux:hangover|termux:hangover-wine) wine_launchers ;;
        termux:jadx-x) jadx_launcher ;;
        *:apktool) apkmod_install ;;
        termux:omniroute) omniroute_launcher ;;
    esac
    return 0
}
after_remove() {
    case "$RUNTIME:$1" in
        termux:hangover|termux:hangover-wine) rm -rf "$UH/.local/share/applications/aishub-wine" ;;
        termux:jadx-x|termux:jadx) rm -f "$UH/.local/share/applications/aishub-jadx-gui.desktop" ;;
        *:apktool) rm -f "$(apkmod_bin)" "$(apps_dir)/aishub-apkmod.desktop" ;;
        termux:omniroute) rm -f "$UH/.local/share/applications/aishub-omniroute.desktop" "$(omniroute_bin)" ;;
    esac
    return 0
}

# where launchers and Ai'sHub's helper commands go: the user's menu in Termux, the system's elsewhere
apps_dir() { if [ "$RUNTIME" = termux ]; then echo "$UH/.local/share/applications"; else echo /usr/share/applications; fi; }
apkmod_bin() { if [ "$RUNTIME" = termux ]; then echo "$P/bin/apkmod"; else echo /usr/local/bin/apkmod; fi; }

jadx_launcher() {
    local d="$UH/.local/share/applications"
    command -v jadx-gui >/dev/null 2>&1 || return 0
    mkdir -p "$d"
    printf '[Desktop Entry]\nType=Application\nName=JADX GUI\nComment=Read the Java code of APK, DEX and JAR files\nExec=jadx-gui %%f\nIcon=jadx-gui\nTerminal=false\nCategories=Development;\nMimeType=application/vnd.android.package-archive;application/java-archive;\n' > "$d/aishub-jadx-gui.desktop"
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$d" >/dev/null 2>&1
    say "JADX GUI is in the menu (Development). Open an .apk with it."
}

# OmniRoute: a menu entry that starts the AI gateway if it is not up yet, then opens its dashboard in the browser
omniroute_bin() { echo "$P/bin/aishub-omniroute"; }
omniroute_launcher() {
    local d="$UH/.local/share/applications" b
    command -v omniroute >/dev/null 2>&1 || return 0
    b="$(omniroute_bin)"; mkdir -p "$d" "$(dirname "$b")"
    cat > "$b" <<'OMNI'
#!/bin/sh
# Ai'sHub launcher for OmniRoute: start the gateway if it is not up, then open its dashboard.
log="$HOME/omniroute.log"
up() {
    if command -v curl >/dev/null 2>&1; then curl -fs --connect-timeout 2 http://127.0.0.1:20128/ >/dev/null 2>&1
    elif command -v wget >/dev/null 2>&1; then wget -q -T 2 -O /dev/null http://127.0.0.1:20128/ 2>/dev/null
    else return 1; fi
}
if ! up; then
    nohup omniroute >>"$log" 2>&1 &
    i=0; while [ "$i" -lt 20 ] && ! up; do sleep 1; i=$((i + 1)); done
fi
if command -v termux-open-url >/dev/null 2>&1; then termux-open-url http://localhost:20128
else am start -a android.intent.action.VIEW -d http://localhost:20128 >/dev/null 2>&1 || true; fi
OMNI
    chmod 755 "$b"
    printf '[Desktop Entry]\nType=Application\nName=OmniRoute\nComment=AI gateway: starts the server and opens its dashboard\nExec=aishub-omniroute\nIcon=network-server\nTerminal=false\nCategories=Development;\n' > "$d/aishub-omniroute.desktop"
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$d" >/dev/null 2>&1
    say "OmniRoute is in the menu (Development): it starts the gateway and opens its dashboard at http://localhost:20128."
}

# apkmod: Ai'sHub's APK modding helper (decode, rebuild, sign, merge split APKs, decompile), installed with Apktool
apkmod_install() {
    local b d
    b="$(apkmod_bin)"; d="$(apps_dir)"
    mkdir -p "$(dirname "$b")" "$d"
    cat > "$b" <<'APKMOD'
#!/bin/sh
# apkmod - Ai'sHub's APK modding helper. Part of Ai'sHub (GPL-3.0-or-later).
set -e
KS="${APKMOD_KEYSTORE:-$HOME/.aishub-apkmod/apkmod.keystore}"
PASS="${APKMOD_PASSWORD:-android}"
say() { printf '%s\n' "$*"; }
die() { printf 'x %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "$1 is missing: install $2 from the Linux App Store (Android modding)"; }
usage() {
    cat <<USAGE
apkmod - decode, edit, rebuild and sign Android apps (Ai'sHub)

  apkmod d app.apk [folder]   decode app.apk into a folder (smali code, resources, AndroidManifest.xml)
  apkmod b folder             build the folder into folder-mod.apk, then align and sign it (ready to install)
  apkmod s app.apk            sign an APK with your apkmod key (app-signed.apk)
  apkmod merge app.apks       merge a split APK (.apks, .xapk, .apkm) into one APK, then sign it
  apkmod java app.apk         decompile to readable Java (app-java/), needs JADX
  apkmod info app.apk         package name, version, permissions (needs AAPT)
  apkmod verify app.apk       who signed an APK
  apkmod install app.apk      install on a phone connected with ADB (adb connect first)

Your signing key: $KS (password: \$APKMOD_PASSWORD, default "android").
Keep it: an app signed with another key can't update the one you installed. Only modify apps you have the right to.
USAGE
}
key() {
    [ -f "$KS" ] && return 0
    need keytool "Java (OpenJDK 21) (in Development)"
    mkdir -p "$(dirname "$KS")"
    keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" -alias apkmod -keyalg RSA -keysize 2048 \
        -validity 10000 -dname "CN=apkmod, O=AisHub" >/dev/null 2>&1 || die "Could not make a signing key"
    say "Made your signing key: $KS"
}
sign() {
    in="$1"; out="${2:-${1%.apk}-signed.apk}"
    [ -f "$in" ] || die "No such file: $in"
    need apksigner apksigner
    key
    tmp="$out.aligned"
    if command -v zipalign >/dev/null 2>&1; then zipalign -f -p 4 "$in" "$tmp"; else cp "$in" "$tmp"; fi
    apksigner sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" --ks-key-alias apkmod --out "$out" "$tmp"
    rm -f "$tmp" "$out.idsig"
    say "Signed: $out"
}
cmd="${1:-help}"; [ $# -gt 0 ] && shift
case "$cmd" in
    d|decode)
        [ -n "${1:-}" ] || die "Which APK? apkmod d app.apk"
        need apktool Apktool
        dir="${2:-${1%.*}}"
        apktool d -f "$1" -o "$dir"
        say "Decoded into $dir/ - edit it, then: apkmod b $dir" ;;
    b|build)
        [ -d "${1:-}" ] || die "Which folder? apkmod b folder"
        need apktool Apktool
        f="${1%/}"
        apktool b "$f" -o "$f-unsigned.apk"
        sign "$f-unsigned.apk" "$f-mod.apk"
        rm -f "$f-unsigned.apk"
        say "Ready to install: $f-mod.apk (uninstall the original app first: the signature is different)" ;;
    s|sign) [ -n "${1:-}" ] || die "Which APK?"; sign "$1" "${2:-}" ;;
    merge|m)
        [ -n "${1:-}" ] || die "Which split APK? apkmod merge app.apks"
        need apkeditor APKEditor
        o="${1%.*}-merged.apk"
        apkeditor m -i "$1" -o "$o" -f
        sign "$o" "${1%.*}-merged-signed.apk"
        rm -f "$o" ;;
    java|jadx)
        [ -n "${1:-}" ] || die "Which APK?"
        need jadx "JADX decompiler"
        jadx -d "${1%.*}-java" "$1" || true
        say "Java code in ${1%.*}-java/" ;;
    info)
        [ -n "${1:-}" ] || die "Which APK?"
        if command -v aapt >/dev/null 2>&1; then aapt dump badging "$1" | grep -E "^(package|sdkVersion|targetSdkVersion|application-label:|uses-permission|native-code)"
        elif command -v aapt2 >/dev/null 2>&1; then aapt2 dump badging "$1"
        else die "AAPT is missing: install AAPT from the Linux App Store"; fi ;;
    verify) [ -n "${1:-}" ] || die "Which APK?"; need apksigner apksigner; apksigner verify --print-certs -v "$1" ;;
    install) [ -n "${1:-}" ] || die "Which APK?"; need adb "ADB and fastboot"; adb install -r "$1" ;;
    help|-h|--help) usage ;;
    *) usage; exit 1 ;;
esac
APKMOD
    chmod 755 "$b"
    printf '[Desktop Entry]\nType=Application\nName=APK Mod Kit\nComment=Decode, edit, rebuild and sign Android apps (apkmod)\nExec=sh -c "apkmod help; echo; exec bash"\nIcon=apktool\nTerminal=true\nCategories=Development;\n' > "$d/aishub-apkmod.desktop"
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$d" >/dev/null 2>&1
    say "apkmod is ready: type apkmod in a terminal, or open APK Mod Kit in the menu (Development)."
}

# Wine (Hangover) lives in $PREFIX/opt/hangover-wine, out of the menu's sight: its own launchers, and .exe files open with it
wine_launchers() {
    local d="$UH/.local/share/applications/aishub-wine" w="$P/bin/hangover-wine"
    [ -x "$w" ] || return 0
    mkdir -p "$d"
    printf '[Desktop Entry]\nType=Application\nName=Windows programs (Wine)\nComment=Browse and start Windows programs\nExec=%s explorer\nIcon=wine\nTerminal=false\nCategories=System;Emulator;\n' "$w" > "$d/wine-explorer.desktop"
    printf '[Desktop Entry]\nType=Application\nName=Wine configuration\nComment=Windows version, graphics and drives of Wine\nExec=%s winecfg\nIcon=winecfg\nTerminal=false\nCategories=System;Emulator;Settings;\n' "$w" > "$d/wine-config.desktop"
    printf '[Desktop Entry]\nType=Application\nName=Run with Wine\nComment=Start a Windows program\nExec=%s start /unix %%f\nIcon=wine\nTerminal=false\nNoDisplay=true\nMimeType=application/x-ms-dos-executable;application/x-msdownload;application/vnd.microsoft.portable-executable;application/x-msi;application/x-ms-shortcut;\n' "$w" > "$d/wine-run.desktop"
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$UH/.local/share/applications" >/dev/null 2>&1
    say "Wine is in the menu (System). Double-tap a .exe file in the file manager to start it."
}

PROTECTED=" bash apt dpkg coreutils termux-tools termux-exec termux-keyring dbus aishub-termux-x11 sudo systemd libc6 base-files "
cmd_store_remove() {
    [ $# -eq 1 ] || die "Remove one package at a time"
    local p="$1" flags
    case "$p" in ghdeb:*) p="${p##*/}" ;; *) valid_pkg "$p" ;; esac # GitHub .deb apps: remove by their package name
    installed "$p" || die "$p is not installed"
    if is_npm_app "$p"; then npm_app_remove "$p"; return 0; fi
    case "$PROTECTED" in *" $p "*) die "$p is part of the Linux system itself and can't be removed here" ;; esac
    flags="$(dpkg-query -W -f='${Essential} ${Priority}' "$p" 2>/dev/null)"
    case "$flags" in yes*|*required*) die "$p is part of the Linux system itself and can't be removed here" ;; esac
    say "Removing $p…"
    # shellcheck disable=SC2086
    apt-get remove -y $KEEP "$p" || die "Could not remove $p"
    apt-get autoremove -y >/dev/null 2>&1
    after_remove "$p"
    say "✓ Removed $p"
}

# ---------------- Linux distributions without root (proot-distro) ----------------

distro_image() { case "$1" in debian) echo debian:stable ;; kali) echo kalilinux/kali-rolling ;; ubuntu) echo ubuntu:24.04 ;; *) return 1 ;; esac; }
distro_label() { case "$1" in debian) echo Debian ;; kali) echo "Kali Linux" ;; ubuntu) echo Ubuntu ;; *) echo "$1" ;; esac; }
distro_icon() { case "$1" in kali) echo distributor-logo-kali-linux ;; *) echo "distributor-logo-$1" ;; esac; }
container() { echo "aishub-$1"; }
rootfs() { echo "$PD/aishub-$1/rootfs"; }
need_termux() { [ "$RUNTIME" = termux ] || die "Linux distributions without root run in Ai'sHub's own Linux environment, not in the Ubuntu chroot"; }
valid_distro() { distro_image "$1" >/dev/null || die "Unknown distribution: $1 (debian, kali or ubuntu)"; }
has_distro() { [ -x "$(rootfs "$1")/usr/bin/apt-get" ]; }

# Runs a bash script inside a distribution as root, with a clean environment (no Termux PATH)
in_distro() {
    local id="$1"
    proot-distro login "$(container "$id")" --shared-tmp -- /usr/bin/env -i HOME=/root TERM=dumb LANG=C.UTF-8 \
        DEBIAN_FRONTEND=noninteractive PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /bin/bash -c "$2"
}
# Runs a command of this script inside a distribution (store search, install, …)
self_in() {
    local id="$1" r a="" x
    shift
    r="$(rootfs "$id")"
    mkdir -p "$r/usr/local/bin" && cp -f "$SELF" "$r/usr/local/bin/aishub-linux" && chmod 755 "$r/usr/local/bin/aishub-linux" \
        || die "Could not copy the toolkit into $(distro_label "$id")"
    for x in "$@"; do a="$a $(printf '%q' "$x")"; done
    in_distro "$id" "AISHUB_RUNTIME=distro bash /usr/local/bin/aishub-linux$a"
}

cmd_distro_status() {
    local id
    [ "$RUNTIME" = termux ] || { say "supported=no"; return 0; }
    say "supported=yes"
    command -v proot-distro >/dev/null 2>&1 && say "prootdistro=yes" || say "prootdistro=no"
    for id in debian kali ubuntu; do
        has_distro "$id" && say "$id=yes" || say "$id=no"
    done
}

cmd_distro_install() {
    need_termux
    local id="${1:-}" bundle="${2:-}" c r label
    valid_distro "$id"
    c="$(container "$id")"; r="$(rootfs "$id")"; label="$(distro_label "$id")"
    # proot-distro 5 installs the official images from Docker Hub; an older one can't, so it is brought up to date
    say "Installing proot-distro…"
    apt_install proot proot-distro
    if ! has_distro "$id"; then
        if [ -d "$PD/$c" ]; then
            say "Removing an unfinished install of $label…"
            yes | proot-distro remove "$c" >/dev/null 2>&1
            rm -rf "${PD:?}/$c"
        fi
        if [ -n "$bundle" ] && [ -f "$bundle" ]; then
            # the rootfs that ships inside the APK (copied out by the app): nothing to download
            say "Installing $label from the copy built into Ai'sHub…"
            proot-distro install -n "$c" "$bundle" || die "proot-distro could not install $label"
        else
            say "Downloading $label ($(distro_image "$id"))…"
            proot-distro install -n "$c" "$(distro_image "$id")" || die "proot-distro could not install $label"
        fi
        has_distro "$id" || die "The install finished, but $label can't be used"
    fi
    say "Setting up $label for the desktop…"
    in_distro "$id" "dpkg --configure -a >/dev/null 2>&1; apt-get update && apt-get install -y --no-install-recommends $KEEP ca-certificates dbus-x11 x11-utils xdg-utils libgl1-mesa-dri mesa-utils fonts-dejavu-core" \
        || die "Could not set up $label"
    cmd_distro_sync "$id"
    say "✓ $label is ready. Its apps are in the desktop's menu under \"$label apps\"."
}

cmd_distro_remove() {
    need_termux
    local id="${1:-}"
    valid_distro "$id"
    command -v proot-distro >/dev/null 2>&1 || die "proot-distro is not installed"
    say "Removing $(distro_label "$id") and everything installed in it…"
    yes | proot-distro remove "$(container "$id")" || die "proot-distro could not remove it"
    rm -rf "$UH/.local/share/applications/aishub-$id" "$UH/.config/menus/applications-merged/aishub-$id.menu" \
        "$UH/.local/share/desktop-directories/aishub-$id.directory"
    say "✓ Removed $(distro_label "$id")"
}

# An icon of a distribution's app, as a file the desktop (outside the distribution) can read
resolve_icon() {
    local r="$1" i="$2" d e
    [ -n "$i" ] || { echo application-x-executable; return; }
    case "$i" in
        /*) [ -f "$r$i" ] && { echo "$r$i"; return; }
            i="$(basename "$i")"; i="${i%.*}" ;;
    esac
    for d in 256x256 128x128 96x96 64x64 48x48 scalable; do
        for e in png svg; do
            [ -f "$r/usr/share/icons/hicolor/$d/apps/$i.$e" ] && { echo "$r/usr/share/icons/hicolor/$d/apps/$i.$e"; return; }
        done
    done
    for e in png svg xpm; do
        [ -f "$r/usr/share/pixmaps/$i.$e" ] && { echo "$r/usr/share/pixmaps/$i.$e"; return; }
    done
    echo "$i"
}

# The distribution's apps in the desktop's menu (its own submenu): launchers that start them through proot-distro
cmd_distro_sync() {
    need_termux
    local id="${1:-}" r c label dir run f name ex icon n=0
    valid_distro "$id"
    r="$(rootfs "$id")"; c="$(container "$id")"; label="$(distro_label "$id")"
    dir="$UH/.local/share/applications/aishub-$id"
    run="$UH/.local/bin/aishub-distro-run"
    mkdir -p "$dir" "$UH/.local/bin" "$UH/.config/menus/applications-merged" "$UH/.local/share/desktop-directories"
    rm -f "$dir"/*.desktop
    cat > "$run" <<EOF
#!$SH
# Ai'sHub: runs a program of a Linux distribution (a proot-distro container) on the desktop
c="\$1"; shift
exec proot-distro login "\$c" --shared-tmp -e DISPLAY="\${DISPLAY:-:0}" -e PULSE_SERVER="\${PULSE_SERVER:-127.0.0.1}" -- "\$@"
EOF
    chmod 755 "$run"
    if ! has_distro "$id"; then
        rm -f "$UH/.config/menus/applications-merged/aishub-$id.menu"
        say "synced=0"
        return 0
    fi
    for f in "$r"/usr/share/applications/*.desktop; do
        [ -f "$f" ] || continue
        grep -qi '^NoDisplay=true' "$f" && continue
        grep -qi '^Terminal=true' "$f" && continue
        name="$(sed -n 's/^Name=//p' "$f" | head -n1)"
        ex="$(sed -n 's/^Exec=//p' "$f" | head -n1 | sed -e 's/ *%[fFuUdDnNickvm]//g')"
        icon="$(resolve_icon "$r" "$(sed -n 's/^Icon=//p' "$f" | head -n1)")"
        [ -n "$name" ] && [ -n "$ex" ] || continue
        printf '%s\n' '[Desktop Entry]' 'Version=1.0' 'Type=Application' "Name=$name ($label)" "Comment=$label app" \
            "Exec=$run $c $ex" "Icon=$icon" 'Terminal=false' "Categories=X-AiShub-$id;" > "$dir/$(basename "$f")"
        n=$((n + 1))
    done
    cat > "$UH/.config/menus/applications-merged/aishub-$id.menu" <<EOF
<!DOCTYPE Menu PUBLIC "-//freedesktop//DTD Menu 1.0//EN" "http://www.freedesktop.org/standards/menu-spec/1.0/menu.dtd">
<Menu>
  <Name>Applications</Name>
  <Menu>
    <Name>$label apps</Name>
    <Directory>aishub-$id.directory</Directory>
    <Include><Category>X-AiShub-$id</Category></Include>
  </Menu>
</Menu>
EOF
    printf '%s\n' '[Desktop Entry]' 'Type=Directory' "Name=$label apps" "Icon=$(distro_icon "$id")" \
        > "$UH/.local/share/desktop-directories/aishub-$id.directory"
    say "synced=$n"
}

# distro <id> <command> [args]: a store command inside a distribution, then its menu is synced
cmd_distro() {
    need_termux
    local id="${1:-}" sub="${2:-}"
    valid_distro "$id"
    has_distro "$id" || die "$(distro_label "$id") is not installed"
    shift 2 || die "No command given"
    case "$sub" in
        store-search|store-installed|store-status|pkg-size) self_in "$id" "$sub" "$@" ;;
        store-install|store-remove)
            self_in "$id" "$sub" "$@"; local rc=$?
            cmd_distro_sync "$id" >/dev/null
            return $rc ;;
        *) die "Not a store command: $sub" ;;
    esac
}

# ---------------- desktop snapshots ----------------

SNAP_ITEMS=".config .local .themes .icons .fonts Desktop .bashrc .profile .gtkrc-2.0 .Xresources"

cmd_snapshot_create() {
    local label stamp f items="" i
    label="$(printf '%s' "${*:-snapshot}" | tr -c 'A-Za-z0-9._-' '_' | cut -c1-40)"
    stamp="$(date +%Y%m%d-%H%M%S)"
    f="$SNAP/$stamp--$label.tar.gz"
    mkdir -p "$SNAP"
    cd "$UH" || die "No home folder"
    for i in $SNAP_ITEMS; do
        if [ -e "$i" ] || [ -L "$i" ]; then items="$items $i"; fi
    done
    [ -n "$items" ] || die "There are no desktop settings to save yet"
    say "Saving your desktop's settings, menus, launchers and Desktop folder…"
    # shellcheck disable=SC2086
    if tar -czf "$f.part" --exclude='.local/share/Trash' --exclude='.local/lib' --exclude='.local/share/virtualenvs' \
        --exclude='.local/share/pnpm' --exclude='.cache' $items 2>/dev/null || [ -s "$f.part" ]; then
        mv -f "$f.part" "$f"
        say "✓ Saved $(basename "$f") ($(du -h "$f" | cut -f1))"
    else
        rm -f "$f.part"
        die "Could not save the snapshot"
    fi
}

cmd_snapshot_list() {
    local f
    for f in "$SNAP"/*.tar.gz; do
        [ -f "$f" ] || continue
        printf 'SNAP\t%s\t%s\t%s\n' "$(basename "$f")" "$(stat -c %s "$f")" "$(stat -c %Y "$f")"
    done
}

snap_file() {
    case "${1:-}" in ''|*/*|.*) die "Not a snapshot: ${1:-}" ;; esac
    [ -f "$SNAP/$1" ] || die "No snapshot named $1"
    echo "$SNAP/$1"
}

cmd_snapshot_restore() {
    local f
    f="$(snap_file "${1:-}")" || exit 1
    say "Restoring $(basename "$f")…"
    tar -xzf "$f" -C "$UH" || die "Could not restore the snapshot"
    say "✓ Restored. Start the desktop again to see it."
}

cmd_snapshot_delete() {
    local f
    f="$(snap_file "${1:-}")" || exit 1
    rm -f "$f" && say "✓ Deleted $(basename "$f")"
}

# ---------------- storage ----------------

kb() { du -sk "$@" 2>/dev/null | awk '{s += $1} END {print s + 0}'; }

# One nice'd walk of a tree at a fixed depth: the storage screen used to run a du per row (about 25 walks
# over a full install), which alone made the phone hot. Everything else in cmd_storage is arithmetic on this.
du_tree() { # du_tree DIR DEPTH [extra du args...]
    local d="$1" n="$2"
    shift 2
    if command -v nice >/dev/null 2>&1; then
        nice -n 10 du -k --max-depth="$n" "$@" "$d" 2>/dev/null
    else
        du -k --max-depth="$n" "$@" "$d" 2>/dev/null
    fi
}

cmd_storage() {
    local duout
    if [ "$RUNTIME" = termux ]; then
        # prefix without the proot tree (walked on its own, depth 2 reaches every container), Home at depth 3
        # (reaches the trash) — three walks total, each file visited once, all at lower priority
        duout="$(du_tree "$P" 3 --exclude=var/lib/proot-distro; du_tree "$P/var/lib/proot-distro" 2; du_tree "$UH" 3)"
    else
        duout="$(du_tree / 3 -x --exclude=/home --exclude=/root --exclude=/proc --exclude=/sys --exclude=/dev \
            --exclude=/sdcard --exclude=/storage --exclude=/data --exclude=/mnt --exclude=/tmp; du_tree "$UH" 3)"
    fi
    # every row the screen shows, from the walk above (missing paths are 0, like the old per-row du did)
    printf '%s\n' "$duout" | awk -v RT="$RUNTIME" -v P="$P" -v PD="$PD" -v UH="$UH" -v SNAP="$SNAP" '
        /^[0-9]/ { path = $0; sub(/^[0-9]+[ \t]+/, "", path); sz[path] = $1 }
        function size(p) { return (p in sz) ? sz[p] + 0 : 0 }
        END {
            if (RT == "termux") {
                proot = size(P "/var/lib/proot-distro")
                printf "system=%d\n", size(P) - size(P "/var/cache/apt")
                printf "apt_cache=%d\n", size(P "/var/cache/apt")
                printf "distro_debian=%d\n", size(PD "/aishub-debian")
                printf "distro_kali=%d\n", size(PD "/aishub-kali")
                printf "distro_ubuntu=%d\n", size(PD "/aishub-ubuntu")
                other = 0
                pre = PD "/"
                for (p in sz) if (index(p, pre) == 1) {
                    rest = substr(p, length(pre) + 1)
                    if (index(rest, "/") == 0 && rest !~ /^aishub-(debian|kali|ubuntu)$/) other += sz[p]
                }
                printf "containers_other=%d\n", (other > 0 ? other : 0)
                pc = proot - size(PD)
                printf "proot_cache=%d\n", (pc > 0 ? pc : 0)
                printf "tmp=%d\n", size(P "/tmp")
            } else {
                excl = size("/home") + size("/root") + size("/proc") + size("/sys") + size("/dev") + \
                    size("/sdcard") + size("/storage") + size("/data") + size("/mnt") + size("/tmp")
                sys = size("/") - excl - size("/var/cache/apt")
                printf "system=%d\n", (sys > 0 ? sys : 0)
                printf "apt_cache=%d\n", size("/var/cache/apt")
                printf "tmp=%d\n", size(P "/tmp")
            }
            printf "home=%d\n", size(UH) - size(SNAP)
            printf "trash=%d\n", size(UH "/.local/share/Trash")
            printf "logs=%d\n", size(UH "/logs")
            printf "snapshots=%d\n", size(SNAP)
        }'
    # the biggest folders inside Home (top 10, at least 1 MB each): the home number alone can not be acted on
    printf '%s\n' "$duout" | awk -v UH="$UH" -v SNAP="$SNAP" '
        /^[0-9]/ { path = $0; sub(/^[0-9]+[ \t]+/, "", path); sz[path] = $1 }
        END {
            pre = UH "/"
            for (p in sz) {
                if (index(p, pre) != 1) continue
                rest = substr(p, length(pre) + 1)
                if (index(rest, "/") != 0 || p == SNAP || sz[p] < 1024) continue
                name = rest
                gsub(/[^A-Za-z0-9._-]/, "_", name)
                printf "homepart_%s=%d\n", name, sz[p]
            }
        }' | sort -t= -k2,2nr | head -n 10
    df -Pk "$UH" 2>/dev/null | awk 'NR == 2 {print "free=" $4; print "total=" $2}'
}

# Free space without losing anything: only caches the system rebuilds by itself. Runs automatically when free space
# runs low (the app decides, at most once a day); never touches anything the user saved.
cmd_storage_autoclean() {
    local aptc before dl=0 freed
    if [ "$RUNTIME" = termux ]; then aptc="$P/var/cache/apt"; else aptc="/var/cache/apt"; fi
    before=$(kb "$aptc")
    if [ "$RUNTIME" = termux ]; then
        dl=$(kb "$P/var/lib/proot-distro/dlcache")
        rm -rf "$P/var/lib/proot-distro/dlcache"
    fi
    apt-get clean >/dev/null 2>&1
    freed=$((before - $(kb "$aptc") + dl))
    [ "$freed" -lt 0 ] && freed=0
    say "freed=$freed"
    say "✓ Cache cleanup done (downloaded packages only — nothing you saved was touched)"
}

cmd_storage_clean() {
    say "Removing downloaded package files…"
    apt-get clean
    if [ "$RUNTIME" = termux ]; then
        rm -rf "$P/var/lib/proot-distro/dlcache"
        if command -v proot-distro >/dev/null 2>&1; then
            proot-distro list --image -q 2>/dev/null | while IFS= read -r i; do
                [ -n "$i" ] && proot-distro remove --image "$i" >/dev/null 2>&1
            done
        fi
    fi
    say "Emptying the trash…"
    rm -rf "$UH/.local/share/Trash"
    say "Removing session logs…"
    rm -f "$UH/logs"/*.log 2>/dev/null
    say "✓ Cleaned up"
}

# ---------------- touch-friendly desktop profile (XFCE) ----------------

cmd_profile_deps() {
    if [ "$RUNTIME" = termux ]; then
        termux_repos
        apt_install devilspie2 papirus-icon-theme ttf-dejavu
    else
        apt_install devilspie2 papirus-icon-theme fonts-dejavu-core
    fi
    say "✓ Installed the window fitting helper and the Papirus icons"
}

cmd_profile_set() {
    mkdir -p "$UH/.config/aishub"
    case "${1:-}" in
        on|off) echo "$1" > "$UH/.config/aishub/touch-profile" ;;
        *) die "on or off" ;;
    esac
    [ "$RUNTIME" = chroot ] && [ -n "${AISHUB_USER:-}" ] && chown -R "$AISHUB_USER": "$UH/.config/aishub" 2>/dev/null
    say "profile=$1"
}

cmd_profile_status() {
    say "profile=$(cat "$UH/.config/aishub/touch-profile" 2>/dev/null || echo off)"
    say "applied=$(cut -d: -f1 "$UH/.config/aishub/touch-profile.applied" 2>/dev/null || echo off)"
    command -v devilspie2 >/dev/null 2>&1 && say "helper=yes" || say "helper=no"
}

XFCONF_FILES="xfce4-panel.xml xfce4-desktop.xml xfwm4.xml xsettings.xml xfce4-terminal.xml"

launcher() { # launcher <dir> <file> <name> <exec> <icon>
    mkdir -p "$1"
    printf '%s\n' '[Desktop Entry]' 'Version=1.0' 'Type=Application' "Name=$3" "Exec=$4" "Icon=$5" 'StartupNotify=true' 'Terminal=false' > "$1/$2"
}

profile_apply() {
    local x="$UH/.config/xfce4/xfconf/xfce-perchannel-xml" b="$UH/.config/aishub/xfconf-backup"
    local panel="$UH/.config/xfce4/panel" pinned="$UH/.local/share/applications/aishub-android/pinned.list"
    local icons="" f safe ids="" n=30 extra=""
    mkdir -p "$x"
    if [ ! -d "$b" ]; then
        mkdir -p "$b"
        for f in $XFCONF_FILES; do [ -f "$x/$f" ] && cp -f "$x/$f" "$b/$f"; done
    fi
    if [ -d "$P/share/icons/Papirus" ] || [ -d /usr/share/icons/Papirus ]; then
        icons='<property name="IconThemeName" type="string" value="Papirus"/>'
    fi
    # the dock: menu, terminal, files, browser, then the Android apps pinned in Ai'sHub
    rm -rf "$panel"/launcher-2[1-3] "$panel"/launcher-3[0-9]
    launcher "$panel/launcher-21" aishub-terminal.desktop Terminal "exo-open --launch TerminalEmulator" utilities-terminal
    launcher "$panel/launcher-22" aishub-files.desktop Files "exo-open --launch FileManager %u" system-file-manager
    launcher "$panel/launcher-23" aishub-browser.desktop "Web Browser" "exo-open --launch WebBrowser %u" web-browser
    if [ -f "$pinned" ]; then
        while IFS= read -r safe; do
            [ -n "$safe" ] && [ -f "$UH/.local/share/applications/aishub-android/$safe.desktop" ] || continue
            [ $n -le 37 ] || break
            mkdir -p "$panel/launcher-$n"
            cp -f "$UH/.local/share/applications/aishub-android/$safe.desktop" "$panel/launcher-$n/aishub-android-$safe.desktop"
            ids="$ids<value type=\"int\" value=\"$n\"/>"
            extra="$extra<property name=\"plugin-$n\" type=\"string\" value=\"launcher\"><property name=\"items\" type=\"array\"><value type=\"string\" value=\"aishub-android-$safe.desktop\"/></property></property>"
            n=$((n + 1))
        done < "$pinned"
    fi
    cat > "$x/xfce4-panel.xml" <<EOF
<?xml version="1.1" encoding="UTF-8"?>

<channel name="xfce4-panel" version="1.0">
  <property name="configver" type="int" value="2"/>
  <property name="panels" type="array">
    <value type="int" value="1"/>
    <value type="int" value="2"/>
    <property name="panel-1" type="empty">
      <property name="position" type="string" value="p=6;x=0;y=0"/>
      <property name="length" type="uint" value="100"/>
      <property name="position-locked" type="bool" value="true"/>
      <property name="size" type="uint" value="44"/>
      <property name="icon-size" type="uint" value="28"/>
      <property name="plugin-ids" type="array">
        <value type="int" value="2"/>
        <value type="int" value="3"/>
        <value type="int" value="4"/>
        <value type="int" value="5"/>
      </property>
    </property>
    <property name="panel-2" type="empty">
      <property name="position" type="string" value="p=10;x=0;y=0"/>
      <property name="length" type="uint" value="100"/>
      <property name="position-locked" type="bool" value="true"/>
      <property name="autohide-behavior" type="uint" value="1"/>
      <property name="size" type="uint" value="88"/>
      <property name="icon-size" type="uint" value="60"/>
      <property name="plugin-ids" type="array">
        <value type="int" value="20"/>
        <value type="int" value="21"/>
        <value type="int" value="22"/>
        <value type="int" value="23"/>
        $ids
        <value type="int" value="24"/>
      </property>
    </property>
  </property>
  <property name="plugins" type="empty">
    <property name="plugin-2" type="string" value="tasklist">
      <property name="show-labels" type="bool" value="false"/>
      <property name="grouping" type="uint" value="1"/>
      <property name="flat-buttons" type="bool" value="true"/>
    </property>
    <property name="plugin-3" type="string" value="separator">
      <property name="expand" type="bool" value="true"/>
      <property name="style" type="uint" value="0"/>
    </property>
    <property name="plugin-4" type="string" value="systray"/>
    <property name="plugin-5" type="string" value="clock"/>
    <property name="plugin-20" type="string" value="applicationsmenu">
      <property name="show-button-title" type="bool" value="false"/>
    </property>
    <property name="plugin-21" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="aishub-terminal.desktop"/></property>
    </property>
    <property name="plugin-22" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="aishub-files.desktop"/></property>
    </property>
    <property name="plugin-23" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="aishub-browser.desktop"/></property>
    </property>
    $extra
    <property name="plugin-24" type="string" value="separator">
      <property name="expand" type="bool" value="false"/>
      <property name="style" type="uint" value="0"/>
    </property>
  </property>
</channel>
EOF
    cat > "$x/xfwm4.xml" <<'EOF'
<?xml version="1.1" encoding="UTF-8"?>

<channel name="xfwm4" version="1.0">
  <property name="general" type="empty">
    <property name="theme" type="string" value="Default-hdpi"/>
    <property name="title_font" type="string" value="Sans Bold 11"/>
    <property name="button_layout" type="string" value="O|HMC"/>
    <property name="placement_ratio" type="int" value="100"/>
    <property name="tile_on_move" type="bool" value="true"/>
    <property name="snap_to_border" type="bool" value="true"/>
    <property name="wrap_windows" type="bool" value="false"/>
    <property name="easy_click" type="string" value="Alt"/>
    <property name="show_dock_shadow" type="bool" value="false"/>
  </property>
</channel>
EOF
    cat > "$x/xsettings.xml" <<EOF
<?xml version="1.1" encoding="UTF-8"?>

<channel name="xsettings" version="1.0">
  <property name="Xft" type="empty">
    <property name="DPI" type="int" value="140"/>
    <property name="Antialias" type="int" value="1"/>
    <property name="HintStyle" type="string" value="hintslight"/>
    <property name="RGBA" type="string" value="rgb"/>
  </property>
  <property name="Net" type="empty">
    <property name="ThemeName" type="string" value="Adwaita"/>
    $icons
    <property name="CursorSize" type="int" value="32"/>
  </property>
  <property name="Gtk" type="empty">
    <property name="CursorThemeSize" type="int" value="32"/>
    <property name="FontName" type="string" value="Sans 12"/>
    <property name="MonospaceFontName" type="string" value="DejaVu Sans Mono 10"/>
  </property>
</channel>
EOF
    cat > "$x/xfce4-terminal.xml" <<'EOF'
<?xml version="1.1" encoding="UTF-8"?>

<channel name="xfce4-terminal" version="1.0">
  <property name="font-use-system" type="bool" value="false"/>
  <property name="font-name" type="string" value="DejaVu Sans Mono 10"/>
</channel>
EOF
    # Android's own fonts are visible too, and "monospace" can pick a proportional one: terminals then look broken
    mkdir -p "$UH/.config/fontconfig/conf.d"
    cat > "$UH/.config/fontconfig/conf.d/60-aishub-monospace.conf" <<'EOF'
<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
<!-- Managed by Ai'sHub's touch-friendly desktop profile -->
<fontconfig>
  <alias binding="strong">
    <family>monospace</family>
    <prefer><family>DejaVu Sans Mono</family></prefer>
  </alias>
</fontconfig>
EOF
    # every normal window opens maximized, so apps never open wider than a phone screen
    mkdir -p "$UH/.config/devilspie2" "$UH/.config/autostart"
    cat > "$UH/.config/devilspie2/aishub-maximize.lua" <<'EOF'
-- Managed by Ai'sHub: dialogs, menus and splash screens keep their own size.
if get_window_type() == "WINDOW_TYPE_NORMAL" then
  if get_screen_geometry then
    local screen_w, screen_h = get_screen_geometry()
    local w = math.floor(screen_w * 0.9)
    local h = math.floor(screen_h * 0.8)
    set_window_geometry(math.floor((screen_w - w) / 2), math.floor((screen_h - h) / 2), w, h)
  end
  maximize()
end
EOF
    printf '%s\n' '[Desktop Entry]' 'Type=Application' "Name=Ai'sHub window fitting" 'Comment=Maximize new windows on small screens' \
        "Exec=sh -c 'command -v devilspie2 >/dev/null 2>&1 && exec devilspie2'" 'OnlyShowIn=XFCE;' 'NoDisplay=true' \
        > "$UH/.config/autostart/aishub-automax.desktop"
}

profile_restore() {
    local x="$UH/.config/xfce4/xfconf/xfce-perchannel-xml" b="$UH/.config/aishub/xfconf-backup" f
    for f in $XFCONF_FILES; do
        rm -f "$x/$f"
        [ -f "$b/$f" ] && cp -f "$b/$f" "$x/$f"
    done
    rm -rf "$b" "$UH/.config/autostart/aishub-automax.desktop" "$UH/.config/devilspie2/aishub-maximize.lua" \
        "$UH/.config/fontconfig/conf.d/60-aishub-monospace.conf"
}

# Run as the desktop's user right before its session starts (the session scripts call it)
cmd_session_prep() {
    local desktop="${1:-XFCE}" want applied sum
    mkdir -p "$UH/.config/aishub"
    [ "$desktop" = XFCE ] || return 0
    want="$(cat "$UH/.config/aishub/touch-profile" 2>/dev/null || echo off)"
    applied="$(cat "$UH/.config/aishub/touch-profile.applied" 2>/dev/null || echo off)"
    sum="$(md5sum "$UH/.local/share/applications/aishub-android/pinned.list" 2>/dev/null | cut -c1-12)"
    if [ "$want" = on ] && [ "$applied" != "on:v1:$sum" ]; then
        profile_apply && echo "on:v1:$sum" > "$UH/.config/aishub/touch-profile.applied"
    elif [ "$want" != on ] && [ "$applied" != off ]; then
        profile_restore
        echo off > "$UH/.config/aishub/touch-profile.applied"
    fi
    return 0
}

# ---------------- main ----------------

# ---------------- web apps (launchers that open a website) ----------------

WEBDIR="$UH/.local/share/applications/aishub-web"

# ~/.local/bin/aishub-android-open: asks Ai'sHub to open an Android app or a web address on the phone (the same file
# Ai'sHub writes when it adds Android apps to the desktop)
android_open_helper() {
    local f="$UH/.local/bin/aishub-android-open" dir
    [ -x "$f" ] && return 0
    if [ "$RUNTIME" = termux ]; then dir="$P/tmp/aishub-launch"; mkdir -p "$dir"; else dir=/tmp/.X11-unix; fi
    mkdir -p "$UH/.local/bin"
    {
        printf '#!%s\n' "$SH"
        printf "# Ai'sHub: opens an Android app from the Linux desktop (Ai'sHub picks the request up and starts the app)\n"
        printf '[ -n "${1:-}" ] || exit 2\n'
        printf "f='%s'/.aishub-launch-\$\$-\$(date +%%s)\n" "$dir"
        printf 'printf '"'"'%%s\\n'"'"' "$1" > "$f.part" && mv -f "$f.part" "$f"\n'
    } > "$f"
    chmod 755 "$f"
}

web_open_helper() {
    local f="$UH/.local/bin/aishub-web-open"
    mkdir -p "$UH/.local/bin"
    cat > "$f" <<EOF
#!$SH
# Ai'sHub: opens a web app, in a Linux browser or (android) in the phone's browser
url="\${1:-}"; where="\${2:-linux}"
[ -n "\$url" ] || exit 2
if [ "\$where" = android ] && [ -x "$UH/.local/bin/aishub-android-open" ]; then
    exec "$UH/.local/bin/aishub-android-open" "\$url"
fi
for b in firefox firefox-esr chromium chromium-browser epiphany falkon netsurf-gtk netsurf dillo; do
    command -v "\$b" >/dev/null 2>&1 && exec "\$b" "\$url"
done
[ -x "$UH/.local/bin/aishub-android-open" ] && exec "$UH/.local/bin/aishub-android-open" "\$url"
exec xdg-open "\$url"
EOF
    chmod 755 "$f"
}

cmd_webapp_list() {
    local f
    for f in "$WEBDIR"/*.desktop; do
        [ -f "$f" ] || continue
        printf 'WEB\t%s\n' "$(basename "$f" .desktop)"
    done
}

# webapp-add ID NAME URL ICON android|linux CATEGORIES
cmd_webapp_add() {
    [ $# -ge 5 ] || die "Usage: webapp-add id name url icon android|linux [categories]"
    local id="$1" name="$2" url="$3" icon="$4" where="$5" cats="${6:-Network;}"
    case "$id" in ''|*[!a-z0-9-]*) die "Not a web app id: $id" ;; esac
    case "$url" in https://*) ;; *) die "Only https addresses: $url" ;; esac
    case "$url$icon$cats" in *[!A-Za-z0-9./?=_:#\&@~+,\;-]*) die "Unsupported characters in $url" ;; esac
    case "$where" in android|linux) ;; *) die "android or linux, not $where" ;; esac
    name="$(printf '%s' "$name" | tr -d '\n\r')"
    android_open_helper
    web_open_helper
    mkdir -p "$WEBDIR"
    printf '[Desktop Entry]\nType=Application\nName=%s\nComment=%s\nExec=%s %s %s\nIcon=%s\nTerminal=false\nCategories=%s\n' \
        "$name" "Web app ($url)" "$UH/.local/bin/aishub-web-open" "$url" "$where" "$icon" "$cats" > "$WEBDIR/$id.desktop"
    say "✓ $name is in the desktop's menu"
}

cmd_webapp_remove() {
    local id="${1:-}"
    case "$id" in ''|*[!a-z0-9-]*) die "Not a web app id: $id" ;; esac
    rm -f "$WEBDIR/$id.desktop"
    say "✓ Removed"
}

CMD="${1:-help}"
[ $# -gt 0 ] && shift
case "$CMD" in
    gpu-status) cmd_gpu_status ;;
    gpu-install) cmd_gpu_install ;;
    gpu-test) cmd_gpu_test ;;
    store-search) cmd_store_search "$@" ;;
    store-installed) cmd_store_installed ;;
    store-status) cmd_store_status "$@" ;;
    pkg-size) cmd_pkg_size "$@" ;;
    store-install) cmd_store_install "$@" ;;
    store-remove) cmd_store_remove "$@" ;;
    distro-status) cmd_distro_status ;;
    distro-install) cmd_distro_install "$@" ;;
    distro-remove) cmd_distro_remove "$@" ;;
    distro-sync) cmd_distro_sync "$@" ;;
    distro) cmd_distro "$@" ;;
    snapshot-create) cmd_snapshot_create "$@" ;;
    snapshot-list) cmd_snapshot_list ;;
    snapshot-restore) cmd_snapshot_restore "$@" ;;
    snapshot-delete) cmd_snapshot_delete "$@" ;;
    storage) cmd_storage ;;
    storage-clean) cmd_storage_clean ;;
    storage-autoclean) cmd_storage_autoclean ;;
    profile-deps) cmd_profile_deps ;;
    profile-set) cmd_profile_set "$@" ;;
    profile-status) cmd_profile_status ;;
    session-prep) cmd_session_prep "$@" ;;
    webapp-list) cmd_webapp_list ;;
    webapp-add) cmd_webapp_add "$@" ;;
    webapp-remove) cmd_webapp_remove "$@" ;;
    *)
        say "Ai'sHub Linux desktop toolkit. Commands: gpu-status gpu-install gpu-test store-search store-installed"
        say "store-status store-install store-remove pkg-size distro-status distro-install distro-remove distro-sync distro"
        say "snapshot-create snapshot-list snapshot-restore snapshot-delete storage storage-clean storage-autoclean profile-deps"
        say "profile-set profile-status session-prep webapp-list webapp-add webapp-remove"
        [ "$CMD" = help ] || exit 2 ;;
esac
