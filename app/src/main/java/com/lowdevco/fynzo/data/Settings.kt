package com.lowdevco.fynzo.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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

private val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
private val ALERTS_OFF = stringSetPreferencesKey("alerts_off")
private val ALERTS_ACTIVE = stringSetPreferencesKey("alerts_active")
private val SYNC_ALERTED = booleanPreferencesKey("sync_alerted")

private val PIN_HASH = stringPreferencesKey("pin_hash")
private val PIN_FAILS = intPreferencesKey("pin_fails")
private val PIN_RETRY_AT = longPreferencesKey("pin_retry_at")
private val FINGERPRINT = booleanPreferencesKey("fingerprint")
private val WIDGET_AMOUNTS = booleanPreferencesKey("widget_amounts")

/** Kinds of notification the user can switch off. The names are saved: never rename one. */
enum class AlertType { BILLS, SAVINGS, BUDGETS, AUTO_ADD, SYNC }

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

    /** When the daily reminder comes, in minutes after midnight. */
    val reminderMinute: Flow<Int> = context.store.data.map { it[REMINDER_MINUTE] ?: (9 * 60) }
    val alertsOn: Flow<Set<AlertType>> = context.store.data.map { p ->
        AlertType.entries.filterTo(mutableSetOf()) { it.name !in p[ALERTS_OFF].orEmpty() }
    }

    suspend fun setReminderMinute(minute: Int) = context.store.edit { it[REMINDER_MINUTE] = minute }
    suspend fun setAlert(type: AlertType, on: Boolean) = context.store.edit {
        it[ALERTS_OFF] = it[ALERTS_OFF].orEmpty().let { off -> if (on) off - type.name else off + type.name }
    }

    /**
     * Remembers which alerts are true right now and returns the ones that weren't before, so each is sent
     * once. The very first call returns none: what was already true isn't news.
     */
    suspend fun newAlerts(active: Set<String>): Set<String> {
        var fresh = emptySet<String>()
        context.store.edit { p ->
            fresh = p[ALERTS_ACTIVE]?.let { active - it }.orEmpty()
            p[ALERTS_ACTIVE] = active
        }
        return fresh
    }

    /** True once per outage: the next successful sync, or signing in again, resets it. */
    suspend fun claimSyncAlert(): Boolean {
        var first = false
        context.store.edit { first = it[SYNC_ALERTED] != true; it[SYNC_ALERTED] = true }
        return first
    }

    /** App lock: off unless the user creates a PIN. */
    val pinOn: Flow<Boolean> = context.store.data.map { it[PIN_HASH] != null }
    val fingerprintOn: Flow<Boolean> = context.store.data.map { it[FINGERPRINT] ?: false }
    /** After several wrong PINs, the time (epoch ms) from which another may be tried. */
    val pinRetryAt: Flow<Long> = context.store.data.map { it[PIN_RETRY_AT] ?: 0 }
    /** With a PIN set, the home-screen widget hides amounts unless this is on. */
    val widgetAmounts: Flow<Boolean> = context.store.data.map { it[WIDGET_AMOUNTS] ?: false }

    suspend fun setPin(pin: String) {
        val hash = withContext(Dispatchers.Default) { hashPin(pin) }
        context.store.edit { it[PIN_HASH] = hash }
    }
    suspend fun removePin() = context.store.edit { for (k in listOf(PIN_HASH, PIN_FAILS, PIN_RETRY_AT, FINGERPRINT, WIDGET_AMOUNTS)) it.remove(k) }
    /** Counts wrong tries, also across restarts. shortcut: the wait uses the phone's clock, so changing the clock skips it. */
    suspend fun tryPin(pin: String): Boolean {
        val stored = context.store.data.first()[PIN_HASH] ?: return true
        val right = withContext(Dispatchers.Default) { pinMatches(pin, stored) }
        context.store.edit {
            val fails = if (right) 0 else (it[PIN_FAILS] ?: 0) + 1
            it[PIN_FAILS] = fails
            val wait = pinWaitMs(fails)
            if (wait > 0) it[PIN_RETRY_AT] = now() + wait else it.remove(PIN_RETRY_AT)
        }
        return right
    }
    suspend fun setFingerprint(on: Boolean) = context.store.edit { it[FINGERPRINT] = on }
    suspend fun setWidgetAmounts(on: Boolean) = context.store.edit { it[WIDGET_AMOUNTS] = on }

    suspend fun signedIn(email: String, googleName: String) = context.store.edit {
        // A pending restore push and the last-sync time belong to the account they were made with.
        if (!(it[EMAIL] ?: it[PREV_EMAIL]).equals(email, ignoreCase = true)) { it.remove(DISPLAY_NAME); it.remove(FORCE_PUSH); it.remove(LAST_SYNC) }
        it.remove(PREV_EMAIL)
        it[EMAIL] = email
        it[GOOGLE_NAME] = googleName
        it[SYNC_ON] = true
        it.remove(SYNC_STATUS)
        it.remove(SYNC_ALERTED)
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
        if (it[EMAIL] == email && it[SYNC_ON] == true) { it[LAST_SYNC] = time; it.remove(SYNC_STATUS); it.remove(SYNC_ALERTED); it[FORCE_PUSH] = false }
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
