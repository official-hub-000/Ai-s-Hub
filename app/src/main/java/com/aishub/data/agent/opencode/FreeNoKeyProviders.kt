package com.aishub.data.agent.opencode

import com.aishub.i18n.L

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Free AI that works without an account or key: OpenAI-compatible gateways whose free models answer anonymous
 * requests in a real OpenCode chat (checked by `.github/workflows/offline-ai-probe.yml`, `agentfree`: Kilo answers with
 * tools and no Authorization header at all, and refuses a made-up key: its 10 free models each finished a chat with
 * tools in 3-12 s; the uncensored [APISFREELLM] and [UNCENSOREDLLM] each finished one in 3-9 s, run 47688175625;
 * [AIHORDE] serves its uncensored community builds with the public anonymous key).
 * Added as custom providers without a key (the bridge then sends no Authorization
 * header): by themselves ([autoAdd], [VERSION]), and with one tap in Settings > OpenCode > Providers.
 */
object FreeNoKeyProviders {

    data class Preset(
        val id: String,
        val name: String,
        val baseUrl: String,
        /** Models used when the live list can not be read; the live list replaces them. */
        val fallback: List<OpenCodeCustomModel>,
        /** Which models of the live list are free. */
        val isFree: (String) -> Boolean,
        /** First in the picker. */
        val preferred: String,
        /** Added by itself the first time OpenCode runs. */
        val autoAdd: Boolean = true,
        /** A fixed public key the gateway wants on every request (AI Horde's anonymous key — not a secret). */
        val fixedKey: String? = null,
        /** Every live-list model goes out without tools: a queue-based gateway answers chat, not tool loops. */
        val noToolsAll: Boolean = false,
        /** Cap on answer tokens the gateway accepts (AI Horde: anonymous worker pools shift — 512 passes every pool seen). */
        val maxOutput: Long? = null,
        /** The page that makes a free key; null for a keyless gateway. */
        val keyUrl: String? = null,
        /** [baseUrl] holds `{account}`, filled with the user's account id (Cloudflare). */
        val needsAccount: Boolean = false,
        /** A server the user runs on this phone (OmniRoute): adding it while that server is down says so, instead of saving models that can not answer. */
        val needsLocalServer: Boolean = false
    ) {
        fun url(account: String? = null) = baseUrl.replace("{account}", account?.trim().orEmpty())

        fun matches(saved: String): Boolean {
            val u = saved.trimEnd('/')
            if (!needsAccount) return u.equals(baseUrl, ignoreCase = true)
            val (head, tail) = baseUrl.split("{account}", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            return u.length > head.length + tail.length && u.startsWith(head, ignoreCase = true) && u.endsWith(tail, ignoreCase = true)
        }
    }

    val KILO = Preset(
        id = "kilo",
        name = "Kilo Free (no sign-up)",
        baseUrl = "https://api.kilo.ai/api/gateway",
        fallback = listOf(
            OpenCodeCustomModel("nvidia/nemotron-3.5-super-vl:free", "NVIDIA Nemotron 3.5 Super VL (free)", context_length = 1_000_000, images = true),
            OpenCodeCustomModel("kilo-auto/free", "Kilo Auto (free)", context_length = 256_000),
            OpenCodeCustomModel("nvidia/nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra (free)", context_length = 1_000_000),
            OpenCodeCustomModel("nvidia/nemotron-3.5-lightning:free", "NVIDIA Nemotron 3.5 Lightning (free)", context_length = 1_000_000),
            OpenCodeCustomModel("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", "NVIDIA Nemotron 3 Nano Omni (free)", context_length = 256_000, images = true, reasoning = true),
            OpenCodeCustomModel("baidu/ernie-5.5-flash-preview:free", "Baidu ERNIE 5.5 Flash (free)", context_length = 1_024_000),
            OpenCodeCustomModel("recursive/flint-v1.0:free", "Recursive Flint (free)", context_length = 262_000),
            OpenCodeCustomModel("liquid/lfm-3-1.7b:free", "LiquidAI LFM3 1.7B (free)", context_length = 262_144),
            OpenCodeCustomModel("stealth/glyph-cluster", "Glyph Cluster (free)", context_length = 256_000),
            OpenCodeCustomModel("openrouter/free", "OpenRouter free router", context_length = 200_000, images = true)
        ),
        isFree = { id ->
            val i = id.lowercase()
            (i.endsWith(":free") || i.endsWith("-free") || i.endsWith("/free") || i.startsWith("stealth/")) &&
                // music / tool-routing helpers, not chat models
                !i.contains("lyria") && !i.startsWith("scaledown/") &&
                // dead on Kilo: glm-5.3 comes back rate-limited and glm-latest demands a paid login on every run
                !i.contains("glm-5.3") && !i.contains("glm-latest")
        },
        // answers in about a second; kilo-auto/free sometimes takes over a minute to pick a model
        preferred = "nvidia/nemotron-3.5-super-vl:free"
    )

    /**
     * APIsFreeLLM (apisfreellm.com): one keyless model, free-ai — an uncensored fine-tune of about 35B parameters,
     * 32K context, answers up to 16K tokens, 10K requests or 10M tokens a day per IP. No Authorization header at
     * all; it finished a build-agent chat with tools in 9 s (probe run 47688175625) and does so on every probe run
     * since — so its model stays on the build agent with its tools, an uncensored model that does the work.
     */
    val APISFREELLM = Preset(
        id = "apisfreellm",
        name = "APIsFreeLLM (no sign-up)",
        baseUrl = "https://api.apisfreellm.com/v1",
        fallback = listOf(
            OpenCodeCustomModel("free-ai", "Free AI 35B (uncensored)", context_length = 32_000)
        ),
        isFree = { id -> !NOT_CHAT.containsMatchIn(id.lowercase()) },
        preferred = "free-ai"
    )

    /**
     * UncensoredLLM (uncensored-llm.sbs): three abliterated models (70B, 32B, 8B; 32,768 context) served without
     * any Authorization header. Each finished a build-agent chat with tools in 3 s (probe run 47688175625); the
     * gateway rate-limits bursts (429 with Retry-After), which the chat's own model switch rides out.
     */
    val UNCENSOREDLLM = Preset(
        id = "uncensoredllm",
        name = "UncensoredLLM (no sign-up)",
        baseUrl = "https://uncensored-llm.sbs/v1",
        fallback = listOf(
            OpenCodeCustomModel("uncensored-llm-70b", "Uncensored 70B (abliterated)", context_length = 32_768, no_tools = true),
            OpenCodeCustomModel("uncensored-llm-70b-32b", "Uncensored 32B (abliterated)", context_length = 32_768, no_tools = true),
            OpenCodeCustomModel("uncensored-llm-70b-8b", "Uncensored 8B (abliterated)", context_length = 32_768, no_tools = true)
        ),
        isFree = { id -> !NOT_CHAT.containsMatchIn(id.lowercase()) },
        preferred = "uncensored-llm-70b"
    )

    /**
     * AI Horde (oai.aihorde.net): volunteer GPUs, fully free with the public anonymous key — no account. The live
     * list is big and shifts as workers come and go; only the uncensored-leaning builds are taken (heretic,
     * abliterated, uncensored, Cydonia, Stheno, Lumimaid…). Queue-based, so it answers chat without tools (the
     * short chat agent); a model no worker serves anymore drops out of the list on the next refresh.
     */
    val AIHORDE = Preset(
        id = "aihorde",
        name = "AI Horde (no sign-up)",
        baseUrl = "https://oai.aihorde.net/v1",
        fallback = listOf(
            OpenCodeCustomModel("koboldcpp/Qwen3.5-35B-A3B-heretic-v2", "Qwen3.5 35B Heretic (uncensored)", context_length = 32_768, no_tools = true),
            OpenCodeCustomModel("koboldcpp/G4-MeroMero-26B-A4B-it-uncensored-heretic", "MeroMero 26B Uncensored Heretic", context_length = 131_072, no_tools = true),
            OpenCodeCustomModel("koboldcpp/Gemma-4-E4B-it-Ultra-Uncensored-Heretic", "Gemma 4 E4B Ultra Uncensored", context_length = 25_600, no_tools = true),
            OpenCodeCustomModel("koboldcpp/debug-Gemma-4-E2B-it-ARA-Abliterated.i1", "Gemma 4 E2B Abliterated", context_length = 16_384, no_tools = true),
            OpenCodeCustomModel("koboldcpp/L3-8B-Stheno-v3.2", "Llama 3 8B Stheno (uncensored)", context_length = 8_192, no_tools = true),
            OpenCodeCustomModel("koboldcpp/L3-8B-Lumimaid-8B-v0.1", "Llama 3 8B Lumimaid (uncensored)", context_length = 8_192, no_tools = true)
        ),
        isFree = { id ->
            val i = id.lowercase()
            !NOT_CHAT.containsMatchIn(i) && UNCENSOR_MARK.containsMatchIn(i)
        },
        preferred = "koboldcpp/Qwen3.5-35B-A3B-heretic-v2",
        fixedKey = "0000000000",
        noToolsAll = true,
        maxOutput = 512L
    )

    /**
     * OmniRoute (github.com/cheaper-inference/OmniRoute), the open-source AI gateway the user runs on this phone —
     * installed from the Linux App Store (Development), dashboard at http://localhost:20128. One OpenAI-compatible
     * endpoint in front of the free provider accounts connected there; it accepts anonymous requests by default
     * (its REQUIRE_API_KEY flag is off for a local install), so no key of ours is involved. Not added by itself:
     * the server and its connected accounts only exist after the user sets them up once.
     */
    val OMNIROUTE = Preset(
        id = "omniroute",
        name = "OmniRoute (local gateway)",
        baseUrl = "http://127.0.0.1:20128/v1",
        fallback = listOf(
            OpenCodeCustomModel("auto", "Auto-Combo (best available)", context_length = 256_000),
            OpenCodeCustomModel("claude-opus-4-5-thinking", "Claude Opus 4.5 Thinking (your accounts)", context_length = 200_000, reasoning = true),
            OpenCodeCustomModel("claude-sonnet-4-5-thinking", "Claude Sonnet 4.5 Thinking (your accounts)", context_length = 200_000, reasoning = true),
            OpenCodeCustomModel("gemini-3.1-pro-high", "Gemini 3.1 Pro High (your accounts)", context_length = 1_048_576, reasoning = true),
            OpenCodeCustomModel("gemini-3-flash", "Gemini 3 Flash (your accounts)", context_length = 1_048_576)
        ),
        // whatever the gateway serves comes from the accounts the user connected themselves
        isFree = { id -> !NOT_CHAT.containsMatchIn(id.lowercase()) },
        preferred = "auto",
        autoAdd = false,
        needsLocalServer = true
    )

    val ALL = listOf(KILO, APISFREELLM, AIHORDE, OMNIROUTE)

    /** Bumped when [ALL] changes: the app then sets the keyless gateways up again once (adds, refreshes, retires). */
    const val VERSION = 12

    /**
     * Keyless gateways the app added before that do not work in an OpenCode chat: Pollinations' free API takes at most
     * 16,000 characters, less than OpenCode's prompt and tools; LLM7's free allowance, shared by everyone, is used up most
     * of the time ("Your free token allowance has been reached"); OVHcloud's anonymous sandbox timed out on every model
     * in a real agent chat (2 requests a minute, so a turn with tools never finished). CommandCode now requires an active
     * plan or a credit balance ("API keys need an active Command Code plan or a credit balance"), and Mistral's free API
     * mode ended 2026-11-05 (free keys answer 402; Codestral itself retires 2026-12-31). UncensoredLLM answered chats
     * for weeks and then timed out on every model in four straight probe runs — with its openly published key as well
     * as without — so the saved gateway is dropped and the models leave the picker.
     */
    private val RETIRED = listOf(
        "https://text.pollinations.ai/openai", "https://api.llm7.io/v1",
        "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
        "https://api.commandcode.ai/provider/v1", "https://codestral.mistral.ai/v1",
        "https://uncensored-llm.sbs/v1"
    )

    fun isRetired(p: OpenCodeCustomProvider): Boolean = RETIRED.any { p.base_url.trimEnd('/').equals(it, ignoreCase = true) }

    /**
     * Free models that answered a real OpenCode chat (full prompt, tools) in the CI probe, best first: the automatic
     * switch after a failure tries these first ("model" part of the id, without the provider).
     */
    val BEST = listOf(
        // Kilo, all with tools, seconds per turn (probe run 46948906604)
        "nvidia/nemotron-3.5-super-vl:free",
        "kilo-auto/free",
        "nvidia/nemotron-3-ultra-550b-a55b:free",
        "openrouter/free",
        "nvidia/nemotron-3.5-lightning:free",
        "baidu/ernie-5.5-flash-preview:free",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
        "stealth/glyph-cluster",
        "recursive/flint-v1.0:free",
        "liquid/lfm-3-1.7b:free",
        // keyless uncensored (probe run 47688175625: build-agent chat with tools in 3-9 s)
        "free-ai",
        // free with a free key ([WITH_KEY]): tried after the keyless ones, only when the user added that gateway
        "kimi-k3-free",
        "moonshotai/kimi-k3-free",
        "qwen/qwen3.7-flash:free",
        "z-ai/glm-4.7-flash-free",
        "deepseek/deepseek-v4-flash-free",
        "deepseek-v4.1-flash:free",
        "deepseek-v4-flash:free",
        "@cf/openai/gpt-oss-120b",
            "glm-4-7-flash:free",
            "nemotron-3-ultra-550b-a55b:free"
        )

    fun saved(list: List<OpenCodeCustomProvider>, p: Preset): OpenCodeCustomProvider? =
        list.firstOrNull { p.matches(it.base_url) }

    /**
     * Adds (or refreshes) [p] as a custom provider with only its current free models. The number of models added.
     * Keyless gateways get no key; a gateway of [WITH_KEY] gets the free [key] the user pasted (null: keep the saved
     * one, when only refreshing the models), which is tried on a real chat first so a wrong key is told right away.
     */
    suspend fun add(client: OpenCodeBridgeClient, p: Preset, key: String? = null, account: String? = null): Result<Int> {
        val existing = client.customProviders().getOrNull()?.let { saved(it, p) }
        val base = if (p.needsAccount && account.isNullOrBlank()) existing?.base_url?.trimEnd('/') ?: return Result.failure(
            IllegalArgumentException("account id missing")
        ) else p.url(account)
        if (p.keyUrl != null) {
            if (key.isNullOrBlank() && existing?.has_api_key != true) return Result.failure(IllegalArgumentException("API key missing"))
            if (!key.isNullOrBlank()) checkKey(base, key.trim(), p.preferred).onFailure { return Result.failure(it) }
        }
        val fetched = client.fetchModels("openai", base, p.fixedKey ?: key?.trim().orEmpty(), if (p.keyUrl != null && key.isNullOrBlank()) existing?.id.orEmpty() else "")
        if (fetched.isFailure && p.needsLocalServer) return Result.failure(IOException(L.opencode.providers.omniRouteNotRunning))
        val live = fetched.getOrNull().orEmpty()
            .filter { p.isFree(it.id) }
            .map { m ->
                // what the live list lacks (a readable name, images, context) comes from the known models
                val known = p.fallback.firstOrNull { it.id == m.id }
                m.copy(
                    detected = null,
                    name = m.name?.takeIf { it.isNotBlank() && it != m.id } ?: known?.name,
                    images = m.images || known?.images == true,
                    reasoning = m.reasoning || known?.reasoning == true,
                    context_length = m.context_length ?: known?.context_length,
                    // the known fallback marked it no-tools (keyless uncensored) — or the whole gateway is
                    // chat-only (AI Horde): keep that for the live list too
                    no_tools = m.no_tools || known?.no_tools == true || p.noToolsAll,
                    // a gateway-wide answer cap when neither side names one (AI Horde's 16..16384 rule)
                    max_output_tokens = m.max_output_tokens ?: known?.max_output_tokens ?: p.maxOutput
                )
            }
        val models = live.ifEmpty { p.fallback }
            .sortedBy { if (it.id == p.preferred) 0 else 1 }
            .take(40)
        val provider = (existing ?: OpenCodeCustomProvider()).copy(
            name = p.name, kind = "openai", base_url = base,
            api_key = when {
                p.fixedKey != null -> p.fixedKey // the gateway's public anonymous key, sent on every request
                p.keyUrl != null -> key?.trim()?.takeIf { it.isNotEmpty() } ?: "" // blank keeps the saved key
                // no key: "-" clears one saved earlier, null saves none
                existing?.has_api_key == true -> "-"
                else -> null
            },
            models = models
        )
        return client.saveCustomProvider(provider).map { models.size }
    }

    /**
     * One tiny chat with the pasted key, straight from the phone: a refused key (401/403) fails here with the gateway's
     * own words; anything else (busy, rate limit, slow network) still saves it, the key itself being accepted.
     */
    private suspend fun checkKey(base: String, key: String, model: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("model", model)
                put("max_tokens", 8)
                put("messages", buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", "Say hi.") }) })
            }.toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url(base.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer $key")
                .post(body)
                .build()
            val (code, text) = try {
                keyCheckClient.newCall(req).execute().use { it.code to (it.body?.string().orEmpty()) }
            } catch (e: Exception) {
                return@runCatching // no network or too slow: the key can not be judged, save it
            }
            if (code == 401 || code == 403) {
                val why = Regex("\"message\"\\s*:\\s*\"([^\"]{1,160})").find(text)?.groupValues?.get(1) ?: "HTTP $code"
                error("the key was refused ($why)")
            }
        }
    }

    private val keyCheckClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
    }

    private const val CTX = 256_000L

    private fun keyed(
        id: String, name: String, base: String, keyUrl: String, models: List<OpenCodeCustomModel>,
        onlyListed: Boolean = false, needsAccount: Boolean = false
    ): Preset {
        val listed = models.map { it.id.lowercase() }.toSet()
        return Preset(
            id = id, name = name, baseUrl = base, fallback = models,
            isFree = { mid ->
                val i = mid.lowercase()
                if (onlyListed) i in listed
                else (i.endsWith(":free") || i.endsWith("-free") || i.endsWith("/free") || i in listed) && !NOT_CHAT.containsMatchIn(i)
            },
            preferred = models.first().id, autoAdd = false, keyUrl = keyUrl, needsAccount = needsAccount
        )
    }

    /** What a gateway lists as free that is not a chat model an agent can use. */
    private val NOT_CHAT = Regex("(?i)(embed|rerank|tts|whisper|transcribe|diffusion|flux|sdxl|ponyxl|stheno|lyria|guard|ocr|calibration|scaledown/|image)")
    /** Uncensored-leaning community builds — the reason AI Horde is in the list at all. */
    private val UNCENSOR_MARK = Regex("(?i)(uncensored|abliterated|heretic|cydonia|stheno|lumimaid|derestrict|nocturne|meromero)")

    private fun m(id: String, name: String, ctx: Long = CTX, images: Boolean = false, reasoning: Boolean = false) =
        OpenCodeCustomModel(id, name, context_length = ctx, images = images, reasoning = reasoning)

    /**
     * Free with a free key: the free gateways of free-claude-code (github.com/Alishahryar1/free-claude-code, its
     * provider list) and a few more with free models, none of which answers without a key (CI probe `fcc`: each one
     * refused a chat with no key, 401/403). Only the free models of each are added, so the model list shows nothing that
     * needs credit. The user makes the free key on the gateway's page, pastes it, and the app checks it on a real chat.
     */
    val WITH_KEY = listOf(
        keyed("nararoute", "NaraRoute Free", "https://router.bynara.id/v1", "https://router.bynara.id/keys", listOf(
            m("kimi-k3-free", "Kimi K3 (free)", 262_144)
        )),
        keyed("xkiro", "xKiro Free", "https://api.xkiro.com/v1", "https://xkiro.com/dashboard/api/keys", listOf(
            m("qwen/qwen3.7-flash:free", "Qwen3.7 Flash (free)"),
            m("qwen/qwen3.7-plus:free", "Qwen3.7 Plus (free)"),
            m("qwen/qwen3.8-max:free", "Qwen3.8 Max (free)"),
            m("qwen/qwen3.7-max:free", "Qwen3.7 Max (free)"),
            m("qwen/qwen3.6-plus:free", "Qwen3.6 Plus (free)"),
            m("qwen/qwen3.6-27b:free", "Qwen3.6 27B (free)"),
            m("qwen/qwen3.5-plus:free", "Qwen3.5 Plus (free)")
        )),
        keyed("zenmux", "ZenMux Free", "https://zenmux.ai/api/v1", "https://zenmux.ai/platform/pay-as-you-go", listOf(
            m("z-ai/glm-4.7-flash-free", "GLM 4.7 Flash (free)", 200_000),
            m("deepseek/deepseek-v4-flash-free", "DeepSeek V4 Flash (free)", 1_000_000),
            m("z-ai/glm-4.6v-flash-free", "GLM 4.6V Flash (free)", 200_000, images = true)
        )),
        keyed("tokenrouter", "TokenRouter Free", "https://api.tokenrouter.com/v1", "https://www.tokenrouter.com/", listOf(
            m("moonshotai/kimi-k3-free", "Kimi K3 (free)", 262_144),
            m("z-ai/glm-5.3-free", "GLM-5.3 (free)", 200_000, reasoning = true)
        )),
        keyed("cloudflare", "Cloudflare Workers AI Free", "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1",
            "https://dash.cloudflare.com/profile/api-tokens", listOf(
                m("@cf/openai/gpt-oss-120b", "GPT-OSS 120B (free daily allowance)", 128_000, reasoning = true),
                m("@cf/moonshotai/kimi-k2.6", "Kimi K2.6 (free daily allowance)"),
                m("@cf/zai-org/glm-4.7-flash", "GLM 4.7 Flash (free daily allowance)", 131_072),
                m("@cf/deepseek-ai/deepseek-v4.1-flash-1017", "DeepSeek V4.1 Flash (free daily allowance)", 1_048_576),
                m("@cf/qwen/qwen3.8-27b", "Qwen3.8 27B (free daily allowance)", 131_072, images = true),
                m("@cf/google/gemma-4-26b-a4b-it", "Gemma 4 26B (free daily allowance)"),
                m("@cf/meta/llama-4-scout-17b-16e-instruct", "Llama 4 Scout (free daily allowance)", 131_000),
                m("@cf/openai/gpt-oss-20b", "GPT-OSS 20B (free daily allowance)", 128_000, reasoning = true)
            ), onlyListed = true, needsAccount = true),
        keyed("cohere", "Cohere Free trial", "https://api.cohere.ai/compatibility/v1", "https://dashboard.cohere.com/api-keys", listOf(
            m("command-a-plus-05-2026", "Command A+ (free trial key)"),
            m("north-mini-code-1-0", "North Mini Code (free trial key)"),
            m("command-a-03-2025", "Command A (free trial key)")
        ), onlyListed = true),
        keyed("unorouter", "UnoRouter Free", "https://api.unorouter.com/v1", "https://unorouter.com", listOf(
            m("deepseek-v4-flash:free", "DeepSeek V4 Flash (free)", 1_000_000),
            m("nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra (free)", 1_000_000),
            m("glm-4.5-flash:free", "GLM 4.5 Flash (free)", 128_000),
            m("gemma-4-31b-it:free", "Gemma 4 31B (free)"),
            m("step-3.7-flash:free", "Step 3.7 Flash (free)")
        ), onlyListed = true),
        keyed("kenari", "Kenari Free", "https://kenari.id/v1", "https://kenari.id", listOf(
            m("glm-4-7-flash:free", "GLM-4.7 Flash (free)", 200_000),
            m("nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra (free)", 1_000_000),
            m("nemotron-3-5-super-vl:free", "NVIDIA Nemotron 3.5 Super VL (free)", 1_000_000, images = true),
            m("glm-4-6v-flash:free", "GLM-4.6V Flash (free)", 128_000, images = true),
            m("laguna-xs-2-1:free", "Laguna XS 2.1 (free)", 131_072)
        )),
        keyed("tokenharbor", "Token Harbor Free", "https://tokenharbor.ai/v1", "https://tokenharbor.ai", listOf(
            m("deepseek-v4.1-flash:free", "DeepSeek V4.1 Flash (free)", 1_048_576),
            m("deepseek-v4-flash:free", "DeepSeek V4 Flash (free)", 1_000_000),
            m("mimo-v2.6-flash:free", "MiMo V2.6 Flash (free)", images = true),
            m("mimo-v2.5:free", "MiMo V2.5 (free)", images = true)
        )),
        keyed("bothub", "Bothub Free", "https://openai.bothub.ru/v1", "https://bothub.ru", listOf(
            m("nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra (free)", 1_000_000),
            m("gemma-4-31b-it:free", "Gemma 4 31B (free)")
        )),
        // uncensored Qwen4/Qwen3.8 on a free account, no card (2M + 600K tokens a day off the provider's page);
        // CI can not reach it — no key — so the real chat that runs when the key is pasted is the check
        keyed("inferway", "Inferway Free", "https://api.inferway.ai/v1", "https://inferway.ai/", listOf(
            m("qwen/qwen4-35b-a3b-uncensored", "Qwen4 35B Uncensored (free tier)"),
            m("inferway/qwen3.8-27b-uncensored", "Qwen3.8 27B Uncensored (free tier)")
        ), onlyListed = true),
        // uncensored/abliterated Qwen4 on a free account, no card: 200 requests a day; requests reach
        // decentralised miners (the provider's privacy terms, shown at sign-up) — checked on paste, like Inferway
        keyed("kitani", "Kitani Free", "https://api.kitani.ai/v1", "https://kitani.ai/", listOf(
            m("qwen/qwen4-35b-a3b-uncensored", "Qwen4 35B Uncensored (free)"),
            m("qwen/qwen4-35b-a3b-abliterated", "Qwen4 35B Abliterated (free)"),
            m("qwen/qwen3.8-27b-uncensored", "Qwen3.8 27B Uncensored (free)"),
            m("qwen/qwen4-35b-a3b", "Qwen4 35B (free)")
        ), onlyListed = true),
        // community-hosted uncensored models priced in Pollinations' free Quest pollen (key free, no card;
        // pollen runs out like any credit — the gateway then rests on a credits error like every other one);
        // CI can not reach it without a key, so the real chat on paste is the check, like Inferway/Kitani
        keyed("pollinations", "Pollinations Free", "https://gen.pollinations.ai/v1", "https://enter.pollinations.ai/", listOf(
            m("community/tomdacatto/Qwen3.8-27B-Uncensored", "Qwen3.8 27B Uncensored (pollen)"),
            m("community/tomdacatto/gemma-4-31B-it-uncensored", "Gemma 4 31B Uncensored (pollen)"),
            m("community/tomdacatto/Humanish-Roleplay-Llama-3.1-8B", "Humanish Roleplay Llama 3.1 8B (pollen)")
        ), onlyListed = true)
    )
}
