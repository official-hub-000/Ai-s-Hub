#!/usr/bin/env python3
"""Write skills/<id>/SKILL.md for every entry of the Ai'sHub skills pack.

Each skill is one folder holding one SKILL.md: YAML front matter (name,
description) that agents read to decide when to load it, then a short playbook
they follow. The data lives in skills_pack_data1..3.py so a pack of 100+ skills
stays reviewable; re-run after any edit:

    python3 scripts/gen_skills_pack.py
"""
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from skills_pack_data1 import SKILLS as PART1  # noqa: E402
from skills_pack_data2 import SKILLS as PART2  # noqa: E402
from skills_pack_data3 import SKILLS as PART3  # noqa: E402

ROOT = HERE.parent
OUT = ROOT / "skills"

ID_RE = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")


def render(skill):
    sid, title, desc, intro, when, steps, output, tips = skill
    when_lines = "\n".join(f"- {w}" for w in when)
    step_lines = "\n".join(f"{i}. {s}" for i, s in enumerate(steps, 1))
    tip_lines = "\n".join(f"- {t}" for t in tips)
    return (
        f"---\n"
        f"name: {sid}\n"
        f"description: {desc}\n"
        f"---\n\n"
        f"# {title}\n\n"
        f"{intro}\n\n"
        f"## When to use\n"
        f"{when_lines}\n\n"
        f"## How to do it\n"
        f"{step_lines}\n\n"
        f"## Output\n"
        f"{output}\n\n"
        f"## Tips\n"
        f"{tip_lines}\n"
    )


def main():
    pack = list(PART1) + list(PART2) + list(PART3)
    seen = set()
    for s in pack:
        sid, title, desc, intro, when, steps, output, tips = s
        if not ID_RE.match(sid):
            raise SystemExit(f"bad id: {sid!r}")
        if sid in seen:
            raise SystemExit(f"duplicate id: {sid}")
        seen.add(sid)
        if not desc or len(desc) > 1024:
            raise SystemExit(f"{sid}: bad description length {len(desc)}")
        # a colon+space inside a plain YAML value breaks real YAML parsers (Claude reads this file too)
        if ": " in desc or desc[0] in ">|'\"#&*!%@`{[-?" or desc.endswith(":"):
            raise SystemExit(f"{sid}: description is not YAML-safe: {desc!r}")
        if not (title and intro and when and steps and output and tips):
            raise SystemExit(f"{sid}: empty section")
    OUT.mkdir(exist_ok=True)
    for s in pack:
        sid = s[0]
        d = OUT / sid
        d.mkdir(exist_ok=True)
        (d / "SKILL.md").write_text(render(s), encoding="utf-8")
    print(f"wrote {len(pack)} skills to {OUT}")


if __name__ == "__main__":
    main()
