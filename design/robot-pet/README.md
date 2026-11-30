# Robot pet — rigged animation (approved, saved for later)

**Status:** the user approved this animation on 2026-11-30. It is **not in the app yet**.
When they ask for it, swap it in as the floating pet (Gemmy). Only the artwork changes. The pet
menu, tricks, settings, theme id `"robot"` and the `PetSim` physics all stay the same.

- Approved preview: `robot-rig.gif` (420×540, 170 frames, 10.2 s seamless loop).
  There is also a copy in the user's Google Drive: *Robot animation preview.gif*.
- Source art: `source-original.png` (the user's upload) → `robot.png` (trimmed, 603×760).

## What the user asked for
Real character animation, not one rigid sprite: **blinking eyes, moving hands**, head and
antenna motion, breathing, and squash and stretch. An earlier version that only moved/rotated the
whole PNG was rejected ("Not like that").

## Rig parts (`rig/`)
All parts are full 603×760 transparent layers in the original sprite's coordinates, except the eyes,
which are cropped. Put back together with no motion, they match `robot.png` almost exactly
(RMSE 0.002).

| Layer (draw order) | File | Pivot (sprite px) | Parent |
|---|---|---|---|
| 1 shadow | `shadow.png` | scale about (262,709) | ground (does not hop) |
| 2 neck | `neck.png` | — | body (+½ head bob) |
| 3 left arm | `arm_l.png` | shoulder (55,455) | body |
| 4 body | `body.png` | feet (262,650) | root |
| 5 right arm | `arm_r.png` | shoulder (472,462) | body |
| 6 antenna | `antenna.png` | base (266,100) | head |
| 7 head | `head.png` (eyes painted out) | neck (262,395) | body |
| 8 ear glow | `ear_glow.png` (alpha pulse) | — | head |
| 9 left eye | `eye_l.png` at +141,+230 (95×60) | its own centre | head |
| 10 right eye | `eye_r.png` at +295,+230 (95×60) | its own centre | head |

## Motion spec (see `pose()` in `render_rig.py` for the exact formulas)
- **Breathing:** 2.55 s sine. Body scaleY ±1.2%, and the head bob (4.5 px) lags it by 0.7 rad.
- **Blink:** each blink takes 0.18 s. The eye scaleY goes 1 → 0.08 → 1, with occasional double blinks. Blink at random every 2–4 s.
- **Eye look:** the eyes slide ±12 px inside the visor and scale ×1.18 when surprised or jumping.
- **Head tilt:** ±2° idle drift. It leans −6° toward the waving hand and ±7° while dancing.
- **Antenna:** lags the head tilt (×−1.3) plus a damped spring (3.2 Hz, damping 4) kicked on the greeting, jump and landing.
- **Wave (right arm):** −28° + 24°·sin(2π·5t) about the shoulder.
- **Left arm:** idle swing ±4°. It goes up 70° during a jump and pumps 35°±25° while dancing.
- **Jump:** crouch (scaleY −10%) → air 0.6 s, 95 px high, stretched +7% → landing squash −12% → antenna boing and sparkles. The shadow shrinks to 55% at the top of the jump.
- **Ear lights:** glow alpha 0.35–0.7 on a 1.7 s pulse, brighter while waving.

The preview timeline: idle blink → "Hey there!" wave (1.5–4 s) → look around → jump "Wheee!" (5.4–6.6 s)
→ dance "You're doing great!" (6.9–8.7 s) → settle.

## Plan for the Android version
1. Export the parts as drawables (`res/drawable-nodpi/robot_*.png`) and crop each to its own bounds.
   Keep the offsets and pivots from the table above.
2. In `FloatingMascot.kt` / `pet/PetArt.kt` `drawPet`, when the robot theme is active, draw the layers
   in the order above with `withTransform { translate/rotate(pivot)/scale }`. Chain the transforms so
   child layers follow their parent.
3. Drive the transforms from the existing `PetSim` state. Idle uses breathing, blink, eye look and ear
   glow. The wave trick uses the right arm and head tilt. Hop and fling use squash and stretch plus the
   antenna spring. Spin, sleep and drag keep their current behaviour, with the eyes shut while asleep.
   Voice lines and particles stay the same.
4. Test by comparing frames against `robot-rig.gif`, then ship through CI and a release tag.

## Regenerating the preview
Requires only ImageMagick 6 (`convert`) and Python 3:
```
python3 design/robot-pet/build_rig.py    # slice robot.png into rig/
python3 design/robot-pet/render_rig.py   # → robot-rig.gif (~80 s)
python3 design/robot-pet/render_rig.py 0 42 100   # render single test frames
```
