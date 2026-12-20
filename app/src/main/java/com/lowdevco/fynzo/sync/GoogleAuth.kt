package com.lowdevco.fynzo.sync

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks

/**
 * Google access for Fynzo: the profile (name, email, photo) and the hidden app-data folder in the
 * user's own Drive. No server and no client secret: Google recognises the app by package name and
 * signing key (the Android OAuth client in the Cloud console).
 */
object GoogleAuth {
    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(
            listOf(
                Scope("https://www.googleapis.com/auth/drive.appdata"),
                Scope("https://www.googleapis.com/auth/userinfo.email"),
                Scope("https://www.googleapis.com/auth/userinfo.profile"),
            )
        )
        .build()

    /** Starts sign-in; the result may need the user to pick an account and agree (hasResolution). */
    fun authorize(context: Context): Task<AuthorizationResult> = Identity.getAuthorizationClient(context).authorize(request)

    /** An access token without showing any UI, or null if the user must sign in again. Call off the main thread. */
    fun tokenSilently(context: Context): String? {
        val result = try {
            Tasks.await(authorize(context), 30, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw java.io.IOException("Google sign-in timed out") // retried like a network error
        }
        return if (result.hasResolution()) null else result.accessToken
    }
}
