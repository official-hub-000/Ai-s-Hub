# Ai'sHub companion apps

Source of the two companion apps Ai'sHub offers in its settings. Both are built and published by
`.github/workflows/companions.yml` and signed with Ai'sHub's release key (`app/release.jks`), like the app itself.

| Folder | App | Package | Release |
| --- | --- | --- | --- |
| [termux-api](termux-api/) | Ai'sHub API (Termux:API for Ai'sHub): phone features for `termux-*` commands (camera, SMS, sensors, clipboard, …) | `com.aishub.api` | [termux-api](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-api) |
| [termux-x11](termux-x11/) | Ai'sHub X11 (Termux:X11 for Ai'sHub): the Linux desktop, in Ai'sHub's shared UID `com.aishub`, plus the `aishub-termux-x11` package with the `termux-x11` command | `com.aishub.x11` | [termux-x11](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/termux-x11) |

Both are based on the open-source Termux projects ([termux-api](https://github.com/termux/termux-api),
[termux-x11](https://github.com/termux/termux-x11)) and keep their licenses (GPLv3). The X server's native libraries
(xserver, pixman, libx11, …) are not copied here: `termux-x11/submodules.lock` pins the upstream commit of each, and
the workflow fetches them from the URLs in `termux-x11/submodules.gitmodules`.
