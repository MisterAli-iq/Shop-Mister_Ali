package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private const val AUTH_TAG = "StoreAuth"

/**
 * Manages Google Sign-In via Jetpack Credential Manager (GetSignInWithGoogleOption)
 * and identifies whether the signed-in user is the primary store owner.
 */
object DeveloperAuthManager {

    // SHA-256 of lowercase primary store owner email (checked alongside Firestore rules)
    private const val PRIMARY_OWNER_EMAIL_DIGEST =
        "d17d7c61991af9bd74fff20cb5c55ec719ee7d0b8264702732ff039b7efe0f57"

    fun isPrimaryOwner(user: FirebaseUser? = Firebase.auth.currentUser): Boolean {
        if (user == null || !user.isEmailVerified) return false
        val email = user.email?.trim()?.lowercase() ?: return false
        return constantTimeEquals(sha256Hex(email), PRIMARY_OWNER_EMAIL_DIGEST)
    }

    fun normalizedVerifiedEmail(user: FirebaseUser? = Firebase.auth.currentUser): String? {
        if (user == null || !user.isEmailVerified) return null
        return user.email?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /**
     * Silent startup Google Sign-In for returning authorized accounts (never interrupts visitors).
     */
    fun attemptSilentGoogleSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignedIn: (FirebaseUser) -> Unit = {},
        onNotSignedIn: () -> Unit = {}
    ) {
        val existing = Firebase.auth.currentUser
        if (existing != null) {
            onSignedIn(existing)
            return
        }
        val activity = context.findActivity() ?: run {
            onNotSignedIn()
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onNotSignedIn()
            return
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val authResult = Firebase.auth
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                    val user = authResult.user
                    if (user != null) onSignedIn(user) else onNotSignedIn()
                } else {
                    onNotSignedIn()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onNotSignedIn()
            }
        }
    }

    /**
     * Interactive Google Sign-In button flow inside Settings (open to all users).
     */
    fun launchInteractiveGoogleSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignedIn: (FirebaseUser) -> Unit,
        onError: (String) -> Unit,
        onCancelled: () -> Unit = {}
    ) {
        val activity = context.findActivity() ?: run {
            onError("تعذر بدء تسجيل الدخول عبر Google حالياً.")
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onError("إعدادات تسجيل الدخول عبر Google غير مكتملة.")
            return
        }
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val authResult = Firebase.auth
                        .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                        .await()
                    val user = authResult.user
                    if (user != null) {
                        onSignedIn(user)
                    } else {
                        onError("تعذر استرجاع بيانات الحساب.")
                    }
                } else {
                    onError("نوع بيانات الاعتماد غير مدعوم.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(AUTH_TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
                onCancelled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AUTH_TAG, "Google Sign-In failed", e)
                onError(e.localizedMessage ?: "تعذر إكمال تسجيل الدخول بحساب Google.")
            }
        }
    }

    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                    onComplete()
                }
            }
        }
    }
}
