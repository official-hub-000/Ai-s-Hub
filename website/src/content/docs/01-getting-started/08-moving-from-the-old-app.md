---
title: Moving from the old app
description: The old Ai'sHub was installed as com.termux. Here is how to move your setup to com.aishub.
updated: 2.0.4-beta.2
---

From **v2.0.0**, Ai'sHub has its own package name, `com.aishub`. The old app was installed as `com.termux`, the Termux project's name, which we used only so Termux packages could run at full speed. Ai'sHub now rewrites `com.termux` to `com.aishub` inside each package as it installs it, with no proot and no slowdown.

> [!IMPORTANT]
> The old app keeps working, but its last version is **v1.2.1** and it gets no more updates. New features and fixes only come to `com.aishub`.

Both apps can be installed at the same time, and nothing in the old one is touched. Move over whenever you're ready.

## Move your setup

:::steps
### Back up the old app

In the old app, open **Settings → Backups & Restore → Back up environment**. Tick **Include SSH keys and sign-ins** to keep your logins. The backup is saved to `Download/AiShub/backups`.

> [!CAUTION]
> A backup with sign-ins contains your keys. Never share that file.

### Install the new app

Install `Ai'sHub-vX.Y.Z.apk` from the [releases page](https://github.com/official-hub-000/Ai-s-Hub/releases). Versions below 2.0.0 are the old app. See [Install Ai'sHub](./05-installation.md).

### Restore the backup

On the new app's setup screen, choose **From a ZIP file** and pick your backup. Every `com.termux` path is rewritten for `com.aishub` while it restores.

### Clean up

When everything works, uninstall the old app, and delete the backup if it contains your sign-ins.
:::

## Companion apps

If you used **Termux:API** or **Termux:X11** with the old app, download them again for the new one: the old copies only work with `com.termux`. See [Termux:API and Termux:X11 for Ai'sHub](../09-other-apps/03-termux-companions.md).

## Still being tested

The new app is brand new: a few packages, the Linux desktop (X11) and some `termux-*` commands are still being tested. If something breaks, please [open an issue](https://github.com/official-hub-000/Ai-s-Hub/issues).
