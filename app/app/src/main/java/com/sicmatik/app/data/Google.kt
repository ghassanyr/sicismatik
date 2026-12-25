package com.sicmatik.app.data

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.io.IOException

/** What Google says about someone: a token the server can check, and what they call themselves. */
class GoogleIdentity(val idToken: String, val name: String)

/** There is nothing to pick from on this phone. */
class NoGoogleAccount(cause: Throwable) : IOException("no Google account", cause)

fun interface Google {
    /** Lets someone pick their Google account. Null when they changed their mind. Throws [IOException] when it can't be done. */
    suspend fun ask(activity: Activity): GoogleIdentity?
}

/** [clientId] is the "web" client ID from Google Cloud, the same one the server has. */
class GoogleSignIn(private val clientId: String) : Google {
    override suspend fun ask(activity: Activity): GoogleIdentity? {
        if (clientId.isEmpty()) throw IOException("this build has no Google client ID")
        val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
        try {
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential !is CustomCredential) throw IOException("not a Google account: ${credential.type}")
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            return GoogleIdentity(google.idToken, google.givenName ?: google.displayName.orEmpty())
        } catch (_: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            throw NoGoogleAccount(e)
        } catch (e: GetCredentialException) {
            throw IOException("Google sign-in failed", e)
        } catch (e: GoogleIdTokenParsingException) {
            throw IOException("Google sign-in failed", e)
        }
    }
}
