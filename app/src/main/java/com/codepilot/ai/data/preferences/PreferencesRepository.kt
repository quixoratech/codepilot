package com.codepilot.ai.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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
    val agentMaxSteps: Int = 16
)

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
    }

    val settings: Flow<UserSettings> = appContext.dataStore.data.map { prefs ->
        UserSettings(
            accent = prefs[Keys.ACCENT] ?: "violet",
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            autosave = prefs[Keys.AUTOSAVE] ?: true,
            confirmBeforeDelete = prefs[Keys.CONFIRM_BEFORE_DELETE] ?: true,
            lastOpenedProjectId = prefs[Keys.LAST_OPENED_PROJECT],
            agentApprovalRequired = prefs[Keys.AGENT_APPROVAL] ?: true,
            agentMaxSteps = (prefs[Keys.AGENT_MAX_STEPS] ?: 16).coerceIn(1, 64)
        )
    }

    suspend fun setAccent(value: String) = appContext.dataStore.edit { it[Keys.ACCENT] = value }
    suspend fun setReducedMotion(value: Boolean) = appContext.dataStore.edit { it[Keys.REDUCED_MOTION] = value }
    suspend fun setAutosave(value: Boolean) = appContext.dataStore.edit { it[Keys.AUTOSAVE] = value }
    suspend fun setConfirmBeforeDelete(value: Boolean) = appContext.dataStore.edit { it[Keys.CONFIRM_BEFORE_DELETE] = value }
    suspend fun setAgentApprovalRequired(value: Boolean) = appContext.dataStore.edit { it[Keys.AGENT_APPROVAL] = value }
    suspend fun setAgentMaxSteps(value: Int) =
        appContext.dataStore.edit { it[Keys.AGENT_MAX_STEPS] = value.coerceIn(1, 64) }

    suspend fun setLastOpenedProjectId(value: String?) = appContext.dataStore.edit {
        if (value == null) it.remove(Keys.LAST_OPENED_PROJECT) else it[Keys.LAST_OPENED_PROJECT] = value
    }
}
