---
title: What to download
sidebar: What to download
description: Every file on the releases page and who it is for, plus the companion apps and when you need them.
updated: 2.0.4-beta.2
---

Everything is on the [releases page](https://github.com/official-hub-000/Ai-s-Hub/releases) on GitHub. Ai'sHub isn't on the Play Store. This page tells you which file you need.

> [!TIP] Short answer
> Almost everyone needs only **`Ai'sHub-vX.Y.Z.apk`** from the newest release. The app downloads everything else it needs by itself.

## Reading the releases page

- The newest release is at the top. The one marked **Latest** is the newest **stable** version.
- Releases marked **Pre-release** are **betas**: newer features, possibly some bugs. They install over the stable app and keep your data. See [Updating](./09-updating-and-uninstalling.md#beta-updates).
- A release called **rootfs-v2** is not an app. It holds the Linux environment that the app downloads on first launch (see below).
- Open **Assets** under a release to see its files.

## The app files

Each release has three APKs. Pick the one for your phone:

| File | Who it's for |
| :--- | :--- |
| `Ai'sHub-vX.Y.Z.apk` | **Almost every phone.** Phones with a 64-bit ARM processor (arm64), which is nearly every phone from the last years. |
| `Ai'sHub-vX.Y.Z-chroot.apk` | Rooted phones that will run the agents in the [Ubuntu chroot](../05-power-features/04-ubuntu-chroot.md). You don't have to choose it up front: the normal app offers to install this one from its Ubuntu chroot page. |
| `Ai'sHub-vX.Y.Z-x86_64.apk` | Android emulators on a PC, and Chromebooks or tablets with an Intel or AMD processor. Includes Ubuntu chroot support. |

The other files under **Assets** are not for using the app:

| File | What it is |
| :--- | :--- |
| `…-mapping.zip` | Helps developers read crash reports. Don't install it. |
| **Source code** (zip / tar.gz) | The app's source code, added by GitHub to every release. |

### Which processor does my phone have?

- **Most phones:** arm64. Take the normal APK.
- **Not sure?** Install the normal APK. On the Linux setup screen, the line under the choices shows your processor (for example `aarch64`, which is arm64).
- **Old 32-bit phones** (`armeabi-v7a`) can install the normal APK, but the Linux environment needs a 64-bit processor. The app tells you so on first launch, and you can still use it with [server mode](../05-power-features/02-server-mode.md) (the agents run on a computer) or over SSH.

### Which Android version?

Android **7.0 or newer**. Check yours in your phone's **Settings → About phone → Android version**.

## The Linux environment (downloaded by the app)

On first launch the app downloads its Linux environment for you. You don't need to download it yourself, except in two cases:

- your phone can't reach GitHub from the app, or
- you want to install it offline, or on many phones.

Then download the ZIP by hand from the [rootfs-v2 release](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/rootfs-v2), and on the setup screen choose **From a ZIP file**. See [First launch](./06-first-launch.md#set-up-your-linux-environment).

| File in rootfs-v2 | For |
| :--- | :--- |
| `aishub-rootfs-arm64-v2.zip` | arm64 phones |
| `aishub-rootfs-x86_64-v2.zip` | the x86_64 app |

## Companion apps (only if you need them)

| App | You need it when | Where |
| :--- | :--- | :--- |
| **Termux:API for Ai'sHub** | You want `termux-*` commands that use phone hardware, like `termux-location` or `termux-camera-photo`. The common ones (`termux-toast`, `termux-clipboard-*`, `termux-vibrate`…) are built in. | [termux-api releases](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-api) · [Termux:API](../05-power-features/15-termux-api.md) |
| **Termux:X11 for Ai'sHub** | You want a Linux desktop (XFCE, LXQt) and Linux apps with windows. | [termux-x11 releases](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-x11) · [Linux desktop (X11)](../05-power-features/14-x11-desktop.md) |
| **Ai'sHub for VS Code** | You want the same agents and chats on your computer, or to use your PC's agents from the phone. | VS Code Marketplace or Open VSX · [Ai'sHub for VS Code](../09-other-apps/01-vscode-extension.md) |
| **Ai'sHub Browser Bridge** (Chrome extension) | Only with Ai'sHub for VS Code, so agents on your computer can use your real Chrome. The phone app doesn't need it. | [Ai'sHub Browser Bridge](../09-other-apps/02-chrome-extension.md) |

> [!IMPORTANT]
> Termux:API and Termux:X11 must be **Ai'sHub's own builds**, from the links above. The official Termux versions, and the ones made for the old `com.termux` Ai'sHub, don't work with the current app.

## Next step

:::cards
- [Install Ai'sHub](./05-installation.md) — Install the APK, step by step.
- [First launch](./06-first-launch.md) — Every setup screen explained.
:::
