#!/usr/bin/env python3
"""Slice design/robot-pet/robot.png into independently animatable rig parts.

Every part is saved as a full-size 603x760 transparent layer that keeps its
original position, so re-assembling the untouched parts reproduces the PNG
exactly (only the eyes are lifted onto their own layer).
"""
import os
import subprocess

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "robot.png")
RIG = os.path.join(HERE, "rig")
VISOR = "rgb(20,20,22)"
GLARE = "rgb(32,32,34)"
PINK = "rgb(255,122,138)"

# Eye boxes (x0, y0, x1, y1) measured from the 603x760 sprite
EYE_L = (141, 230, 236, 290)
EYE_R = (295, 230, 390, 290)


def run(*args):
    subprocess.run(["convert", *args], check=True)


def p(name):
    return os.path.join(RIG, name)


def masked(mask_args, out):
    """robot.png with alpha multiplied by a mask built from mask_args."""
    run(SRC,
        "(", "+clone", "-alpha", "extract",
        "(", *mask_args, "-morphology", "Dilate", "Disk:2", ")",
        "-compose", "multiply", "-composite", ")",
        "-alpha", "off", "-compose", "copy_opacity", "-composite", out)


def main():
    os.makedirs(RIG, exist_ok=True)
    for i in range(1, 6):
        run(SRC, "-alpha", "extract", "-threshold", "10%",
            "-define", "connected-components:area-threshold=50",
            "-define", f"connected-components:keep={i}",
            "-define", "connected-components:mean-color=true",
            "-connected-components", "8", "-threshold", "50%", p(f"m{i}.png"))

    # component ids: 1 head+antenna+neck, 2 right arm, 3 body, 4 left arm, 5 shadow
    masked([p("m2.png")], p("arm_r.png"))
    masked([p("m3.png")], p("body.png"))
    masked([p("m4.png")], p("arm_l.png"))
    masked([p("m5.png")], p("shadow.png"))
    masked([p("m1.png"), "-fill", "black", "-draw", "rectangle 0,101 603,760"],
           p("antenna.png"))
    masked([p("m1.png"), "-fill", "black", "-draw", "rectangle 0,0 603,100",
            "-draw", "rectangle 0,392 603,760"], p("head_full.png"))
    masked([p("m1.png"), "-fill", "black", "-draw", "rectangle 0,0 603,391"],
           p("neck.png"))

    # eyes: lift the pink arcs onto their own layers, paint the visor clean
    for name, (x0, y0, x1, y1) in (("eye_l", EYE_L), ("eye_r", EYE_R)):
        run(p("head_full.png"), "-crop", f"{x1-x0}x{y1-y0}+{x0}+{y0}", "+repage",
            "-fuzz", "18%", "-transparent", VISOR, p(name + ".png"))
    # only repaint pinkish pixels (red >> green) inside the eye boxes, so the
    # glass glare stripe and visor stay pixel-identical
    eye_mask = p("eye_mask.png")
    args = [p("head_full.png"), "-alpha", "off", "-fx", "(r-g)>0.04 ? 1 : 0",
            "-fill", "black", "-draw", "rectangle 0,0 603,229",
            "-draw", "rectangle 0,291 603,760",
            "-draw", "rectangle 0,0 140,760", "-draw", "rectangle 237,0 294,760",
            "-draw", "rectangle 391,0 603,760",
            "-morphology", "Dilate", "Disk:1.5", eye_mask]
    run(*args)
    run(p("head_full.png"),
        "(", "-size", "603x760", f"xc:{VISOR}", "-fill", GLARE, "-stroke", "none",
        "-draw", "polygon 131,160 191,160 131,360 101,360", ")", eye_mask,
        "-compose", "over", "-composite", p("head.png"))

    # ear-light glow overlay (pulsed by the animator, rides the head)
    run("-size", "603x760", "xc:none", "-fill", "rgba(255,190,200,1)", "-stroke", "none",
        "-draw", "roundrectangle 34,216 49,274 7,7",
        "-draw", "roundrectangle 479,220 495,277 7,7",
        "-channel", "RGBA", "-blur", "0x5", "+channel", p("ear_glow.png"))

    # sanity: re-assemble untouched parts == original
    run(p("shadow.png"), p("neck.png"), "-composite", p("body.png"), "-composite",
        p("arm_l.png"), "-composite", p("arm_r.png"), "-composite",
        p("antenna.png"), "-composite", p("head.png"), "-composite",
        p("eye_l.png"), "-geometry", f"+{EYE_L[0]}+{EYE_L[1]}", "-composite",
        p("eye_r.png"), "-geometry", f"+{EYE_R[0]}+{EYE_R[1]}", "-composite",
        p("reassembled.png"))
    r = subprocess.run(["compare", "-metric", "RMSE", SRC, p("reassembled.png"),
                        "null:"], capture_output=True, text=True)
    print("reassembly RMSE vs original:", r.stderr.strip())


if __name__ == "__main__":
    main()
