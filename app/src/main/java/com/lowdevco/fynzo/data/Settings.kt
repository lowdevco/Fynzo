package com.lowdevco.fynzo.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Currencies offered in Settings. All use 2 decimals, so amounts stored in minor units
 * keep their meaning when the user switches (no conversion happens).
 */
val SupportedCurrencies = listOf("INR", "USD", "EUR", "GBP", "AED", "SAR", "SGD", "AUD", "CAD")

private val Context.store by preferencesDataStore("settings")
private val CURRENCY = stringPreferencesKey("currency")
private val THEME = stringPreferencesKey("theme")
private val ROLLOVER = booleanPreferencesKey("rollover_budgets")
private val EMAIL = stringPreferencesKey("account_email")
private val GOOGLE_NAME = stringPreferencesKey("account_google_name")
private val DISPLAY_NAME = stringPreferencesKey("account_display_name")
private val SYNC_ON = booleanPreferencesKey("sync_on")
private val LAST_SYNC = longPreferencesKey("sync_last")
private val SYNC_STATUS = stringPreferencesKey("sync_status")
private val FORCE_PUSH = booleanPreferencesKey("sync_force_push")
private val PREV_EMAIL = stringPreferencesKey("account_previous_email")
private val CHECK_UPDATES = booleanPreferencesKey("check_updates")
private val UPDATE_TAG = stringPreferencesKey("update_tag")
private val UPDATE_URL = stringPreferencesKey("update_url")
private val UPDATE_CHECKED = longPreferencesKey("update_checked")
private val UPDATE_DISMISSED = stringPreferencesKey("update_dismissed")

/** The signed-in Google account as Fynzo shows it. [name] is editable; [googleName] is what Google says. */
data class Profile(val email: String, val googleName: String, val name: String)

/** A newer release found on GitHub. */
data class AvailableUpdate(val tag: String, val url: String)

class Settings(private val context: Context) {
    val currency: Flow<String> = context.store.data.map { it[CURRENCY] ?: "INR" }
    val theme: Flow<ThemeMode> = context.store.data.map { p ->
        ThemeMode.entries.find { it.name == p[THEME] } ?: ThemeMode.SYSTEM
    }

    /** Carry each budget's unused amount into the next month. */
    val rollover: Flow<Boolean> = context.store.data.map { it[ROLLOVER] ?: false }

    val profile: Flow<Profile?> = context.store.data.map { p ->
        p[EMAIL]?.let { Profile(it, p[GOOGLE_NAME].orEmpty(), p[DISPLAY_NAME] ?: p[GOOGLE_NAME].orEmpty()) }
    }
    val syncOn: Flow<Boolean> = context.store.data.map { it[SYNC_ON] ?: false }
    val lastSync: Flow<Long?> = context.store.data.map { it[LAST_SYNC] }
    /** The account this phone used before signing out, to warn before merging into another one. */
    val previousEmail: Flow<String?> = context.store.data.map { it[PREV_EMAIL] }
    /** Why the last sync didn't finish, in words for the user; null when it worked. */
    val syncStatus: Flow<String?> = context.store.data.map { it[SYNC_STATUS] }
    /** After a restore, the next sync replaces the Drive copy instead of merging old rows back in. */
    val forcePush: Flow<Boolean> = context.store.data.map { it[FORCE_PUSH] ?: false }
    val checkUpdates: Flow<Boolean> = context.store.data.map { it[CHECK_UPDATES] ?: true }
    val updateChecked: Flow<Long> = context.store.data.map { it[UPDATE_CHECKED] ?: 0 }
    /** Latest release seen, unless the user dismissed that one. */
    val availableUpdate: Flow<AvailableUpdate?> = context.store.data.map { p ->
        val tag = p[UPDATE_TAG] ?: return@map null
        if (p[UPDATE_DISMISSED] == tag) null else AvailableUpdate(tag, p[UPDATE_URL].orEmpty())
    }

    suspend fun signedIn(email: String, googleName: String) = context.store.edit {
        // A pending restore push and the last-sync time belong to the account they were made with.
        if (!(it[EMAIL] ?: it[PREV_EMAIL]).equals(email, ignoreCase = true)) { it.remove(DISPLAY_NAME); it.remove(FORCE_PUSH); it.remove(LAST_SYNC) }
        it.remove(PREV_EMAIL)
        it[EMAIL] = email
        it[GOOGLE_NAME] = googleName
        it[SYNC_ON] = true
        it.remove(SYNC_STATUS)
    }
    suspend fun signOut() = context.store.edit {
        // FORCE_PUSH survives: signing back into the same account must still push a restored backup.
        it[EMAIL]?.let { e -> it[PREV_EMAIL] = e }
        for (k in listOf(EMAIL, GOOGLE_NAME, DISPLAY_NAME, LAST_SYNC, SYNC_STATUS)) it.remove(k)
        it[SYNC_ON] = false
    }
    suspend fun setDisplayName(name: String) = context.store.edit { it[DISPLAY_NAME] = name }
    suspend fun stopSyncForDeletion() = context.store.edit {
        it[SYNC_ON] = false
        it.remove(FORCE_PUSH)
        it.remove(LAST_SYNC)
        it.remove(SYNC_STATUS)
    }
    suspend fun setSyncOn(on: Boolean) = context.store.edit { it[SYNC_ON] = on }
    /** Ignored if the user signed out, switched account or turned sync off while that sync ran. */
    suspend fun synced(time: Long, email: String) = context.store.edit {
        if (it[EMAIL] == email && it[SYNC_ON] == true) { it[LAST_SYNC] = time; it.remove(SYNC_STATUS); it[FORCE_PUSH] = false }
    }
    suspend fun setSyncStatus(text: String?, email: String? = null) = context.store.edit {
        if (email != null && (it[EMAIL] != email || it[SYNC_ON] != true)) return@edit
        if (text == null) it.remove(SYNC_STATUS) else it[SYNC_STATUS] = text
    }
    suspend fun setForcePush(on: Boolean) = context.store.edit { it[FORCE_PUSH] = on }
    suspend fun setCheckUpdates(on: Boolean) = context.store.edit { it[CHECK_UPDATES] = on }
    suspend fun updateFound(update: AvailableUpdate?, time: Long) = context.store.edit {
        it[UPDATE_CHECKED] = time
        if (update == null) { it.remove(UPDATE_TAG); it.remove(UPDATE_URL) } else { it[UPDATE_TAG] = update.tag; it[UPDATE_URL] = update.url }
    }
    suspend fun dismissUpdate(tag: String) = context.store.edit { it[UPDATE_DISMISSED] = tag }

    suspend fun setRollover(on: Boolean) = context.store.edit { it[ROLLOVER] = on }
    suspend fun setCurrency(code: String) = context.store.edit { it[CURRENCY] = code }
    suspend fun setTheme(mode: ThemeMode) = context.store.edit { it[THEME] = mode.name }
}
