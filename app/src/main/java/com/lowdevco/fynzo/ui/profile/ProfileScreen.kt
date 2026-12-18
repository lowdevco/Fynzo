package com.lowdevco.fynzo.ui.profile

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.gms.auth.api.identity.Identity
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.sync.Drive
import com.lowdevco.fynzo.sync.GoogleAuth
import com.lowdevco.fynzo.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.text.DateFormat
import java.util.Date

/** The Google profile photo, saved on the phone so it shows offline. */
fun profilePhoto(app: FynzoApp) = File(app.filesDir, "profile.jpg")

class ProfileViewModel(private val app: FynzoApp) : ViewModel() {
    private val s = app.settings
    val profile = s.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val syncOn = s.syncOn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val lastSync = s.lastSync.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val status = s.syncStatus.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Messages from sign-in or deleting Drive data. */
    val message = MutableStateFlow<String?>(null)
    val photoVersion = MutableStateFlow(0)

    /** After Google says yes: read the profile, save the photo, start syncing. */
    fun onSignedIn(token: String) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val (name, email, photo) = Drive(token).profile()
                photo?.let { url -> runCatching { profilePhoto(app).writeBytes(URL(url).readBytes()) } }
                s.signedIn(email, name)
            }
            photoVersion.value++
            null
        } catch (e: Exception) {
            "Couldn't read your Google profile: ${e.message}"
        }
    }

    fun signInFailed(why: String?) {
        message.value = "Sign-in didn't finish" + (why?.let { ": $it" } ?: ".")
    }

    fun setName(name: String) = viewModelScope.launch { s.setDisplayName(name) }
    fun setSyncOn(on: Boolean) = viewModelScope.launch { s.setSyncOn(on) }
    fun syncNow() = SyncWorker.request(app)

    /** Stops syncing and forgets the account on this phone. Data stays on the phone and in Drive. */
    fun signOut() = viewModelScope.launch {
        s.signOut()
        profilePhoto(app).delete()
        photoVersion.value++
    }

    /** Removes Fynzo's file from the user's Drive (their phone keeps its data) and turns sync off. */
    fun deleteDriveData() = viewModelScope.launch {
        message.value = withContext(Dispatchers.IO) {
            try {
                val token = GoogleAuth.tokenSilently(app) ?: return@withContext "Sign in again first."
                val drive = Drive(token)
                drive.findFile()?.let { drive.delete(it) }
                s.setSyncOn(false)
                "Fynzo's data was deleted from your Google Drive. Sync is off."
            } catch (e: Exception) {
                "Couldn't delete it: ${e.message}"
            }
        }
    }

    companion object {
        val Factory = viewModelFactory { initializer { ProfileViewModel(this[APPLICATION_KEY] as FynzoApp) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(onBack: () -> Unit, vm: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory)) {
    val profile by vm.profile.collectAsStateWithLifecycle()
    val syncOn by vm.syncOn.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val photoVersion by vm.photoVersion.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as FynzoApp
    var confirmDelete by remember { mutableStateOf(false) }

    // Google shows its own account picker and consent screen when needed.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data) }
            .onSuccess { r -> r.accessToken?.let(vm::onSignedIn) ?: vm.signInFailed(null) }
            .onFailure { vm.signInFailed(it.message) }
    }
    fun signIn() {
        GoogleAuth.authorize(context)
            .addOnSuccessListener { r ->
                val pending = r.pendingIntent
                if (r.hasResolution() && pending != null) consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                else r.accessToken?.let(vm::onSignedIn) ?: vm.signInFailed(null)
            }
            .addOnFailureListener { vm.signInFailed(it.message) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile & sync") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val p = profile
            if (p == null) {
                Text("Fynzo works fully offline without an account.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Sign in with Google to back up and sync between phones. Your data goes only to a hidden Fynzo folder in your own Google Drive: " +
                        "no Fynzo server, nobody else can see it, and Fynzo can't see the rest of your Drive. Syncing happens whenever you're online.",
                )
                Button(onClick = ::signIn) { Text("Sign in with Google") }
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val photo = remember(photoVersion) { profilePhoto(app).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } }
                        if (photo != null) {
                            Image(photo.asImageBitmap(), contentDescription = "Profile photo", Modifier.size(56.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        } else {
                            Icon(Icons.Filled.AccountCircle, contentDescription = null, Modifier.size(56.dp))
                        }
                        Column {
                            Text(p.name, style = MaterialTheme.typography.titleLarge)
                            Text(p.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                var name by remember(p.name) { mutableStateOf(p.name) }
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Your name in Fynzo") },
                    supportingText = { Text("Only changes it here, not in your Google account.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LaunchedEffect(name) { if (name.isNotBlank() && name != p.name) vm.setName(name.trim()) }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sync with Google Drive", style = MaterialTheme.typography.titleMedium)
                        Text("Automatic whenever you're online. Offline, everything still works.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = syncOn, onCheckedChange = vm::setSyncOn)
                }
                Text(
                    status ?: lastSync?.let { "Last synced ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))}" }
                        ?: if (syncOn) "Waiting for the first sync…" else "Sync is off.",
                    color = if (status != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (status?.contains("Sign in again") == true) Button(onClick = ::signIn) { Text("Sign in again") }
                OutlinedButton(onClick = vm::syncNow, enabled = syncOn) { Text("Sync now") }

                HorizontalDivider()
                TextButton(onClick = vm::signOut) { Text("Sign out (keeps data on this phone)") }
                TextButton(onClick = { confirmDelete = true }) { Text("Delete my Fynzo data from Google Drive", color = MaterialTheme.colorScheme.error) }
                Text(
                    "You can also remove Fynzo's access any time at myaccount.google.com/connections.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            message?.let { Text(it) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Fynzo's data from Drive?") },
            text = { Text("The synced copy in your Google Drive is deleted and sync turns off. Data on this phone stays. Other phones keep their own copies.") },
            confirmButton = { TextButton(onClick = { vm.deleteDriveData(); confirmDelete = false }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
