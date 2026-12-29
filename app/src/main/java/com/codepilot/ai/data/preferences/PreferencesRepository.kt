package com.codepilot.ai.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "codepilot_settings")

data class UserSettings(
    /** violet | cyan | rose | emerald */
    val accent: String = "violet",
    val reducedMotion: Boolean = false,
    val autosave: Boolean = true,
    val confirmBeforeDelete: Boolean = true,
    val lastOpenedProjectId: String? = null,
    /** Ask before agent file writes (deletes always ask regardless). */
    val agentApprovalRequired: Boolean = true,
    /** Hard bound on tool-requesting provider turns per agent run. */
    val agentMaxSteps: Int = 16,
    /** Editor font size in sp (Phase 3), coerced 11..20. */
    val editorFontSize: Int = 14,
    /** cosmic (default dark) | light — editor surface theme (Phase 3). */
    val editorTheme: String = "cosmic",
    /** debounced (default, follows legacy [autosave] when unset) | off */
    val autosaveMode: String = "debounced",
    /** Commit identity for the Phase 3 Git tab. */
    val gitAuthorName: String = "",
    val gitAuthorEmail: String = "",
    /** Plugin ids the user disabled (Phase 3). */
    val disabledPlugins: Set<String> = emptySet(),
    /** Non-secret SSH defaults for the remote terminal (password is in Keystore). */
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUsername: String = "",
    val sshRemoteDir: String = "."
) {
    val autosaveEnabled: Boolean get() = autosaveMode != "off"
}

/**
 * DataStore-backed user settings. API keys are intentionally absent:
 * credentials belong in encrypted storage / the OS keystore (Phase 2),
 * never in plain preferences or source code.
 */
class PreferencesRepository(context: Context) {

    private val appContext = context.applicationContext

    private object Keys {
        val ACCENT = stringPreferencesKey("accent")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val AUTOSAVE = booleanPreferencesKey("autosave")
        val CONFIRM_BEFORE_DELETE = booleanPreferencesKey("confirm_before_delete")
        val LAST_OPENED_PROJECT = stringPreferencesKey("last_opened_project")
        val AGENT_APPROVAL = booleanPreferencesKey("agent_approval_required")
        val AGENT_MAX_STEPS = intPreferencesKey("agent_max_steps")
        val EDITOR_FONT_SIZE = intPreferencesKey("editor_font_size")
        val EDITOR_THEME = stringPreferencesKey("editor_theme")
        val AUTOSAVE_MODE = stringPreferencesKey("autosave_mode")
        val GIT_AUTHOR_NAME = stringPreferencesKey("git_author_name")
        val GIT_AUTHOR_EMAIL = stringPreferencesKey("git_author_email")
        val DISABLED_PLUGINS = stringSetPreferencesKey("disabled_plugins")
        val SSH_HOST = stringPreferencesKey("ssh_host")
        val SSH_PORT = intPreferencesKey("ssh_port")
        val SSH_USERNAME = stringPreferencesKey("ssh_username")
        val SSH_REMOTE_DIR = stringPreferencesKey("ssh_remote_dir")
    }

    val settings: Flow<UserSettings> = appContext.dataStore.data.map { prefs ->
        UserSettings(
            accent = prefs[Keys.ACCENT] ?: "violet",
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            autosave = prefs[Keys.AUTOSAVE] ?: true,
            confirmBeforeDelete = prefs[Keys.CONFIRM_BEFORE_DELETE] ?: true,
            lastOpenedProjectId = prefs[Keys.LAST_OPENED_PROJECT],
            agentApprovalRequired = prefs[Keys.AGENT_APPROVAL] ?: true,
            agentMaxSteps = (prefs[Keys.AGENT_MAX_STEPS] ?: 16).coerceIn(1, 64),
            editorFontSize = (prefs[Keys.EDITOR_FONT_SIZE] ?: 14).coerceIn(11, 20),
            editorTheme = prefs[Keys.EDITOR_THEME] ?: "cosmic",
            autosaveMode = prefs[Keys.AUTOSAVE_MODE]
                ?: if (prefs[Keys.AUTOSAVE] ?: true) "debounced" else "off",
            gitAuthorName = prefs[Keys.GIT_AUTHOR_NAME] ?: "",
            gitAuthorEmail = prefs[Keys.GIT_AUTHOR_EMAIL] ?: "",
            disabledPlugins = prefs[Keys.DISABLED_PLUGINS] ?: emptySet(),
            sshHost = prefs[Keys.SSH_HOST] ?: "",
            sshPort = (prefs[Keys.SSH_PORT] ?: 22).coerceIn(1, 65535),
            sshUsername = prefs[Keys.SSH_USERNAME] ?: "",
            sshRemoteDir = prefs[Keys.SSH_REMOTE_DIR] ?: "."
        )
    }

    suspend fun setAccent(value: String) = appContext.dataStore.edit { it[Keys.ACCENT] = value }
    suspend fun setReducedMotion(value: Boolean) = appContext.dataStore.edit { it[Keys.REDUCED_MOTION] = value }
    suspend fun setAutosave(value: Boolean) = appContext.dataStore.edit { it[Keys.AUTOSAVE] = value }
    suspend fun setConfirmBeforeDelete(value: Boolean) = appContext.dataStore.edit { it[Keys.CONFIRM_BEFORE_DELETE] = value }
    suspend fun setAgentApprovalRequired(value: Boolean) = appContext.dataStore.edit { it[Keys.AGENT_APPROVAL] = value }
    suspend fun setAgentMaxSteps(value: Int) =
        appContext.dataStore.edit { it[Keys.AGENT_MAX_STEPS] = value.coerceIn(1, 64) }

    suspend fun setEditorFontSize(value: Int) =
        appContext.dataStore.edit { it[Keys.EDITOR_FONT_SIZE] = value.coerceIn(11, 20) }
    suspend fun setEditorTheme(value: String) = appContext.dataStore.edit { it[Keys.EDITOR_THEME] = value }
    suspend fun setAutosaveMode(value: String) = appContext.dataStore.edit {
        it[Keys.AUTOSAVE_MODE] = value
        it[Keys.AUTOSAVE] = value != "off"
    }
    suspend fun setGitIdentity(name: String, email: String) = appContext.dataStore.edit {
        it[Keys.GIT_AUTHOR_NAME] = name
        it[Keys.GIT_AUTHOR_EMAIL] = email
    }
    suspend fun setPluginEnabled(id: String, enabled: Boolean) = appContext.dataStore.edit { prefs ->
        val current = (prefs[Keys.DISABLED_PLUGINS] ?: emptySet()).toMutableSet()
        if (enabled) current.remove(id) else current.add(id)
        prefs[Keys.DISABLED_PLUGINS] = current
    }
    suspend fun setSshConfig(host: String, port: Int, username: String, remoteDir: String) =
        appContext.dataStore.edit {
            it[Keys.SSH_HOST] = host
            it[Keys.SSH_PORT] = port.coerceIn(1, 65535)
            it[Keys.SSH_USERNAME] = username
            it[Keys.SSH_REMOTE_DIR] = remoteDir.ifBlank { "." }
        }

    suspend fun setLastOpenedProjectId(value: String?) = appContext.dataStore.edit {
        if (value == null) it.remove(Keys.LAST_OPENED_PROJECT) else it[Keys.LAST_OPENED_PROJECT] = value
    }
}
