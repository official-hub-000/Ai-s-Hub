#!/usr/bin/env python3
"""
Mirrors the offline AI models of scripts/ai_models/catalog.json to this repo's GitHub release `ai-models`
(run by .github/workflows/ai-models.yml), and writes the release's models.json that the app reads
(Settings → Offline AI, com.aishub.data.offline.OfflineAi).

For each model: finds the wanted GGUF quantization (and the mmproj file for photos/audio) on Hugging Face, downloads
it, checks its SHA-256 against Hugging Face's, and uploads it to the release. GitHub release files must be under
2 GiB, so bigger files are uploaded in parts (<id>--<file>.part00, .part01, …) that the app joins again.
A model whose files are already on the release with the same checksum is not downloaded again.

Environment: GITHUB_REPOSITORY, GH_TOKEN (gh CLI), optional HF_TOKEN, ONLY (ids, comma/space separated), FORCE=true.
"""
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.request

TAG = os.environ.get("RELEASE_TAG", "ai-models")
REPO = os.environ["GITHUB_REPOSITORY"]
PART = 1900 * 1024 * 1024
ONLY = set(filter(None, re.split(r"[\s,]+", os.environ.get("ONLY", ""))))
FORCE = os.environ.get("FORCE", "").lower() == "true"
HF_TOKEN = os.environ.get("HF_TOKEN", "")
DOWNLOAD = f"https://github.com/{REPO}/releases/download/{TAG}/"
WORK = os.path.abspath(os.environ.get("WORK_DIR", "work"))
HERE = os.path.dirname(os.path.abspath(__file__))


def log(msg):
    print(msg, flush=True)


def run(*cmd, check=True):
    log("$ " + " ".join(cmd))
    return subprocess.run(cmd, check=check)


def hf_headers():
    h = {"User-Agent": "aishub-model-mirror"}
    if HF_TOKEN:
        h["Authorization"] = f"Bearer {HF_TOKEN}"
    return h


def hf_files(repo):
    url = f"https://huggingface.co/api/models/{repo}/tree/main"
    with urllib.request.urlopen(urllib.request.Request(url, headers=hf_headers()), timeout=60) as r:
        items = json.load(r)
    out = []
    for it in items:
        if it.get("type") != "file":
            continue
        path = it.get("path", "")
        if "/" in path or not path.lower().endswith(".gguf"):
            continue
        lfs = it.get("lfs") or {}
        out.append({"path": path, "size": lfs.get("size") or it.get("size") or 0, "sha256": lfs.get("oid", "")})
    return out


# not the model itself: vision/audio projectors, multi-token-prediction and draft heads, imatrix data
SIDE_FILES = re.compile(r"^(mmproj|mtp|draft|imatrix)|[-_.](mtp|draft)[-_.]", re.I)


def pick_in(files, q):
    pat = re.compile(r"[-_.]" + re.escape(q.lower()) + r"\.gguf$")
    hits = [f for f in files if pat.search(f["path"].lower()) and not SIDE_FILES.search(f["path"])
            and not re.search(r"-\d{5}-of-\d{5}", f["path"])]
    # the full model is the biggest file of that quantization
    return sorted(hits, key=lambda f: f["size"])[-1] if hits else None


def pick_model(repo_files, quants):
    """The first wanted quantization found in any repo (in order). Returns (repo, file)."""
    for q in quants:
        for repo, files in repo_files:
            f = pick_in(files, q)
            if f:
                return repo, f
    return None, None


def pick_mmproj(files):
    cands = [f for f in files if f["path"].lower().startswith("mmproj")]
    for q in ("q8_0", "f16", "bf16", "f32"):
        hits = [f for f in cands if q in f["path"].lower()]
        if hits:
            return hits[0]
    return cands[0] if cands else None


def release_assets():
    r = subprocess.run(["gh", "release", "view", TAG, "--repo", REPO, "--json", "assets"], capture_output=True, text=True)
    if r.returncode != 0:
        return None
    return {a["name"]: a["size"] for a in json.loads(r.stdout)["assets"]}


def old_catalog():
    path = os.path.join(WORK, "old-models.json")
    r = subprocess.run(["gh", "release", "download", TAG, "--repo", REPO, "-p", "models.json", "-O", path, "--clobber"], capture_output=True)
    if r.returncode != 0:
        return {}
    try:
        with open(path) as f:
            return {m["id"]: m for m in json.load(f).get("models", [])}
    except Exception:
        return {}


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8 * 1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def still_there(entry_file, assets):
    """The release still has every part of a file described in the old models.json."""
    if not entry_file:
        return True
    for p in entry_file.get("parts", []):
        name = p["url"].rsplit("/", 1)[-1]
        if assets.get(name) != p["size"]:
            return False
    return True


def mirror_file(model_id, repo, f):
    """Downloads one file from Hugging Face, checks it, uploads it (in parts when big). Returns its catalog entry."""
    name = f["path"]
    base = f"{model_id}--{name}"  # the asset name on the release (gh uploads a file under its own name)
    local = os.path.join(WORK, base)
    url = f"https://huggingface.co/{repo}/resolve/main/{name}?download=true"
    cmd = ["curl", "-fL", "--retry", "5", "--retry-delay", "10", "--retry-all-errors", "-sS", "-o", local, url]
    if HF_TOKEN:
        cmd[1:1] = ["-H", f"Authorization: Bearer {HF_TOKEN}"]
    log(f"⬇ {repo}/{name} ({f['size'] / 1e9:.2f} GB)")
    subprocess.run(cmd, check=True)
    size = os.path.getsize(local)
    sha = sha256_of(local)
    if f["sha256"] and sha != f["sha256"]:
        raise RuntimeError(f"{name}: checksum mismatch ({sha} != {f['sha256']})")
    if f["size"] and size != f["size"]:
        raise RuntimeError(f"{name}: size mismatch ({size} != {f['size']})")
    parts = []
    if size <= PART:
        run("gh", "release", "upload", TAG, local, "--repo", REPO, "--clobber")
        parts.append({"url": DOWNLOAD + base, "size": size})
    else:
        with open(local, "rb") as src:
            i = 0
            while True:
                chunk = src.read(PART)
                if not chunk:
                    break
                pname = f"{base}.part{i:02d}"
                ppath = os.path.join(WORK, pname)
                with open(ppath, "wb") as out:
                    out.write(chunk)
                del chunk
                run("gh", "release", "upload", TAG, ppath, "--repo", REPO, "--clobber")
                parts.append({"url": DOWNLOAD + pname, "size": os.path.getsize(ppath)})
                os.remove(ppath)
                i += 1
    os.remove(local)
    return {"file": name, "size": size, "sha256": sha, "parts": parts}


def main():
    os.makedirs(WORK, exist_ok=True)
    with open(os.path.join(HERE, "catalog.json")) as f:
        spec = json.load(f)["models"]
    if release_assets() is None:
        run("gh", "release", "create", TAG, "--repo", REPO, "--prerelease", "--title", "Offline AI models",
            "--notes", "Models for Ai'sHub's Offline AI (Settings → Offline AI). The app downloads them from here; "
                       "models.json lists them. Mirrored from Hugging Face by the ai-models workflow (scripts/ai_models).")
    assets = release_assets() or {}
    old = old_catalog()
    out, failed = [], []
    for m in spec:
        mid = m["id"]
        prev = old.get(mid)
        if ONLY and mid not in ONLY:
            if prev:
                out.append(prev)
            continue
        try:
            repos = m.get("repos") or [m["repo"]]
            repo_files = []
            for r in repos:
                try:
                    repo_files.append((r, hf_files(r)))
                except Exception as e:
                    print(f"::warning title=Model {mid}::can't list {r}: {e}", flush=True)
            main_repo, main_f = pick_model(repo_files, m.get("quants", ["Q4_K_M"]))
            if not main_f:
                raise RuntimeError(f"no GGUF for {m.get('quants')} in {repos} (files: {[(r, [x['path'] for x in fs]) for r, fs in repo_files]})")
            log(f"{mid}: {main_repo}/{main_f['path']} ({main_f['size'] / 1e9:.2f} GB)")
            mm_repo, mm_f = None, None
            if m.get("mmproj"):
                # any repo of the same model works; the smallest good one (Q8_0) first, the model's own repo on a tie
                ordered = sorted(repo_files, key=lambda rf: rf[0] != main_repo)
                for q in ("q8_0", "f16", "bf16", "f32", ""):
                    for r, fs in ordered:
                        hits = [f for f in fs if f["path"].lower().startswith("mmproj") and q in f["path"].lower()]
                        if hits:
                            mm_repo, mm_f = r, hits[0]
                            break
                    if mm_f:
                        break
                if not mm_f:
                    raise RuntimeError(f"no mmproj file in {repos}")

            def reuse(entry, f):
                return (not FORCE and entry and entry.get("file") == f["path"] and entry.get("sha256") == f["sha256"]
                        and still_there(entry, assets))

            model_entry = prev["model"] if prev and reuse(prev.get("model"), main_f) else None
            if model_entry:
                log(f"✓ {mid}: {main_f['path']} already on the release")
            else:
                model_entry = mirror_file(mid, main_repo, main_f)
            mm_entry = None
            if mm_f:
                mm_entry = prev.get("mmproj") if prev and reuse(prev.get("mmproj"), mm_f) else None
                if mm_entry:
                    log(f"✓ {mid}: {mm_f['path']} already on the release")
                else:
                    mm_entry = mirror_file(mid, mm_repo, mm_f)
            entry = {k: m[k] for k in ("id", "name", "summary", "caps", "recommended", "ram_gb", "context", "license") if k in m}
            entry["source"] = f"https://huggingface.co/{main_repo}"
            entry["model"] = model_entry
            if mm_entry:
                entry["mmproj"] = mm_entry
            out.append(entry)
            log(f"✓ {mid} done")
        except Exception as e:  # keep going: one missing model must not block the others
            failed.append(mid)
            print(f"::warning title=Model {mid}::{e}", flush=True)
            if prev:
                out.append(prev)
    doc = {
        "format": "aishub-ai-models",
        "version": 1,
        "updated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
        "release": f"https://github.com/{REPO}/releases/tag/{TAG}",
        "models": out,
    }
    path = os.path.join(WORK, "models.json")
    with open(path, "w") as f:
        json.dump(doc, f, indent=2, ensure_ascii=False)
    run("gh", "release", "upload", TAG, path, "--repo", REPO, "--clobber")
    log(f"models.json: {len(out)} models" + (f"; failed: {', '.join(failed)}" if failed else ""))
    if not out:
        sys.exit(1)


if __name__ == "__main__":
    main()
