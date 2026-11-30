#!/usr/bin/env python3
"""Rigged character animation of the robot -> design/robot-pet/robot-rig.gif

Each body part from design/robot-pet/rig/ gets its own transform, chained like a
skeleton (eyes/antenna/ear-lights ride the head, arms ride the body, the
whole robot hops/squashes over a ground shadow). Only ImageMagick is needed.

  python3 design/robot-pet/build_rig.py   # slice robot.png into parts (once)
  python3 design/robot-pet/render_rig.py  # render frames + GIF
"""
import math
import os
import shutil
import subprocess
from multiprocessing import Pool

HERE = os.path.dirname(os.path.abspath(__file__))
RIG = os.path.join(HERE, "rig")
FR = os.path.join(HERE, "rig_frames")
OUT = os.path.join(HERE, "robot-rig.gif")
FONT = "DejaVu-Sans"

W, H = 420, 540
FPS = 50 / 3            # GIF delay 6cs
DUR = 10.2              # seconds, loops seamlessly
S = 0.5                 # robot-space -> frame scale
FEET = (262.0, 650.0)   # robot-space point that stands on the ground
GROUND = (210.0, 468.0)  # where FEET sits in the frame

# rig pivots (robot space, 603x760 sprite)
NECK = (262.0, 395.0)
ANT = (266.0, 100.0)
SHOULDER_L = (55.0, 455.0)
SHOULDER_R = (472.0, 462.0)
EYE_L = (141, 230, 236, 290)
EYE_R = (295, 230, 390, 290)


# ---------------------------------------------------------------- 2D affine
class M:
    """2x3 affine: x' = a*x + c*y + e ; y' = b*x + d*y + f"""

    def __init__(self, a=1, b=0, c=0, d=1, e=0, f=0):
        self.v = (a, b, c, d, e, f)

    def __matmul__(self, o):
        a, b, c, d, e, f = self.v
        A, B, C, D, E, F = o.v
        return M(a * A + c * B, b * A + d * B, a * C + c * D, b * C + d * D,
                 a * E + c * F + e, b * E + d * F + f)

    def apply(self, x, y):
        a, b, c, d, e, f = self.v
        return a * x + c * y + e, b * x + d * y + f

    def im(self):  # ImageMagick AffineProjection order: sx,rx,ry,sy,tx,ty
        a, b, c, d, e, f = self.v
        return f"{a:.5f},{b:.5f},{c:.5f},{d:.5f},{e:.3f},{f:.3f}"


def T(x, y):
    return M(1, 0, 0, 1, x, y)


def R(deg, px=0.0, py=0.0):
    r = math.radians(deg)
    co, si = math.cos(r), math.sin(r)
    return T(px, py) @ M(co, si, -si, co) @ T(-px, -py)


def Sc(sx, sy, px=0.0, py=0.0):
    return T(px, py) @ M(sx, 0, 0, sy) @ T(-px, -py)


# ---------------------------------------------------------------- easing
def clamp(x, a=0.0, b=1.0):
    return max(a, min(b, x))


def smooth(x):
    x = clamp(x)
    return x * x * (3 - 2 * x)


def window(t, t0, t1, fade=0.3):
    """0 outside [t0,t1], eases to 1 inside."""
    return smooth((t - t0) / fade) * smooth((t1 - t) / fade)


def blink_amount(t):
    """1 = eyes open, ~0.08 = shut. Quick 0.16 s blinks."""
    v = 1.0
    for tb in (0.9, 3.15, 4.55, 4.85, 7.6, 9.4):
        d = abs(t - tb)
        if d < 0.09:
            v = min(v, 0.08 + 0.92 * (d / 0.09) ** 1.5)
    return v


def spring(t, t0, amp, freq=3.2, damp=4.0):
    """Damped oscillation kicked at t0 (antenna boing)."""
    if t < t0:
        return 0.0
    k = t - t0
    return amp * math.exp(-damp * k) * math.sin(2 * math.pi * freq * k)


# ---------------------------------------------------------------- pose
def pose(t):
    tau = 2 * math.pi
    breath = math.sin(tau * t / 2.55)            # ~2.5 s breathing
    p = {}

    wave = window(t, 1.5, 4.0, 0.35)             # right-arm wave + greeting
    hop_crouch = window(t, 5.35, 5.75, 0.18)
    dance = window(t, 6.9, 8.7, 0.35)

    # hop: crouch 5.4-5.75, air 5.75-6.35, land squash 6.35-6.6
    air = clamp((t - 5.75) / 0.6)
    in_air = 0.0 < (t - 5.75) < 0.6
    hop_h = 95 * math.sin(math.pi * air) if in_air else 0.0
    land = window(t, 6.33, 6.62, 0.12)

    squash_y = 1 - 0.10 * hop_crouch - 0.12 * land + (0.07 if in_air and air < 0.45 else 0)
    squash_y += 0.012 * breath * (1 - dance)
    squash_x = 1 + (1 - squash_y) * 0.7
    p["hop_h"] = hop_h

    # whole-body sway / dance bounce
    sway_x = 6 * math.sin(tau * t / 5.1) * (1 - dance)
    dance_beat = math.sin(tau * t * 1.6)
    sway_x += 14 * dance_beat * dance
    body_rot = 3.5 * dance_beat * dance + 1.2 * math.sin(tau * t / 5.1)
    bounce = abs(math.sin(tau * t * 1.6)) * 10 * dance
    p["global"] = (sway_x, -hop_h - bounce, body_rot, squash_x, squash_y)

    # head: lagging bob + tilt (toward the wave, side-to-side while dancing)
    head_bob = 4.5 * math.sin(tau * t / 2.55 - 0.7)
    head_tilt = (-6 * wave + 7 * math.sin(tau * t * 1.6 - 0.5) * dance
                 + 2.0 * math.sin(tau * t / 3.4))
    head_tilt += -4 * hop_crouch + 3 * land
    p["head"] = (head_bob - 6 * hop_crouch + 5 * land, head_tilt)

    # antenna: spring lagging the head + boings on landing / greeting
    ant = (-head_tilt * 1.3 + 3 * math.sin(tau * t / 1.275)
           + spring(t, 6.35, 26) + spring(t, 1.55, 14) + spring(t, 5.75, -18))
    p["antenna"] = ant

    # eyes: blink + look around (+ widen on the hop)
    look_x = (12 * window(t, 1.1, 1.5, 0.15) - 12 * window(t, 4.6, 5.3, 0.2)
              + 9 * wave + 6 * math.sin(tau * t * 0.8) * dance)
    look_y = -4 * window(t, 5.5, 6.4, 0.15) + 2 * window(t, 8.9, 9.6, 0.2)
    widen = 1 + 0.18 * window(t, 5.6, 6.5, 0.12)
    p["eyes"] = (look_x, look_y, blink_amount(t) * widen, widen)

    # arms (positive = left arm up/out; negative = right arm up)
    arm_l = (4 * math.sin(tau * t / 2.55 + 1.2)
             + 70 * window(t, 5.5, 6.55, 0.15)           # both arms up on hop
             + (35 + 25 * math.sin(tau * t * 3.2)) * dance)
    arm_r = (-4 * math.sin(tau * t / 2.55 + 0.4)
             + (-28 + 24 * math.sin(tau * t * 5.0)) * wave  # waving
             - 40 * window(t, 5.5, 6.55, 0.15)
             + (-20 - 25 * math.sin(tau * t * 3.2 + 1.5)) * dance)
    p["arms"] = (arm_l, arm_r)

    # ear lights pulse
    p["glow"] = 0.35 + 0.35 * (0.5 + 0.5 * math.sin(tau * t / 1.7)) + 0.3 * wave

    # speech bubble
    p["say"] = None
    if 1.65 <= t < 3.95:
        p["say"] = "Hey there!"
    elif 5.7 <= t < 6.9:
        p["say"] = "Wheee!"
    elif 7.1 <= t < 8.7:
        p["say"] = "You're doing great!"

    p["sparkle"] = clamp((t - 6.3) / 0.9) if 6.3 <= t < 7.2 else None
    return p


# ---------------------------------------------------------------- render
def layer(path, m, alpha=1.0):
    args = ["(", path, "-virtual-pixel", "transparent", "-background", "none",
            "-define", f"distort:viewport={W}x{H}+0+0",
            "-distort", "AffineProjection", m.im(), "+repage"]
    if alpha < 0.999:
        args += ["-channel", "A", "-evaluate", "multiply", f"{alpha:.3f}", "+channel"]
    return args + [")", "-compose", "over", "-composite"]


def star(cx, cy, r):
    pts = []
    for i in range(8):
        a = math.pi / 4 * i - math.pi / 2
        rr = r if i % 2 == 0 else r * 0.35
        pts.append(f"{cx + rr * math.cos(a):.1f},{cy + rr * math.sin(a):.1f}")
    return "polygon " + " ".join(pts)


def render(i):
    t = i / FPS
    p = pose(t)
    sx_, sy_, rot, qx, qy = p["global"]

    # robot -> frame: place feet on ground, scale, squash/stretch, lean
    G = (T(GROUND[0] + sx_, GROUND[1] + sy_) @ R(rot) @ Sc(S * qx, S * qy)
         @ T(-FEET[0], -FEET[1]))
    G0 = T(GROUND[0] + sx_ * 0.6, GROUND[1]) @ Sc(S, S) @ T(-FEET[0], -FEET[1])

    hb, ht = p["head"]
    Hm = G @ T(0, hb) @ R(ht, *NECK)
    Am = Hm @ R(p["antenna"], *ANT)
    lx, ly, blink, widen = p["eyes"]
    al, ar = p["arms"]
    breath_lift = T(0, hb * 0.35)

    cmd = ["convert", os.path.join(HERE, "rig_bg.png")]

    # ground shadow shrinks/fades as the robot rises
    k = 1 - min(p["hop_h"], 120) / 120 * 0.45
    cmd += layer(os.path.join(RIG, "shadow.png"),
                 G0 @ Sc(k, k, 262, 709), alpha=0.45 + 0.55 * k)

    cmd += layer(os.path.join(RIG, "neck.png"), G @ T(0, hb * 0.5))
    cmd += layer(os.path.join(RIG, "arm_l.png"), G @ breath_lift @ R(al, *SHOULDER_L))
    cmd += layer(os.path.join(RIG, "body.png"), G)
    cmd += layer(os.path.join(RIG, "arm_r.png"), G @ breath_lift @ R(ar, *SHOULDER_R))
    cmd += layer(os.path.join(RIG, "antenna.png"), Am)
    cmd += layer(os.path.join(RIG, "head.png"), Hm)
    cmd += layer(os.path.join(RIG, "ear_glow.png"), Hm, alpha=p["glow"])
    for name, (x0, y0, x1, y1) in (("eye_l.png", EYE_L), ("eye_r.png", EYE_R)):
        cx, cy = (x1 - x0) / 2, (y1 - y0) / 2 + 6
        Em = (Hm @ T(x0 + lx, y0 + ly) @ Sc(widen, blink, cx, cy))
        cmd += layer(os.path.join(RIG, name), Em)

    cmd += ["-gravity", "None", "-font", FONT]

    # sparkles burst on landing
    if p["sparkle"] is not None:
        q = p["sparkle"]
        fade = 1 - q
        for j in range(7):
            a = -math.pi / 2 + (j - 3) * 0.42
            dist = 60 + 120 * q
            fx, fy = G0.apply(262, 380)
            x = fx + math.cos(a) * dist * 1.25
            y = fy - 40 + math.sin(a) * dist
            col = ("rgba(255,214,90,%.2f)" if j % 2 else "rgba(255,120,140,%.2f)") % fade
            cmd += ["-fill", col, "-stroke", "none", "-draw", star(x, y, 9 - 4 * q)]

    # speech bubble anchored above the antenna tip
    if p["say"]:
        tx, ty = Am.apply(266, 0)
        txt = p["say"]
        bw = 16 + 9.1 * len(txt)
        bh = 30
        bx = clamp(tx - bw / 2, 6, W - bw - 6)
        by = max(6, ty - bh - 18)
        cmd += ["-fill", "rgba(0,0,0,0.25)", "-stroke", "none",
                "-draw", f"roundrectangle {bx+2:.1f},{by+3:.1f} {bx+bw+2:.1f},{by+bh+3:.1f} 12,12",
                "-fill", "rgb(255,253,245)",
                "-draw", f"roundrectangle {bx:.1f},{by:.1f} {bx+bw:.1f},{by+bh:.1f} 12,12",
                "-draw", f"polygon {tx-7:.1f},{by+bh-1:.1f} {tx+7:.1f},{by+bh-1:.1f} {tx:.1f},{by+bh+9:.1f}",
                "-fill", "rgb(28,28,34)", "-pointsize", "15",
                "-draw", f'text {bx+8:.1f},{by+20:.1f} "{txt}"']

    out = os.path.join(FR, f"f{i:04d}.png")
    cmd += ["-alpha", "off", out]
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(f"frame {i}: {r.stderr[:500]}")
    return i


def main():
    subprocess.run(["convert", "-size", f"{W}x{H}", "gradient:#1b1c24-#0a0b0f",
                    os.path.join(HERE, "rig_bg.png")], check=True)
    shutil.rmtree(FR, ignore_errors=True)
    os.makedirs(FR)
    n = int(round(DUR * FPS))
    with Pool(2) as pool:
        for k, _ in enumerate(pool.imap_unordered(render, range(n))):
            if (k + 1) % 40 == 0:
                print(f"frame {k + 1}/{n}", flush=True)
    subprocess.run(["convert", "-delay", "6", "-loop", "0",
                    os.path.join(FR, "f*.png"), "-fuzz", "1%", "-layers", "Optimize", OUT], check=True)
    print("OK", OUT, os.path.getsize(OUT), "bytes", n, "frames")


if __name__ == "__main__":
    import sys
    if len(sys.argv) > 1:  # render single test frames: render_rig.py 30 100
        os.makedirs(FR, exist_ok=True)
        subprocess.run(["convert", "-size", f"{W}x{H}", "gradient:#1b1c24-#0a0b0f",
                        os.path.join(HERE, "rig_bg.png")], check=True)
        for a in sys.argv[1:]:
            render(int(a))
            print("frame", a, "ok")
    else:
        main()
