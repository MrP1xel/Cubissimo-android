package io.github.mrp1xel.cubissimo

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class AccountUi(
    val available: Boolean = false,
    val email: String? = null,
    val name: String? = null,
    val photo: File? = null,
    val status: String = "",                    // état de la synchronisation
    val busy: Boolean = false,                  // connexion ou suppression en cours
    val message: String = "",                   // réponse à la dernière action
    val failed: Boolean = false,
)

/** Synchronisation en arrière-plan et actions du compte (équivalent de src/account.py sous Linux). scope : le fil de l'interface. */
class Account(
    private val cloud: Cloud,
    private val game: Game,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val log: (String) -> Unit = {},
) {
    private val _ui = MutableStateFlow(AccountUi(cloud.available, cloud.email, cloud.name, cloud.photo))
    val ui: StateFlow<AccountUi> = _ui.asStateFlow()
    private val turn = Mutex()                  // une seule demande au service à la fois
    private var pending = false
    private var wanted = false

    init {
        game.onChange = ::request
    }

    /** À appeler quand quelque chose a pu changer, ici ou en ligne. */
    fun request() {
        if (_ui.value.email == null) return
        if (pending) {
            wanted = true
            return
        }
        pending = true
        wanted = false
        _ui.update { it.copy(status = "Synchronisation…") }
        val solves = game.session.solves
        val deleted = game.session.deleted
        scope.launch {
            val result = call {
                cloud.exchange(solves, deleted).also {
                    try {
                        cloud.loadProfile()
                    } catch (e: CloudException) {       // le nom et la photo peuvent attendre
                        log("profil : ${e.message} ${e.code}")
                    }
                }
            }
            pending = false
            val email = cloud.email
            val status = when (val error = result.exceptionOrNull()) {
                null -> if (email == null) "" else { game.absorb(result.getOrThrow()); "Scores synchronisés" }
                is OfflineException -> "Hors ligne, envoi plus tard"
                else -> error.message.orEmpty()
            }
            _ui.update { it.copy(email = email, name = cloud.name, photo = cloud.photo, status = status) }
            if (wanted) request()
        }
    }

    /** identify demande son compte au joueur et rend la preuve d'identité de Google. */
    fun signIn(identify: suspend () -> String) = act(identify, cloud::signIn) { request() }
    fun signOut() = act({ "" }, { cloud.signOut() }) {}
    fun delete(identify: suspend () -> String) = act(identify, cloud::deleteAccount) {}

    fun clearMessage() = _ui.update { it.copy(message = "", failed = false) }

    private fun act(identify: suspend () -> String, action: (String) -> Unit, success: () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, message = "", failed = false) }
        scope.launch {
            val error = try {
                val proof = identify()
                call { action(proof) }.exceptionOrNull()
            } catch (e: CloudException) {
                log("compte : ${e.message} ${e.cause ?: ""}")
                e
            }
            val email = cloud.email
            _ui.update {
                it.copy(email = email, name = cloud.name, photo = cloud.photo, busy = false, message = error?.message.orEmpty(), failed = error != null, status = if (email == null) "" else it.status)
            }
            if (error == null) success()
        }
    }

    private suspend fun <R> call(action: () -> R): Result<R> = turn.withLock {
        withContext(io) {
            try {
                Result.success(action())
            } catch (e: CloudException) {
                log("compte : ${e.message} ${e.code}")
                Result.failure(e)
            } catch (e: Exception) {            // réponse imprévue : l'application doit continuer
                log("compte : $e")
                Result.failure(CloudException("Erreur imprévue, nouvel essai plus tard"))
            }
        }
    }
}
