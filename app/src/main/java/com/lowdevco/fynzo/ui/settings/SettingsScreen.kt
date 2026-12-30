package com.lowdevco.fynzo.ui.settings

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import com.lowdevco.fynzo.ui.TypedConfirmation
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.lowdevco.fynzo.ui.Segments
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lowdevco.fynzo.sync.Drive
import com.lowdevco.fynzo.sync.GoogleAuth
import com.lowdevco.fynzo.ui.profile.profilePhoto
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.Panel
import com.lowdevco.fynzo.ui.PageColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lowdevco.fynzo.BuildConfig
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.BackupException
import com.lowdevco.fynzo.data.SupportedCurrencies
import com.lowdevco.fynzo.data.ThemeMode
import com.lowdevco.fynzo.data.exportBackup
import com.lowdevco.fynzo.data.restoreBackup
import com.lowdevco.fynzo.sync.SyncWorker
import com.lowdevco.fynzo.work.ReminderWorker
import androidx.work.ExistingPeriodicWorkPolicy
import com.lowdevco.fynzo.data.AlertType
import com.lowdevco.fynzo.update.checkForUpdate
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import com.lowdevco.fynzo.ui.DropdownField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.util.Currency

class SettingsViewModel(private val app: FynzoApp) : ViewModel() {
    val currency = app.settings.currency.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "INR")
    val theme = app.settings.theme.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)
    val profile = app.settings.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = app.dataActionRunning
    val result = MutableStateFlow<String?>(null)
    val message = MutableStateFlow<String?>(null)

    fun setCurrency(code: String) = viewModelScope.launch {
        app.settings.setCurrency(code)
        app.db.currency().relabelAccounts(code)
    }

    val checkUpdates = app.settings.checkUpdates.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val updateMessage = MutableStateFlow<String?>(null)
    fun setCheckUpdates(on: Boolean) = viewModelScope.launch { app.settings.setCheckUpdates(on) }
    fun checkNow() = viewModelScope.launch {
        updateMessage.value = "Checking…"
        updateMessage.value = withContext(Dispatchers.IO) { checkForUpdate(app, force = true) }
    }

    val alertsOn = app.settings.alertsOn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertType.entries.toSet())
    val reminderMinute = app.settings.reminderMinute.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 9 * 60)
    fun setAlert(type: AlertType, on: Boolean) = viewModelScope.launch { app.settings.setAlert(type, on) }
    fun setReminderMinute(minute: Int) = viewModelScope.launch {
        app.settings.setReminderMinute(minute)
        ReminderWorker.schedule(app, ExistingPeriodicWorkPolicy.UPDATE)
    }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { app.settings.setTheme(mode) }

    fun export(uri: Uri) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val json = exportBackup(app.db)
                (app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("File unavailable"))
                    .use { it.write(json.toByteArray()) }
            }
            "Backup saved."
        } catch (e: IOException) {
            "Couldn't save the backup: ${e.message}"
        } catch (e: SecurityException) {
            "Couldn't save the backup: no permission for that file."
        }
    }

    private fun runAction(action: suspend () -> String) {
        if (!busy.compareAndSet(false, true)) return
        result.value = null
        app.scope.launch {
            try {
                result.value = action()
            } catch (_: Exception) {
                result.value = "Operation interrupted. Check your records and sync settings before retrying."
            } finally {
                busy.value = false
            }
        }
    }

    fun deleteData(email: String, removeAccount: Boolean) = runAction {
        SyncWorker.syncLock.withLock {
            val token = GoogleAuth.tokenSilently(app)
            if (token == null || app.settings.profile.first()?.email != email) {
                return@withLock "Sign in again with the selected account first."
            }
            val drive = Drive(token)
            if (!drive.profile().second.equals(email, ignoreCase = true)) {
                return@withLock "Google account changed. Sign in again."
            }
            val files = drive.findFiles()
            app.settings.stopSyncForDeletion()
            for (file in files) drive.delete(file)
            if (removeAccount) {
                app.clearLocalRecords()
                val photo = profilePhoto(app)
                if (photo.exists() && !photo.delete()) error("Could not remove the profile photo.")
                app.settings.signOut()
                "Fynzo profile, local records and synced Drive data deleted."
            } else {
                "Synced Drive data deleted. Local records kept. Sync is off."
            }
        }
    }

    fun deleteLocalData() = runAction {
        SyncWorker.syncLock.withLock {
            app.settings.stopSyncForDeletion()
            app.clearLocalRecords()
        }
        "Local financial data deleted. Sync is off."
    }

    private class BackupExceptionAfterRestore : Exception()

    fun restore(uri: Uri) = runAction {
        try {
            withContext(Dispatchers.IO) {
                val json = app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                    ?: throw IOException("File unavailable")
                SyncWorker.syncLock.withLock {
                    val enabled = app.settings.syncOn.first()
                    val signedIn = app.settings.profile.first() != null
                    restoreBackup(app.db, json)
                    try {
                        // Even with sync paused, the restored data must replace Drive once sync resumes,
                        // or the merge would let newer Drive rows override the restore.
                        app.settings.setForcePush(signedIn)
                        if (enabled) SyncWorker.request(app)
                    } catch (_: IOException) {
                        throw BackupExceptionAfterRestore()
                    }
                }
            }
            "Backup restored."
        } catch (_: BackupExceptionAfterRestore) {
            "Restored locally. Could not update sync settings."
        } catch (_: SecurityException) {
            "Cannot read this file. Select it again."
        } catch (e: BackupException) {
            "Nothing was changed. ${e.message}"
        } catch (e: IOException) {
            "Nothing was changed. Couldn't read the file: ${e.message}"
        }
    }

    companion object {
        val Factory = viewModelFactory { initializer { SettingsViewModel(this[APPLICATION_KEY] as FynzoApp) } }
    }
}

private val ThemeMode.label get() = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)) {
    val currency by vm.currency.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val checkUpdates by vm.checkUpdates.collectAsStateWithLifecycle()
    val updateMessage by vm.updateMessage.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri)
    }
    Scaffold(
        topBar = { PageHeader("Settings", onBack) },
    ) { padding ->
        PageColumn(padding) {
            Panel {
                Text("Currency", style = MaterialTheme.typography.titleMedium)
                DropdownField(
                    label = "Currency",
                    options = SupportedCurrencies,
                    selected = currency,
                    optionLabel = { "$it · ${Currency.getInstance(it).displayName}" },
                    onSelect = vm::setCurrency,
                )
                Text(
                    "Changes the symbol shown everywhere. Amounts are not converted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Panel {
                Text("Theme", style = MaterialTheme.typography.titleMedium)
                Segments(ThemeMode.entries.map { it.label }, theme.ordinal) { vm.setTheme(ThemeMode.entries[it]) }
            }
            NotificationSettings(vm)
            Panel {
                Text("Backup", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Save a copy of your records to a file. To restore a backup, open Danger Zone below.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    enabled = !busy,
                    onClick = { exportLauncher.launch("fynzo-backup-${LocalDate.now()}.json") },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                ) {
                    Text("Export backup")
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            Panel {
                Text("Updates", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Check GitHub for new versions once a day", Modifier.weight(1f))
                    Switch(checked = checkUpdates, onCheckedChange = vm::setCheckUpdates)
                }
                OutlinedButton(onClick = vm::checkNow, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) { Text("Check now") }
                updateMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            DangerZone(vm, busy)
            Text("Fynzo ${BuildConfig.VERSION_NAME} · by lowdevco", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private enum class Deletion { DRIVE, ACCOUNT }

@Composable
private fun DangerZone(vm: SettingsViewModel, busy: Boolean) {
    val profile by vm.profile.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    var pending by remember(profile?.email) { mutableStateOf<Deletion?>(null) }
    var confirmLocalDelete by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingRestore = uri
    }

    val error = MaterialTheme.colorScheme.error
    Surface(
        Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, error.copy(alpha = 0.45f)),
    ) {
        Column {
        Row(
            Modifier.fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide actions" else "Show actions") {
                    expanded = !expanded
                }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = error)
            Column(Modifier.weight(1f)) {
                Text("Danger Zone", style = MaterialTheme.typography.titleMedium, color = error)
                Text("Restore or delete data", style = MaterialTheme.typography.bodySmall)
            }
            Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
        }
        if (expanded) {
            HorizontalDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("These actions can permanently replace or delete your records. Export a backup first. Each action requires a typed code.",
                    style = MaterialTheme.typography.bodyMedium)
                DangerButton("Restore a backup", !busy) {
                    restoreLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }
                DangerButton("Delete all local financial data", !busy) { confirmLocalDelete = true }
                HorizontalDivider()
                Text(profile?.email ?: "Sign in from Profile to manage Drive data and your Fynzo account.",
                    style = MaterialTheme.typography.bodySmall)
                DangerButton("Delete all Fynzo data from Google Drive", !busy && profile != null) { pending = Deletion.DRIVE }
                DangerButton("Delete my Fynzo account", !busy && profile != null) { pending = Deletion.ACCOUNT }
                if (busy) Text("Working…") else result?.let { Text(it) }
            }
        }
        }
    }

    if (confirmLocalDelete) {
        TypedConfirmation(
            title = "Delete all local financial data?",
            description = "All financial records on this phone will be erased and categories reset. Sync turns off. Your profile, Drive data and exported backups stay intact. Turning sync back on can bring records back.",
            action = "Delete local data",
            onDismiss = { confirmLocalDelete = false },
            onConfirm = { vm.deleteLocalData() },
        )
    }
    pendingRestore?.let { uri ->
        androidx.compose.runtime.key(uri) {
            TypedConfirmation(
                title = "Restore this backup?",
                description = "This replaces all financial records on this phone. If you are signed in, the next sync (now, or when you turn sync back on) also replaces your Drive copy. Export a backup first if you need your current records.",
                action = "Restore backup",
                onDismiss = { pendingRestore = null },
                onConfirm = { vm.restore(uri) },
            )
        }
    }
    val email = profile?.email
    if (email != null && pending != null) {
        val account = pending == Deletion.ACCOUNT
        TypedConfirmation(
            title = if (account) "Delete my Fynzo account?" else "Delete Fynzo data from Drive?",
            description = (if (account)
                "This removes your Fynzo profile, all financial records on this phone and synced Fynzo data in Drive for $email. Your Google account stays active."
            else
                "This removes all synced Fynzo data in Drive for $email. Your profile and local records stay on this phone.") +
                " Sync turns off here. Exported backups and other devices keep their copies. Other devices can sync data back.",
            action = if (account) "Delete account" else "Delete Drive data",
            onDismiss = { pending = null },
            onConfirm = { vm.deleteData(email, account) },
        )
    }
}

@Composable
private fun DangerButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(label) }
}
