package com.aishub.data.agent.opencode

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** OpenCode choices the app remembers: the model for new chats, the agent (build / plan) and the approval mode. */
class OpenCodePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("opencode_prefs", Context.MODE_PRIVATE)

    private val _model = MutableStateFlow(prefs.getString(KEY_MODEL, "").orEmpty())
    /** "provider/model" for new chats; blank = OpenCode's default. */
    val model: StateFlow<String> = _model.asStateFlow()

    private val _agent = MutableStateFlow(prefs.getString(KEY_AGENT, "build") ?: "build")
    val agent: StateFlow<String> = _agent.asStateFlow()

    private val _permissionMode = MutableStateFlow(prefs.getString(KEY_MODE, MODE_ASK) ?: MODE_ASK)
    /** [MODE_DEFAULT], [MODE_ASK] or [MODE_AUTO]. */
    val permissionMode: StateFlow<String> = _permissionMode.asStateFlow()

    private val _hiddenModels = MutableStateFlow(prefs.getStringSet(KEY_HIDDEN_MODELS, null)?.toSet().orEmpty())
    /** "provider/model" ids turned off in Settings → OpenCode → Providers: left out of the model picker. */
    val hiddenModels: StateFlow<Set<String>> = _hiddenModels.asStateFlow()

    private val _hiddenProviders = MutableStateFlow(prefs.getStringSet(KEY_HIDDEN_PROVIDERS, null)?.toSet().orEmpty())
    /** Provider ids turned off: none of their models are in the picker (each model keeps its own on/off). */
    val hiddenProviders: StateFlow<Set<String>> = _hiddenProviders.asStateFlow()

    private val _chatOnlyModels = MutableStateFlow(prefs.getStringSet(KEY_CHAT_ONLY, null)?.toSet().orEmpty())
    /**
     * "provider/model" ids whose provider refused OpenCode's tools ("tool calling is not supported with this model"):
     * their chats use the bridge's short no-tools "chat" agent, so they still answer.
     */
    val chatOnlyModels: StateFlow<Set<String>> = _chatOnlyModels.asStateFlow()

    fun addChatOnlyModel(id: String) {
        val ids = _chatOnlyModels.value + id
        prefs.edit().putStringSet(KEY_CHAT_ONLY, ids).apply()
        _chatOnlyModels.value = ids
    }

    private val _brokenModels = MutableStateFlow(prefs.getStringSet(KEY_BROKEN, null)?.toSet().orEmpty())
    /**
     * "provider/model" ids that failed in a way that does not pass (the provider does not support what OpenCode sends,
     * OpenCode's prompt does not fit, the model is gone or needs a paid account): kept out of the picker and of the
     * automatic switch to another model.
     */
    val brokenModels: StateFlow<Set<String>> = _brokenModels.asStateFlow()

    fun addBrokenModel(id: String) {
        val ids = _brokenModels.value + id
        prefs.edit().putStringSet(KEY_BROKEN, ids).apply()
        _brokenModels.value = ids
    }

    fun clearBrokenModels() {
        prefs.edit().remove(KEY_BROKEN).apply()
        _brokenModels.value = emptySet()
    }

    /** Version of the keyless free providers last set up by themselves (see [FREE_NO_KEY_VERSION]). */
    var freeNoKeyVersion: Int
        get() = prefs.getInt(KEY_FREE_VERSION, 0)
        set(v) { prefs.edit().putInt(KEY_FREE_VERSION, v).apply() }

    /** The keyless free providers were added once by themselves (a removed one is not added back). */
    var freeNoKeyAutoAdded: Boolean
        get() = prefs.getBoolean(KEY_FREE_AUTO, false)
        set(v) { prefs.edit().putBoolean(KEY_FREE_AUTO, v).apply() }

    fun setHiddenModels(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN_MODELS, ids.toSet()).apply()
        _hiddenModels.value = ids.toSet()
    }

    fun setHiddenProviders(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN_PROVIDERS, ids.toSet()).apply()
        _hiddenProviders.value = ids.toSet()
    }

    fun setModel(id: String) {
        prefs.edit().putString(KEY_MODEL, id).apply()
        _model.value = id
    }

    fun setAgent(id: String) {
        prefs.edit().putString(KEY_AGENT, id).apply()
        _agent.value = id
    }

    fun setPermissionMode(mode: String) {
        prefs.edit().putString(KEY_MODE, mode).apply()
        _permissionMode.value = mode
    }

    /** The provider chip last picked in the model picker (a provider id); blank = All. */
    fun pickerProvider(): String = prefs.getString(KEY_PICKER_PROVIDER, "").orEmpty()

    fun setPickerProvider(id: String) {
        prefs.edit().putString(KEY_PICKER_PROVIDER, id).apply()
    }

    /** Auto model switch (Settings → OpenCode → Auto switch): off = a failed chat keeps its error, never switches. */
    fun autoSwitchEnabled(): Boolean = prefs.getBoolean("auto_switch", true)
    fun setAutoSwitchEnabled(on: Boolean) { prefs.edit().putBoolean("auto_switch", on).apply() }

    /** How many models one message may fall back through (0…6) — the controller's cap. */
    fun autoSwitchMax(): Int = prefs.getInt("auto_switch_max", 4).coerceIn(0, 6)
    fun setAutoSwitchMax(n: Int) { prefs.edit().putInt("auto_switch_max", n.coerceIn(0, 6)).apply() }

    /** The provider filter last picked on the providers page (0 = All, 1 = Free, 2 = Paid). */
    fun providerFilter(): Int = prefs.getInt("provider_filter", 0)
    fun setProviderFilter(v: Int) { prefs.edit().putInt("provider_filter", v).apply() }

    /** Today's requests and tokens per gateway — what the model picker's daily-limit line reads. Rolls over at midnight. */
    private fun today(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    fun recordRequest(modelId: String) = bumpUsage(modelId, 0, true)
    fun recordUsage(modelId: String, tokens: Long) = bumpUsage(modelId, tokens, false)

    private fun bumpUsage(modelId: String, tokens: Long, request: Boolean) {
        val provider = modelId.substringBefore('/').ifBlank { modelId }
        if (provider.isBlank()) return
        val obj = try { org.json.JSONObject(prefs.getString("daily_usage", "{}") ?: "{}") } catch (e: Exception) { org.json.JSONObject() }
        if (obj.optString("d") != today()) { obj.put("d", today()); obj.put("p", org.json.JSONObject()) }
        val p = obj.optJSONObject("p") ?: org.json.JSONObject().also { obj.put("p", it) }
        val e = p.optJSONObject(provider) ?: org.json.JSONObject().also { p.put(provider, it) }
        e.put("r", e.optLong("r") + if (request) 1L else 0L)
        e.put("t", e.optLong("t") + tokens)
        prefs.edit().putString("daily_usage", obj.toString()).apply()
    }

    /** provider id → (requests, tokens) used today. */
    fun usageToday(): Map<String, Pair<Long, Long>> {
        val obj = try { org.json.JSONObject(prefs.getString("daily_usage", "{}") ?: "{}") } catch (e: Exception) { return emptyMap() }
        if (obj.optString("d") != today()) return emptyMap()
        val p = obj.optJSONObject("p") ?: return emptyMap()
        val out = HashMap<String, Pair<Long, Long>>()
        for (k in p.keys()) {
            val e = p.optJSONObject(k) ?: continue
            out[k] = (e.optLong("r") to e.optLong("t"))
        }
        return out
    }

    /** The thinking level last picked for [modelId] (one of its OpenCode variants: "high", "none"…); null = its default. */
    fun variantFor(modelId: String): String? = prefs.getString(KEY_VARIANT_PREFIX + modelId, null)

    fun setVariant(modelId: String, variant: String?) {
        if (modelId.isBlank()) return
        prefs.edit().apply {
            if (variant == null) remove(KEY_VARIANT_PREFIX + modelId) else putString(KEY_VARIANT_PREFIX + modelId, variant)
        }.apply()
    }

    companion object {
        private const val KEY_VARIANT_PREFIX = "variant:"
        private const val KEY_MODEL = "model"
        private const val KEY_AGENT = "agent"
        private const val KEY_MODE = "permission_mode"
        private const val KEY_HIDDEN_MODELS = "hidden_models"
        private const val KEY_CHAT_ONLY = "chat_only_models"
        private const val KEY_FREE_AUTO = "free_no_key_auto_added"
        private const val KEY_FREE_VERSION = "free_no_key_version"
        private const val KEY_BROKEN = "broken_models"
        private const val KEY_HIDDEN_PROVIDERS = "hidden_providers"
        private const val KEY_PICKER_PROVIDER = "picker_provider"

        /** OpenCode's own rules (its config and the agent's; most tools run without asking). */
        const val MODE_DEFAULT = "default"
        /** Ask before commands, file edits and web access; reading the project is allowed. */
        const val MODE_ASK = "ask"
        /** Allow everything without asking. */
        const val MODE_AUTO = "auto"
    }
}
