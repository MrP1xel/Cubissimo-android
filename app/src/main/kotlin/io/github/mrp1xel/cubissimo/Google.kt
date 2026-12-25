package io.github.mrp1xel.cubissimo

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Client « Web » du projet Firebase, à qui la preuve d'identité est destinée. Ce n'est pas un secret. */
private const val CLIENT = "388441168469-uh7rpn3tn72qdsu0rd7k60ejnung5j21.apps.googleusercontent.com"

/** Affiche le choix du compte Google et rend la preuve d'identité à donner à Firebase. */
suspend fun askGoogle(activity: Activity): String {
    val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(CLIENT).build()).build()
    try {
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    } catch (e: GetCredentialException) {
        throw CloudException(
            when (e) {
                is GetCredentialCancellationException -> "Connexion annulée"
                is NoCredentialException -> "Aucun compte Google utilisable sur cet appareil"
                is GetCredentialProviderConfigurationException -> "Les services Google Play manquent ou sont trop anciens"
                else -> "Google n'a pas répondu, nouvel essai plus tard"
            },
            cause = e,
        )
    }
}
