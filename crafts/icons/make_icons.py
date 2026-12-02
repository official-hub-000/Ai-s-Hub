#!/usr/bin/env python3
"""Draws the Ai'sHub app icons (aishub-<id>.svg): a white pictogram on a rounded square in the app's colours.
Run it after changing a pictogram: python3 crafts/icons/make_icons.py"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
W = 'fill="none" stroke="#fff" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"'
F = 'fill="#fff"'

ICONS = {
    # id: (top colour, bottom colour, pictogram drawn in a 128x128 box)
    "craft": ("#7c4dff", "#00bcd4", f'<path {W} d="M44 42 24 64l20 22M84 42l20 22-20 22"/><path {F} d="M70 30 76 46 92 52 76 58 70 74 64 58 48 52 64 46z"/>'),
    "photo": ("#2979ff", "#00b0ff", f'<rect {W} x="22" y="34" width="84" height="62" rx="10"/><path {F} d="M30 88 54 60l14 16 10-10 20 22z"/><circle {F} cx="86" cy="50" r="7"/>'),
    "vector": ("#ff6d00", "#ffab00", f'<path {W} d="M28 96C40 52 88 52 100 32"/><rect {F} x="20" y="88" width="16" height="16" rx="3"/><rect {F} x="92" y="24" width="16" height="16" rx="3"/><path {W} d="M100 32 64 46M28 96l26-6"/><circle {F} cx="64" cy="46" r="6"/><circle {F} cx="54" cy="90" r="6"/>'),
    "film": ("#d50000", "#ff5252", f'<rect {W} x="22" y="30" width="84" height="68" rx="8"/><path {W} d="M38 30v68M90 30v68"/><path {F} d="M56 50v28l22-14z"/>'),
    "light": ("#ff8f00", "#ffd54f", f'<circle {W} cx="64" cy="64" r="20"/><path {W} d="M64 22v12M64 94v12M22 64h12M94 64h12M34 34l9 9M85 85l9 9M34 94l9-9M85 43l9-9"/>'),
    "pdf": ("#c62828", "#ef5350", f'<path {W} d="M36 20h40l20 20v68H36z"/><path {W} d="M76 20v20h20"/><path {W} d="M48 64h32M48 78h32M48 92h20"/>'),
    "effects": ("#6200ea", "#d500f9", f'<path {F} d="M58 22 66 46 90 54 66 62 58 86 50 62 26 54 50 46z"/><path {F} d="M92 72l4 12 12 4-12 4-4 12-4-12-12-4 12-4z"/><circle {F} cx="34" cy="96" r="6"/>'),
    "animate": ("#00c853", "#64dd17", f'<circle {W} cx="50" cy="64" r="18" opacity=".45"/><circle {W} cx="66" cy="64" r="18" opacity=".7"/><circle {F} cx="84" cy="64" r="18"/><path {W} d="M22 100h84"/>'),
    "design": ("#00897b", "#4db6ac", f'<rect {W} x="26" y="22" width="76" height="84" rx="6"/><rect {F} x="38" y="34" width="52" height="24" rx="3"/><path {W} d="M38 72h52M38 84h52M38 96h30"/>'),
    "fig": ("#e91e63", "#ff80ab", f'<rect {W} x="20" y="26" width="88" height="76" rx="10"/><path {W} d="M20 44h88"/><circle {F} cx="32" cy="35" r="3"/><circle {F} cx="42" cy="35" r="3"/><rect {F} x="32" y="54" width="28" height="36" rx="4"/><path {W} d="M72 58h24M72 72h24M72 86h14"/>'),
    "texture": ("#37474f", "#78909c", f'<path {W} d="M64 20 102 42v44L64 108 26 86V42z"/><path {W} d="M26 42l38 22 38-22M64 64v44"/><path {F} d="M70 70 98 54v30L70 100z" opacity=".55"/>'),
    "material": ("#5d4037", "#a1887f", f'<circle {W} cx="34" cy="40" r="11"/><circle {W} cx="34" cy="88" r="11"/><circle {F} cx="94" cy="64" r="14"/><path {W} d="M45 40c22 0 22 24 35 24M45 88c22 0 22-24 35-24"/>'),
    "word": ("#1565c0", "#42a5f5", f'<path {W} d="M36 20h40l20 20v68H36z"/><path {W} d="M76 20v20h20"/><path {W} d="M46 58l7 32 11-24 11 24 7-32"/>'),
    "sound": ("#ff3d00", "#ff9e80", f'<path {W} d="M22 64h10M40 46v36M54 30v68M68 50v28M82 38v52M96 56v16M106 64h0"/>'),
    "slides": ("#ef6c00", "#ffb74d", f'<rect {W} x="18" y="24" width="92" height="62" rx="6"/><path {W} d="M64 86v16M46 108h36"/><path {F} d="M36 72l18-22 14 14 10-8 14 16z"/>'),
    "cad": ("#283593", "#5c6bc0", f'<path {W} d="M24 104 104 24"/><path {W} d="M24 104V40M24 104h64"/><circle {W} cx="70" cy="70" r="20"/><path {W} d="M18 40h12M88 98v12"/>'),
    "sheets": ("#2e7d32", "#66bb6a", f'<rect {W} x="22" y="24" width="84" height="80" rx="8"/><path {W} d="M22 50h84M22 76h84M52 24v80M80 24v80"/>'),
}


def svg(top, bottom, body):
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128" width="128" height="128">
  <defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{top}"/><stop offset="1" stop-color="{bottom}"/></linearGradient></defs>
  <rect width="128" height="128" rx="28" fill="url(#g)"/>
  {body}
</svg>
'''


if __name__ == "__main__":
    for i, (a, b, body) in ICONS.items():
        with open(os.path.join(HERE, f"aishub-{i}.svg"), "w") as fh:
            fh.write(svg(a, b, body))
    print(len(ICONS), "icons")
