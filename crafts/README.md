# Ai'sHub apps for Linux

Ai'sHub's own desktop apps for the X11 desktop's Linux (Debian, Kali, Ubuntu and the Ubuntu chroot), installed from
**Settings → X11 Desktop → Linux App Store → Ai'sHub apps**. They download from this repository's release
[`crafts`](https://github.com/official-hub-000/Ai-s-Hub/releases/tag/crafts), never from anyone else's.

| App | Package | Does | Replaces in the store |
|---|---|---|---|
| Ai'sHub Photo | aishub-photo | photo editing, layers, PSD | GIMP, Pinta, KolourPaint, Photopea |
| Ai'sHub Light | aishub-light | photo library, RAW developing | Darktable, RawTherapee, Shotwell |
| Ai'sHub Vector | aishub-vector | vector illustration, SVG | Inkscape |
| Ai'sHub Fig | aishub-fig | interface design and prototypes | Figma (web) |
| Ai'sHub Design | aishub-design | page layout, print | Scribus |
| Ai'sHub Animate | aishub-animate | 2D animation | – |
| Ai'sHub Effects | aishub-effects | motion graphics, compositing | – |
| Ai'sHub Film | aishub-film | video editing | Kdenlive, Shotcut, OpenShot |
| Ai'sHub Sound | aishub-sound | recording, mixing, MIDI (DAW) | Audacity, LMMS, Ardour |
| Ai'sHub Word | aishub-word | documents, Word files | LibreOffice, AbiWord |
| Ai'sHub Sheets | aishub-sheets | spreadsheets, Excel files | LibreOffice, Gnumeric |
| Ai'sHub Slides | aishub-slides | presentations | LibreOffice |
| Ai'sHub PDF | aishub-pdf | read, organize, sign PDFs | Evince, Okular, Atril, MuPDF, Xpdf, Zathura |
| Ai'sHub CAD | aishub-cad | 2D drafting, DWG/DXF | – |
| Ai'sHub Texture | aishub-texture | 3D texture painting | – |
| Ai'sHub Material | aishub-material | procedural materials | – |
| Ai'sHub Craft Anything | aishub-craft | study software, have AI build your own | – |

## Files

- `apps.json` – every app: its Ai'sHub name, package and id, the upstream repository and the exact commit it is built from.
- `rebrand.py` – rebrands an upstream source tree (names, app id, project links, the update checker's repository).
- `build.sh` – builds and packages one app (.deb and .tar.gz).
- `icons/` – the app icons (`make_icons.py` draws them; the APK carries a copy in `app/src/main/assets/aishub-apps/`).
- `../.github/workflows/crafts.yml` – runs it all and publishes to the `crafts` release, together with each app's
  rebranded source **with all its dependencies** (`aishub-<id>-source.tar.xz`, builds with `cargo build --release --offline`),
  so the apps can be rebuilt even if the original projects disappear.

To move an app to a newer upstream version, change its `rev` in `apps.json` and run the workflow.

## License

The apps are based on the ArtCraft apps (MIT OR Apache-2.0); see `../THIRD_PARTY_NOTICES.md`. Each package keeps
their license and NOTICE files in `/usr/share/doc/aishub-<id>/`.
