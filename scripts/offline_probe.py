#!/usr/bin/env python3
"""CI probe (see .github/workflows/offline-ai-probe.yml). Prints its findings as GitHub notices.

  free     - which keyless free providers answer, and with which Authorization header
  offline  - a llama-server started like the app's Offline AI, used by OpenCode like the app's bridge sets it up
"""
import glob
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request


def note(title, text):
    text = str(text)[:3500].replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print(f"::notice title={title}::{text}", flush=True)


def http(method, url, body=None, headers=None, timeout=60, auth=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("User-Agent", "aishub-probe/1.0")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    if auth:
        import base64
        req.add_header("Authorization", "Basic " + base64.b64encode(auth.encode()).decode())
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except Exception as e:  # noqa
        return -1, repr(e)


# ---------------------------------------------------------------------------------------------- keyless providers

FREE = [
    ("Kilo", "https://api.kilo.ai/api/gateway", ["kilo-auto/free"]),
    ("LLM7", "https://api.llm7.io/v1", ["gpt-oss:20b", "gemma-3-27b", "mistral-Nemo-Instruct-2407"]),
    ("Pollinations", "https://text.pollinations.ai/openai", ["openai"]),
    # keyless uncensored candidates (ship only if a real chat answers)
    ("APIsFreeLLM", "https://api.apisfreellm.com/v1", ["free-ai"]),
    ("UncensoredLLM", "https://uncensored-llm.sbs/v1", ["uncensored-llm-70b", "uncensored-llm-70b-32b", "uncensored-llm-70b-8b"]),
]


def free():
    for name, base, models in FREE:
        lines = []
        st, body = http("GET", base + "/models", timeout=30)
        ids = []
        try:
            data = json.loads(body).get("data", [])
            for m in data:
                mid = m.get("id", "")
                free_flag = m.get("isFree") or m.get("is_free") or mid.endswith(":free") or mid.endswith("-free") or "free" in mid
                pricing = m.get("pricing") or {}
                zero = str(pricing.get("prompt", "x")) in ("0", "0.0") and str(pricing.get("completion", "x")) in ("0", "0.0")
                tier = m.get("tier")
                if free_flag or zero or tier == "turbo":
                    ids.append(mid + (f" [{tier}]" if tier else ""))
            lines.append(f"GET /models {st}: {len(data)} models, free-looking: {len(ids)}")
            lines.append(", ".join(ids[:60]))
        except Exception:
            lines.append(f"GET /models {st}: {body[:300]}")
        for model in models[:2]:
            for label, hdr in [("no auth", {}), ("Bearer none", {"Authorization": "Bearer none"}), ("Bearer offline", {"Authorization": "Bearer offline"})]:
                t = time.time()
                st, body = http("POST", base + "/chat/completions", {
                    "model": model, "messages": [{"role": "user", "content": "Say hi in three words."}], "max_tokens": 40,
                }, headers=hdr, timeout=90)
                txt = body
                try:
                    j = json.loads(body)
                    txt = (j.get("choices") or [{}])[0].get("message", {}).get("content") or json.dumps(j)[:300]
                except Exception:
                    pass
                lines.append(f"POST {model} ({label}) -> {st} in {time.time() - t:.1f}s: {str(txt)[:200]}")
        # tools: an agent needs them
        st, body = http("POST", base + "/chat/completions", {
            "model": models[0], "messages": [{"role": "user", "content": "What is the weather in Paris? Use the tool."}],
            "tools": [{"type": "function", "function": {"name": "get_weather", "description": "Weather of a city",
                       "parameters": {"type": "object", "properties": {"city": {"type": "string"}}, "required": ["city"]}}}],
            "max_tokens": 200,
        }, timeout=90)
        lines.append(f"tools {models[0]} -> {st}: {body[:300]}")
        note(f"free: {name}", "\n".join(lines))


def catalog():
    """Every keyless free model, each tried once without a key (which ones answer right now)."""
    for name, base, _ in FREE:
        st, body = http("GET", base + "/models", timeout=30)
        try:
            data = json.loads(body).get("data", [])
        except Exception:
            note(f"catalog: {name}", f"{st}: {body[:300]}")
            continue
        rows = []
        for m in data:
            mid = m.get("id", "")
            low = mid.lower()
            pricing = m.get("pricing") or {}
            zero = str(pricing.get("prompt", "x")) in ("0", "0.0") and str(pricing.get("completion", "x")) in ("0", "0.0")
            if name == "Kilo" and not (low.endswith(":free") or low.endswith("-free") or low.endswith("/free") or low.startswith("stealth/") or zero):
                continue
            if name == "LLM7" and m.get("tier") not in (None, "turbo", "free"):
                continue
            t = time.time()
            cst, cbody = http("POST", base + "/chat/completions", {
                "model": mid, "messages": [{"role": "user", "content": "Say hi in three words."}], "max_tokens": 60,
            }, timeout=60)
            ok = "OK" if cst == 200 and '"choices"' in cbody else f"ERR {cst} {cbody[:90]}"
            ctx = m.get("context_length") or m.get("context_window") or (m.get("top_provider") or {}).get("context_length")
            rows.append(f"{mid} | {m.get('name', '')} | ctx {ctx} | img {'image' in str(m.get('architecture', {}).get('input_modalities', m.get('modalities', '')))} | {ok} {time.time() - t:.0f}s")
        for i in range(0, len(rows), 25):
            note(f"catalog: {name} {i // 25}", "\n".join(rows[i:i + 25]))


# ---------------------------------------------------------------------------------------------- offline model

MODEL_ID = "qwen3-0.6b-q4_k_m"
PORT = 8765


def offline():
    server = glob.glob("/tmp/llama/**/llama-server", recursive=True)[0]
    bindir = os.path.dirname(server)
    env = dict(os.environ, LD_LIBRARY_PATH=bindir + ":" + os.environ.get("LD_LIBRARY_PATH", ""))
    help_text = subprocess.run([server, "--help"], env=env, capture_output=True, text=True).stdout
    version = subprocess.run([server, "--version"], env=env, capture_output=True, text=True)
    model = glob.glob("/tmp/models/*.gguf")[0]
    args = [server, "-m", model, "--host", "127.0.0.1", "--port", str(PORT), "-c", "16384", "--alias", MODEL_ID, "--jinja", "-t", "2"]
    if "--threads-batch" in help_text:
        args += ["-tb", "2"]
    if "--reasoning " in help_text or "--reasoning," in help_text or "-rea," in help_text:
        args += ["--reasoning", "off"]
    elif "--reasoning-budget" in help_text:
        args += ["--reasoning-budget", "0"]
    if "--cache-reuse" in help_text:
        args += ["--cache-reuse", "256"]
    if "--cache-ram" in help_text:
        args += ["--cache-ram", "1024"]
    log = open("/tmp/llama.log", "w")
    llama = subprocess.Popen(args, env=env, stdout=log, stderr=subprocess.STDOUT)
    for _ in range(120):
        if http("GET", f"http://127.0.0.1:{PORT}/health", timeout=3)[0] == 200:
            break
        time.sleep(1)
    note("llama-server", f"{(version.stdout + version.stderr).strip()[-300:]}\nargs: {' '.join(args[1:])}\nhealth: {http('GET', f'http://127.0.0.1:{PORT}/health')}")

    def model_entry(tools):
        return {"name": "Qwen3 0.6B (offline)", "limit": {"context": 16384, "output": 4096},
                "capabilities": {"tools": tools, "input": ["text"], "output": ["text"]}}

    cfg = {
        "$schema": "https://opencode.ai/config.json",
        "providers": {
            "offline-ai-this-phone": {"name": "Offline AI (this phone)", "package": "@opencode/ai/providers/openai-compatible",
                                      "settings": {"baseURL": f"http://127.0.0.1:{PORT}/v1", "apiKey": "offline"},
                                      "models": {MODEL_ID: model_entry(False)}},
            "offline-tools": {"name": "Offline AI tools", "package": "@opencode/ai/providers/openai-compatible",
                              "settings": {"baseURL": f"http://127.0.0.1:{PORT}/v1", "apiKey": "offline"},
                              "models": {MODEL_ID: model_entry(True)}},
            "kilo-free-no-sign-up": {"name": "Kilo Free (no sign-up)", "package": "@opencode/ai/providers/openai-compatible",
                                     "settings": {"baseURL": "https://api.kilo.ai/api/gateway"},
                                     "models": {"kilo-auto/free": {"name": "Kilo Auto (free)", "limit": {"context": 256000},
                                                                   "capabilities": {"tools": True, "input": ["text"], "output": ["text"]}}}},
            "llm7-free-no-sign-up": {"name": "LLM7 Free (no sign-up)", "package": "@opencode/ai/providers/openai-compatible",
                                     "settings": {"baseURL": "https://api.llm7.io/v1"},
                                     "models": {"gpt-oss:20b": {"name": "GPT-OSS 20B (free)", "limit": {"context": 128000},
                                                                "capabilities": {"tools": True, "input": ["text"], "output": ["text"]}}}},
            "lmstudio": {"settings": {"baseURL": ""}},
        },
        "disabled_providers": ["lmstudio"],
        # as agy_ide_bridge/pkg/opencode/providers.go bridgeAgents writes them
        "agents": {
            "offline": {"description": "Short chat with a small model on this phone (no tools)", "mode": "primary", "hidden": True,
                        "system": "You are the offline assistant of Ai'sHub: a small AI model running entirely on the user's phone, without internet. "
                                  "Answer in the user's language, briefly and clearly. Here you can not open files, run commands or browse the web; "
                                  "when asked to, say so and suggest turning off Quick replies in Settings → Offline AI, or using an online model.",
                        "permissions": [{"action": "*", "resource": "*", "effect": "deny"}]},
            # as agy_ide_bridge/pkg/opencode/providers.go bridgeAgents writes it: the app's no-tools chat agent
            "chat": {"description": "Chat without tools, for a model that can not use them", "mode": "primary", "hidden": True,
                     "system": "You are a helpful assistant in Ai'sHub, an AI app on the user's phone. Answer in the user's language, "
                               "clearly and accurately. In this chat you have no tools: you can not open files, run commands or browse the web; "
                               "when asked to, say so and suggest picking a model that supports tools.",
                     "permissions": [{"action": "*", "resource": "*", "effect": "deny"}]},
            "title": {"disabled": True},
        },
    }
    os.makedirs("/tmp/ochome", exist_ok=True)
    os.makedirs("/tmp/ws", exist_ok=True)
    with open("/tmp/oc.json", "w") as f:
        json.dump(cfg, f)
    ocenv = dict(os.environ, HOME="/tmp/ochome", OPENCODE_SERVER_PASSWORD="pw", OPENCODE_CONFIG="/tmp/oc.json", OPENCODE_DISABLE_AUTOUPDATE="1")
    oclog = open("/tmp/oc.log", "w")
    oc = subprocess.Popen(["/tmp/oc/package/bin/opencode", "serve", "--hostname", "127.0.0.1", "--port", "4096"], cwd="/tmp/ws",
                          env=ocenv, stdout=oclog, stderr=subprocess.STDOUT)
    base = "http://127.0.0.1:4096/api"
    for _ in range(60):
        if http("GET", base + "/provider", auth="opencode:pw", timeout=3)[0] == 200:
            break
        time.sleep(1)

    results = []
    for n, (provider, model_id, agent, prompt, same) in enumerate([
        ("offline-ai-this-phone", MODEL_ID, "offline", "Hello! Reply with one short sentence.", False),
        ("offline-ai-this-phone", MODEL_ID, "offline", "What is the capital of France?", True),
        ("offline-tools", MODEL_ID, "build", "Hello! Reply with one short sentence.", False),
        ("kilo-free-no-sign-up", "kilo-auto/free", "build", "List the files in this folder, then say hello.", False),
        ("llm7-free-no-sign-up", "gpt-oss:20b", "build", "Hello! Reply with one short sentence.", False),
    ]):
        sid = f"ses_probe{(n - 1 if same else n):04d}AAAAAAAAAAAAAAAAAA"
        st, body = (200, "same session") if same else http("POST", base + "/session", {
            "id": sid, "location": {"directory": "/tmp/ws"}, "agent": agent,
            "model": {"id": model_id, "providerID": provider}}, auth="opencode:pw")
        t0 = time.time()
        st2, body2 = http("POST", base + f"/session/{sid}/prompt", {"id": f"msg_probe{n:04d}AAAAAAAAAAAAAAAAAA", "text": prompt}, auth="opencode:pw")
        outcome = None
        msgs = []
        while time.time() - t0 < 420:
            time.sleep(3)
            _, mb = http("GET", base + f"/session/{sid}/message?limit=50&order=desc", auth="opencode:pw")
            try:
                msgs = json.loads(mb).get("data", [])
            except Exception:
                msgs = []
            idle = [m for m in msgs if m.get("type") == "idle" and m.get("time", {}).get("created", 0) / 1000 >= t0 - 1]
            if idle:
                outcome = idle[0].get("outcome")
                break
        elapsed = time.time() - t0
        summary = []
        for m in reversed(msgs):
            if m.get("time", {}).get("created", 0) / 1000 < t0 - 1:
                continue
            if m.get("type") == "assistant":
                content = m.get("content") or []
                texts = [c.get("text", "")[:300] for c in content if c.get("type") in ("text", "reasoning")]
                tools = [c.get("name") or c.get("tool") for c in content if c.get("type") not in ("text", "reasoning")]
                summary.append(f"assistant finish={m.get('finish')} error={json.dumps(m.get('error'))[:400]} time={m.get('time')} text={texts} other={tools}")
            elif m.get("type") not in ("user",):
                summary.append(f"{m.get('type')}: {json.dumps(m)[:400]}")
        results.append((provider, prompt, st, st2, outcome, elapsed, summary, body2[:200]))
        note(f"chat {n} via {provider} ({agent})", f"session {st}, prompt {st2} {body2[:150]}\noutcome={outcome} after {elapsed:.0f}s\n" + "\n".join(summary)[:3000])

    llama_log = open("/tmp/llama.log").read().splitlines()
    timing = [l for l in llama_log if "prompt eval time" in l or "eval time" in l or "error" in l.lower() or "n_tokens" in l or "exceeds" in l]
    note("llama-server log (timings/errors)", "\n".join(timing[-40:]))
    note("llama-server log tail", "\n".join(llama_log[-30:]))
    oc_log = open("/tmp/oc.log").read().splitlines()
    note("opencode log tail", "\n".join(oc_log[-30:]))
    llama.terminate()
    oc.terminate()


# ---------------------------------------------------------------------------------------------- free models in an agent

def agentfree():
    """Every keyless free model in a real OpenCode chat (build agent: full prompt + tools), like the app uses it."""
    import threading
    kilo = []
    st, body = http("GET", "https://api.kilo.ai/api/gateway/models", timeout=30)
    for m in json.loads(body).get("data", []) if st == 200 else []:
        i = m.get("id", "").lower()
        if (i.endswith(":free") or i.endswith("-free") or i.endswith("/free") or i.startswith("stealth/")) and "lyria" not in i and not i.startswith("scaledown/"):
            kilo.append((m["id"], int(m.get("context_length") or 128000)))

    def models(lst, tools=True, output=None):
        def one(mid, ctx):
            limit = {"context": ctx}
            if output:
                limit["output"] = output
            return mid, {"name": mid, "limit": limit, "capabilities": {"tools": tools, "input": ["text"], "output": ["text"]}}
        return dict(one(mid, ctx) for mid, ctx in lst)

    cfg = {
        "$schema": "https://opencode.ai/config.json",
        "providers": {
            "kilo-free": {"name": "Kilo", "package": "@opencode/ai/providers/openai-compatible",
                          "settings": {"baseURL": "https://api.kilo.ai/api/gateway"}, "models": models(kilo)},
            "apisfreellm-free": {"name": "APIsFreeLLM", "package": "@opencode/ai/providers/openai-compatible",
                                 "settings": {"baseURL": "https://api.apisfreellm.com/v1"},
                                 "models": models([("free-ai", 32000)])},
            "uncensoredllm-free": {"name": "UncensoredLLM", "package": "@opencode/ai/providers/openai-compatible",
                                   # the key the provider publishes openly in its README (no account behind it)
                                   "settings": {"baseURL": "https://uncensored-llm.sbs/v1", "apiKey": "sk-unc-2026-free-8a3f9c2e"},
                                   "models": models([("uncensored-llm-70b", 32768), ("uncensored-llm-70b-32b", 32768),
                                                     ("uncensored-llm-70b-8b", 32768)])},
            "aihorde-free": {"name": "AI Horde", "package": "@opencode/ai/providers/openai-compatible",
                             "settings": {"baseURL": "https://oai.aihorde.net/v1", "apiKey": "0000000000"},
                             "models": models([("koboldcpp/Qwen3.5-35B-A3B-heretic-v2", 32768),
                                               ("koboldcpp/G4-MeroMero-26B-A4B-it-uncensored-heretic", 131072)], tools=False, output=512)},
            "lmstudio": {"settings": {"baseURL": ""}},
        },
        "disabled_providers": ["lmstudio"],
        # as agy_ide_bridge/pkg/opencode/providers.go bridgeAgents writes it: the app's no-tools chat agent
        "agents": {
            "chat": {"description": "Chat without tools, for a model that can not use them", "mode": "primary", "hidden": True,
                     "system": "You are a helpful assistant in Ai'sHub, an AI app on the user's phone. Answer in the user's language, "
                               "clearly and accurately. In this chat you have no tools: you can not open files, run commands or browse the web; "
                               "when asked to, say so and suggest picking a model that supports tools.",
                     "permissions": [{"action": "*", "resource": "*", "effect": "deny"}]},
            "title": {"disabled": True},
        },
    }
    os.makedirs("/tmp/ochome", exist_ok=True)
    os.makedirs("/tmp/ws", exist_ok=True)
    with open("/tmp/oc.json", "w") as f:
        json.dump(cfg, f)
    ocenv = dict(os.environ, HOME="/tmp/ochome", OPENCODE_SERVER_PASSWORD="pw", OPENCODE_CONFIG="/tmp/oc.json", OPENCODE_DISABLE_AUTOUPDATE="1")
    oc = subprocess.Popen(["/tmp/oc/package/bin/opencode", "serve", "--hostname", "127.0.0.1", "--port", "4096"], cwd="/tmp/ws",
                          env=ocenv, stdout=open("/tmp/oc.log", "w"), stderr=subprocess.STDOUT)
    base = "http://127.0.0.1:4096/api"
    for _ in range(60):
        if http("GET", base + "/provider", auth="opencode:pw", timeout=3)[0] == 200:
            break
        time.sleep(1)
    time.sleep(5)
    zen = []
    st, body = http("GET", base + "/model", auth="opencode:pw")
    try:
        for m in json.loads(body).get("data", []):
            if m.get("providerID") == "opencode":
                zen.append((m["id"], 0))
    except Exception:
        pass
    results = {}
    counter = [0]
    lock = threading.Lock()

    def run(provider, mid, prompt):
        with lock:
            counter[0] += 1
            n = counter[0]
        sid = ("ses_" + f"pr{n:04d}" + "A" * 30)[:31]
        sess = {"id": sid, "location": {"directory": "/tmp/ws"}, "model": {"id": mid, "providerID": provider}}
        # the app chats with Horde through its short no-tools agent: anonymous worker pools cap prompts (~4096)
        if provider == "aihorde-free":
            sess["agent"] = "chat"
        st, body = http("POST", base + "/session", sess, auth="opencode:pw")
        t0 = time.time()
        st2, body2 = http("POST", base + f"/session/{sid}/prompt", {"id": ("msg_" + f"pr{n:04d}" + "A" * 30)[:31], "text": prompt}, auth="opencode:pw")
        outcome, err, text, tools = None, None, "", []
        while time.time() - t0 < 100:
            time.sleep(3)
            _, mb = http("GET", base + f"/session/{sid}/message?limit=50&order=desc", auth="opencode:pw")
            try:
                msgs = json.loads(mb).get("data", [])
            except Exception:
                msgs = []
            for m in msgs:
                if m.get("type") == "assistant":
                    if m.get("error"):
                        err = json.dumps(m.get("error"))[:220]
                    for c in m.get("content") or []:
                        if c.get("type") == "text" and c.get("text"):
                            text = c["text"][:80]
                        elif c.get("type") not in ("text", "reasoning"):
                            tools.append(c.get("name") or c.get("tool") or c.get("type"))
            idle = [m for m in msgs if m.get("type") == "idle"]
            if idle:
                outcome = idle[0].get("outcome")
                break
        if outcome is None:
            http("POST", base + f"/session/{sid}/interrupt", auth="opencode:pw")
        ok = "OK" if text and not err else "FAIL"
        line = f"{ok} {provider}/{mid} {time.time() - t0:.0f}s outcome={outcome} tools={tools[:4]} text={text!r} err={err} st={st},{st2}"
        with lock:
            results[(provider, mid)] = line
        print(line, flush=True)

    prompt = "List the files in the current folder with a tool, then say hello in one short sentence."

    def seq(provider, lst, gap):
        for mid, _ in lst:
            run(provider, mid, prompt)
            time.sleep(gap)

    threads = [threading.Thread(target=seq, args=("kilo-free", kilo, 1)),
               threading.Thread(target=seq, args=("opencode", zen[:2], 1)),
               threading.Thread(target=seq, args=("apisfreellm-free", [("free-ai", 32000)], 1)),
               threading.Thread(target=seq, args=("uncensoredllm-free",
                                                  [("uncensored-llm-70b", 32768), ("uncensored-llm-70b-32b", 32768),
                                                   ("uncensored-llm-70b-8b", 32768)], 1)),
               threading.Thread(target=seq, args=("aihorde-free",
                                                  [("koboldcpp/Qwen3.5-35B-A3B-heretic-v2", 32768),
                                                   ("koboldcpp/G4-MeroMero-26B-A4B-it-uncensored-heretic", 131072)], 1))]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    # GitHub shows at most 10 notices a step: several results per notice
    lines = [l[:260] for l in sorted(results.values())]
    for i in range(0, len(lines), 8):
        note(f"agent free {i // 8}", "\n".join(lines[i:i + 8]))
    note("opencode log tail", "\n".join(open("/tmp/oc.log").read().splitlines()[-25:]))
    oc.terminate()


# ---------------------------------------------------------------------------------------------- free-claude-code gateways

FCC = [
    ("ZenMux", "https://zenmux.ai/api/v1", ["z-ai/glm-4.7-flash-free", "deepseek/deepseek-v4-flash-free"]),
    ("TokenRouter", "https://api.tokenrouter.com/v1", ["moonshotai/kimi-k3-free", "z-ai/glm-5.3-free"]),
    ("NaraRoute", "https://router.bynara.id/v1", ["kimi-k3-free"]),
    ("OrcaRouter", "https://api.orcarouter.ai/v1", ["deepseek/deepseek-v4-flash-free", "orcarouter/free"]),
    ("xKiro", "https://api.xkiro.com/v1", ["qwen/qwen3.7-flash:free"]),
    ("UnoRouter", "https://api.unorouter.com/v1", ["deepseek-v4-flash:free", "glm-4.5-flash:free"]),
    ("Kenari", "https://kenari.id/v1", ["glm-4-7-flash:free"]),
    ("TokenHarbor", "https://tokenharbor.ai/v1", ["deepseek-v4-flash:free"]),
    ("Bothub", "https://openai.bothub.ru/v1", ["gemma-4-31b-it:free"]),
    ("InferAll", "https://api.inferall.ai/v1", ["z-ai/glm-5.3-flash"]),
    ("Agnes", "https://apihub.agnes-ai.com/v1", ["agnes-3.0-flash"]),
    ("OpenRouter", "https://openrouter.ai/api/v1", ["openrouter/free"]),
    ("NVIDIA", "https://integrate.api.nvidia.com/v1", ["nvidia/nemotron-3-ultra-550b-a55b"]),
    ("HF router", "https://router.huggingface.co/v1", ["Qwen/Qwen3-Coder-480B-A35B-Instruct:fastest"]),
    ("Ollama Cloud", "https://ollama.com/v1", ["qwen3-coder:480b"]),
    ("Poolside", "https://inference.poolside.ai/v1", ["poolside/laguna-xs-2.1"]),
    ("Pendra", "https://api.pendra.ai/api/v1", ["glm-4.7-flash"]),
]


def fcc():
    """Which free-claude-code free gateways answer without a key (models list, chat, tools)."""
    tool = [{"type": "function", "function": {"name": "get_weather", "description": "Weather of a city",
             "parameters": {"type": "object", "properties": {"city": {"type": "string"}}, "required": ["city"]}}}]
    rows = []
    for name, base, models in FCC:
        st, body = http("GET", base + "/models", timeout=20)
        try:
            data = json.loads(body).get("data", [])
            fr = [m.get("id", "") for m in data if "free" in m.get("id", "").lower()]
            lst = f"models {st}: {len(data)} ({len(fr)} free: {', '.join(fr[:12])})"
        except Exception:
            lst = f"models {st}: {body[:80]!r}"
        res = []
        for model in models:
            t = time.time()
            st, body = http("POST", base + "/chat/completions", {
                "model": model, "messages": [{"role": "user", "content": "What is the weather in Paris? Use the tool."}],
                "tools": tool, "max_tokens": 200}, timeout=60)
            ok = "OK" if st == 200 and '"choices"' in body else "ERR"
            res.append(f"{model}: {ok} {st} {time.time() - t:.0f}s {body[:110]!r}")
        rows.append(f"{name} | {lst[:300]} | " + " ; ".join(res))
    for i in range(0, len(rows), 3):
        note(f"fcc {i // 3}", "\n".join(rows[i:i + 3]))


if __name__ == "__main__":
    {"free": free, "catalog": catalog, "offline": offline, "agentfree": agentfree, "fcc": fcc}[sys.argv[1]]()
