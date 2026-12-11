---
name: Craft Anything — study anything, rebuild your own version
description: Use Craft Anything (storytold/craft-anything) from the chat: find or install its CLI, study websites, apps, games and APKs with evidence-backed answers, rebuild a target as a new project, and serve its tools to MCP clients.
---

# Craft Anything — study anything, rebuild your own version

**Follow this skill as closely as you can.** Craft Anything (github.com/storytold/craft-anything, MIT/Apache-2.0,
pure Rust) studies how a website, app or game works with real inspection tools and returns **evidence records with
their confidence, coverage and limitations** — not vibes. It can then have a coding agent build a clean-room version
of what the user asked for. Every tool exists three ways: a GUI (the desktop app), a CLI subcommand and an MCP tool.
This skill covers the CLI/MCP paths; the GUI is for the user to watch the work happen.

## 1. Find its CLI first

```sh
command -v craft-anything-cli || command -v aishub-craft-cli
```

- `craft-anything-cli` — the upstream release .deb (github.com/storytold/craft-anything/releases).
- `aishub-craft-cli` — Ai'sHub's own build of the same engine (Linux App Store → Development → Ai'sHub Craft Anything).

Either works identically; below it is called `craft-cli`.

### If neither exists — install it (ask the user first; ≈70 MB)

In the Debian-based container or chroot (root, no sudo):

```sh
arch=$(dpkg --print-architecture); case "$arch" in arm64) u=aarch64 ;; amd64) u=x86_64 ;; *) echo "unsupported arch: $arch"; exit 1 ;; esac
json=$(curl -fsSL https://api.github.com/repos/storytold/craft-anything/releases/latest)
url=$(printf '%s' "$json" | grep -o "https://github.com/storytold/craft-anything/releases/download/[^\"]*_${u}\\.deb" | head -n1)
[ -n "$url" ] || { echo "no ${u} build in the newest release"; exit 1; }
f=$(mktemp -d)/craft.deb && curl -fL --retry 3 -o "$f" "$url" &&
apt-get update && apt-get install -y "$f"
```

The Linux App Store's install button does the same in one tap (and gives the GUI too). The deb ships **both**
binaries (`craft-anything` GUI + `craft-anything-cli`); its CLI links only glibc, so it runs headless — no X or
GPU needed. It cannot be installed into Termux itself (glibc vs bionic): it lives in a distribution.

## 2. The commands that matter

| Command | What it does |
| --- | --- |
| `craft-cli commands` | list every tool, by toolset — the whole CLI surface |
| `craft-cli <tool> --help` | options of one tool |
| `craft-cli capabilities` | what this install can do: toolsets, tool availability, engines |
| `craft-cli triage <file>` | first look at a file: what it is, what's inside |
| `craft-cli rebuild <target> "<what to build>"` | the full flow: study the target, then build the user's version (e.g. `craft-cli rebuild https://example.com "Recreate this website with a contact form"`) |
| `craft-cli report` | a readable investigation report (Markdown or HTML) from findings and evidence |
| `craft-cli mcp` | serve every tool to any MCP client on stdin/stdout |
| `craft-cli setup` | connect Craft Anything to coding-agent apps |
| `craft-cli doctor` | check the installation |
| `craft-cli tool <name>` | run one tool directly |

`craft-cli commands` is the source of truth for tool names — run it instead of guessing subcommands.

## 3. Evidence rules

- Results are **evidence records**: confidence, coverage and limitations. Big ones come back as a summary first
  and are paged with `core_evidence_browse` — don't call a tool twice to "get the rest", page it.
- When reporting to the user, carry the confidence and limitations through. "Unknown with 40% coverage" is a
  valid, useful answer; presenting it as certain is not.
- `rebuild` output is checked against the original by the engine (the Check step); pass mismatches along instead
  of hiding them.

## 4. Serving it to MCP clients

`craft-cli mcp` speaks MCP on stdin/stdout — the same shape as REA's `rea-mcp`. To keep it available to the
app's agents, add it as a stdio MCP server in the app's MCP settings pages (OpenCode / Claude / Codex) with
command `craft-anything-cli mcp` (or `aishub-craft-cli mcp`). One-shot use needs no config: run the CLI directly.

## 5. Which tool: Craft Anything or REA?

| Question | Use |
| --- | --- |
| "How does this website/app/game work — and build me a version" | **Craft Anything** (this skill): study → evidence → rebuild flow |
| "Who calls this method, what does this class do, show me the smali" | **REA** (Settings → REA): JADX/rizin class-level tools, its `android` group |
| APK resources, archives, WebAssembly as a *target to study* | either — Craft's `triage` for a first look, REA for deep dives |

Both installed is normal: they don't conflict (different packages, different binary names).

## 6. The GUI (for the user)

The Linux desktop's menu has **Craft Anything** (install it from the Linux App Store → Development). Simple mode:
pick a target, describe it, watch Study → Build → Check → Ready with approval cards. Advanced mode: the full
workbench (Ctrl+K): functions, pseudo-C, disassembly, hex, call graphs, evidence, jobs, agent console. You can't
drive the GUI — do the work through the CLI and let the user watch.

## Rules

- Only study targets the user owns or is allowed to test; rebuilds are clean-room — don't copy the original's
  code or assets verbatim.
- Studying online targets needs network; local files don't.
- If the CLI is missing and the user doesn't want an install, say what it can do instead of improvising answers
  the engine would have backed with evidence.
