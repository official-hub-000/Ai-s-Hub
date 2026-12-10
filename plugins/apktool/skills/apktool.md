---
name: Apktool — decode and rebuild APKs
description: Decode an APK into smali and readable resources with Apktool or Ai'sHub's apkmod, edit it, rebuild and sign it; where each install lives (apt, Termux, REA's jar), the one-command apkmod flow, frameworks, split APKs and signing rules.
---

# Apktool — decode and rebuild APKs

**Follow this skill as closely as you can.** Apktool decodes an APK into smali code and readable resources,
lets you edit them, and builds a working APK again. Ai'sHub adds **apkmod**, a helper that does the whole
decode → rebuild → sign loop in one command. Only modify apps the user has the right to modify.

## 1. See what's already installed (run this first)

```sh
command -v apkmod; command -v apktool; command -v apksigner; command -v zipalign
```

Available installs, best first:

| Where | What you get |
| --- | --- |
| **REA** (Settings → REA, `APKTOOL` component) | the official Apktool jar in the container (`/usr/local/bin/apktool`), plus REA's android MCP tools (`decode_android_resources`, `inspect_apktool_client`, …) — prefer those MCP tools for *analysis* questions |
| **apkmod** (comes with the store's Apktool: Linux App Store → Android modding) | `apkmod d` / `apkmod b` / `apkmod merge` — decode, rebuild **and sign**, join split APKs |
| **plain `apktool`** (apt / Termux package) | the classic CLI; you handle signing yourself |

### If nothing is there — install (ask the user first)

- Debian / Kali / Ubuntu container or chroot (root): `apt-get update && apt-get install -y apktool apksigner`
- Termux's own Linux: `pkg install apktool` (enable x11/tur repos first if pkg says not found)
- Or: **Linux App Store → Android modding → Apktool** — one tap, and it adds apkmod too
- Or: **Settings → REA → Apktool** component — the official jar (needs the REA container)

## 2. The workflows

### apkmod (prefer it when present — it signs for you)

```sh
apkmod d app.apk          # decode into a folder
# …edit smali / resources…
apkmod b app              # rebuild the folder AND sign the result
apkmod merge parts/ out.apk   # join split APKs
```

### plain Apktool

```sh
apktool d app.apk -o app-src        # decode (-f to overwrite an old folder)
# …edit app-src/smali and app-src/res…
apktool b app-src -o app-rebuilt.apk
```

Signing (when apkmod isn't around): zipalign first, then sign — a keystore can be made once and reused:

```sh
zipalign -p 4 app-rebuilt.apk app-aligned.apk
keytool -genkeypair -keystore user.jks -storepass android -keypass android \
  -alias key -dname "CN=AI" -validity 10000   # only if no keystore exists yet
apksigner sign --ks user.jks --ks-pass pass:android --out app-signed.apk app-aligned.apk
apksigner verify app-signed.apk
```

## 3. Pitfalls

- **Resources fail to rebuild**: decode again with `apktool d -r` (keep resources raw), or fix what's broken in
  `apktool.yml` — don't hand-edit `resources.arsc`.
- **Custom frameworks** (MIUI, vendor APKs): `apktool if framework.apk` installs them first, then decode.
- **Split APKs** (app bundles on device): merge with `apkmod merge` — a single rebuilt base alone won't install.
- **Signature**: Android rejects the APK if the signature doesn't verify; `apksigner verify` is the check, and a
  rebuilt APK can never keep the original's signature — the user installs it as an update only if signatures match
  (usually they must uninstall first; say so).
- **Version mismatch**: if `apktool b` errors mention a newer format, the Apktool package is older than the APK —
  REA's jar component is the official latest.

## 4. Apktool or REA?

| Question | Use |
| --- | --- |
| Decode, edit resources/smali, rebuild, sign, merge splits | **Apktool / apkmod** (this skill) |
| "What does this class/method do, who references it, permissions and components" | **REA's android MCP tools** — evidence-backed, no rebuild needed |
| Both installed | analyze with REA, rebuild with Apktool |

## Rules

- Only modify apps the user has the right to modify; don't help strip licensing from paid apps or ship pirated
  builds.
- Show the user what changed between the original and the rebuilt APK instead of silently swapping files.
