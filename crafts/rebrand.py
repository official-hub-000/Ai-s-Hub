#!/usr/bin/env python3
"""Rebrands one ArtCraft app's source tree as an Ai'sHub app (used by .github/workflows/crafts.yml).

    python3 crafts/rebrand.py <source-dir> <app-id>

What changes (only what people see; code identifiers, crate names and file formats stay as they are, so the build
does not break):
  * text in Rust string literals: the app's name (PhotoCraft -> Ai'sHub Photo), "ArtCraft" -> "Ai'sHub" and the
    desktop app id (ai.storyteller.photocraft -> com.aishub.photo, the window class the menu matches). Literals
    that look like paths or file names, byte strings, raw strings and tests are left alone.
  * the same names in the app's own translation files (the TSV catalogs, JSON, Fluent, gettext), keys and texts
    alike, so lookups still match.
  * the inside, name by name (this pass also reaches comments and raw strings, where display text lives): the
    commands a person types (photocraft, photocraft-cli -> aishub-photo, aishub-photo-cli — in the help output, the
    error prefixes and the droplet shim), the config and state folders (~/.config/photocraft), the log and lock file
    names, the MCP server name, the About dialog's build stack, the agent folder (Documents/ArtCraft/Agents ->
    Documents/Ai'sHub/Agents) and the community and website links (discord.gg/artcraft -> Ai'sHub's Discord,
    getartcraft.com -> Ai'sHub's website). What is a protocol between programs stays as it is: the nightly profile
    identity, the app and window ids, log filter targets, environment variable names, file formats (.pcdroplet,
    application/x-photocraft) and the paths that fence a prior upstream install.
  * REBRANDED.md at the top: what was changed, from which upstream commit (Apache-2.0 section 4: modified files are
    marked, LICENSE and NOTICE are kept).

The build (crafts/build.sh) also rewrites the shared craft-libs dependency's own "ArtCraft" strings in the checkout
cargo fetched, so the agent folder and the library's texts are Ai'sHub's too.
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
    pkg = app["package"]
    cargo_pkg = app.get("cargo_package") or repo
    binary = app.get("binary") or cargo_pkg
    # every name the source may use for the app, longest first so "craft-anything" is rewritten before "craft"
    names = sorted(dict.fromkeys([repo, cargo_pkg, binary]), key=len, reverse=True)
    home = "https://github.com/official-hub-000/Ai-s-Hub"
    site = "https://official-hub-000.github.io/Ai-s-Hub/"
    discord = "https://discord.gg/pJvvTDTc6G"  # Ai'sHub's own Discord (website/src/lib/site.ts)
    slugs = [repo] + (["slidecraft"] if repo == "deckcraft" else [])
    # the project's pages only (not its other URLs: some are XML namespaces or test data that files carry)
    urls = [(re.compile(r"https?://github\.com/storytold/" + re.escape(repo) + r"(?=(/issues|/releases|/discussions)?(/[0-9]+|/new|/latest)?[\"#?)\s])"), home),
            (re.compile(r"(?<![/.\w])getartcraft\.com/apps/(" + "|".join(map(re.escape, slugs)) + r")\b"), "github.com/official-hub-000/Ai-s-Hub"),
            (re.compile(r"\bon getartcraft\.com"), "on the Ai'sHub website"),
            (re.compile(r"https?://(www\.)?getartcraft\.com/apps/(" + "|".join(map(re.escape, slugs)) + r")/?(?=[\"#?)\s]|$)"), home),
            (re.compile(r'"storytold/' + re.escape(repo) + '"'), '"official-hub-000/Ai-s-Hub"'),
            # Ai'sHub's community and website: the Discord invite the apps shipped with is ArtCraft's, and so is
            # getartcraft.com (the app page, tutorials and the bare domain in the Help menu and the About dialog)
            (re.compile(r"https://discord\.gg/artcraft"), discord),
            # the same invite written bare, in About labels like "Join us on Discord: discord.gg/artcraft"
            (re.compile(r"(?<![\w/])discord\.gg/artcraft"), "discord.gg/pJvvTDTc6G"),
            (re.compile(r"https?://(?:www\.)?getartcraft\.com/apps/[^\"'#?\s]*"), home),
            (re.compile(r"https?://(?:www\.)?getartcraft\.com/tutorials/?"), site),
            (re.compile(r"https?://(?:www\.)?getartcraft\.com/?"), site),
            (re.compile(r"(?<![/.\w])(?:www\.)?getartcraft\.com/apps/[^\"'#?\s]*"), "github.com/official-hub-000/Ai-s-Hub"),
            (re.compile(r"(?<![/.\w])(?:www\.)?getartcraft\.com"), "the Ai'sHub website")]

    def apply_urls(text):
        for rx, rep in urls:
            text = rx.sub(rep, text)
        return text

    def deep(text):
        # the inside: what a person reads or types. Longest name first so "craft-anything" goes before "craft";
        # the left side of every rule is anchored (quote, backtick, join(…) …) so ids that must stay — the nightly
        # profile name, log targets like level_for("photocraft"), app ids, fences — never match.
        for n in names:
            text = re.sub(r"(?<![\w-])" + re.escape(n) + r"-cli\b", pkg + "-cli", text)
        for n in names:
            text = re.sub(r'(?<=")' + re.escape(n) + r': ', pkg + ": ", text)
            text = re.sub(r'\.join\("' + re.escape(n) + r'"\)', '.join("' + pkg + '")', text)
            text = re.sub(r'name = "' + re.escape(n) + r'"', 'name = "' + pkg + '"', text)
            text = re.sub(r'OsString::from\("' + re.escape(n) + r'"\)', 'OsString::from("' + pkg + '")', text)
            text = re.sub(r'Implementation::new\("' + re.escape(n) + r'"', 'Implementation::new("' + pkg + '"', text)
            text = re.sub(r'map_or_else\(\|\| "' + re.escape(n) + r'"\.to_string\(\)', 'map_or_else(|| "' + pkg + '".to_string()', text)
            text = text.replace("· " + n + "-engine", "· " + pkg + "-engine")
            # "craft" alone would rewrite craft.json (a project file) and craft.artcraft (a library theme id)
            if n != "craft":
                # the first segment of a dotted key is const-checked: SaveKey's crate prefix takes lowercase,
                # digits and underscores, a word id's module only lowercase letters and digits — so the package
                # loses its hyphen there (aishub-photo.x -> aishubphoto.x). Hyphenated names elsewhere stay.
                text = re.sub(r'(?<=")' + re.escape(n) + r'\.', pkg.replace("-", "").replace("_", "") + ".", text)
                text = re.sub(r'(?<=")' + re.escape(n) + r'(?=-)', pkg, text)
                text = re.sub(r"`" + re.escape(n) + r"\b(?!::)", "`" + pkg, text)
        text = text.replace("ArtCraft/Agents", "Ai'sHub/Agents")
        return text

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
                new_text = deep(apply_urls("\n".join(out)))
                if "bundle_id_override" not in new_text:
                    new_text = upd.sub(upd_fields, new_text)
            elif f.endswith((".ftl", ".po", ".json", ".tsv")) and re.search(r"(^|/)(i18n|locales?|lang|translations?)(/|$)", rel):
                try:
                    text = open(p, encoding="utf-8").read()
                except UnicodeDecodeError:
                    continue
                new_text = deep(apply_urls(brand(text, ids=False)))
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
- the inside: the commands ({cargo_pkg}, {cargo_pkg}-cli -> {pkg}, {pkg}-cli), the error prefixes, the config and
  log folders, the MCP server name, the agent folder (Documents/ArtCraft/Agents -> Documents/Ai'sHub/Agents) and
  the community and website links (Ai'sHub's Discord and website);
- packaged as {pkg} (Debian package, command `{pkg}`).
Code, crate names, file formats and features are otherwise the original's; the shared craft-libs dependency has
its own "ArtCraft" strings rewritten at build time (crafts/build.sh).
""")
    print(f"{new}: rebranded {changed} of {files} files")


if __name__ == "__main__":
    main()
