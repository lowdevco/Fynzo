package com.lowdevco.fynzo

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/** Whether Fynzo is waiting for the PIN. Only ever locks if the user set one (Privacy). Lives as long as the process. */
class AppLock {
    /** Null until the settings are read: nothing may be shown yet. */
    val locked = MutableStateFlow<Boolean?>(null)
    private var pinOn = false
    private var leftAt: Long? = null

    fun pinChanged(on: Boolean) {
        pinOn = on
        if (locked.value == null) locked.value = on // first read after a cold start
        if (!on) locked.value = false
    }
    /** Closed (e.g. swiped away) and started again: always asks, however short the gap. */
    fun opened() { if (pinOn) locked.value = true }
    fun left() { leftAt = SystemClock.elapsedRealtime() }
    /** A short trip out (Google sign-in, a file picker, checking a message) doesn't lock. */
    fun returned() {
        if (pinOn && leftAt?.let { SystemClock.elapsedRealtime() - it >= 60_000 } == true) locked.value = true
    }
}

/** Why fingerprint unlock can't be used on this phone, in words for the user; null when it can. */
fun fingerprintProblem(context: Context): String? {
    if (Build.VERSION.SDK_INT < 28 || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) return "Not available on this phone."
    if (Build.VERSION.SDK_INT < 29) return null // no way to ask: the prompt itself reports a missing fingerprint
    val manager = context.getSystemService(BiometricManager::class.java)
    @Suppress("DEPRECATION")
    val status = if (Build.VERSION.SDK_INT >= 30) manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) else manager.canAuthenticate()
    return if (status == BiometricManager.BIOMETRIC_SUCCESS) null else "Add a fingerprint in your phone's settings first."
}

/** Shows Android's own fingerprint prompt. [onError] gets nothing when the user just closed it. Cancel with the returned signal. */
fun askFingerprint(activity: Activity, title: String, onError: (String?) -> Unit = {}, onSuccess: () -> Unit): CancellationSignal {
    val cancel = CancellationSignal()
    if (Build.VERSION.SDK_INT < 28) return cancel
    BiometricPrompt.Builder(activity)
        .setTitle(title)
        .setNegativeButton("Use PIN", activity.mainExecutor) { _, _ -> onError(null) }
        .apply { if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG) }
        .build()
        .authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(code: Int, message: CharSequence) = onError(
                message.toString().takeUnless { code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED },
            )
        })
    return cancel
}

/** True if the phone itself has a PIN, pattern or password, which is what "Forgot PIN" checks. */
fun phoneHasScreenLock(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
