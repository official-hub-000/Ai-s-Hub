# Ai'sHub plugins

The official plugins of Ai'sHub, listed in Settings → Custom Ai'sHub Plugins → Repositories under
`official-hub-000/Ai-s-Hub` (already in the list for everyone). The list the app reads is
[`aishub-plugins.json`](../aishub-plugins.json) at the root of this repository: each entry points at a folder here.

| Plugin | Version | What it is |
| --- | --- | --- |
| [REA · Reverse Engineering](rea/) | 1.2.0 | Skill for REA (Reverse Engineer Anything) |
| [Android Development](android-dev/) | 1.1.0 | Skill for building Android apps on the phone (Kotlin / Compose, Flutter, React Native) |
| [Craft Anything · Study & Rebuild](craft-anything/) | 1.0.0 | Skill for Craft Anything (storytold/craft-anything): study websites, apps and games with evidence-backed answers, rebuild your own version |
| [Apktool · Decode & Rebuild APKs](apktool/) | 1.0.0 | Skill for Apktool and apkmod: decode an APK into smali and resources, edit, rebuild and sign |
| [Browser Automation](browser_skill/) | 1.0.0 | Skill for doing tasks in Ai'sHub's built-in browser with the Browser Automation MCP |
| [ClipPolish](clippolish/) | 1.4.0 | Skill for the ClipPolish MCP server |
| [2D Video Editing Studio](2d-video-editing-studio/) | 3.5.6 | Senior Video Editor & Autonomous 2D Production Engine (v3.5.6) |
| [Facebook Automation & SEO Studio](facebook-automation/) | 1.8.5 | Pre-Trained Phone (Desktop-on-Phone www.facebook.com & Mobile Touch m.facebook.com) and Desktop Facebook Automation Engine (v1.8.5) |
| [Meta Suite Page Management](meta-suite-automation/) | 2.9.5 | Master Autonomous Meta Suite Production Engine (v2.9.5) |
| [DeepX Google Flow Studio (DeepX MCP)](deepx-google-flow/) | 1.2.5 | DeepX Google Flow Studio & DeepX MCP (v1.2.5) |

**REA** and **Android Development** also hold the setup scripts the app's Settings → REA and Settings → Android
Development pages download (`rea/skills/rea/scripts`, `android-dev/skills/android-dev/scripts`).

## Adding or updating a plugin

1. Put the plugin folder here (`plugins/<folder>/` with its `manifest.json`), or change one and raise its `version`.
2. Add or update its entry in `aishub-plugins.json` (`path` is `plugins/<folder>`).
3. Merge to `main`: phones see it the next time the repository list is refreshed.

Each plugin keeps its author and license as given in its own folder.
