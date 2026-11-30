# Robot pet — rigged animation (approved, in the app)

> **📌 Project memory: read this first**
> - **Approved by the user:** the base rig animation (`robot-rig.gif`, 2026-11-30) and the
>   12-clip expression pack (`anims/`, 2026-11-30). The user asked for both to be saved and added to the app later.
> - **In the app now (2026-11-28):** the robot is the only floating pet ("Robo"). All 8 old pets were removed
>   (old saved pet ids load as the robot). Code: `app/.../ui/components/pet/PetRobot.kt` (rig + 12 expressions
>   + effects, ported 1:1 from `anims.py`), transparent parts in `app/src/main/res/drawable-nodpi/robot_*.png`
>   (cropped from `rig/`, 65 % size). Triggers: sleep = idle/nap, laugh = tap, think = agent working,
>   surprised = wake/grab, love = long-press/treat, sad = Hide, angry = 5 fast pokes, dizzy = shake/fling,
>   celebrate = agent done, scan = signature move, charging = treat (battery), shy = Settings tap / tap.
>   Settings → Pets → gear has a "Try it" button for each. Release tag `apk-robot`.
> - **Previews for the user go to Google Drive.** The user can't see images or GIFs shown in the chat.
>   Drive allows about 6 uploads per burst, so upload one at a time.
>
> **Google Drive** (folder *Robot pet animations*, starred):
> https://drive.google.com/drive/folders/1B1uw2P9GJK0pzA__keHzyPNZIiNOnhu5
> - Overview of all 12: https://drive.google.com/file/d/11OQmwBIJOcAo0zwG9S2t4CaIoqaQMOiG/view
> - Base rig preview (*Robot animation preview.gif*, My Drive):
>   https://drive.google.com/file/d/151OGmFfMo9Ph7qHryayoiy8H491votR5/view
>
> | Clip | Drive file id |
> |---|---|
> | 01 Sleeping | `1sHn25SVo9Xsb-Ku1xj6MikYGThRKOMAQ` |
> | 02 Laughing | `1sZ-o_1gh-0kW3t1Pp7fcSf39qpcPWCpV` |
> | 03 Thinking | `1sbo-2E3WTmHe66PKglFIL1nap19dxsV8` |
> | 04 Surprised | `165PeLpgRYouOwWZMehHYkc1Q2UIl9G0k` |
> | 05 In love | `1IksZqmXTDxCRCpchjOvtxhvthufz0Ihh` |
> | 06 Sad | `1pw4Pf-8Q9s6Q_8tdSwGBx0ZP50kR6l6P` |
> | 07 Angry | `1YH0i-2oV2sSJjt8L-ka9YCusP-lr8bxd` |
> | 08 Dizzy | `1DS5NIv5Dg3rWMpN4BnRV9HvFkJsbEYai` |
> | 09 Celebrating | `1KNbpi1Ej8MYA5jf7BBsi66QZ8WGBaaXq` |
> | 10 Analyzing | `1pY6GTXjo0bkcdoopOrdA15XDzi5MfFds` |
> | 11 Charging | `1I0cvYAp1NhMRmVMLbjVmf-MYnXyiLYO_` |
> | 12 Shy | `18NV5L93bqsNYzE11zsyiFKUJBM8MlXT-` |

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

## Expression pack: 12 more animations (made 2026-11-30)
`anims.py` drives the same rig with 12 expression clips. Each is a seamless 4.2 s loop
(420×540, 70 frames), saved to `anims/NN-name.gif`. `anims/00-all-animations.gif` shows all 12 in one grid.
Google Drive folder: *Robot pet animations* (starred).

| # | Clip | Eyes | Body / extras | Suggested app trigger |
|---|---|---|---|---|
| 01 | Sleeping | sleepy ∪ arcs | slow deep breathing, head and antenna droop, floating Z's, dim ear lights | existing pet sleep state |
| 02 | Laughing | squeezed ^ arcs | fast bounce, hand on belly, other arm flapping, "Ha!" pops | funny reply / tap combo |
| 03 | Thinking | dots looking up | hand to chin, chin tap, ? marks → lightbulb "Aha!" jump | AI generating a reply |
| 04 | Surprised | wide O rings | jumps back, both arms up, "!" plus shock lines, antenna spring | notification / new message |
| 05 | In love | pulsing hearts | sways, blushes, hugs itself, rising hearts | user likes or saves something |
| 06 | Sad | drooping ∩ | slumps and sighs, tears, little rain cloud | error / failed request |
| 07 | Angry | slanted \ / | shaking, fists up, steam puffs, anger mark | rapid repeated poking |
| 08 | Dizzy | spinning spirals | wobbles in circles, stars orbit the head (in front of and behind it) | after a fling or spin trick |
| 09 | Celebrating | spinning gold stars | repeated hops, arms pumping, confetti, "Yay!"/"Woohoo!" | task done / streak |
| 10 | Analyzing | dots following a scan beam | cyan beam sweeps the visor, antenna signal rings → "Got it!" | AI reading / processing |
| 11 | Charging | sleepy → happy | battery fills red → yellow → green with a bolt, then hops "100%!" | app start / low battery |
| 12 | Shy | arcs glancing down | blush and blush lines, fidgeting hands, peeks up, small hearts | compliments / greeting |

The expression system lives in `anims.py`. Custom eye shapes (`draw_eyes`: closed, sad, angry, dot, o,
heart, star, spiral, x) are drawn as vector strokes in the visor's coordinate space, so they follow the
head. Each clip is `pose(t)` (blended over `base(t)` with `mix`) plus `fx(t)` for particles behind
or in front of the robot. To port a clip to Kotlin, reuse its pose numbers. The eye shapes map
directly to `drawPath` on the visor.
```
python3 design/robot-pet/anims.py            # render all 12 + overview (~4 min)
python3 design/robot-pet/anims.py --keys     # quick contact sheet of key poses
python3 design/robot-pet/anims.py love 0 30  # single frames of one clip
```
