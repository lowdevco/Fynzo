package com.lowdevco.fynzo.ui.privacy

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.askFingerprint
import com.lowdevco.fynzo.fingerprintProblem
import com.lowdevco.fynzo.phoneHasScreenLock
import com.lowdevco.fynzo.ui.InsetDivider
import com.lowdevco.fynzo.ui.InsetGroup
import com.lowdevco.fynzo.ui.PageColumn
import com.lowdevco.fynzo.ui.PageHeader
import com.lowdevco.fynzo.ui.SwitchRow
import com.lowdevco.fynzo.ui.profile.LegalLinks
import com.lowdevco.fynzo.ui.profile.LinkRow
import kotlinx.coroutines.launch

/** What the PIN pad on this page is for. */
private enum class PinTask { CREATE, CHANGE, REMOVE }

/** Optional app lock, and what Fynzo does with the user's data. */
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as FynzoApp
    val activity = LocalActivity.current
    val pinOn by app.settings.pinOn.collectAsStateWithLifecycle(false)
    val fingerprintOn by app.settings.fingerprintOn.collectAsStateWithLifecycle(false)
    val widgetAmounts by app.settings.widgetAmounts.collectAsStateWithLifecycle(false)
    var task by remember { mutableStateOf<PinTask?>(null) }
    var fingerprintError by remember { mutableStateOf<String?>(null) }
    // Rechecked on return: the user may have just added a fingerprint in the phone's settings.
    var problem by remember { mutableStateOf(fingerprintProblem(app)) }
    LifecycleResumeEffect(Unit) {
        problem = fingerprintProblem(app)
        onPauseOrDispose {}
    }
    fun save(block: suspend () -> Unit) { app.scope.launch { block() } }

    Scaffold(topBar = { PageHeader("Privacy", onBack) }) { padding ->
        PageColumn(padding) {
            InsetGroup("App lock") {
                SwitchRow("PIN lock", if (pinOn) "Fynzo asks for your PIN when it opens, or after a minute away" else "Optional. Ask for a 4-digit PIN to open Fynzo", pinOn) {
                    task = if (it) PinTask.CREATE else PinTask.REMOVE
                }
                InsetDivider()
                SwitchRow(
                    "Fingerprint unlock",
                    problem ?: fingerprintError ?: if (pinOn) "Open Fynzo without typing your PIN" else "Create a PIN first. It's the backup if your finger isn't read",
                    fingerprintOn && pinOn, enabled = pinOn && (problem == null || fingerprintOn),
                ) { on ->
                    fingerprintError = null
                    if (!on) save { app.settings.setFingerprint(false) }
                    else if (activity != null) askFingerprint(activity, "Turn on fingerprint unlock", onError = { fingerprintError = it }) {
                        save { app.settings.setFingerprint(true) }
                    }
                }
                if (pinOn) {
                    InsetDivider()
                    SwitchRow("Show amounts in the widget", "The home-screen widget shows •••• while this is off", widgetAmounts) { save { app.settings.setWidgetAmounts(it) } }
                    InsetDivider()
                    LinkRow("lock", "Change PIN") { task = PinTask.CHANGE }
                }
            }
            Text(
                "Your PIN stays on this phone and is never synced. Fingerprints are checked by Android; Fynzo never sees them.",
                Modifier.padding(horizontal = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InsetGroup("Your data") { LegalLinks() }
        }
    }
    task?.let { t -> PinDialog(app, t) { task = null } }
}

/** Full-screen: checks the current PIN when there is one, then asks for a new one twice. */
@Composable
private fun PinDialog(app: FynzoApp, task: PinTask, onDone: () -> Unit) {
    var verified by remember { mutableStateOf(task == PinTask.CREATE) }
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val wait = pinWaitSeconds(app)
    val blocked = !verified && wait > 0
    Dialog(onDone, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A dialog has its own window, so its status bar icons must be matched to the theme too.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect {
            if (window != null) WindowCompat.getInsetsController(window, window.decorView).run {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                PinPad(
                    title = when { !verified -> "Enter your current PIN"; first == null -> "Create a PIN"; else -> "Enter it again" },
                    message = when {
                        blocked -> waitText(wait)
                        error != null -> error
                        verified && first == null -> if (phoneHasScreenLock(app)) "If you forget it, your phone's own screen lock can reset it."
                            else "Pick digits you'll remember. If you forget them, you'll need a screen lock on this phone to reset the PIN."
                        else -> null
                    },
                    isError = blocked || error != null,
                    enabled = !blocked,
                ) { pin ->
                    error = null
                    when {
                        !verified -> when {
                            !app.settings.tryPin(pin) -> error = "Wrong PIN. Try again."
                            task == PinTask.REMOVE -> { app.settings.removePin(); onDone() }
                            else -> verified = true
                        }
                        first == null -> first = pin
                        first == pin -> { app.settings.setPin(pin); onDone() }
                        else -> { first = null; error = "The two PINs didn't match. Start again." }
                    }
                }
                TextButton(onClick = onDone) { Text("Cancel") }
            }
        }
    }
}
