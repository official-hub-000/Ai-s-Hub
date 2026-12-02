#!/usr/bin/env python3
"""Rebrands one ArtCraft app's source tree as an Ai'sHub app (used by .github/workflows/crafts.yml).

    python3 crafts/rebrand.py <source-dir> <app-id>

What changes (only what people see; code identifiers, crate names and file formats stay as they are, so the build
does not break):
  * text in Rust string literals: the app's name (PhotoCraft -> Ai'sHub Photo), "ArtCraft" -> "Ai'sHub" and the
    desktop app id (ai.storyteller.photocraft -> com.aishub.photo, the window class the menu matches). Literals
    that look like paths or file names, byte strings, raw strings and tests are left alone.
  * the same names in the app's own translation files (JSON, Fluent, gettext), keys and texts alike, so lookups
    still match.
  * REBRANDED.md at the top: what was changed, from which upstream commit (Apache-2.0 section 4: modified files are
    marked, LICENSE and NOTICE are kept).
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.abspath(__file__))
SKIP_DIRS = {"tests", "test", "benches", "examples", "fuzz", "xtask", "target", "vendor", ".git", "perf", "scorecard",
             "corpus", "testdata", "fixtures", "lint"}
STRING = re.compile(r'(?<![A-Za-z0-9_#\'"])"((?:[^"\\\n]|\\.)*)"')
PATHLIKE = re.compile(r'/|\\\\|\\[^nrt0"\'\\u]|^[^ ]*\.[A-Za-z0-9]{1,5}$|^\.|https?:')
PATH_CALL = re.compile(r'(join|push|from|new|dir|var|var_os|Path|replace|replacen|starts_with|ends_with|contains|strip_prefix|strip_suffix|eq|==|!=|=>)\(?\s*$')


def main():
    src, app_id = sys.argv[1], sys.argv[2]
    app = next(a for a in json.load(open(os.path.join(ROOT, "apps.json")))["apps"] if a["id"] == app_id)
    new = app["name"]
    pairs = [(re.compile(r"(?<![A-Za-z0-9_])" + re.escape(n) + r"(?![A-Za-z0-9_])"), new) for n in app["upstream_names"]]
    pairs.append((re.compile(r"(?<![A-Za-z0-9_])ArtCraft(?![A-Za-z0-9_])"), "Ai'sHub"))
    old_id = app["upstream_app_id"]
    id_re = re.compile(r"(?<![A-Za-z0-9_.-])" + re.escape(old_id) + r"(?![A-Za-z0-9_-])")

    def brand(text, ids=True):
        for rx, rep in pairs:
            text = rx.sub(rep.replace("\\", "\\\\"), text)
        if ids:
            text = id_re.sub(app["app_id"], text)
        return text

    repo = app["repo"]
    home = "https://github.com/official-hub-000/Ai-s-Hub"
    slugs = [repo] + (["slidecraft"] if repo == "deckcraft" else [])
    # the project's pages only (not its other URLs: some are XML namespaces or test data that files carry)
    urls = [(re.compile(r"https?://github\.com/storytold/" + re.escape(repo) + r"(?=(/issues|/releases|/discussions)?(/[0-9]+|/new|/latest)?[\"#?)\s])"), home),
            (re.compile(r"(?<![/.\w])getartcraft\.com/apps/(" + "|".join(map(re.escape, slugs)) + r")\b"), "github.com/official-hub-000/Ai-s-Hub"),
            (re.compile(r"\bon getartcraft\.com\b"), "on GitHub"),
            (re.compile(r"https?://(www\.)?getartcraft\.com/apps/(" + "|".join(map(re.escape, slugs)) + r")/?(?=[\"#?)\s]|$)"), home),
            (re.compile(r'"storytold/' + re.escape(repo) + '"'), '"official-hub-000/Ai-s-Hub"')]
    # the update checker's app entry: its name, maker and releases (so an update never brings the original back)
    upd = re.compile(r"^(\s*)(\.\.craft(?:_update|::update)::(?:suite::[A-Z_]+|(?:app::)?App::new\())", re.M)
    upd_fields = (f'\\1repo: "official-hub-000/Ai-s-Hub",\n\\1name: "{new}",\n\\1developer: "Ai\'sHub",\n'
                  f'\\1bundle_id_override: Some("{app["app_id"]}"),\n\\1\\2')

    def literal(m):
        body = m.group(1)
        if PATH_CALL.search(m.string[:m.start()]):
            return m.group(0)
        # the app id alone (it ends like a file name: ai.storyteller.photocraft)
        if id_re.fullmatch(body):
            return '"' + app["app_id"] + '"'
        if PATHLIKE.search(body):
            return m.group(0)
        return '"' + brand(body, ids=False) + '"'

    changed = files = 0
    for dirpath, dirnames, filenames in os.walk(src):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        rel = os.path.relpath(dirpath, src)
        for f in filenames:
            p = os.path.join(dirpath, f)
            if f.endswith(".rs"):
                if f in ("tests.rs", "test.rs") or f.endswith("_tests.rs") or f.endswith("_test.rs"):
                    continue
                try:
                    lines = open(p, encoding="utf-8").read().split("\n")
                except UnicodeDecodeError:
                    continue
                out = []
                for line in lines:
                    s = line.lstrip()
                    if s.startswith("//") or s.startswith("#[") or "DIR" in line or "assert" in line:
                        out.append(line)
                        continue
                    out.append(STRING.sub(literal, line))
                new_text = "\n".join(out)
                for rx, rep in urls:
                    new_text = rx.sub(rep, new_text)
                if "bundle_id_override" not in new_text:
                    new_text = upd.sub(upd_fields, new_text)
            elif f.endswith((".ftl", ".po", ".json")) and re.search(r"(^|/)(i18n|locales?|lang|translations?)(/|$)", rel):
                try:
                    text = open(p, encoding="utf-8").read()
                except UnicodeDecodeError:
                    continue
                new_text = brand(text, ids=False)
            else:
                continue
            files += 1
            old_text = open(p, encoding="utf-8").read()
            if new_text != old_text:
                open(p, "w", encoding="utf-8").write(new_text)
                changed += 1

    with open(os.path.join(src, "REBRANDED.md"), "w", encoding="utf-8") as fh:
        fh.write(f"""# {new}

This is {app['upstream_names'][0]} ({app['upstream']}, commit {app['rev']}), rebranded as **{new}** for Ai'sHub
(https://github.com/official-hub-000/Ai-s-Hub). It is distributed under the same licenses as the original
(MIT OR Apache-2.0, see LICENSE-APACHE, LICENSE-MIT and NOTICE, kept unchanged).

Changes made by Ai'sHub (crafts/rebrand.py in the Ai'sHub repository):
- the name shown to people: "{'", "'.join(app['upstream_names'])}" -> "{new}", "ArtCraft" -> "Ai'sHub";
- the desktop app id: {old_id} -> {app['app_id']};
- packaged as {app['package']} (Debian package, command `{app['package']}`).
Code, crate names, file formats and features are otherwise the original's.
""")
    print(f"{new}: rebranded {changed} of {files} files")


if __name__ == "__main__":
    main()
