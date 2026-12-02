# Third-party notices

Ai'sHub is licensed under the GNU General Public License v3.0 (see `LICENSE`).

## Linux desktop extras

Parts of Ai'sHub's Linux desktop (graphics acceleration setup, the touch-friendly XFCE profile, Android apps on the
desktop, distribution menu sync) were written with reference to **DroidDesk** by orailnoor
(https://github.com/orailnoor/DroidDesk), licensed under the GNU General Public License v3.0.
The code in Ai'sHub is a rewrite for Ai'sHub and is distributed under the same license.

Icons shown in the Linux App Store come from the **Papirus icon theme** (https://github.com/PapirusDevelopmentTeam/papirus-icon-theme),
GPL-3.0, loaded at run time. Linux distributions are installed with **proot-distro** (GPL-3.0) from Termux.

## Ai'sHub apps for Linux (crafts/)

Ai'sHub Photo, Light, Vector, Fig, Design, Animate, Effects, Film, Sound, Word, Sheets, Slides, PDF, CAD, Texture,
Material and Craft Anything are built from the **ArtCraft** apps (PhotoCraft, LightCraft, VectorCraft, FigCraft,
DesignCraft, AniCraft, EffectCraft, FilmCraft, SoundCraft, WordCraft, GridCraft, DeckCraft, PdfCraft, CADCraft,
TextureCraft, MaterialCraft and Craft Anything, https://github.com/storytold), Copyright (c) 2026 ArtCraft Team and
their contributors, licensed under the MIT License or the Apache License, Version 2.0, at your option. Ai'sHub
rebrands them (`crafts/rebrand.py`: the names, app ids and project links people see; the ArtCraft name and logos are
the ArtCraft Team's trademarks and are not used) and builds them with `.github/workflows/crafts.yml`. Each package
and source archive keeps the apps' LICENSE-MIT, LICENSE-APACHE, NOTICE and ATTRIBUTION files unchanged, with
REBRANDED.md stating what was modified (Apache-2.0 section 4). The exact upstream commits are in `crafts/apps.json`.
The Ai'sHub app icons (`crafts/icons/`) are Ai'sHub's own.
