package com.aishub.data.agent.opencode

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
 * tools and no Authorization header at all, and refuses a made-up key: its 12 free models each finished a chat with tools
 * in 3-15 s; OVHcloud's anonymous sandbox answers with its open models too, but at 2 requests a minute). Added as custom providers without a key (the bridge then sends no Authorization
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
        /** The page that makes a free key; null for a keyless gateway. */
        val keyUrl: String? = null,
        /** [baseUrl] holds `{account}`, filled with the user's account id (Cloudflare). */
        val needsAccount: Boolean = false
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
            OpenCodeCustomModel("reflection/beam-free", "Reflection Beam 1.0 (free)", context_length = 1_000_000),
            OpenCodeCustomModel("recursive/flint-v1.0:free", "Recursive Flint (free)", context_length = 262_000),
            OpenCodeCustomModel("particle-ai/particle-1:free", "Particle-1 (free)", context_length = 1_048_576, images = true),
            OpenCodeCustomModel("liquid/lfm-3-1.7b:free", "LiquidAI LFM3 1.7B (free)", context_length = 262_144),
            OpenCodeCustomModel("stealth/glyph-cluster", "Glyph Cluster (free)", context_length = 256_000),
            OpenCodeCustomModel("openrouter/free", "OpenRouter free router", context_length = 200_000, images = true)
        ),
        isFree = { id ->
            val i = id.lowercase()
            (i.endsWith(":free") || i.endsWith("-free") || i.endsWith("/free") || i.startsWith("stealth/")) &&
                // music / tool-routing helpers, not chat models
                !i.contains("lyria") && !i.startsWith("scaledown/")
        },
        // answers in about a second; kilo-auto/free sometimes takes over a minute to pick a model
        preferred = "nvidia/nemotron-3.5-super-vl:free"
    )

    /** OVHcloud's anonymous sandbox: what it lists that is not a chat model (embeddings, speech, images, guards, tools). */
    private val OVH_NOT_CHAT = Regex("(?i)(embed|bge-|tts|whisper|diffusion|guard|translate|summarise|clef|solaria)")

    val OVH = Preset(
        id = "ovh",
        name = "OVHcloud Free (no sign-up)",
        baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
        fallback = listOf(
            OpenCodeCustomModel("DeepSeek-V4.1-Flash-1017", "DeepSeek V4.1 Flash (free)", context_length = 1_048_576),
            OpenCodeCustomModel("Qwen3.5-397B-A17B", "Qwen3.5 397B (free)", context_length = 262_144, reasoning = true),
            OpenCodeCustomModel("gpt-oss-120b", "GPT-OSS 120B (free)", context_length = 131_072, reasoning = true),
            OpenCodeCustomModel("Qwen3.8-27B", "Qwen3.8 27B (free)", context_length = 262_144),
            OpenCodeCustomModel("Qwen3.6-27B", "Qwen3.6 27B (free)", context_length = 262_144),
            OpenCodeCustomModel("qwen3.6-35b-a3b", "Qwen3.6 35B A3B (free)", context_length = 262_144),
            OpenCodeCustomModel("gemma-4-26b-a4b", "Gemma 4 26B (free)", context_length = 262_144),
            OpenCodeCustomModel("Meta-Llama-3_3-70B-Instruct", "Llama 3.3 70B (free)", context_length = 131_072),
            OpenCodeCustomModel("Mistral-Small-3.2-24B-Instruct-2506", "Mistral Small 3.2 (free)", context_length = 131_072),
            OpenCodeCustomModel("nemotron3-nano-30b", "NVIDIA Nemotron 3 Nano (free)", context_length = 262_144),
            OpenCodeCustomModel("nemotron3-omni-30b", "NVIDIA Nemotron 3 Omni (free)", context_length = 131_072),
            OpenCodeCustomModel("qwen3-vl-30b-a3b", "Qwen3 VL 30B (free)", context_length = 32_768, images = true),
            OpenCodeCustomModel("Qwen2.5-VL-72B-Instruct", "Qwen2.5 VL 72B (free)", context_length = 32_768, images = true),
            OpenCodeCustomModel("Qwen3.5-9B", "Qwen3.5 9B (free)", context_length = 262_144),
            OpenCodeCustomModel("gpt-oss-20b", "GPT-OSS 20B (free)", context_length = 131_072, reasoning = true),
            OpenCodeCustomModel("laguna-xs-2.1", "Laguna XS 2.1 (free)", context_length = 131_072),
            OpenCodeCustomModel("Olala-v1.0-mini-7A1B", "Olala mini (free)", context_length = 32_768)
        ),
        isFree = { !OVH_NOT_CHAT.containsMatchIn(it) },
        preferred = "DeepSeek-V4.1-Flash-1017",
        // 2 requests a minute: an OpenCode turn with tools (several requests) took over 100 s with every model in the
        // CI probe, so it is offered, not added by itself
        autoAdd = false
    )

    val ALL = listOf(KILO, OVH)

    /** Bumped when [ALL] changes: the app then sets the keyless gateways up again once (adds, refreshes, retires). */
    const val VERSION = 2

    /**
     * Keyless gateways the app added before that do not work in an OpenCode chat: Pollinations' free API takes at most
     * 16,000 characters, less than OpenCode's prompt and tools; LLM7's free allowance, shared by everyone, is used up most
     * of the time ("Your free token allowance has been reached").
     */
    private val RETIRED = listOf("https://text.pollinations.ai/openai", "https://api.llm7.io/v1")

    fun isRetired(p: OpenCodeCustomProvider): Boolean = RETIRED.any { p.base_url.trimEnd('/').equals(it, ignoreCase = true) }

    /**
     * Free models that answered a real OpenCode chat (full prompt, tools) in the CI probe, best first: the automatic
     * switch after a failure tries these first ("model" part of the id, without the provider).
     */
    val BEST = listOf(
        // Kilo, all with tools, seconds per turn (probe run 46742384754)
        "nvidia/nemotron-3.5-super-vl:free",
        "kilo-auto/free",
        "nvidia/nemotron-3-ultra-550b-a55b:free",
        "reflection/beam-free",
        "openrouter/free",
        "nvidia/nemotron-3.5-lightning:free",
        "baidu/ernie-5.5-flash-preview:free",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
        "stealth/glyph-cluster",
        "recursive/flint-v1.0:free",
        "particle-ai/particle-1:free",
        "liquid/lfm-3-1.7b:free",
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
        "nemotron-3-ultra-550b-a55b:free",
        "codestral-latest"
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
        val live = client.fetchModels("openai", base, key?.trim().orEmpty(), if (p.keyUrl != null && key.isNullOrBlank()) existing?.id.orEmpty() else "")
            .getOrNull().orEmpty()
            .filter { p.isFree(it.id) }
            .map { m ->
                // what the live list lacks (a readable name, images, context) comes from the known models
                val known = p.fallback.firstOrNull { it.id == m.id }
                m.copy(
                    detected = null,
                    name = m.name?.takeIf { it.isNotBlank() && it != m.id } ?: known?.name,
                    images = m.images || known?.images == true,
                    reasoning = m.reasoning || known?.reasoning == true,
                    context_length = m.context_length ?: known?.context_length
                )
            }
        val models = live.ifEmpty { p.fallback }
            .sortedBy { if (it.id == p.preferred) 0 else 1 }
            .take(40)
        val provider = (existing ?: OpenCodeCustomProvider()).copy(
            name = p.name, kind = "openai", base_url = base,
            api_key = when {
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
        keyed("codestral", "Mistral Codestral Free", "https://codestral.mistral.ai/v1", "https://console.mistral.ai/codestral", listOf(
            m("codestral-latest", "Codestral (free)")
        ), onlyListed = true),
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
            m("step-3.7-flash:free", "Step 3.7 Flash (free)"),
            m("codestral-latest:free", "Codestral (free)")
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
        keyed("commandcode", "CommandCode Free", "https://api.commandcode.ai/provider/v1", "https://commandcode.ai", listOf(
            m("stealth/glyph-cluster:free", "Glyph Cluster (free)"),
            m("recursive/flint-v1.0:free", "Recursive Flint (free)", 262_000)
        ))
    )
}
