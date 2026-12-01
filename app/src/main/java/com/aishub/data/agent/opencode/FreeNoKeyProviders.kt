package com.aishub.data.agent.opencode

/**
 * Free AI that works without an account or key: OpenAI-compatible gateways whose free models answer anonymous
 * requests (checked by `.github/workflows/offline-ai-probe.yml`: Kilo answers with tools and no Authorization header at
 * all, and refuses a made-up key; LLM7 answers too, with tight shared limits). Added with one tap as custom providers
 * without a key; the bridge then sends no Authorization header.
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
        val preferred: String
    )

    val KILO = Preset(
        id = "kilo",
        name = "Kilo Free (no sign-up)",
        baseUrl = "https://api.kilo.ai/api/gateway",
        fallback = listOf(
            OpenCodeCustomModel("kilo-auto/free", "Kilo Auto (free)", context_length = 256_000),
            OpenCodeCustomModel("nvidia/nemotron-3.5-super-vl:free", "NVIDIA Nemotron 3.5 Super VL (free)", context_length = 1_000_000, images = true),
            OpenCodeCustomModel("nvidia/nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra (free)", context_length = 1_000_000),
            OpenCodeCustomModel("reflection/beam-free", "Reflection Beam 1.0 (free)", context_length = 1_000_000),
            OpenCodeCustomModel("recursive/flint-v1.0:free", "Recursive Flint (free)", context_length = 262_000),
            OpenCodeCustomModel("stealth/glyph-cluster", "Glyph Cluster (free)", context_length = 256_000),
            OpenCodeCustomModel("nvidia/nemotron-3.5-lightning:free", "NVIDIA Nemotron 3.5 Lightning (free)", context_length = 1_000_000),
            OpenCodeCustomModel("openrouter/free", "OpenRouter free router", context_length = 200_000)
        ),
        isFree = { id ->
            val i = id.lowercase()
            (i.endsWith(":free") || i.endsWith("-free") || i.endsWith("/free") || i.startsWith("stealth/")) &&
                // music / tool-routing helpers, not chat models
                !i.contains("lyria") && !i.startsWith("scaledown/")
        },
        preferred = "kilo-auto/free"
    )

    private val LLM7_FREE = listOf("gpt-oss:20b", "codestral-latest", "mistral-Nemo-Instruct-2407")

    val LLM7 = Preset(
        id = "llm7",
        name = "LLM7 Free (no sign-up)",
        baseUrl = "https://api.llm7.io/v1",
        fallback = listOf(
            OpenCodeCustomModel("gpt-oss:20b", "GPT-OSS 20B (free)", context_length = 128_000),
            OpenCodeCustomModel("codestral-latest", "Codestral (free)", context_length = 32_000),
            OpenCodeCustomModel("mistral-Nemo-Instruct-2407", "Mistral Nemo (free)", context_length = 128_000)
        ),
        isFree = { it in LLM7_FREE },
        preferred = "gpt-oss:20b"
    )

    val ALL = listOf(KILO, LLM7)

    fun saved(list: List<OpenCodeCustomProvider>, p: Preset): OpenCodeCustomProvider? =
        list.firstOrNull { it.base_url.trimEnd('/').equals(p.baseUrl, ignoreCase = true) }

    /** Adds (or refreshes) [p] as a keyless custom provider with its current free models. The number of models added. */
    suspend fun add(client: OpenCodeBridgeClient, p: Preset): Result<Int> {
        val live = client.fetchModels("openai", p.baseUrl, "").getOrNull().orEmpty()
            .filter { p.isFree(it.id) }
            .map { m -> m.copy(detected = null, name = m.name?.takeIf { it.isNotBlank() } ?: p.fallback.firstOrNull { it.id == m.id }?.name) }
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
