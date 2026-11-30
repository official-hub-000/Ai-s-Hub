#!/usr/bin/env python3
"""12 custom rigged animations for the robot pet.

Each animation drives the same rig parts (rig/*.png) with its own pose
function: custom eye shapes, head/antenna/arm motion, squash & stretch,
particles and a speech bubble. Every clip is a seamless 4.2 s loop.

  python3 design/robot-pet/anims.py              # render all -> anims/*.gif + showcase
  python3 design/robot-pet/anims.py --keys       # contact sheet of key poses (fast check)
  python3 design/robot-pet/anims.py sleep 0 35   # render single frames of one clip
"""
import math
import os
import shutil
import subprocess
import sys
from multiprocessing import Pool

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from render_rig import (M, T, R, Sc, clamp, smooth, spring, star,  # noqa: E402
                        HERE, RIG, FONT, W, H, S, FEET, GROUND, NECK, ANT,
                        SHOULDER_L, SHOULDER_R, EYE_L, EYE_R)

OUT = os.path.join(HERE, "anims")
TMP = os.path.join(HERE, "_frames")
CACHE = os.path.join(HERE, "_cache")
BG = os.path.join(CACHE, "bg.png")
BOLD = "DejaVu-Sans-Bold"

L = 4.2                 # loop length (s); every oscillator uses k/L
FPS = 50 / 3            # GIF delay 6 cs
N = int(round(L * FPS))  # 70 frames
TAU = 2 * math.pi
PINK = "rgb(251,113,133)"
GOLD = "rgb(255,214,90)"
EYE_C = {"l": (188.0, 260.0), "r": (342.0, 260.0)}
PARTS = ["shadow", "neck", "arm_l", "body", "arm_r", "antenna", "head",
         "ear_glow", "eye_l", "eye_r"]
OFF = {}


# ----------------------------------------------------------------- helpers
def osc(t, k, ph=0.0):
    return math.sin(TAU * k * t / L + ph)


def win(t, t0, t1, fin=0.3, fout=None):
    fout = fin if fout is None else fout
    return smooth((t - t0) / fin) * smooth((t1 - t) / fout)


def arc01(t, t0, dur):
    """0 -> 1 -> 0 hop curve during [t0, t0+dur]."""
    return math.sin(math.pi * clamp((t - t0) / dur)) if t0 < t < t0 + dur else 0.0


def pop(x):
    """Overshoot pop-in scale for x seconds since appearance."""
    if x <= 0:
        return 0.0
    if x < 0.12:
        return 1.25 * x / 0.12
    return 1 + 0.25 * math.exp(-12 * (x - 0.12)) * math.cos(25 * (x - 0.12))


def blink(t, times, d=0.09):
    v = 1.0
    for tb in times:
        x = abs(t - tb)
        if x < d:
            v = min(v, 0.08 + 0.92 * (x / d) ** 1.5)
    return v


def dots(t, per=0.35):
    return "." * (int(t / per) % 4)


def mix(a, b, e):
    out = dict(a)
    for k, v in b.items():
        av = a.get(k)
        if isinstance(v, (int, float)) and isinstance(av, (int, float)):
            out[k] = av + (v - av) * e
        elif e >= 0.5:
            out[k] = v
    return out


def base(t):
    b = osc(t, 2)
    return dict(x=0.0, y=0.0, rot=0.6 * osc(t, 1), sqy=1 + 0.012 * b,
                head_dy=4.5 * osc(t, 2, -0.7), head_rot=1.5 * osc(t, 1, 0.5),
                ant=-2.0 * osc(t, 1, 0.5) + 3 * osc(t, 3),
                arm_l=4 * osc(t, 2, 1.2), arm_r=-4 * osc(t, 2, 0.4),
                eyes="normal", eye_dx=0.0, eye_dy=0.0, eye_sx=1.0, eye_sy=1.0,
                eye_rot=0.0, glow=0.35 + 0.35 * (0.5 + 0.5 * osc(t, 3)),
                blush=0.0, say=None, say_lift=0.0)


# --------------------------------------------------------- draw primitives
def ps(pts):
    return " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)


def tr(m, pts):
    return [m.apply(u, v) for u, v in pts]


def line(pts, color, w):
    return ["-fill", "none", "-stroke", color, "-strokewidth", f"{w:.2f}",
            "-draw", f"stroke-linecap round stroke-linejoin round polyline {ps(pts)}",
            "-stroke", "none"]


def poly(pts, color):
    return ["-stroke", "none", "-fill", color, "-draw", "polygon " + ps(pts)]


def ell(x, y, rx, ry, color):
    return ["-stroke", "none", "-fill", color,
            "-draw", f"ellipse {x:.1f},{y:.1f} {max(rx, .1):.1f},{max(ry, .1):.1f} 0,360"]


def ring(x, y, rx, ry, color, w):
    return ["-fill", "none", "-stroke", color, "-strokewidth", f"{w:.2f}",
            "-draw", f"ellipse {x:.1f},{y:.1f} {max(rx, .1):.1f},{max(ry, .1):.1f} 0,360",
            "-stroke", "none"]


def text(x, y, s, size, color, bold=True):
    return ["-stroke", "none", "-fill", color, "-font", BOLD if bold else FONT,
            "-pointsize", f"{max(size, 1):.1f}", "-draw", f'text {x:.1f},{y:.1f} "{s}"']


def heart_pts(cx, cy, s, n=28):
    out = []
    for i in range(n):
        a = TAU * i / n
        u = 16 * math.sin(a) ** 3
        v = -(13 * math.cos(a) - 5 * math.cos(2 * a) - 2 * math.cos(3 * a) - math.cos(4 * a))
        out.append((cx + u * s, cy + (v - 4) * s))
    return out


def star5(r, n=5, inner=0.45):
    return [((r if i % 2 == 0 else r * inner) * math.cos(-math.pi / 2 + math.pi * i / n),
             (r if i % 2 == 0 else r * inner) * math.sin(-math.pi / 2 + math.pi * i / n))
            for i in range(2 * n)]


def drop_pts(x, y, r):
    pts = [(x, y - 2.3 * r)]
    for i in range(13):
        a = math.pi * (-0.15 + 1.3 * i / 12)
        pts.append((x + r * math.cos(a), y + r * math.sin(a)))
    return pts


def a_(c, a):
    return c.replace("rgb(", "rgba(").replace(")", f",{clamp(a):.3f})")


# ------------------------------------------------------------------- eyes
def eye_mats(p, Hm):
    out = {}
    for side, sg in (("l", 1), ("r", -1)):
        cx, cy = EYE_C[side]
        out[side] = (Hm @ T(cx + p["eye_dx"], cy + p["eye_dy"]) @ R(sg * p["eye_rot"])
                     @ Sc(sg * p["eye_sx"], p["eye_sy"]))
    return out


def draw_eyes(p, Hm):
    kind = p["eyes"]
    w = 13 * S
    cmd = []
    if kind == "normal":
        for name, (x0, y0, x1, y1), sg in (("eye_l", EYE_L, 1), ("eye_r", EYE_R, -1)):
            lcx, lcy = (x1 - x0) / 2, (y1 - y0) / 2 + 6
            Em = (Hm @ T(x0 + p["eye_dx"], y0 + p["eye_dy"]) @ R(sg * p["eye_rot"], lcx, lcy)
                  @ Sc(p["eye_sx"], p["eye_sy"], lcx, lcy))
            cmd += layer(name, Em)
        return cmd
    for side, Le in eye_mats(p, Hm).items():
        cx, cy = Le.apply(0, 0)
        sx, sy = p["eye_sx"] * S, abs(p["eye_sy"]) * S
        if kind == "closed":      # sleepy  u
            cmd += line(tr(Le, [(32 * u, -4 + 11 * (1 - u * u)) for u in [i / 8 - 1 for i in range(17)]]), PINK, w)
        elif kind == "sad":
            cmd += line(tr(Le, [(30 * u, 4 - 10 * (1 - u * u) - 8 * u) for u in [i / 8 - 1 for i in range(17)]]), PINK, w)
        elif kind == "angry":
            cmd += line(tr(Le, [(30 * u, 9 * u - 3 * (1 - u * u)) for u in [i / 8 - 1 for i in range(17)]]), PINK, w * 1.2)
        elif kind == "dot":
            cmd += ell(cx, cy, 15 * sx, 15 * sy, PINK)
        elif kind == "o":
            cmd += ring(cx, cy, 22 * sx, 22 * sy, PINK, w * 0.85) + ell(cx, cy, 8 * sx, 8 * sy, PINK)
        elif kind == "heart":
            cmd += poly(tr(Le, heart_pts(0, 0, 1.75)), "rgb(255,72,108)")
            hx, hy = Le.apply(-12, -12)
            cmd += ell(hx, hy, 5 * sx, 3.5 * sy, "rgba(255,255,255,0.75)")
        elif kind == "star":
            cmd += poly(tr(Le, star5(30)), GOLD)
        elif kind == "spiral":
            n = 44
            cmd += line(tr(Le, [((3 + 25 * k / n) * math.cos(5 * math.pi * k / n),
                                 (3 + 25 * k / n) * math.sin(5 * math.pi * k / n))
                                for k in range(n + 1)]), PINK, w * 0.7)
        elif kind == "x":
            cmd += line(tr(Le, [(-18, -14), (18, 14)]), PINK, w) + line(tr(Le, [(-18, 14), (18, -14)]), PINK, w)
    return cmd


def draw_blush(p, Hm):
    a = p["blush"]
    if a <= 0.02:
        return []
    cmd = []
    for bx in (160, 372):
        x, y = Hm.apply(bx, 308)
        cmd += ell(x, y, 26 * S, 11 * S, f"rgba(255,105,135,{0.6 * a:.2f})")
        if a > 0.5:
            for k in (-1, 0, 1):
                x0, y0 = Hm.apply(bx + 12 * k - 4, 302)
                x1, y1 = Hm.apply(bx + 12 * k + 4, 314)
                cmd += line([(x0, y0), (x1, y1)], f"rgba(255,200,210,{(a - 0.5) * 1.6:.2f})", 2)
    return cmd


# ---------------------------------------------------------------- the 12
def sleep_pose(t):
    p = base(t)
    b = osc(t, 1)
    p.update(eyes="closed", sqy=1 + 0.03 * b, head_dy=14 + 6 * b, head_rot=7 + 2 * osc(t, 1, -0.5),
             ant=24 + 5 * osc(t, 1, -1.0), arm_l=-8 + 3 * b, arm_r=28 + 4 * b, rot=1.5 + 0.8 * b,
             glow=0.10 + 0.10 * (0.5 + 0.5 * b))
    return p


def sleep_fx(t, p, c):
    f = []
    for j in range(3):
        q = (t / L * 2 + j / 3) % 1
        x, y = c["Hm"].apply(440, 150)
        a = smooth(q / 0.2) * (1 - q)
        f += text(x + 34 * q + 6 * math.sin(TAU * q), y - 85 * q, "Z", 12 + 16 * q,
                  f"rgba(205,215,255,{a:.2f})")
    return [], f


def laugh_pose(t):
    p = base(t)
    e = win(t, 0.3, 3.9, 0.3)
    s, a = osc(t, 10), abs(osc(t, 5))
    q = dict(y=-8 * a, sqy=1 - 0.04 * (1 - a) + 0.02 * a, head_dy=-6 + 4 * s, head_rot=-5 + 4 * s,
             rot=2.5 * osc(t, 5), ant=12 * osc(t, 10, -1.2), arm_r=158 + 10 * s,
             arm_l=55 + 22 * osc(t, 10, 1.0), eye_sy=1.15, eye_sx=1.1, eye_dy=-3, glow=0.9,
             say="Hahaha!" if 0.5 < t < 3.6 else None)
    return mix(p, q, e)


def laugh_fx(t, p, c):
    e = win(t, 0.3, 3.9, 0.3)
    f = []
    for j in range(4):
        q = (t / L * 4 + j / 4) % 1
        left = j % 2 == 0
        x, y = c["Hm"].apply(30 if left else 500, 200)
        a = smooth(q / 0.15) * (1 - q) * e
        f += text(x + (-40 if left else 30) * q - (28 if left else 0), y - 70 * q, "Ha!",
                  13 + 7 * q, a_(GOLD, a))
    return [], f


def think_pose(t):
    p = base(t)
    e1 = win(t, 0.25, 2.95, 0.3, 0.15)
    e2 = win(t, 2.9, 3.95, 0.1, 0.25)
    q1 = dict(eyes="dot", eye_dx=16, eye_dy=-12, eye_sx=0.9, eye_sy=0.9,
              head_rot=-7 + 1.5 * osc(t, 2), head_dy=2.0, arm_r=-112 + 5 * osc(t, 8),
              arm_l=-6.0, rot=-1.5, ant=8 + 4 * osc(t, 2, -1), say="Hmm" + dots(t))
    p = mix(p, q1, e1)
    q2 = dict(eyes="normal", y=-30 * arc01(t, 2.95, 0.4), eye_sy=1.15, eye_sx=1.15, arm_r=-30.0,
              arm_l=40.0, head_rot=4.0, glow=1.0, say="Aha!")
    p = mix(p, q2, e2)
    p["ant"] += spring(t, 3.35, 22)
    return p


def think_fx(t, p, c):
    e1 = win(t, 0.25, 2.95, 0.3, 0.15)
    e2 = win(t, 2.9, 3.95, 0.1, 0.25)
    f = []
    for t0, (sx, sy), sz in ((0.6, (470, 120), 22), (1.2, (520, 60), 28), (1.8, (450, 30), 34)):
        if t > t0 and e1 > 0.01:
            x, y = c["Hm"].apply(sx, sy)
            k = pop(t - t0)
            f += text(x, y + 4 * osc(t, 4, t0), "?", sz * k, f"rgba(255,255,255,{0.9 * e1:.2f})")
    if e2 > 0.01:
        x, y = c["Hm"].apply(500, 40)
        k = pop(t - 2.95)
        for i in range(8):
            ang = TAU * i / 8 + t
            r0, r1 = 22 * k, 31 * k
            f += line([(x + r0 * math.cos(ang), y + r0 * math.sin(ang)),
                       (x + r1 * math.cos(ang), y + r1 * math.sin(ang))], a_(GOLD, e2), 3)
        f += ell(x, y, 16 * k, 16 * k, a_("rgb(255,226,110)", e2))
        f += poly([(x - 7 * k, y + 13 * k), (x + 7 * k, y + 13 * k), (x + 6 * k, y + 22 * k),
                   (x - 6 * k, y + 22 * k)], a_("rgb(170,170,185)", e2))
    return [], f


def surprised_pose(t):
    p = base(t)
    e = win(t, 0.75, 3.3, 0.06, 0.5)
    shake = 2 * osc(t, 21) * win(t, 1.1, 2.2, 0.1)
    q = dict(y=-45 * arc01(t, 0.75, 0.35), x=10.0, rot=-6 + shake,
             sqy=1.07 - 0.14 * win(t, 1.08, 1.25, 0.05), eyes="o",
             eye_sx=1 + 0.1 * osc(t, 12), eye_sy=1 + 0.1 * osc(t, 12), head_dy=-10.0, head_rot=-4.0,
             arm_l=115 + 6 * osc(t, 14), arm_r=-62 + 6 * osc(t, 14, 1), glow=1.0,
             say="Whoa!" if t < 3.1 else None, say_lift=70)
    p = mix(p, q, e)
    p["ant"] += spring(t, 0.75, -30, 4, 3) + spring(t, 1.1, 20)
    return p


def surprised_fx(t, p, c):
    e = win(t, 0.75, 3.3, 0.06, 0.5)
    f = []
    if e > 0.01:
        x, y = c["Am"].apply(320, -20)
        f += text(x, y, "!", 52 * pop(t - 0.78), f"rgba(255,70,90,{e:.2f})")
        sl = win(t, 0.78, 1.6, 0.05, 0.3)
        if sl > 0.01:
            cx, cy = c["Hm"].apply(262, 240)
            for i in range(7):
                ang = -math.pi + math.pi * i / 6
                r0 = 150 + 10 * osc(t, 12, i)
                f += line([(cx + r0 * math.cos(ang), cy + 0.75 * r0 * math.sin(ang)),
                           (cx + (r0 + 22) * math.cos(ang), cy + 0.75 * (r0 + 22) * math.sin(ang))],
                          f"rgba(255,255,255,{0.8 * sl:.2f})", 3)
    return [], f


def love_pose(t):
    p = base(t)
    beat = abs(osc(t, 4)) ** 3
    p.update(eyes="heart", eye_sx=0.9 + 0.25 * beat, eye_sy=0.9 + 0.25 * beat, x=10 * osc(t, 1),
             rot=4 * osc(t, 1), head_rot=6 * osc(t, 1, -0.5), arm_r=162 + 6 * osc(t, 2),
             arm_l=-25 + 5 * osc(t, 2), blush=0.75, ant=-8 * osc(t, 1, -1.2) + 2 * osc(t, 4),
             glow=0.5 + 0.4 * beat, say="Love you!" if 0.6 < t < 3.4 else None)
    return p


def love_fx(t, p, c):
    f = []
    for j in range(7):
        q = (t / L * 2 + j / 7) % 1
        x0, y0 = c["G0"].apply([90, 470, 160, 400, 60, 520, 262][j], 330)
        x = x0 + 12 * math.sin(TAU * (q * 2 + j / 3))
        y = y0 - 190 * q
        a = smooth(q / 0.15) * (1 - q) ** 0.8
        col = "rgb(255,72,108)" if j % 2 else "rgb(255,150,175)"
        f += poly(heart_pts(x, y, 0.45 + 0.35 * q + 0.1 * (j % 3)), a_(col, a))
    return [], f


def sad_pose(t):
    p = base(t)
    b = osc(t, 1)
    sigh = win(t, 1.6, 2.6, 0.4)
    p.update(eyes="sad", head_dy=12 + 3 * b + 6 * sigh, head_rot=5 + 1.5 * osc(t, 1, -0.6),
             ant=26 + 4 * osc(t, 1, -1.2) + 6 * sigh, arm_l=-12 + 2 * b, arm_r=96 + 3 * b,
             sqy=0.975 + 0.015 * b - 0.025 * sigh, rot=2.0, glow=0.12, eye_dy=4.0,
             say="Oh no..." if 0.9 < t < 3.2 else None, say_lift=150)
    return p


def sad_fx(t, p, c):
    f = []
    # tears roll down from the outer eye corners
    for j, (ex, ey) in enumerate(((148, 278), (382, 278))):
        for k in range(2):
            q = (t / L * 3 + j * 0.37 + k * 0.5) % 1
            x, y = c["Hm"].apply(ex, ey + 95 * q ** 1.6)
            a = smooth(q / 0.1) * (1 - q ** 3)
            f += poly(drop_pts(x, y, 4.5), f"rgba(120,195,255,{0.9 * a:.2f})")
    # little rain cloud above the antenna
    cx, cy = c["Am"].apply(266, -70)
    cx += 4 * osc(t, 1)
    for k in range(7):
        q = (t / L * 6 + k / 7) % 1
        rx = cx - 30 + 10 * k
        f += line([(rx, cy + 14 + 32 * q), (rx - 2, cy + 22 + 32 * q)],
                  f"rgba(150,190,240,{(1 - q) * 0.85:.2f})", 2)
    for dx, dy, r in ((-22, 4, 14), (0, -6, 19), (22, 2, 15), (8, 8, 14), (-10, 8, 13)):
        f += ell(cx + dx, cy + dy, r, r * 0.85, "rgb(118,126,145)")
    f += ell(cx - 5, cy - 9, 8, 5, "rgba(170,178,195,0.9)")
    return [], f


def angry_pose(t):
    p = base(t)
    e = win(t, 0.25, 3.95, 0.25)
    sh = osc(t, 21)
    q = dict(eyes="angry", x=3 * sh, rot=1.5 * osc(t, 21, 1.3), head_dy=-3.0, head_rot=2 * osc(t, 7),
             sqy=1.03, arm_l=80 + 10 * osc(t, 14), arm_r=-12 + 10 * osc(t, 14, 1.5), ant=7 * sh,
             glow=1.0, say="Grrr!" if 0.4 < t < 3.7 else None)
    return mix(p, q, e)


def angry_fx(t, p, c):
    e = win(t, 0.25, 3.95, 0.25)
    f = []
    if e < 0.01:
        return [], f
    for side, (sx, sy) in ((-1, (60, 150)), (1, (470, 150))):
        for j in range(3):
            q = (t / L * 6 + j / 3 + (0.15 if side > 0 else 0)) % 1
            x, y = c["Hm"].apply(sx, sy)
            a = 0.6 * (1 - q) * smooth(q / 0.15) * e
            f += ell(x + side * 45 * q, y - 70 * q, 6 + 14 * q, 6 + 14 * q, f"rgba(235,235,245,{a:.2f})")
    x, y = c["Hm"].apply(440, 95)
    k = (1 + 0.25 * abs(osc(t, 7))) * e
    for qx, qy in ((1, 1), (1, -1), (-1, 1), (-1, -1)):
        f += line([(x + qx * 3 * k, y + qy * 11 * k), (x + qx * 3 * k, y + qy * 3 * k),
                   (x + qx * 11 * k, y + qy * 3 * k)], "rgb(255,60,80)", 3.5)
    return [], f


def dizzy_pose(t):
    p = base(t)
    p.update(eyes="spiral", eye_rot=-360 * 3 * t / L, x=12 * osc(t, 2), y=-4 * (1 + osc(t, 2, math.pi / 2)),
             rot=7 * osc(t, 2, math.pi / 2), head_rot=-10 * osc(t, 2, 0.6), ant=18 * osc(t, 2, 1.4),
             arm_l=30 + 25 * osc(t, 3), arm_r=40 + 25 * osc(t, 3, 2), glow=0.3 + 0.3 * abs(osc(t, 3)),
             say="Woozy..." if 1.0 < t < 3.2 else None, say_lift=40)
    return p


def dizzy_fx(t, p, c):
    back, front = [], []
    cx, cy = c["Hm"].apply(266, 70)
    for j in range(3):
        th = TAU * (t / L * 3) + j * TAU / 3
        d = math.sin(th)
        x, y = cx + 95 * math.cos(th), cy + 16 * d
        pts = star5(8 + 3 * d)
        shape = poly([(x + u, y + v) for u, v in pts], a_(GOLD, 0.65 + 0.35 * d))
        (front if d >= 0 else back).extend(shape)
    return back, front


def celebrate_pose(t):
    p = base(t)
    ph = (t / L * 4) % 1
    a = math.sin(math.pi * ph)
    land = smooth(1 - min(ph, 1 - ph) / 0.08)
    p.update(eyes="star", eye_rot=72 * t / L, eye_sx=1 + 0.1 * a, eye_sy=1 + 0.1 * a, y=-48 * a,
             sqy=1 + 0.07 * a - 0.10 * land, arm_l=118 + 18 * osc(t, 8), arm_r=-42 - 14 * osc(t, 8, 1.0),
             head_rot=5 * osc(t, 4), ant=-14 * osc(t, 4, -1.2), glow=0.6 + 0.4 * a,
             say="Yay!" if t < 2.1 else "Woohoo!")
    return p


CONF = ["rgb(255,90,120)", "rgb(255,214,90)", "rgb(110,200,255)", "rgb(130,230,150)",
        "rgb(200,140,255)", "rgb(255,160,80)"]


def celebrate_fx(t, p, c):
    back, front = [], []
    for j in range(28):
        k = 1 + (j % 2)
        q = (t / L * k + j * 0.37) % 1
        x0 = (j * 97 + 23) % W
        x = x0 + 14 * math.sin(TAU * (q * 3 + j * 0.2))
        y = -20 + (H * 0.95 + 40) * q
        ang = TAU * q * 4 * (1 if j % 3 else -1) + j
        w, h = 6.0, 3.0
        co, si = math.cos(ang), math.sin(ang)
        pts = [(x + co * u - si * v, y + si * u * 0.6 + co * v) for u, v in
               ((-w, -h), (w, -h), (w, h), (-w, h))]
        (back if j % 3 == 0 else front).extend(poly(pts, CONF[j % len(CONF)]))
    return back, front


def scan_pose(t):
    p = base(t)
    e = win(t, 0.2, 3.35, 0.2, 0.12)
    e2 = win(t, 3.35, 4.05, 0.1, 0.2)
    q = dict(eyes="dot", eye_dx=24 * osc(t, 2), eye_sx=0.75, eye_sy=0.75, head_rot=2.5 * osc(t, 2),
             glow=0.6 + 0.4 * abs(osc(t, 6)), say="Analyzing" + dots(t))
    p = mix(p, q, e)
    q2 = dict(eyes="normal", y=-24 * arc01(t, 3.4, 0.35), eye_sx=1.12, eye_sy=1.12, arm_r=-38.0,
              glow=1.0, say="Got it!")
    p = mix(p, q2, e2)
    p["ant"] += spring(t, 3.75, 20)
    return p


def scan_fx(t, p, c):
    e = win(t, 0.2, 3.35, 0.2, 0.12)
    f = []
    if e < 0.01:
        return [], f
    xb = 267 + 140 * osc(t, 2)
    for w, a in ((30, 0.10), (14, 0.20), (5, 0.6)):
        f += poly(tr(c["Hm"], [(xb - w / 2, 174), (xb + w / 2, 174), (xb + w / 2, 336), (xb - w / 2, 336)]),
                  f"rgba(120,230,255,{a * e:.2f})")
    x, y = c["Am"].apply(266, 6)
    for j in range(3):
        q = (t / L * 3 + j / 3) % 1
        r = 8 + 34 * q
        pts = [(x + r * math.cos(a), y + r * math.sin(a))
               for a in [math.radians(-150 + 120 * i / 12) for i in range(13)]]
        f += line(pts, f"rgba(120,230,255,{(1 - q) * e:.2f})", 2.5)
    return [], f


def charge_pose(t):
    p = base(t)
    lvl = clamp((t - 0.3) / 2.7)
    e1 = win(t, 0.05, 3.02, 0.3, 0.06)
    e2 = win(t, 3.0, 4.15, 0.06, 0.3)
    q1 = dict(eyes="closed", head_dy=13 * (1 - lvl), head_rot=5 * (1 - lvl),
              ant=22 * (1 - lvl) + 2 * osc(t, 10) * lvl, arm_l=-8 * (1 - lvl), arm_r=25 * (1 - lvl),
              sqy=0.98 + 0.02 * lvl + 0.006 * osc(t, 21) * lvl, x=0.8 * osc(t, 21) * lvl,
              glow=0.1 + 0.5 * lvl, say="Charging" + dots(t))
    p = mix(p, q1, e1)
    q2 = dict(eyes="normal", y=-36 * arc01(t, 3.05, 0.4), arm_l=110.0, arm_r=-45.0, eye_sx=1.12,
              eye_sy=1.12, glow=1.0, say="100%!")
    p = mix(p, q2, e2)
    p["ant"] += spring(t, 3.45, 24)
    return p


def charge_fx(t, p, c):
    f = []
    a = win(t, 0.05, 4.15, 0.3)
    if a < 0.01:
        return [], f
    lvl = clamp((t - 0.3) / 2.7)
    x, y = c["Hm"].apply(575, 70)
    bw, bh = 46, 22
    f += ["-fill", "none", "-stroke", f"rgba(235,235,245,{a:.2f})", "-strokewidth", "2.5",
          "-draw", f"roundrectangle {x - bw / 2:.1f},{y - bh / 2:.1f} {x + bw / 2:.1f},{y + bh / 2:.1f} 4,4",
          "-stroke", "none"]
    f += poly([(x + bw / 2 + 2, y - 5), (x + bw / 2 + 6, y - 5), (x + bw / 2 + 6, y + 5),
               (x + bw / 2 + 2, y + 5)], f"rgba(235,235,245,{a:.2f})")
    segs = lvl * 5
    for s in range(5):
        on = clamp(segs - s)
        if s == int(segs) and lvl < 1:
            on *= 0.5 + 0.5 * abs(osc(t, 10))
        if on <= 0.02:
            continue
        sx0 = x - bw / 2 + 4 + s * 8
        col = "rgb(255,90,100)" if lvl < 0.25 else ("rgb(255,200,80)" if lvl < 0.6 else "rgb(90,225,130)")
        f += poly([(sx0, y - bh / 2 + 4), (sx0 + 6, y - bh / 2 + 4), (sx0 + 6, y + bh / 2 - 4),
                   (sx0, y + bh / 2 - 4)], a_(col, on * a))
    bolt = [(x + 2, y - 15), (x - 7, y + 2), (x - 1, y + 2), (x - 3, y + 15), (x + 7, y - 2), (x + 1, y - 2)]
    f += poly([(u, v - 22) for u, v in bolt], a_(GOLD, a * (0.55 + 0.45 * abs(osc(t, 6)))))
    sp = clamp((t - 3.0) / 0.7) if 3.0 <= t < 3.7 else None
    if sp is not None:
        for j in range(6):
            ang = TAU * j / 6
            f += ["-stroke", "none", "-fill", a_(GOLD, 1 - sp),
                  "-draw", star(x + math.cos(ang) * (20 + 34 * sp), y + math.sin(ang) * (14 + 26 * sp), 8 - 4 * sp)]
    return [], f


def shy_pose(t):
    p = base(t)
    g = win(t, 1.5, 2.3, 0.15, 0.2)
    p.update(eye_dx=-12 + 18 * g, eye_dy=9 - 14 * g, eye_sy=0.85, head_rot=-9 + 3 * osc(t, 1) + 5 * g,
             head_dy=6 - 3 * g, x=6 * osc(t, 1), rot=-2 * osc(t, 1), arm_r=160 + 8 * osc(t, 4),
             arm_l=-18 + 4 * osc(t, 4, 1), blush=0.65 + 0.3 * win(t, 2.1, 3.2, 0.15),
             ant=6 * osc(t, 1, -1.3), say="Hehe..." if 2.4 < t < 3.9 else None)
    return p


def shy_fx(t, p, c):
    f = []
    e = win(t, 2.2, 3.8, 0.2)
    for j in range(3):
        q = clamp((t - 2.2 - 0.25 * j) / 1.4)
        if 0 < q < 1:
            x, y = c["Hm"].apply(470 + 30 * j, 230)
            f += poly(heart_pts(x + 20 * q, y - 70 * q, 0.35 + 0.1 * j),
                      f"rgba(255,140,170,{(1 - q) * e:.2f})")
    return [], f


ANIMS = {
    "sleep": ("Sleeping", sleep_pose, sleep_fx, []),
    "laugh": ("Laughing", laugh_pose, laugh_fx, [0.15, 4.0]),
    "think": ("Thinking", think_pose, think_fx, [0.12, 1.5, 2.45]),
    "surprised": ("Surprised", surprised_pose, surprised_fx, [0.35, 3.75]),
    "love": ("In love", love_pose, love_fx, [1.3, 3.0]),
    "sad": ("Sad", sad_pose, sad_fx, []),
    "angry": ("Angry", angry_pose, angry_fx, [0.1]),
    "dizzy": ("Dizzy", dizzy_pose, dizzy_fx, []),
    "celebrate": ("Celebrating", celebrate_pose, celebrate_fx, []),
    "scan": ("Analyzing", scan_pose, scan_fx, [3.9]),
    "charge": ("Charging", charge_pose, charge_fx, [3.85]),
    "shy": ("Shy", shy_pose, shy_fx, [0.9, 3.3, 3.6]),
}


# ---------------------------------------------------------------- render
def prep():
    os.makedirs(CACHE, exist_ok=True)
    subprocess.run(["convert", "-size", f"{W}x{H}", "gradient:#1b1c24-#0a0b0f", BG], check=True)
    for n in PARTS:
        src = os.path.join(RIG, n + ".png")
        dst = os.path.join(CACHE, n + ".png")
        if n.startswith("eye_"):
            shutil.copy(src, dst)
            OFF[n] = (0, 0)
            continue
        bb = subprocess.run(["convert", src, "-format", "%@", "info:"], capture_output=True,
                            text=True, check=True).stdout.strip()
        wh, x, y = bb.split("+")
        w, h = (int(v) for v in wh.split("x"))
        x0, y0 = max(0, int(x) - 4), max(0, int(y) - 4)
        subprocess.run(["convert", src, "-crop", f"{w + 8}x{h + 8}+{x0}+{y0}", "+repage", dst], check=True)
        OFF[n] = (x0, y0)


def layer(name, m, alpha=1.0):
    ox, oy = OFF[name]
    m = m @ T(ox, oy)
    args = ["(", os.path.join(CACHE, name + ".png"), "-virtual-pixel", "transparent",
            "-background", "none", "-define", f"distort:viewport={W}x{H}+0+0",
            "-distort", "AffineProjection", m.im(), "+repage"]
    if alpha < 0.999:
        args += ["-channel", "A", "-evaluate", "multiply", f"{max(alpha, 0):.3f}", "+channel"]
    return args + [")", "-compose", "over", "-composite"]


def bubble(p, Am):
    txt = p["say"]
    if not txt:
        return []
    tx, ty = Am.apply(266, -p["say_lift"])
    bw, bh = 16 + 9.1 * len(txt), 30
    bx = clamp(tx - bw / 2, 6, W - bw - 6)
    by = max(6, ty - bh - 18)
    tx = clamp(tx, bx + 14, bx + bw - 14)
    return ["-stroke", "none", "-fill", "rgba(0,0,0,0.25)",
            "-draw", f"roundrectangle {bx + 2:.1f},{by + 3:.1f} {bx + bw + 2:.1f},{by + bh + 3:.1f} 12,12",
            "-fill", "rgb(255,253,245)",
            "-draw", f"roundrectangle {bx:.1f},{by:.1f} {bx + bw:.1f},{by + bh:.1f} 12,12",
            "-draw", f"polygon {tx - 7:.1f},{by + bh - 1:.1f} {tx + 7:.1f},{by + bh - 1:.1f} {tx:.1f},{by + bh + 9:.1f}",
            "-fill", "rgb(28,28,34)", "-font", FONT, "-pointsize", "15",
            "-draw", f'text {bx + 8:.1f},{by + 20:.1f} "{txt}"']


def render(job):
    name, i = job
    _, pose_fn, fx_fn, blinks = ANIMS[name]
    t = i / FPS
    p = pose_fn(t)
    p["eye_sy"] *= blink(t, blinks)
    qy = p["sqy"]
    qx = 1 + (1 - qy) * 0.7
    G = (T(GROUND[0] + p["x"], GROUND[1] + p["y"]) @ R(p["rot"]) @ Sc(S * qx, S * qy)
         @ T(-FEET[0], -FEET[1]))
    G0 = T(GROUND[0] + p["x"] * 0.6, GROUND[1]) @ Sc(S, S) @ T(-FEET[0], -FEET[1])
    Hm = G @ T(0, p["head_dy"]) @ R(p["head_rot"], *NECK)
    Am = Hm @ R(p["ant"], *ANT)
    ctx = dict(G=G, G0=G0, Hm=Hm, Am=Am)
    back, front = fx_fn(t, p, ctx)
    lift = T(0, p["head_dy"] * 0.35)

    hop = max(0.0, -p["y"])
    k = 1 - min(hop, 120) / 120 * 0.45
    cmd = ["convert", BG]
    cmd += layer("shadow", G0 @ Sc(k, k, 262, 709), alpha=0.45 + 0.55 * k)
    cmd += back
    cmd += layer("neck", G @ T(0, p["head_dy"] * 0.5))
    cmd += layer("arm_l", G @ lift @ R(p["arm_l"], *SHOULDER_L))
    cmd += layer("body", G)
    cmd += layer("arm_r", G @ lift @ R(p["arm_r"], *SHOULDER_R))
    cmd += layer("antenna", Am)
    cmd += layer("head", Hm)
    cmd += layer("ear_glow", Hm, alpha=p["glow"])
    cmd += draw_eyes(p, Hm)
    cmd += draw_blush(p, Hm)
    cmd += front
    cmd += bubble(p, Am)
    out = os.path.join(TMP, name, f"f{i:03d}.png")
    cmd += ["-alpha", "off", out]
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError(f"{name} frame {i}: {r.stderr[:600]}")
    return job


def ensure_dirs(names):
    for n in names:
        os.makedirs(os.path.join(TMP, n), exist_ok=True)


def showcase():
    """4x3 grid GIF of all clips with labels."""
    names = list(ANIMS)
    gdir = os.path.join(TMP, "_grid")
    os.makedirs(gdir, exist_ok=True)
    tw, th = W // 2, H // 2
    for i in range(N):
        cmd = ["convert"]
        for r in range(3):
            cmd += ["("]
            for c in range(4):
                n = names[r * 4 + c]
                cmd += ["(", os.path.join(TMP, n, f"f{i:03d}.png"), "-resize", f"{tw}x{th}!",
                        "-fill", "rgba(255,255,255,0.85)", "-font", BOLD, "-pointsize", "14",
                        "-gravity", "south", "-annotate", "+0+8", ANIMS[n][0], "-gravity", "None", ")"]
            cmd += ["+append", ")"]
        cmd += ["-append", "+repage", os.path.join(gdir, f"f{i:03d}.png")]
        subprocess.run(cmd, check=True)
    out = os.path.join(OUT, "00-all-animations.gif")
    subprocess.run(["convert", "-delay", "6", "-loop", "0", os.path.join(gdir, "f*.png"),
                    "-fuzz", "2%", "-layers", "Optimize", out], check=True)
    return out


def main():
    prep()
    names = list(ANIMS)
    shutil.rmtree(TMP, ignore_errors=True)
    ensure_dirs(names)
    os.makedirs(OUT, exist_ok=True)
    jobs = [(n, i) for n in names for i in range(N)]
    with Pool(2) as pool:
        for k, _ in enumerate(pool.imap_unordered(render, jobs, chunksize=4)):
            if (k + 1) % 70 == 0:
                print(f"{k + 1}/{len(jobs)} frames", flush=True)
    for idx, n in enumerate(names, 1):
        out = os.path.join(OUT, f"{idx:02d}-{n}.gif")
        subprocess.run(["convert", "-delay", "6", "-loop", "0", os.path.join(TMP, n, "f*.png"),
                        "-fuzz", "1%", "-layers", "Optimize", out], check=True)
        print("OK", os.path.basename(out), os.path.getsize(out), flush=True)
    out = showcase()
    print("OK", os.path.basename(out), os.path.getsize(out), flush=True)


def keys():
    """Contact sheet: 2 key frames per clip -> _keys.png"""
    prep()
    names = list(ANIMS)
    ensure_dirs(names)
    picks = {"sleep": (10, 40), "laugh": (30, 45), "think": (25, 57), "surprised": (17, 30),
             "love": (20, 45), "sad": (15, 35), "angry": (20, 40), "dizzy": (10, 30),
             "celebrate": (8, 40), "scan": (20, 62), "charge": (25, 56), "shy": (15, 50)}
    jobs = [(n, i) for n in names for i in picks[n]]
    with Pool(2) as pool:
        list(pool.imap_unordered(render, jobs))
    rows = []
    for r in range(4):
        row = []
        for n in names[r * 3:(r + 1) * 3]:
            row += [os.path.join(TMP, n, f"f{i:03d}.png") for i in picks[n]]
        rows.append(["(", *row, "+append", ")"])
    out = os.path.join(HERE, "_keys.png")
    subprocess.run(["convert", *sum(rows, []), "-append", "-resize", "50%", out], check=True)
    print("OK", out)


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--keys":
        keys()
    elif len(sys.argv) > 2:
        prep()
        ensure_dirs([sys.argv[1]])
        for a in sys.argv[2:]:
            render((sys.argv[1], int(a)))
            print("frame", a, "ok")
    else:
        main()
