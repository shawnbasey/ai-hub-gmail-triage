package com.local.gmailtriage.gmail

import android.app.Activity
import android.content.Intent
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

/**
 * Android OAuth flow via Google Play Services AuthorizationClient.
 *
 * Security model:
 * - No client secret and no google-services.json required.
 * - Authenticated by Android package name (com.local.gmailtriage) + APK signing SHA-1.
 * - Requests only the narrow gmail.modify scope.
 * - Stores the short-lived access token strictly in RAM via GmailAuthSession.
 */
class GmailPlayAuthManager(private val activity: Activity) {

    companion object {
        const val GMAIL_MODIFY_SCOPE = "https://www.googleapis.com/auth/gmail.modify"
    }

    private val authClient = Identity.getAuthorizationClient(activity)

    fun requestGmailAuthorization(
        onAuthorized: (accessToken: String) -> Unit,
        onResolutionRequired: (IntentSenderRequest) -> Unit,
        onError: (String) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GMAIL_MODIFY_SCOPE)))
            .build()

        authClient.authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent != null) {
                        onResolutionRequired(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    } else {
                        onError("Google Play Services required consent but returned no PendingIntent.")
                    }
                } else {
                    val token = result.accessToken
                    if (!token.isNullOrBlank()) {
                        GmailAuthSession.setToken(token)
                        onAuthorized(token)
                    } else {
                        onError("Authorization succeeded but returned no access token.")
                    }
                }
            }
            .addOnFailureListener { err ->
                onError(err.localizedMessage ?: "Google Play Services authorization failed.")
            }
    }

    fun handleResolutionResult(
        resultCode: Int,
        data: Intent?,
        onAuthorized: (accessToken: String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            onError("Gmail authorization was cancelled.")
            return
        }

        runCatching {
            val result = authClient.getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                GmailAuthSession.setToken(token)
                onAuthorized(token)
            } else {
                onError("No access token returned after consent.")
            }
        }.onFailure { err ->
            onError(err.localizedMessage ?: "Failed to read authorization result.")
        }
    }

    fun disconnect() {
        GmailAuthSession.clear()
    }
}
