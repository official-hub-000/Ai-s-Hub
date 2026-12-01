# DeepX Google Flow Studio (Ai'sHub plugin) — v1.2.5

## What's new in v1.2.5 (Bidirectional Agent ↔ Standard Mode Switching)
- **Reliable Agent ↔ Standard switching**: `deepx-agent-page.js` v11 + `page-helpers.js` v24 + `FlowClient.ensureStandardMode` detect spark switches, legacy Agent pills, and expanded Agent side panels accurately; close side panels before turning Agent off; invalidate stale settings caches; exclude Standard `Settings trigger` from Agent settings; and serialize interactive `deepx_flow_agent_*` calls.
- **v1.2.4 engine**: Instant verified paste, ~1.5s send confirmation, and parallel order-preserving downloads (`8` concurrent).

## What's new in v1.2.0 (Google Flow Nov 2026 update)
- **Agent spark switch**: Agent Mode now flips Flow's new spark switch inside the prompt box (next to the generate button). The old Agent pill still works.
- **Quick answers**: Agent replies now show above the prompt box. DeepX opens **Use side panel** automatically when an approval or question is waiting; new `deepx_flow_agent_open_chat` tool.
- **Semantic asset search**: new `deepx_search_assets` returns exact matches (name/prompt) first, then Flow's similar results (color, subject, mood).
- Knowledge updated for Flow's faster Agent model and improved Tool Builder.

The DeepX Google Flow Chrome extension, rebuilt as an Ai'sHub MCP plugin. There is no side panel, popup, WebSocket bridge or setup script. Every feature is an MCP tool plus a skill, so any Ai'sHub user can install it and generate straight from chat.

## What's new compared to the Chrome extension

| Feature | How it works |
| --- | --- |
| **Mode question before every generation** | `deepx_generate` refuses to generate until the user picks **Agent Mode** or **Standard (without Agent)**. It returns `ASK_GENERATION_MODE`, and the model shows it as one multiple-choice card. |
| **Agent Mode 24-per-part queue** | Any number of prompts (or "100 images of X", "1 to 1000 …") is split into parts of **≤24** and pasted into Google Flow Agent **back-to-back**. Each part is sent with a trusted touch, credit cards are auto-approved and Agent questions are auto-answered. |
| **Automatic block fallback** | If standard generation hits Google's **"unusual activity" / extension / captcha** block, unsent prompts are cancelled and every blocked prompt is re-sent through Agent Mode. For the next 15 minutes, standard requests route straight to Agent Mode. This also covers the legacy `deepx_generate_*` and `flow_generate_*` tools. |
| **Google login check** | Before any generation the engine checks that a Google account is signed in to Flow in the Ai'sHub browser. If not, it returns `LOGIN_REQUIRED` with one message for the user and generates nothing. |
| **Shared engine** | The same engine (`deepx-core.js`) is built into the 2D Video Editing Studio and Facebook Automation plugins (Facebook uses the classic `deepx-bundle.js` from `tools/build_classic_bundle.py`). |
| **Background jobs** | Each Ai'sHub MCP call has a 180-second limit, so long work runs as jobs. Poll them with `deepx_job_status` and cancel with `deepx_cancel_job`. |

## Everything from DeepX, kept
- Models: Nano Banana 2.1 / Pro / 2 Lite / Imagen 3, Omni Flash 1.2 / Omni 1.1 Flash / Veo 3.1 Quality / Fast / Lite.
- Agent Mode tools: status, toggle, 100% autopilot settings ("Confirm before generating: Never"), persistent custom instructions (DeepX Master Autopilot Director), approve-all, dispatch, 1–5000-item batch queue.
- Storyboard analyzer: newest DeepX version, with Hindi 2D documentary preset and Devanagari scene markers. Also entity/@handle detection and master reference prompts.
- Characters (generate / upload / rename / list / pipeline), references (upload / attach / batch attach), scene chaining via last frame, combine videos, GIF, upscale, edit / extend, downloads, project management.
- All 23 original `deepx_*` tool names, plus the native `flow_*` engine tools (90 tools in total).
- Skills: `deepx-google-flow` (main playbook with detail files), `hindi-2d-spy-documentary`, `retro-8bit-arcade-style`, `gemini-storyboard-director`, `matanyone-video-matting`.

## Architecture

```
worker.js              thin MCP listener
deepx-core.js          DeepX layer: login check, mode question, standard runner, block watchdog, fallback, tools
tools/build_classic_bundle.py  builds deepx-bundle.js for classic workers
deepx-agent.js         Agent Mode engine (prepare, ≤24 part builder, paste+tap, idle wait, approvals, jobs)
deepx-agent-page.js    MAIN-world Flow page helper (Agent spark switch / legacy pill, quick answers + side panel, settings, instructions, approvals, asset search, block detector)
flow-client.js         Ai'sHub native Flow engine (tab, project, RPC, submit with request guard, collect)
flow-workflows.js      Batch / storyboard / characters / references / chaining workflows
page-helpers.js        Native Flow page helper (composer, settings, picker, capture guard)
storyboard-analyzer.js DeepX storyboard architect (browser port)
deepx-knowledge.js     DeepX options knowledge base
```

Standard mode runs on Ai'sHub's native Flow engine, the same one used by the bundled `google_flow_mcp` and the 2D Video Editing Studio. Agent Mode is the DeepX engine, ported to Ai'sHub APIs: `chrome.scripting` MAIN world plus `chrome.aishub.automation` trusted touch.

## Install
1. Ai'sHub → Settings → Custom Ai'sHub Plugins → Repositories → add `official-hub-000/Ai-s-Hub` → install **DeepX Google Flow Studio**. Alternatively, ZIP this folder and use Install ZIP.
2. MCP settings → Custom Ai'sHub Plugin MCP → choose **DeepX Google Flow Studio**.
3. Sign in to Google once in the Flow tab that opens in the Ai'sHub browser.

## Example
> **User:** Generate these 60 poster prompts in 9:16 …
> **Assistant:** *(card)* Agent Mode or Standard mode (without Agent)? → **Agent Mode**
> → `deepx_generate {prompts:[…60], generation_mode:"agent", media_type:"image", aspect_ratio:"9:16"}` → job `a1b2c3d4`, 3 parts (24 + 24 + 12) → poll → done.
