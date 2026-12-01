package com.aishub.data.agent.opencode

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
        val autoAdd: Boolean = true
    )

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
        "liquid/lfm-3-1.7b:free"
    )

    fun saved(list: List<OpenCodeCustomProvider>, p: Preset): OpenCodeCustomProvider? =
        list.firstOrNull { it.base_url.trimEnd('/').equals(p.baseUrl, ignoreCase = true) }

    /** Adds (or refreshes) [p] as a keyless custom provider with its current free models. The number of models added. */
    suspend fun add(client: OpenCodeBridgeClient, p: Preset): Result<Int> {
        val live = client.fetchModels("openai", p.baseUrl, "").getOrNull().orEmpty()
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
        val existing = client.customProviders().getOrNull()?.let { saved(it, p) }
        val provider = (existing ?: OpenCodeCustomProvider()).copy(
            name = p.name, kind = "openai", base_url = p.baseUrl,
            // no key: "-" clears one saved earlier, null saves none
            api_key = if (existing?.has_api_key == true) "-" else null,
            models = models
        )
        return client.saveCustomProvider(provider).map { models.size }
    }
}
