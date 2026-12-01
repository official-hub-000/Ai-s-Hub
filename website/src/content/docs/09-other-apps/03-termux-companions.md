---
title: Termux:API and Termux:X11 for Ai'sHub
sidebar: Termux companions
description: Why Ai'sHub needs its own builds of Termux:API and Termux:X11, where to get them, and what to do when moving from the old app.
updated: 2.0.4-beta.2
---

Two Termux companion apps add features to Ai'sHub's terminal. Both must be **Ai'sHub's own builds**.

| App | Adds | Get it | Set it up |
| :--- | :--- | :--- | :--- |
| **Termux:API for Ai'sHub** | `termux-*` commands for phone hardware: location, camera, sensors, SMS, Wi-Fi… (the common commands are already built in) | [termux-api releases](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-api) | [Termux:API](../05-power-features/15-termux-api.md) |
| **Termux:X11 for Ai'sHub** | A Linux desktop (XFCE, LXQt) and Linux apps with windows | [termux-x11 releases](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-x11): the APK and the `.deb` | [Linux desktop (X11)](../05-power-features/14-x11-desktop.md) |

## Why Ai'sHub's own builds?

These apps talk to Ai'sHub directly, as the same Linux user (they share Ai'sHub's user ID). Android only allows that between apps signed by the same developer and built for the same package. So:

- The **official Termux** versions (from F-Droid, GitHub or the Play Store) don't work with Ai'sHub.
- The versions made for the **old Ai'sHub** (`com.termux`) don't work with the current app (`com.aishub`).
- For Termux:X11, don't install `termux-x11-nightly` from the x11-repo: it only works with the official Termux:X11 app. Use Ai'sHub's `.deb` instead.

## Moving from the old app

If you used these with the old `com.termux` Ai'sHub, download them again from the links above and install them for `com.aishub`. The old ones keep working only with the old app. See [Moving from the old app](../01-getting-started/08-moving-from-the-old-app.md).
