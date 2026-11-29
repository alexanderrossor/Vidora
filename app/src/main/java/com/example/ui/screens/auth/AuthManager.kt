package com.example.ui.screens.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class AuthSignInOutcome {
    data class Success(val user: FirebaseUser) : AuthSignInOutcome()
    data object Cancelled : AuthSignInOutcome()
    data object NoSavedCredential : AuthSignInOutcome()
    data class Error(val message: String) : AuthSignInOutcome()
}

/**
 * Handles Google Sign-In via Jetpack Credential Manager and Firebase Authentication.
 * Strictly passes one credential option per GetCredentialRequest for API 36 stability.
 */
object AuthManager {

    private const val TAG = "Auth"

    suspend fun attemptAutoSignIn(activity: Activity): AuthSignInOutcome {
        val webClientId = activity.getString(R.string.default_web_client_id)
        val credentialManager = CredentialManager.create(activity)

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .setServerClientId(webClientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val response = credentialManager.getCredential(
                context = activity,
                request = request,
            )
            exchangeGoogleCredential(response.credential)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: NoCredentialException) {
            Log.d(TAG, "No previously authorized Google credential for silent sign-in")
            AuthSignInOutcome.NoSavedCredential
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Silent Google sign-in cancelled by user", e)
            AuthSignInOutcome.Cancelled
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Silent Google sign-in skipped: ${e.message}")
            AuthSignInOutcome.NoSavedCredential
        } catch (e: Exception) {
            Log.w(TAG, "Silent Google sign-in failed: ${e.message}")
            AuthSignInOutcome.NoSavedCredential
        }
    }

    suspend fun signInWithGoogle(activity: Activity): AuthSignInOutcome {
        val webClientId = activity.getString(R.string.default_web_client_id)
        val credentialManager = CredentialManager.create(activity)

        val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val response = credentialManager.getCredential(
                context = activity,
                request = request,
            )
            exchangeGoogleCredential(response.credential)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google sign-in cancelled by user", e)
            AuthSignInOutcome.Cancelled
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Credential Manager sign-in error", e)
            AuthSignInOutcome.Error(e.errorMessage?.toString() ?: e.localizedMessage ?: "Sign-in failed")
        } catch (e: Exception) {
            Log.e(TAG, "Firebase Google sign-in error", e)
            AuthSignInOutcome.Error(e.localizedMessage ?: "Sign-in failed")
        }
    }

    private suspend fun exchangeGoogleCredential(
        credential: androidx.credentials.Credential,
    ): AuthSignInOutcome {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return AuthSignInOutcome.Error("Firebase user unavailable after sign-in")
            return AuthSignInOutcome.Success(user)
        }
        return AuthSignInOutcome.Error("Unsupported credential type returned")
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            runCatching {
                val credentialManager = CredentialManager.create(context)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            }.onFailure { e ->
                Log.w(TAG, "clearCredentialState failed during signOut: ${e.message}")
            }
            Firebase.auth.signOut()
        }
    }
}
