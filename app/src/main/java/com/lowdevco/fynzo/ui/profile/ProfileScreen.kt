package com.lowdevco.fynzo.ui.profile

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.ProfileAvatar
import com.lowdevco.fynzo.ui.Panel
import kotlinx.coroutines.flow.first
import com.lowdevco.fynzo.ui.PageColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    /** Messages from sign-in. */
    val message = MutableStateFlow<String?>(null)

    /** After Google says yes: read the profile, save the photo, start syncing. */
    fun onSignedIn(token: String) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                val (name, email, photo) = Drive(token).profile()
                val file = profilePhoto(app)
                // A missing photo must never expose the previously signed-in person's picture.
                if (s.profile.first()?.email != email && file.exists()) check(file.delete())
                photo?.let { url ->
                    try {
                        val bytes = URL(url).openConnection().apply {
                            connectTimeout = 6000
                            readTimeout = 6000
                        }.getInputStream().use { it.readBytes() }
                        if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) != null) file.writeBytes(bytes)
                    } catch (_: java.io.IOException) {
                        // Sign-in still works offline with a cached picture or initial.
                    }
                }
                s.signedIn(email, name)
            }
            app.photoRevision.value++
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
        app.photoRevision.value++
    }

    val deleting = app.dataActionRunning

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
    val context = LocalContext.current
    val deleting by vm.deleting.collectAsStateWithLifecycle()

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
        topBar = { PageHeader("Profile & sync", onBack, showProfile = false) },
    ) { padding ->
        PageColumn(padding) {
            val p = profile
            if (p == null) {
                Panel {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ProfileAvatar(60.dp)
                        Text("Keep your records in sync", style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(
                            "Use Fynzo offline or sign in to sync across devices. Fynzo only accesses its own folder in Google Drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Button(
                            onClick = ::signIn,
                            enabled = !deleting,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                        ) { Text("Sign in with Google") }
                    }
                }
            } else {
                Panel {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProfileAvatar(64.dp)
                        Spacer(Modifier.height(2.dp))
                        Text(p.name, style = MaterialTheme.typography.titleLarge)
                        Text(p.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                var name by remember(p.name) { mutableStateOf(p.name) }
                OutlinedTextField(
                    name, { name = it }, enabled = !deleting,
                    label = { Text("Your name in Fynzo") },
                    supportingText = { Text("Only changes it here, not in your Google account.") },
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LaunchedEffect(name) { if (name.isNotBlank() && name != p.name) vm.setName(name.trim()) }

                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Sync with Google Drive", style = MaterialTheme.typography.titleMedium)
                            Text("Automatic whenever you're online. Offline, everything still works.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(enabled = !deleting, checked = syncOn, onCheckedChange = vm::setSyncOn)
                    }
                    Text(
                        status ?: lastSync?.let { "Last synced ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))}" }
                            ?: if (syncOn) "Waiting for the first sync…" else "Sync is off.",
                        color = if (status != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status?.contains("Sign in again") == true) Button(onClick = ::signIn) { Text("Sign in again") }
                    OutlinedButton(onClick = vm::syncNow, enabled = syncOn && !deleting) { Text("Sync now") }
                }
                TextButton(enabled = !deleting, onClick = vm::signOut) { Text("Sign out (keeps data on this phone)") }
                Text(
                    "You can also remove Fynzo's access any time at myaccount.google.com/connections.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            message?.let { Text(it) }
        }
    }
}
