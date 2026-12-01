#!/usr/bin/env python3
"""
Mirrors the offline AI models of scripts/ai_models/catalog.json to this repo's GitHub releases and writes the
models.json the app reads (Settings → Offline AI, com.aishub.data.offline.OfflineAi). Run by
.github/workflows/ai-models.yml in three steps:

  mirror.py plan          what needs doing: lists every model's files on Hugging Face (and, with DISCOVER=true, looks
                          for new models by the catalog's "discover" rules); writes plan.json and the job matrix
  mirror.py one <id>      one model: every quantization in its "quants" that exists (plus its mmproj file for
                          photos/audio), downloaded, checked against Hugging Face's SHA-256 and uploaded to the release
                          ai-models-<family>; writes out/<id>.json
  mirror.py publish       joins everything into models.json on the release "ai-models"

GitHub release files must be under 2 GiB: bigger files are fetched and uploaded in parts (<id>--<file>.part00, …)
that the app joins again, so a runner never needs more than ~2 GB of disk. A file that is already on a release with
the same checksum is never downloaded again.

Environment: GITHUB_REPOSITORY, GH_TOKEN (gh CLI), optional HF_TOKEN, ONLY (ids), FORCE=true, DISCOVER=true.
"""
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.parse
import urllib.request

REPO = os.environ["GITHUB_REPOSITORY"]
CATALOG_TAG = "ai-models"
PART = 1900 * 1024 * 1024
ONLY = set(filter(None, re.split(r"[\s,]+", os.environ.get("ONLY", ""))))
FORCE = os.environ.get("FORCE", "").lower() == "true"
DISCOVER = os.environ.get("DISCOVER", "").lower() == "true"
HF_TOKEN = os.environ.get("HF_TOKEN", "")
WORK = os.path.abspath(os.environ.get("WORK_DIR", "work"))
HERE = os.path.dirname(os.path.abspath(__file__))
QUANT_LABELS = {
    "Q4_K_M": "Balanced", "Q4_K_S": "Small", "Q4_0": "Fast", "Q5_K_M": "Better", "Q6_K": "High",
    "Q8_0": "Best quality", "MXFP4": "Original", "F16": "Full precision", "BF16": "Full precision",
    "UD-Q4_K_XL": "Balanced", "UD-Q5_K_XL": "Better", "UD-Q6_K_XL": "High", "F16_CT-VICUNA": "Full precision",
}
# when a repo doesn't have a wanted quantization (some only ship unsloth's "dynamic" UD-…_XL files)
QUANT_FALLBACKS = {"Q4_K_M": ["UD-Q4_K_XL", "Q4_K_S", "Q4_0"], "Q5_K_M": ["UD-Q5_K_XL", "Q5_K_S"],
                   "Q8_0": ["UD-Q8_K_XL"], "Q6_K": ["UD-Q6_K_XL"]}
# not the model itself: vision/audio projectors, multi-token-prediction and draft heads, imatrix data
SIDE_FILES = re.compile(r"^(mmproj|mtp|draft|imatrix)|[-_.](mtp|draft)[-_.]", re.I)


def log(msg):
    print(msg, flush=True)


def warn(title, msg):
    print(f"::warning title={title}::{msg}", flush=True)


def run(*cmd, check=True, quiet=False):
    if not quiet:
        log("$ " + " ".join(cmd))
    for attempt in range(4):
        r = subprocess.run(cmd)
        if r.returncode == 0 or not check:
            return r
        time.sleep(10 * (attempt + 1))
    raise RuntimeError(f"command failed: {' '.join(cmd)}")


def slug(s):
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")


def release_tag(family):
    return f"{CATALOG_TAG}-{slug(family) or 'other'}"


def dl_url(tag, name):
    return f"https://github.com/{REPO}/releases/download/{tag}/{name}"


# ------------------------------------------------------------------ Hugging Face

def hf_get(url):
    h = {"User-Agent": "aishub-model-mirror"}
    if HF_TOKEN:
        h["Authorization"] = f"Bearer {HF_TOKEN}"
    with urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=60) as r:
        return json.load(r)


def hf_files(repo):
    out = []
    for it in hf_get(f"https://huggingface.co/api/models/{repo}/tree/main"):
        path = it.get("path", "")
        if it.get("type") != "file" or "/" in path or not path.lower().endswith(".gguf"):
            continue
        lfs = it.get("lfs") or {}
        out.append({"path": path, "size": lfs.get("size") or it.get("size") or 0, "sha256": lfs.get("oid", ""), "repo": repo})
    return out


def repo_files(spec):
    files = []
    for r in spec.get("repos") or [spec["repo"]]:
        try:
            files.append((r, hf_files(r)))
        except Exception as e:
            log(f"  can't list {r}: {e}")
    return files


def pick_in(files, q):
    pat = re.compile(r"[-_.]" + re.escape(q.lower()) + r"\.gguf$")
    hits = [f for f in files if pat.search(f["path"].lower()) and not SIDE_FILES.search(f["path"])
            and not re.search(r"-\d{5}-of-\d{5}", f["path"])]
    # the full model is the biggest file of that quantization (UD- / XL variants are separate quants)
    hits = [f for f in hits if not re.search(r"(^|[-_.])UD[-_.]", f["path"])] or hits
    return sorted(hits, key=lambda f: f["size"])[-1] if hits else None


def pick_variants(spec, rf):
    """Every wanted quantization that exists: [(quant, file)] (the first repo that has it)."""
    out = []
    for want in spec.get("quants") or ["Q4_K_M"]:
        for q in [want] + QUANT_FALLBACKS.get(want.upper(), []):
            f = next((x for x in (pick_in(files, q) for _, files in rf) if x), None)
            if f:
                if all(f["path"] != g["path"] for _, g in out):
                    out.append((q, f))
                break
    return out


def pick_mmproj(rf, main_repo):
    ordered = sorted(rf, key=lambda x: x[0] != main_repo)
    for q in ("q8_0", "f16", "bf16", "f32", ""):
        for _, files in ordered:
            hits = [f for f in files if re.search(r"(^|[-_.])mmproj", f["path"].lower()) and q in f["path"].lower()]
            if hits:
                return hits[0]
    return None


def wants_mmproj(spec, rf):
    mm = spec.get("mmproj")
    if mm == "auto":
        return any(re.search(r"(^|[-_.])mmproj", f["path"].lower()) for _, fs in rf for f in fs)
    return bool(mm)


# ------------------------------------------------------------------ discovery of new models

def params_b(name):
    m = re.search(r"(?<![A-Za-z0-9])(\d+(?:\.\d+)?)([BbMm])(?![a-z])", name)
    if not m:
        return None
    v = float(m.group(1))
    return v / 1000 if m.group(2) in "Mm" else v


FAMILIES = [("qwen", "Qwen"), ("gemma", "Gemma"), ("llama", "Llama"), ("phi", "Phi"), ("ministral", "Mistral"),
            ("mistral", "Mistral"), ("devstral", "Mistral"), ("magistral", "Mistral"), ("voxtral", "Mistral"),
            ("deepseek", "DeepSeek"), ("gpt-oss", "OpenAI"), ("smol", "SmolLM"), ("granite", "Granite"), ("lfm", "Liquid"), ("nvidia", "NVIDIA"), ("medgemma", "Gemma"), ("glm", "GLM"), ("exaone", "EXAONE"),
            ("ernie", "ERNIE"), ("falcon", "Falcon")]


def family_of(name):
    n = name.lower()
    return next((f for p, f in FAMILIES if n.startswith(p)), "Other")


def discover(cat, known_repos, known_ids):
    found = []
    limit = cat.get("discover_per_run", 10)
    max_b = cat.get("max_params_b", 32)
    for rule in cat.get("discover", []):
        q = urllib.parse.urlencode({"author": rule["author"], "search": "GGUF", "sort": "createdAt", "direction": "-1", "limit": "100"})
        try:
            items = hf_get(f"https://huggingface.co/api/models?{q}")
        except Exception as e:
            warn("Discover", f"{rule['author']}: {e}")
            continue
        for it in items:
            rid = it.get("id") or it.get("modelId") or ""
            name = rid.split("/", 1)[-1]
            if not name.endswith("-GGUF") or rid.lower() in known_repos:
                continue
            base = name[:-5]
            m = re.search(rule["match"], base)
            if not m or re.search(rule.get("exclude", "$^"), base):
                continue
            p = params_b(base)
            if p is None or p > max_b:
                continue
            mid = slug(base.replace("-Instruct", "").replace("-it", ""))[:48]
            if mid in known_ids:
                continue
            family = family_of(base)
            found.append({
                "id": mid, "name": base.replace("-", " "), "family": family, "params": f"{p:g}B",
                "summary": "New model, added automatically.", "repos": [rid],
                "quants": ["Q4_K_M", "Q8_0"] if p < 4 else ["Q4_K_M", "Q5_K_M", "Q8_0"] if p < 10 else ["Q4_K_M", "Q5_K_M"],
                "mmproj": "auto", "caps": ["chat", "tools"], "context": 16384, "license": "see source", "auto": True,
            })
            known_ids.add(mid)
            known_repos.add(rid.lower())
            if len(found) >= limit:
                return found
    return found


# ------------------------------------------------------------------ GitHub releases

_assets = {}


def release_assets(tag):
    if tag not in _assets:
        r = subprocess.run(["gh", "release", "view", tag, "--repo", REPO, "--json", "assets"], capture_output=True, text=True)
        _assets[tag] = None if r.returncode != 0 else {a["name"]: a["size"] for a in json.loads(r.stdout)["assets"]}
    return _assets[tag]


def ensure_release(tag, title):
    if release_assets(tag) is not None:
        return
    notes = ("Models for Ai'sHub's Offline AI (Settings → Offline AI), mirrored unchanged from Hugging Face by the "
             "ai-models workflow (scripts/ai_models). Each model keeps its own license: see its source page in "
             f"models.json on the release {CATALOG_TAG}.")
    r = subprocess.run(["gh", "release", "create", tag, "--repo", REPO, "--prerelease", "--title", title, "--notes", notes])
    if r.returncode != 0:  # another job made it at the same time
        time.sleep(5)
    _assets.pop(tag, None)
    if release_assets(tag) is None:
        raise RuntimeError(f"can't create release {tag}")


def old_catalog():
    path = os.path.join(WORK, "old-models.json")
    r = subprocess.run(["gh", "release", "download", CATALOG_TAG, "--repo", REPO, "-p", "models.json", "-O", path, "--clobber"], capture_output=True)
    if r.returncode != 0:
        return {}
    with open(path) as f:
        return json.load(f)


def file_index(old):
    """sha256 → file entry, for every file of the old models.json still complete on its release."""
    idx = {}
    for m in old.get("models", []):
        for key in ("model", "mmproj"):
            e = m.get(key)
            if not e or len(e.get("sha256", "")) != 64:
                continue
            ok = True
            for p in e.get("parts", []):
                tag, name = p["url"].rsplit("/", 2)[-2:]
                assets = release_assets(tag) or {}
                if assets.get(name) != p["size"]:
                    ok = False
                    break
            if ok:
                idx[e["sha256"]] = e
    return idx


# ------------------------------------------------------------------ mirroring one file

def sha256_file(path, h):
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8 * 1024 * 1024), b""):
            h.update(chunk)


def curl(url, out, start=None, end=None):
    cmd = ["curl", "-fL", "--retry", "8", "--retry-delay", "10", "--retry-all-errors", "-sS", "-o", out]
    if HF_TOKEN:
        cmd += ["-H", f"Authorization: Bearer {HF_TOKEN}"]
    if start is not None:
        cmd += ["-r", f"{start}-{end}"]
    run(*cmd, url, quiet=True)


def mirror_file(model_id, tag, f):
    """Downloads one file from Hugging Face part by part, uploads the parts, checks the whole file's SHA-256."""
    name = f["path"]
    base = f"{model_id}--{name}"
    url = f"https://huggingface.co/{f['repo']}/resolve/main/{urllib.parse.quote(name)}?download=true"
    size = f["size"]
    log(f"⬇ {f['repo']}/{name} ({size / 1e9:.2f} GB) → {tag}")
    h = hashlib.sha256()
    parts = []
    if size <= PART:
        local = os.path.join(WORK, base)
        curl(url, local)
        sha256_file(local, h)
        size = os.path.getsize(local)
        run("gh", "release", "upload", tag, local, "--repo", REPO, "--clobber")
        parts.append({"url": dl_url(tag, base), "size": size})
        os.remove(local)
    else:
        i, start = 0, 0
        while start < size:
            end = min(start + PART, size) - 1
            pname = f"{base}.part{i:02d}"
            ppath = os.path.join(WORK, pname)
            curl(url, ppath, start, end)
            got = os.path.getsize(ppath)
            if got != end - start + 1:
                raise RuntimeError(f"{name} part {i}: got {got} bytes, wanted {end - start + 1}")
            sha256_file(ppath, h)
            run("gh", "release", "upload", tag, ppath, "--repo", REPO, "--clobber")
            parts.append({"url": dl_url(tag, pname), "size": got})
            os.remove(ppath)
            i += 1
            start = end + 1
    sha = h.hexdigest()
    if f["sha256"] and sha != f["sha256"]:
        raise RuntimeError(f"{name}: checksum mismatch ({sha} != {f['sha256']})")
    return {"file": name, "size": sum(p["size"] for p in parts), "sha256": sha, "parts": parts}


def file_entry(spec, f, index, tag):
    e = index.get(f["sha256"]) if not FORCE else None
    if e and e.get("file") == f["path"]:
        log(f"✓ {f['path']} already mirrored")
        return e
    return mirror_file(spec["id"], tag, f)


def make_entry(spec, quant, model_e, mm_e, source, first):
    total = model_e["size"] + (mm_e["size"] if mm_e else 0)
    ctx = spec.get("context") if isinstance(spec.get("context"), int) else 8192
    e = {
        "id": f"{spec['id']}-{quant.lower()}",
        "base": spec["id"],
        "name": spec["name"],
        "family": spec.get("family", "Other"),
        "params": spec.get("params", ""),
        "quant": quant,
        "quant_label": QUANT_LABELS.get(quant.upper(), quant),
        "summary": spec.get("summary", ""),
        "caps": spec.get("caps", ["chat"]) + (["vision"] if spec.get("mmproj") == "auto" and mm_e and "vision" not in spec.get("caps", []) else []),
        "recommended": bool(spec.get("recommended")) and first,
        # weights + projector, the conversation memory, and room for Android
        "ram_gb": round(total / 1e9 * 1.1 + ctx / 16384 * 0.6 + 1.0, 1),
        "context": ctx,
        "license": spec.get("license", ""),
        "source": f"https://huggingface.co/{source}",
        "model": model_e,
    }
    if spec.get("auto"):
        e["auto"] = True
    if mm_e:
        e["mmproj"] = mm_e
    return e


# ------------------------------------------------------------------ steps

def load_catalog():
    with open(os.path.join(HERE, "catalog.json")) as f:
        return json.load(f)


def cmd_plan():
    os.makedirs(WORK, exist_ok=True)
    cat = load_catalog()
    old = old_catalog()
    specs = list(cat["models"])
    ids = {s["id"] for s in specs}
    specs += [s for s in old.get("auto_specs", []) if s["id"] not in ids]
    ids = {s["id"] for s in specs}
    if DISCOVER:
        repos = {r.lower() for s in specs for r in (s.get("repos") or [s.get("repo", "")])}
        new = discover(cat, repos, set(ids))
        for s in new:
            log(f"＋ discovered {s['id']} ({s['repos'][0]})")
        specs += new
    index = file_index(old)
    ready, matrix = [], []
    for s in specs:
        if ONLY and s["id"] not in ONLY:
            continue
        rf = repo_files(s)
        variants = pick_variants(s, rf)
        if not variants:
            warn(f"Model {s['id']}", f"no GGUF for {s.get('quants')} in {s.get('repos')}")
            continue
        mm = pick_mmproj(rf, variants[0][1]["repo"]) if wants_mmproj(s, rf) else None
        files = [f for _, f in variants] + ([mm] if mm else [])
        if FORCE or any(not (index.get(f["sha256"]) or {}).get("file") == f["path"] for f in files):
            matrix.append(s["id"])
            log(f"→ {s['id']}: {', '.join(q for q, _ in variants)}{' + mmproj' if mm else ''}")
        else:
            mm_e = index[mm["sha256"]] if mm else None
            for i, (q, f) in enumerate(variants):
                ready.append(make_entry(s, q, index[f["sha256"]], mm_e, f["repo"], i == 0))
    plan = {"specs": specs, "ready": ready, "index": index, "only": sorted(ONLY)}
    with open(os.path.join(WORK, "plan.json"), "w") as f:
        json.dump(plan, f)
    log(f"{len(matrix)} models to mirror, {len(ready)} variants already mirrored")
    print(f"::notice title=Plan::{len(matrix)} models to mirror, {len(ready)} downloads already mirrored, "
          f"discovery {'on' if DISCOVER else 'off'}: {len([x for x in specs if x.get('auto')])} added automatically", flush=True)
    out = os.environ.get("GITHUB_OUTPUT")
    if out:
        with open(out, "a") as f:
            f.write(f"matrix={json.dumps(matrix)}\ncount={len(matrix)}\n")


def cmd_one(mid):
    os.makedirs(WORK, exist_ok=True)
    with open(os.path.join(WORK, "plan.json")) as f:
        plan = json.load(f)
    spec = next(s for s in plan["specs"] if s["id"] == mid)
    index = plan["index"]
    tag = release_tag(spec.get("family", "Other"))
    ensure_release(tag, f"Offline AI models: {spec.get('family', 'Other')}")
    if len(release_assets(tag) or {}) > 950:
        raise RuntimeError(f"release {tag} is nearly full (1000 files)")
    rf = repo_files(spec)
    variants = pick_variants(spec, rf)
    if not variants:
        raise RuntimeError(f"no GGUF for {spec.get('quants')} in {spec.get('repos')}")
    mm = pick_mmproj(rf, variants[0][1]["repo"]) if wants_mmproj(spec, rf) else None
    if spec.get("mmproj") is True and not mm:
        raise RuntimeError("no mmproj file")
    mm_e = file_entry(spec, mm, index, tag) if mm else None
    entries = []
    for i, (q, f) in enumerate(variants):
        try:
            entries.append(make_entry(spec, q, file_entry(spec, f, index, tag), mm_e, f["repo"], not entries))
        except Exception as e:  # one quantization failing keeps the others
            warn(f"Model {mid} {q}", str(e))
    if not entries:
        raise RuntimeError("no quantization could be mirrored")
    os.makedirs(os.path.join(WORK, "out"), exist_ok=True)
    with open(os.path.join(WORK, "out", f"{mid}.json"), "w") as f:
        json.dump(entries, f)
    log(f"✓ {mid}: {len(entries)} variants")


def cmd_publish(out_dir):
    os.makedirs(WORK, exist_ok=True)
    with open(os.path.join(WORK, "plan.json")) as f:
        plan = json.load(f)
    old = old_catalog()
    done = {}
    for root, _, files in os.walk(out_dir):
        for name in files:
            if name.endswith(".json"):
                with open(os.path.join(root, name)) as f:
                    entries = json.load(f)
                if entries:
                    done[entries[0]["base"]] = entries
    ready = {}
    for e in plan["ready"]:
        ready.setdefault(e["base"], []).append(e)
    old_by_base = {}
    for e in old.get("models", []):
        old_by_base.setdefault(e.get("base", e["id"]), []).append(e)
    models, missing = [], []
    for s in plan["specs"]:
        # not mirrored this time (Hugging Face down, job failed…): keep what the last list had, so nothing disappears
        got = done.get(s["id"]) or ready.get(s["id"]) or [dict(e, base=e.get("base", e["id"])) for e in old_by_base.get(s["id"], [])]
        if got:
            models += got
        else:
            missing.append(s["id"])
    doc = {
        "format": "aishub-ai-models",
        "version": 2,
        "updated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
        "release": f"https://github.com/{REPO}/releases/tag/{CATALOG_TAG}",
        "models": models,
        "auto_specs": [s for s in plan["specs"] if s.get("auto") and (s["id"] in done or s["id"] in ready or s["id"] in old_by_base)],
    }
    ensure_release(CATALOG_TAG, "Offline AI models")
    path = os.path.join(WORK, "models.json")
    with open(path, "w") as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
    run("gh", "release", "upload", CATALOG_TAG, path, "--repo", REPO, "--clobber")
    bases = len({m["base"] for m in models})
    gb = sum(m["model"]["size"] for m in models) / 1e9
    log(f"models.json: {bases} models, {len(models)} downloads ({gb:.0f} GB)" + (f"; not mirrored: {', '.join(missing)}" if missing else ""))
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write(f"### Offline AI models\n{bases} models, {len(models)} downloads, {gb:.0f} GB\n\n")
            if missing:
                f.write("Not mirrored: " + ", ".join(missing) + "\n")


if __name__ == "__main__":
    step = sys.argv[1] if len(sys.argv) > 1 else "plan"
    if step == "plan":
        cmd_plan()
    elif step == "one":
        cmd_one(sys.argv[2])
    elif step == "publish":
        cmd_publish(sys.argv[2] if len(sys.argv) > 2 else os.path.join(WORK, "out"))
    else:
        sys.exit(f"unknown step {step}")
