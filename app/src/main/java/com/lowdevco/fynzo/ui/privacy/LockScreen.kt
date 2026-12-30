package com.lowdevco.fynzo.ui.privacy

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.R
import com.lowdevco.fynzo.askFingerprint
import com.lowdevco.fynzo.data.MAX_WAIT_MS
import com.lowdevco.fynzo.fingerprintProblem
import com.lowdevco.fynzo.phoneHasScreenLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Seconds until another PIN may be tried; 0 when it may be tried now. */
@Composable
internal fun pinWaitSeconds(app: FynzoApp): Long {
    val until by app.settings.pinRetryAt.collectAsStateWithLifecycle(0L)
    return produceState(0L, until) {
        while (true) {
            // Capped, so a phone clock set back can't lock the user out for longer.
            value = ((until - System.currentTimeMillis()).coerceIn(0, MAX_WAIT_MS) + 999) / 1000
            if (value == 0L) break
            delay(500)
        }
    }.value
}

internal fun waitText(seconds: Long) = "Too many wrong tries. Try again in " + (if (seconds >= 60) "${(seconds + 59) / 60} min." else "$seconds s.")

@Composable
fun LockScreen() {
    val app = LocalContext.current.applicationContext as FynzoApp
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val fingerprintOn by app.settings.fingerprintOn.collectAsStateWithLifecycle(null)
    val usable = fingerprintOn == true && remember { fingerprintProblem(app) == null }
    val wait = pinWaitSeconds(app)
    var error by remember { mutableStateOf<String?>(null) }
    var forgot by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    fun unlock() { app.lock.locked.value = false }
    fun fingerprint() { activity?.let { askFingerprint(it, "Unlock Fynzo", onError = { m -> error = m }, onSuccess = ::unlock) } }

    // Offered once by itself; after closing it, the button asks again.
    LifecycleResumeEffect(usable) {
        if (usable && !asked) { asked = true; fingerprint() }
        onPauseOrDispose {}
    }
    val phoneLock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) app.scope.launch { app.settings.removePin() }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.fynzo_mark), null, Modifier.width(54.dp))
            Spacer(Modifier.height(20.dp))
            PinPad(
                title = "Enter your PIN",
                message = if (wait > 0) waitText(wait) else error,
                isError = true,
                enabled = wait == 0L,
                corner = if (usable) ({
                    IconButton(onClick = ::fingerprint, modifier = Modifier.size(70.dp)) {
                        Icon(painterResource(R.drawable.ic_fingerprint), "Use fingerprint", Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }) else null,
            ) { pin -> if (app.settings.tryPin(pin)) unlock() else error = "Wrong PIN. Try again." }
            TextButton(onClick = { forgot = true }) { Text("Forgot PIN?") }
        }
    }

    if (forgot) {
        val canReset = phoneHasScreenLock(app)
        AlertDialog(
            onDismissRequest = { forgot = false },
            title = { Text("Forgot your PIN?") },
            text = {
                Text(
                    if (canReset) "Confirm it's you with your phone's own screen lock. This turns the Fynzo PIN off, and you can set a new one in Privacy. Your records stay."
                    else "Your phone has no screen lock to confirm it's you. Set one in your phone's settings, then come back here.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    forgot = false
                    @Suppress("DEPRECATION") // the replacement needs Android 11
                    if (canReset) app.getSystemService(KeyguardManager::class.java)
                        .createConfirmDeviceCredentialIntent("Reset your Fynzo PIN", null)?.let(phoneLock::launch)
                }) { Text(if (canReset) "Continue" else "OK") }
            },
            dismissButton = if (canReset) ({ TextButton(onClick = { forgot = false }) { Text("Cancel") } }) else null,
        )
    }
}
