package com.example.data.online

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class GoogleAccountState(
    val isSignedIn: Boolean = false,
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = ""
) {
    companion object {
        fun fromUser(user: FirebaseUser?): GoogleAccountState {
            if (user == null) return GoogleAccountState()
            return GoogleAccountState(
                isSignedIn = true,
                uid = user.uid,
                displayName = user.displayName.orEmpty(),
                email = user.email.orEmpty(),
                photoUrl = user.photoUrl?.toString().orEmpty()
            )
        }
    }
}

class GoogleAuthManager(private val appContext: Context) {

    private val auth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()
    private val credentialManager: CredentialManager = CredentialManager.create(appContext)

    private val _accountState = MutableStateFlow(GoogleAccountState.fromUser(auth?.currentUser))
    val accountState: StateFlow<GoogleAccountState> = _accountState.asStateFlow()

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        _accountState.value = GoogleAccountState.fromUser(firebaseAuth.currentUser)
    }

    init {
        auth?.addAuthStateListener(authStateListener)
    }

    fun release() {
        auth?.removeAuthStateListener(authStateListener)
    }

    fun attemptAutoSignIn(
        context: Context,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit = {},
        onUnauthenticated: () -> Unit = {}
    ) {
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            onUnauthenticated()
            return
        }
        if (firebaseAuth.currentUser != null) {
            _accountState.value = GoogleAccountState.fromUser(firebaseAuth.currentUser)
            onAuthSuccess()
            return
        }
        val clientId = resolveDefaultWebClientId()
        if (clientId.isNullOrBlank()) {
            onUnauthenticated()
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
                val activity = context.findActivity() ?: return@launch onUnauthenticated()
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    _accountState.value = GoogleAccountState.fromUser(firebaseAuth.currentUser)
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: NoCredentialException) {
                onUnauthenticated()
            } catch (e: Exception) {
                Log.w("GoogleAuth", "Silent Google Sign-In unavailable: ${e.message}")
                onUnauthenticated()
            }
        }
    }

    fun signInWithGoogle(
        context: Context,
        scope: CoroutineScope,
        onAuthSuccess: (GoogleAccountState) -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit = {}
    ) {
        val firebaseAuth = auth ?: run {
            onAuthError("Firebase Authentication is unavailable.")
            return
        }
        val clientId = resolveDefaultWebClientId() ?: run {
            onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
            return
        }

        val activity = context.findActivity() ?: run {
            onAuthError("Unable to launch Google account picker from current context.")
            return
        }

        // Single credential option per GetCredentialRequest for API 36 responsiveness
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    val signedState = GoogleAccountState.fromUser(firebaseAuth.currentUser)
                    _accountState.value = signedState
                    onAuthSuccess(signedState)
                } else {
                    onAuthError("Unexpected credential type returned by Google.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("GoogleAuth", "Google Sign-In cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: NoCredentialException) {
                Log.w("GoogleAuth", "No Google account available on device: ${e.message}", e)
                onAuthError("No Google account found on this device. Please add a Google account in device settings.")
            } catch (e: Exception) {
                Log.e("GoogleAuth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed")
            }
        }
    }

    fun signOut(scope: CoroutineScope, onSignOutComplete: () -> Unit = {}) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("GoogleAuth", "Failed to clear credential state: ${e.message}")
                } finally {
                    runCatching { auth?.signOut() }
                    _accountState.value = GoogleAccountState()
                    onSignOutComplete()
                }
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveDefaultWebClientId(): String? {
        val resId = appContext.resources.getIdentifier(
            "default_web_client_id",
            "string",
            appContext.packageName
        )
        if (resId == 0) return null
        return runCatching { appContext.getString(resId) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
