package io.github.mrp1xel.cubissimo

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Adresses du service. La clé désigne le projet ; ce n'est pas un secret, les règles du serveur protègent les temps. */
data class CloudConfig(
    val project: String = "cubissimo",
    val key: String = "AIzaSyDLZ25g3KtxCY6hBwhl3nl1kqqqpxBPz64",
    val auth: String = "https://identitytoolkit.googleapis.com/v1/accounts",
    val token: String = "https://securetoken.googleapis.com/v1/token",
    val store: String = "https://firestore.googleapis.com/v1",
)

/** Le message est fait pour être affiché. */
open class CloudException(message: String, val code: String = "", cause: Throwable? = null) : Exception(message, cause)
class OfflineException(message: String, cause: Throwable? = null) : CloudException(message, cause = cause)

/**
 * Compte en ligne : connexion par compte Google et temps gardés chez Firebase (équivalent de src/cloud.py sous Linux).
 * Tout ici bloque en attendant le réseau. Un joueur a un seul document, joueurs/<identifiant>. Voir docs/COMPTE.md.
 */
class Cloud(folder: File, private val config: CloudConfig = CloudConfig()) {
    /** name et photo valent null si le compte vient d'une version qui ne les demandait pas. */
    private data class Credentials(val email: String, val uid: String, val refresh: String, val name: String?, val photo: String?)

    private val file = File(folder, "compte.json")
    private var account: Credentials? = file.readJson(null) { text ->
        JSONObject(text).let { Credentials(it.getString("email"), it.getString("uid"), it.getString("jeton"), it.text("nom"), it.text("photo")) }
    }
    private var token: String? = null
    private var expires = 0L
    private var looked = false                      // profil déjà demandé à Firebase depuis le lancement

    val available get() = config.project.isNotEmpty()
    val email get() = account?.email

    /** Le nom du joueur, ou son adresse si Google n'a pas donné de nom. */
    val name get() = account?.let { it.name.orEmpty().ifEmpty { it.email } }
    private val photoFile = File(folder, "compte.photo")
    val photo get() = photoFile.takeIf { account != null && it.exists() }

    private fun JSONObject.text(key: String) = if (has(key)) getString(key) else null

    // --- Compte ---

    /** proof : la preuve d'identité rendue par Google. */
    fun signIn(proof: String) = open(identify(proof), claims(proof))

    private fun identify(proof: String) = post(
        ":signInWithIdp",
        JSONObject().put("postBody", "id_token=${URLEncoder.encode(proof, "UTF-8")}&providerId=google.com")
            .put("requestUri", "http://localhost").put("returnSecureToken", true),
    )

    fun signOut() {
        account = null
        token = null
        file.delete()
        photoFile.delete()
    }

    /** Efface les temps en ligne puis le compte. Ceux de l'appareil restent. */
    fun deleteAccount(proof: String) {
        val answer = identify(proof)                        // Firebase exige une connexion récente
        val current = credentials()
        if (answer.getString("localId") != current.uid) throw CloudException("Choisis le compte Google ${current.email}")
        open(answer, claims(proof))
        commit(JSONObject().put("delete", name()))
        post(":delete", JSONObject().put("idToken", token))
        signOut()
    }

    private fun credentials() = account ?: throw CloudException("Connecte-toi à ton compte", SIGNED_OUT)

    /** Le nom et la photo sont écrits dans la preuve d'identité. Firebase en vérifie la signature, pas nous. */
    private fun claims(proof: String): JSONObject = try {
        JSONObject(Base64.getUrlDecoder().decode(proof.split(".")[1]).decodeToString())
    } catch (_: IndexOutOfBoundsException) {
        JSONObject()
    } catch (_: IllegalArgumentException) {
        JSONObject()
    } catch (_: JSONException) {
        JSONObject()
    }

    private fun open(answer: JSONObject, claims: JSONObject) {
        keepToken(answer.getString("idToken"), answer.getString("expiresIn"))
        photoFile.delete()                                  // elle a pu changer
        keep(Credentials(
            answer.getString("email"), answer.getString("localId"), answer.getString("refreshToken"),
            claims.optString("name").ifEmpty { answer.optString("displayName") },
            claims.optString("picture").ifEmpty { answer.optString("photoUrl") },
        ))
        looked = false
    }

    /** Complète le nom et la photo, s'il en manque. */
    fun loadProfile() {
        val known = credentials()
        if ((known.name.isNullOrEmpty() || known.photo.isNullOrEmpty()) && !looked) {
            val user = post(":lookup", JSONObject().put("idToken", validToken())).getJSONArray("users").getJSONObject(0)
            looked = true
            val providers = user.optJSONArray("providerUserInfo") ?: JSONArray()
            val sources = listOf(user) + List(providers.length()) { providers.getJSONObject(it) }
            fun pick(key: String) = sources.firstNotNullOfOrNull { it.optString(key).ifEmpty { null } }.orEmpty()
            keep(credentials().copy(
                name = known.name.orEmpty().ifEmpty { pick("displayName") }, photo = known.photo.orEmpty().ifEmpty { pick("photoUrl") },
            ))
        }
        val url = credentials().photo.orEmpty().replaceFirst("http://", "https://")
        if (url.isEmpty()) throw CloudException("Google n'a pas donné de photo")
        if (photoFile.exists()) return
        try {
            val connection = URL(url).openConnection().apply { connectTimeout = TIMEOUT; readTimeout = TIMEOUT }
            val data = connection.getInputStream().use { it.readBytes() }
            photoFile.writeBytes(data)
        } catch (e: IOException) {
            throw OfflineException("photo refusée : $e", e)
        }
    }

    private fun keepToken(value: String, seconds: String) {
        token = value
        expires = System.nanoTime() + (seconds.toLong() - 60) * 1_000_000_000
    }

    private fun keep(value: Credentials) {
        account = value
        file.replaceText(JSONObject().put("email", value.email).put("uid", value.uid).put("jeton", value.refresh)
            .putOpt("nom", value.name).putOpt("photo", value.photo).toString())
    }

    private fun validToken(): String {
        val current = credentials()
        token?.let { if (System.nanoTime() - expires < 0) return it }
        val form = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(current.refresh, "UTF-8")
        val answer = try {
            send("${config.token}?key=${config.key}", form, "application/x-www-form-urlencoded")
        } catch (e: CloudException) {
            if (e.code !in EXPIRED) throw e
            signOut()
            throw CloudException("Reconnecte-toi à ton compte", SIGNED_OUT, e)
        }
        keepToken(answer.getString("id_token"), answer.getString("expires_in"))
        val refresh = answer.getString("refresh_token")
        if (refresh != current.refresh) keep(current.copy(refresh = refresh))
        return token!!
    }

    // --- Temps ---

    /** Réunit nos temps et ceux du compte, des deux côtés. Rend le document commun. */
    fun exchange(solves: List<Solve>, deleted: Map<String, Long>): String {
        var mine = solves to deleted
        repeat(5) {
            val remote = pull()
            if (remote != null) mine = Sync.merge(mine.first, mine.second, remote.first)
            val document = Sync.document(mine.first, mine.second)
            if (remote != null && mine == Sync.merge(emptyList(), emptyMap(), remote.first)) return document
            val data = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(document.toByteArray()) } }
            val field = JSONObject().put("bytesValue", Base64.getEncoder().encodeToString(data.toByteArray()))
            try {
                commit(JSONObject()
                    .put("update", JSONObject().put("name", name()).put("fields", JSONObject().put("temps", field)))
                    .put("currentDocument", if (remote == null) JSONObject().put("exists", false) else JSONObject().put("updateTime", remote.second)))
                return document
            } catch (e: CloudException) {
                if (e.code !in CONFLICT) throw e            // sinon un autre appareil vient d'écrire : on recommence avec ses temps
            }
        }
        throw CloudException("Synchronisation trop disputée, nouvel essai plus tard")
    }

    private fun name() = "projects/${config.project}/databases/(default)/documents/joueurs/${credentials().uid}"

    /** Le document du compte et sa version, ou null s'il n'existe pas encore. */
    private fun pull(): Pair<String, String>? {
        val token = validToken()
        val answer = try {
            send("${config.store}/${name()}", token = token)
        } catch (e: CloudException) {
            if (e.code == "NOT_FOUND") return null
            throw e
        }
        val data = Base64.getDecoder().decode(answer.getJSONObject("fields").getJSONObject("temps").getString("bytesValue"))
        return GZIPInputStream(data.inputStream()).use { it.readBytes().decodeToString() } to answer.getString("updateTime")
    }

    private fun commit(write: JSONObject) {
        val token = validToken()
        val url = "${config.store}/projects/${config.project}/databases/(default)/documents:commit"
        send(url, JSONObject().put("writes", JSONArray().put(write)).toString(), token = token)
    }

    // --- Réseau ---

    private fun post(method: String, body: JSONObject) = send("${config.auth}$method?key=${config.key}", body.toString())

    private fun send(url: String, body: String? = null, type: String = "application/json", token: String? = null): JSONObject {
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT
                connection.readTimeout = TIMEOUT
                connection.setRequestProperty("Content-Type", type)
                connection.setRequestProperty("X-Firebase-Locale", "fr")
                token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val status = connection.responseCode
                if (status in 200..299) return JSONObject(connection.inputStream.use { it.readBytes().decodeToString() })
                throw explain(status, connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            throw OfflineException("Pas de connexion à internet", e)
        } catch (e: JSONException) {                        // page d'un portail Wi-Fi
            throw OfflineException("Pas de connexion à internet", e)
        }
    }

    private fun explain(status: Int, text: String): CloudException {
        val error = try {
            JSONObject(text).getJSONObject("error")
        } catch (_: JSONException) {
            JSONObject()
        }
        // L'authentification met le code dans le message, Firestore dans le statut.
        val word = error.optString("message").substringBefore(" ")
        val code = if (WORD.matches(word)) word else error.optString("status")
        if (status >= 500 || status == 429 && code !in MESSAGES) {
            return OfflineException("Le service est indisponible, nouvel essai plus tard")
        }
        return CloudException(MESSAGES[code] ?: "Erreur du service (${code.ifEmpty { "$status" }})", code)
    }

    companion object {
        const val SIGNED_OUT = "SIGNED_OUT"
        private const val TIMEOUT = 15_000
        private val WORD = Regex("[A-Z]+(_[A-Z]+)+")
        private val EXPIRED = setOf("TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN")
        private val CONFLICT = setOf("FAILED_PRECONDITION", "ALREADY_EXISTS", "ABORTED")
        private val MESSAGES = mapOf(
            "TOO_MANY_ATTEMPTS_TRY_LATER" to "Trop d'essais : attends quelques minutes",
            "USER_DISABLED" to "Ce compte est désactivé",
        )
    }
}
