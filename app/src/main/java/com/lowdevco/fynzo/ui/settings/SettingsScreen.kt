package com.lowdevco.fynzo.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
    /** Result of the last backup or restore, shown under the buttons. */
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

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { app.settings.setTheme(mode) }

    fun export(uri: Uri) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val json = exportBackup(app.db)
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
            }
            "Backup saved."
        } catch (e: IOException) {
            "Couldn't save the backup: ${e.message}"
        }
    }

    fun restore(uri: Uri) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val json = app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                restoreBackup(app.db, json)
                // The restored data becomes the truth: the next sync replaces the Drive copy instead of merging it back.
                app.settings.setForcePush(true)
                SyncWorker.request(app)
            }
            "Backup restored."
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
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingRestore = uri
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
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

            HorizontalDivider()
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { FilterChip(theme == it, { vm.setTheme(it) }, label = { Text(it.label) }) }
            }

            HorizontalDivider()
            Text("Backup", style = MaterialTheme.typography.titleMedium)
            Text(
                "Save all your data to a file, for example in Google Drive or Downloads, and restore it on this or a new phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exportLauncher.launch("fynzo-backup-${LocalDate.now()}.json") }) { Text("Export backup") }
                OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                    Text("Restore")
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            HorizontalDivider()
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check GitHub for new versions once a day", Modifier.weight(1f))
                Switch(checked = checkUpdates, onCheckedChange = vm::setCheckUpdates)
            }
            OutlinedButton(onClick = vm::checkNow) { Text("Check now") }
            updateMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            HorizontalDivider()
            Text("Fynzo ${BuildConfig.VERSION_NAME} · by lowdevco", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore this backup?") },
            text = { Text("Everything currently in Fynzo will be replaced by the backup. This can't be undone, so export a backup first if you might need today's data.") },
            confirmButton = {
                TextButton(onClick = { vm.restore(uri); pendingRestore = null }) {
                    Text("Replace my data", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
}
