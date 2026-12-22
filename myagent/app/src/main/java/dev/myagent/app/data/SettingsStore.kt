@file:Suppress("DEPRECATION")

package dev.myagent.app.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.myagent.app.providers.ProviderConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class GitHubAccount(val login: String? = null, val clientId: String = "") {
    val signedIn: Boolean get() = !login.isNullOrBlank()
}

/** Persists provider and GitHub settings. Secrets live in EncryptedSharedPreferences, everything else in plain prefs. */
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

    private val _github = MutableStateFlow(readGitHubAccount())
    val github: StateFlow<GitHubAccount> = _github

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

    private fun readGitHubAccount(): GitHubAccount {
        val login = prefs.getString("github_login", null)?.takeIf { it.isNotBlank() && githubToken() != null }
        return GitHubAccount(
            login = login,
            clientId = prefs.getString("github_client_id", "") ?: "",
        )
    }

    /** Token for GitHub API calls; stored only in encrypted storage. */
    fun githubToken(): String? {
        val token = try {
            secretPrefs.getString("github_token", null)
        } catch (_: Exception) {
            null
        }
        return token?.takeIf { it.isNotBlank() }
    }

    fun saveGitHubSession(token: String, login: String) {
        val t = token.trim()
        val l = login.trim()
        require(t.isNotEmpty() && l.isNotEmpty()) { "GitHub token and login are required" }
        secretPrefs.edit().putString("github_token", t).apply()
        prefs.edit().putString("github_login", l).apply()
        _github.update { it.copy(login = l) }
    }

    fun saveGitHubClientId(clientId: String) {
        val id = clientId.trim()
        prefs.edit().putString("github_client_id", id).apply()
        _github.update { it.copy(clientId = id) }
    }

    fun signOutGitHub() {
        try {
            secretPrefs.edit().remove("github_token").apply()
        } catch (_: Exception) {
            // Best effort: still clear the visible account below.
        }
        prefs.edit().remove("github_login").apply()
        _github.update { it.copy(login = null) }
    }

    /** Remembers the repo/branch last used for a project so the next push can prefill it. */
    fun saveGitHubTarget(project: String, repo: String, branch: String) {
        prefs.edit()
            .putString("gh_repo_$project", repo.trim())
            .putString("gh_branch_$project", branch.trim())
            .apply()
    }

    fun gitHubTarget(project: String): Pair<String, String>? {
        val repo = prefs.getString("gh_repo_$project", null)?.takeIf { it.isNotBlank() } ?: return null
        val branch = prefs.getString("gh_branch_$project", null)?.takeIf { it.isNotBlank() } ?: "main"
        return repo to branch
    }
}
