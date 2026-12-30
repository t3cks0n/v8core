package com.v8core.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.DiffusionSampler
import com.v8core.app.engine.KvCacheQuant
import com.v8core.app.engine.MemoryMode
import com.v8core.app.engine.MmapMode
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.engine.SdPreviewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.v8CoreDataStore: DataStore<Preferences> by preferencesDataStore(name = "v8core_settings")

class SettingsRepository(private val context: Context) {
    val configFlow: Flow<RuntimeConfig> = context.v8CoreDataStore.data.map { prefs ->
        val rawMmap = prefs[KEY_MMAP_MODE] ?: MmapMode.AUTO.name
        val mmapMode = MmapMode.entries.firstOrNull { it.name == rawMmap } ?: MmapMode.AUTO
        RuntimeConfig(
            threads = (prefs[KEY_THREADS] ?: 4).coerceIn(1, 8),
            powerMode = prefs[KEY_POWER_MODE] ?: "high",
            mmapMode = mmapMode,
            dynamicOption = if ((prefs[KEY_DYNAMIC_OPTION] ?: 8) == 0) 0 else 8,
            pinBigCores = prefs[KEY_PIN_BIG_CORES] ?: true,
            maxNewTokens = (prefs[KEY_MAX_NEW_TOKENS] ?: 512).coerceIn(64, 2048),
            temperature = (prefs[KEY_TEMPERATURE] ?: 0.7f).coerceIn(0.0f, 1.5f),
            topP = (prefs[KEY_TOP_P] ?: 0.9f).coerceIn(0.1f, 1.0f),
            systemPrompt = prefs[KEY_SYSTEM_PROMPT] ?: RuntimeConfig.DEFAULT_SYSTEM_PROMPT,
            enableThinking = prefs[KEY_ENABLE_THINKING] ?: false,
            verboseTelemetry = prefs[KEY_VERBOSE_TELEMETRY] ?: true,
            immersiveFullscreen = prefs[KEY_IMMERSIVE_FULLSCREEN] ?: false,
            debugServerEnabled = prefs[KEY_DEBUG_SERVER_ENABLED] ?: true,
            diffusionMemoryMode = (prefs[KEY_DIFF_MEMORY_MODE] ?: MemoryMode.LOW_RAM).coerceIn(0, 2),
            diffusionSteps = (prefs[KEY_DIFF_STEPS] ?: 4).coerceIn(1, 20),
            diffusionSampler = (prefs[KEY_DIFF_SAMPLER] ?: DiffusionSampler.LCM).coerceIn(0, 5),
            diffusionModelType = (prefs[KEY_DIFF_MODEL_TYPE] ?: DiffusionModelTypes.SD_1_5).coerceIn(0, 2),
            sdUseTaesd = prefs[KEY_SD_USE_TAESD] ?: true,
            sdPreviewMode = SdPreviewMode.entries.firstOrNull { it.name == (prefs[KEY_SD_PREVIEW_MODE] ?: SdPreviewMode.PROJ.name) } ?: SdPreviewMode.PROJ,
            incognitoBlockScreenshots = prefs[KEY_INCOGNITO_BLOCK_SCREENSHOTS] ?: false,
            kvCacheQuant = KvCacheQuant.entries.firstOrNull { it.name == (prefs[KEY_KV_CACHE_QUANT] ?: KvCacheQuant.Q8_0.name) } ?: KvCacheQuant.Q8_0,
            flashAttention = prefs[KEY_FLASH_ATTENTION] ?: true,
            kvPrefixReuse = prefs[KEY_KV_PREFIX_REUSE] ?: true,
            contextSize = (prefs[KEY_CONTEXT_SIZE] ?: 2048).coerceIn(2048, 8192),
            prefillThreads = (prefs[KEY_PREFILL_THREADS] ?: 4).coerceIn(4, 8)
        )
    }

    val customModelRootsFlow: Flow<Set<String>> = context.v8CoreDataStore.data.map { prefs ->
        prefs[KEY_CUSTOM_MODEL_ROOTS] ?: emptySet()
    }

    val hfTokenFlow: Flow<String> = context.v8CoreDataStore.data.map { prefs ->
        prefs[KEY_HF_TOKEN] ?: ""
    }

    val hfEndpointFlow: Flow<String> = context.v8CoreDataStore.data.map { prefs ->
        (prefs[KEY_HF_ENDPOINT] ?: DEFAULT_HF_ENDPOINT).ifBlank { DEFAULT_HF_ENDPOINT }
    }

    suspend fun saveHfSettings(token: String, endpoint: String) {
        context.v8CoreDataStore.edit { prefs ->
            prefs[KEY_HF_TOKEN] = token.trim()
            prefs[KEY_HF_ENDPOINT] = endpoint.trim().trimEnd('/').ifBlank { DEFAULT_HF_ENDPOINT }
        }
    }

    suspend fun save(config: RuntimeConfig) {
        context.v8CoreDataStore.edit { prefs ->
            prefs[KEY_THREADS] = config.threads.coerceIn(1, 8)
            prefs[KEY_POWER_MODE] = if (config.powerMode == "normal" || config.powerMode == "low") config.powerMode else "high"
            prefs[KEY_MMAP_MODE] = config.mmapMode.name
            prefs[KEY_DYNAMIC_OPTION] = if (config.dynamicOption == 0) 0 else 8
            prefs[KEY_PIN_BIG_CORES] = config.pinBigCores
            prefs[KEY_MAX_NEW_TOKENS] = config.maxNewTokens.coerceIn(64, 2048)
            prefs[KEY_TEMPERATURE] = config.temperature.coerceIn(0.0f, 1.5f)
            prefs[KEY_TOP_P] = config.topP.coerceIn(0.1f, 1.0f)
            prefs[KEY_SYSTEM_PROMPT] = config.systemPrompt
            prefs[KEY_ENABLE_THINKING] = config.enableThinking
            prefs[KEY_VERBOSE_TELEMETRY] = config.verboseTelemetry
            prefs[KEY_IMMERSIVE_FULLSCREEN] = config.immersiveFullscreen
            prefs[KEY_DEBUG_SERVER_ENABLED] = config.debugServerEnabled
            prefs[KEY_DIFF_MEMORY_MODE] = config.diffusionMemoryMode.coerceIn(0, 2)
            prefs[KEY_DIFF_STEPS] = config.diffusionSteps.coerceIn(1, 20)
            prefs[KEY_DIFF_SAMPLER] = config.diffusionSampler.coerceIn(0, 5)
            prefs[KEY_DIFF_MODEL_TYPE] = config.diffusionModelType.coerceIn(0, 2)
            prefs[KEY_SD_USE_TAESD] = config.sdUseTaesd
            prefs[KEY_SD_PREVIEW_MODE] = config.sdPreviewMode.name
            prefs[KEY_INCOGNITO_BLOCK_SCREENSHOTS] = config.incognitoBlockScreenshots
            prefs[KEY_KV_CACHE_QUANT] = config.kvCacheQuant.name
            prefs[KEY_FLASH_ATTENTION] = config.flashAttention
            prefs[KEY_KV_PREFIX_REUSE] = config.kvPrefixReuse
            prefs[KEY_CONTEXT_SIZE] = config.contextSize.coerceIn(2048, 8192)
            prefs[KEY_PREFILL_THREADS] = config.prefillThreads.coerceIn(4, 8)
        }
    }

    suspend fun addCustomModelRoot(path: String) {
        val cleaned = path.trim().trimEnd('/')
        if (cleaned.isEmpty()) return
        context.v8CoreDataStore.edit { prefs ->
            val current = prefs[KEY_CUSTOM_MODEL_ROOTS] ?: emptySet()
            prefs[KEY_CUSTOM_MODEL_ROOTS] = current + cleaned
        }
    }

    suspend fun removeCustomModelRoot(path: String) {
        context.v8CoreDataStore.edit { prefs ->
            val current = prefs[KEY_CUSTOM_MODEL_ROOTS] ?: emptySet()
            prefs[KEY_CUSTOM_MODEL_ROOTS] = current - path
        }
    }

    private companion object {
        val KEY_THREADS = intPreferencesKey("threads")
        val KEY_POWER_MODE = stringPreferencesKey("power_mode")
        val KEY_MMAP_MODE = stringPreferencesKey("mmap_mode")
        val KEY_DYNAMIC_OPTION = intPreferencesKey("dynamic_option")
        val KEY_PIN_BIG_CORES = booleanPreferencesKey("pin_big_cores")
        val KEY_MAX_NEW_TOKENS = intPreferencesKey("max_new_tokens")
        val KEY_TEMPERATURE = floatPreferencesKey("temperature")
        val KEY_TOP_P = floatPreferencesKey("top_p")
        val KEY_SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val KEY_ENABLE_THINKING = booleanPreferencesKey("enable_thinking")
        val KEY_VERBOSE_TELEMETRY = booleanPreferencesKey("verbose_telemetry")
        val KEY_IMMERSIVE_FULLSCREEN = booleanPreferencesKey("immersive_fullscreen")
        val KEY_DEBUG_SERVER_ENABLED = booleanPreferencesKey("debug_server_enabled")
        val KEY_DIFF_MEMORY_MODE = intPreferencesKey("diffusion_memory_mode")
        val KEY_DIFF_STEPS = intPreferencesKey("diffusion_steps")
        val KEY_DIFF_SAMPLER = intPreferencesKey("diffusion_sampler")
        val KEY_DIFF_MODEL_TYPE = intPreferencesKey("diffusion_model_type")
        val KEY_SD_USE_TAESD = booleanPreferencesKey("sd_use_taesd")
        val KEY_SD_PREVIEW_MODE = stringPreferencesKey("sd_preview_mode")
        val KEY_INCOGNITO_BLOCK_SCREENSHOTS = booleanPreferencesKey("incognito_block_screenshots")
        val KEY_KV_CACHE_QUANT = stringPreferencesKey("kv_cache_quant")
        val KEY_FLASH_ATTENTION = booleanPreferencesKey("flash_attention")
        val KEY_KV_PREFIX_REUSE = booleanPreferencesKey("kv_prefix_reuse")
        val KEY_CONTEXT_SIZE = intPreferencesKey("context_size")
        val KEY_PREFILL_THREADS = intPreferencesKey("prefill_threads")
        val KEY_CUSTOM_MODEL_ROOTS = stringSetPreferencesKey("custom_model_roots")
        val KEY_HF_TOKEN = stringPreferencesKey("hf_token")
        val KEY_HF_ENDPOINT = stringPreferencesKey("hf_endpoint")
        const val DEFAULT_HF_ENDPOINT = "https://huggingface.co"
    }
}
