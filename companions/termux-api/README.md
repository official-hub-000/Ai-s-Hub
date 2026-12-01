# Ai'sHub API (Termux:API for Ai'sHub)

The Termux:API companion app for Ai'sHub (package `com.aishub.api`), not for the official Termux app. It gives the
`termux-*` commands in Ai'sHub's terminal access to phone features: camera, clipboard, location, notifications,
sensors, SMS, torch, TTS and more.

Download: [termux-api release](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-api). After
installing, pick **Ai'sHub's Termux:API app** in Ai'sHub → Settings → Termux:API.

Built from this folder by `.github/workflows/companions.yml`, signed with Ai'sHub's release key. While it is built,
every `com.termux` package name in its code (and in termux-shared's) becomes `com.aishub` (see `app/build.gradle`).
Based on [termux/termux-api](https://github.com/termux/termux-api) (GPLv3).
