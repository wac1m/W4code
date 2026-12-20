@file:Suppress("DEPRECATION")

package dev.myagent.app.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.myagent.app.providers.ProviderConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Persists provider settings. The API key lives in EncryptedSharedPreferences, everything else in plain prefs. */
class SettingsStore(context: Context) {
    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val secretPrefs by lazy {
        val key = MasterKey.Builder(appCtx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            appCtx,
            "secrets",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<ProviderConfig> = _config

    private fun readConfig(): ProviderConfig {
        val key = try {
            secretPrefs.getString("api_key", null)
        } catch (_: Exception) {
            null
        }
        val defaults = ProviderConfig()
        return ProviderConfig(
            name = prefs.getString("provider_name", defaults.name) ?: defaults.name,
            baseUrl = prefs.getString("base_url", defaults.baseUrl) ?: defaults.baseUrl,
            apiKey = key ?: "",
            model = prefs.getString("model", defaults.model) ?: defaults.model,
            contextLimit = prefs.getInt("context_limit", 0),
        )
    }

    fun saveConfig(config: ProviderConfig) {
        val c = config.copy(
            name = config.name.trim(),
            baseUrl = config.baseUrl.trim(),
            model = config.model.trim(),
            apiKey = config.apiKey.trim(),
            contextLimit = config.contextLimit.coerceAtLeast(0),
        )
        prefs.edit()
            .putString("provider_name", c.name)
            .putString("base_url", c.baseUrl)
            .putString("model", c.model)
            .putInt("context_limit", c.contextLimit)
            .apply()
        secretPrefs.edit().putString("api_key", c.apiKey).apply()
        _config.value = c
    }
}
