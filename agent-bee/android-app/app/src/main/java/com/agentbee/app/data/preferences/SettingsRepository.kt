package com.agentbee.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "agent_bee_settings")

data class AgentBeeSettings(
    val useOnlineAi: Boolean = false,
    val onlineProviderName: String = "OpenAI Compatible",
    val onlineEndpointUrl: String = "https://api.openai.com/v1/chat/completions",
    val onlineModelName: String = "gpt-4o-mini",
    val sttEngine: String = "ANDROID_DEFAULT", // "ANDROID_DEFAULT" or "WHISPER_LOCAL"
    val ttsEngine: String = "ANDROID_DEFAULT", // "ANDROID_DEFAULT" or "PIPER_LOCAL"
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "Hey Bee",
    val screenOffWakeWord: Boolean = false,
    val lowRamMode: Boolean = true,
    val contextTokens: Int = 2048,
    val cpuThreads: Int = 4,
    val autoSpeakReplies: Boolean = false,
    val accentPreset: String = "NEON_GREEN", // "NEON_GREEN" or "GOLD_AMBER"
    val systemPrompt: String = "You are AGENT BEE, a fast, privacy-first Android AI assistant."
)

class SettingsRepository(private val context: Context) {

    private val encryptedPrefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "agent_bee_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    val settingsFlow: Flow<AgentBeeSettings> = context.dataStore.data.map { prefs ->
        AgentBeeSettings(
            useOnlineAi = prefs[KEY_USE_ONLINE_AI] ?: false,
            onlineProviderName = prefs[KEY_ONLINE_PROVIDER] ?: "OpenAI Compatible",
            onlineEndpointUrl = prefs[KEY_ONLINE_ENDPOINT] ?: "https://api.openai.com/v1/chat/completions",
            onlineModelName = prefs[KEY_ONLINE_MODEL] ?: "gpt-4o-mini",
            sttEngine = prefs[KEY_STT_ENGINE] ?: "ANDROID_DEFAULT",
            ttsEngine = prefs[KEY_TTS_ENGINE] ?: "ANDROID_DEFAULT",
            ttsSpeechRate = prefs[KEY_TTS_RATE] ?: 1.0f,
            ttsPitch = prefs[KEY_TTS_PITCH] ?: 1.0f,
            ttsVolume = prefs[KEY_TTS_VOLUME] ?: 1.0f,
            wakeWordEnabled = prefs[KEY_WAKE_WORD_ENABLED] ?: false,
            wakeWordPhrase = prefs[KEY_WAKE_WORD_PHRASE] ?: "Hey Bee",
            screenOffWakeWord = prefs[KEY_SCREEN_OFF_WAKE] ?: false,
            lowRamMode = prefs[KEY_LOW_RAM] ?: true,
            contextTokens = prefs[KEY_CONTEXT_TOKENS] ?: 2048,
            cpuThreads = prefs[KEY_CPU_THREADS] ?: 4,
            autoSpeakReplies = prefs[KEY_AUTO_SPEAK] ?: false,
            accentPreset = prefs[KEY_ACCENT_PRESET] ?: "NEON_GREEN",
            systemPrompt = prefs[KEY_SYSTEM_PROMPT]
                ?: "You are AGENT BEE, a fast, privacy-first Android AI assistant."
        )
    }

    suspend fun updateBoolean(keyName: String, value: Boolean) {
        context.dataStore.edit { prefs ->
            when (keyName) {
                "useOnlineAi" -> prefs[KEY_USE_ONLINE_AI] = value
                "wakeWordEnabled" -> prefs[KEY_WAKE_WORD_ENABLED] = value
                "screenOffWakeWord" -> prefs[KEY_SCREEN_OFF_WAKE] = value
                "lowRamMode" -> prefs[KEY_LOW_RAM] = value
                "autoSpeakReplies" -> prefs[KEY_AUTO_SPEAK] = value
            }
        }
    }

    suspend fun updateString(keyName: String, value: String) {
        context.dataStore.edit { prefs ->
            when (keyName) {
                "onlineProviderName" -> prefs[KEY_ONLINE_PROVIDER] = value
                "onlineEndpointUrl" -> prefs[KEY_ONLINE_ENDPOINT] = value
                "onlineModelName" -> prefs[KEY_ONLINE_MODEL] = value
                "sttEngine" -> prefs[KEY_STT_ENGINE] = value
                "ttsEngine" -> prefs[KEY_TTS_ENGINE] = value
                "wakeWordPhrase" -> prefs[KEY_WAKE_WORD_PHRASE] = value
                "accentPreset" -> prefs[KEY_ACCENT_PRESET] = value
                "systemPrompt" -> prefs[KEY_SYSTEM_PROMPT] = value
            }
        }
    }

    suspend fun updateFloat(keyName: String, value: Float) {
        context.dataStore.edit { prefs ->
            when (keyName) {
                "ttsSpeechRate" -> prefs[KEY_TTS_RATE] = value
                "ttsPitch" -> prefs[KEY_TTS_PITCH] = value
                "ttsVolume" -> prefs[KEY_TTS_VOLUME] = value
            }
        }
    }

    suspend fun updateInt(keyName: String, value: Int) {
        context.dataStore.edit { prefs ->
            when (keyName) {
                "contextTokens" -> prefs[KEY_CONTEXT_TOKENS] = value
                "cpuThreads" -> prefs[KEY_CPU_THREADS] = value
            }
        }
    }

    fun saveApiKey(apiKey: String) {
        encryptedPrefs.edit().putString("online_api_key", apiKey.trim()).apply()
    }

    fun getApiKey(): String = encryptedPrefs.getString("online_api_key", "") ?: ""

    fun hasApiKey(): Boolean = getApiKey().isNotBlank()

    fun clearApiKey() {
        encryptedPrefs.edit().remove("online_api_key").apply()
    }

    companion object {
        private val KEY_USE_ONLINE_AI = booleanPreferencesKey("use_online_ai")
        private val KEY_ONLINE_PROVIDER = stringPreferencesKey("online_provider")
        private val KEY_ONLINE_ENDPOINT = stringPreferencesKey("online_endpoint")
        private val KEY_ONLINE_MODEL = stringPreferencesKey("online_model")
        private val KEY_STT_ENGINE = stringPreferencesKey("stt_engine")
        private val KEY_TTS_ENGINE = stringPreferencesKey("tts_engine")
        private val KEY_TTS_RATE = floatPreferencesKey("tts_rate")
        private val KEY_TTS_PITCH = floatPreferencesKey("tts_pitch")
        private val KEY_TTS_VOLUME = floatPreferencesKey("tts_volume")
        private val KEY_WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        private val KEY_WAKE_WORD_PHRASE = stringPreferencesKey("wake_word_phrase")
        private val KEY_SCREEN_OFF_WAKE = booleanPreferencesKey("screen_off_wake")
        private val KEY_LOW_RAM = booleanPreferencesKey("low_ram")
        private val KEY_CONTEXT_TOKENS = intPreferencesKey("context_tokens")
        private val KEY_CPU_THREADS = intPreferencesKey("cpu_threads")
        private val KEY_AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        private val KEY_ACCENT_PRESET = stringPreferencesKey("accent_preset")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
    }
}
