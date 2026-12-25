package io.github.mrp1xel.cubissimo

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** Le vrai client contre les émulateurs Firebase (équivalent de tests/test_cloud.py sous Linux). Sans émulateur, les tests sont sautés. */
@RunWith(RobolectricTestRunner::class)
class CloudTest {
    @get:Rule val tmp = TemporaryFolder()
    private val auth = System.getenv("FIREBASE_AUTH_EMULATOR_HOST")
    private val store = System.getenv("FIRESTORE_EMULATOR_HOST")
    private val config = CloudConfig(
        "demo-cubissimo", "cle", "http://$auth/identitytoolkit.googleapis.com/v1/accounts",
        "http://$auth/securetoken.googleapis.com/v1/token", "http://$store/v1",
    )
    private val email = "${UUID.randomUUID()}@example.com"

    /** L'émulateur accepte une identité non signée. */
    private fun proof(email: String = this.email) =
        JSONObject().put("sub", email).put("email", email).put("email_verified", true)
            .put("name", "Zoé").put("picture", "http://photo.test/z").toString()
    private fun folder(name: String) = File(tmp.root, name).apply { mkdirs() }
    private fun solve(day: Int, time: Double) = Solve("2026-12-${day}T10:00:00", time, 60, session = "Soir", mix = 90)
    private fun device(name: String, vararg solves: Solve): Session {
        File(folder(name), "temps.json").writeText(JSONArray(solves.map { it.toJson() }).toString())
        return Session(folder(name)) { 0.0 }
    }
    private fun fails(text: String, action: () -> Unit) {
        val error = assertThrows(CloudException::class.java) { action() }
        assertTrue(error.message, text in error.message!!)
    }

    @Test fun `deux appareils partagent un compte`() {
        assumeTrue(auth != null && store != null)
        val a = device("a", solve(20, 50.0))
        val b = device("b", solve(21, 40.0))
        val ca = Cloud(folder("a"), config)
        val cb = Cloud(folder("b"), config)
        fun swap(s: Session, c: Cloud) = s.absorb(c.exchange(s.solves, s.deleted))
        fails("Connecte-toi") { ca.exchange(emptyList(), emptyMap()) }
        ca.signIn(proof())
        assertEquals(listOf(email, "Zoé", null), listOf(ca.email, ca.name, ca.photo))
        val file = File(folder("a"), "compte.json")             // compte d'une version sans nom ni photo
        file.writeText(JSONObject(file.readText()).apply { remove("nom"); remove("photo") }.toString())
        Cloud(folder("a"), config).let {
            assertEquals(email, it.name)
            fails("photo") { it.loadProfile() }
            assertEquals("Zoé", it.name)
        }
        assertEquals("http://photo.test/z", JSONObject(file.readText()).getString("photo"))
        cb.signIn(proof())
        assertFalse(swap(a, ca))
        assertTrue(swap(b, cb))
        assertTrue(swap(a, ca))
        assertEquals(listOf(50.0, 40.0), a.solves.map { it.time })
        assertEquals(a.solves, b.solves)
        b.delete(b.solves[0])
        swap(b, cb)
        swap(a, Cloud(folder("a"), config))     // au lancement suivant, le jeton gardé suffit
        assertEquals(listOf(40.0), a.solves.map { it.time })
        fails("Choisis le compte") { cb.deleteAccount(proof("x$email")) }
        assertEquals(email, cb.email)
        cb.deleteAccount(proof())
        assertNull(cb.email)
        assertFalse(File(folder("b"), "compte.json").exists())
        fails("Reconnecte-toi") { Cloud(folder("a"), config).exchange(emptyList(), emptyMap()) }
    }

    @Test fun `le compte complete la partie en cours`() {
        assumeTrue(auth != null && store != null)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val far = device("loin", solve(20, 50.0))
        Cloud(folder("loin"), config).apply { signIn(proof()); exchange(far.solves, far.deleted) }
        val game = Game(folder("ici"), { 0.0 }, { _, _ -> }) {}
        val account = Account(Cloud(folder("ici"), config), game, scope, Dispatchers.Unconfined)
        account.request()                       // déconnecté : rien à faire
        account.signIn { throw CloudException("Connexion annulée") }
        assertTrue(account.ui.value.failed && account.ui.value.email == null)
        account.signIn { proof() }
        assertEquals(AccountUi(true, email, "Zoé", status = "Scores synchronisés"), account.ui.value)
        game.show("Tous les temps")
        assertEquals(listOf("Soir"), game.ui.value.times.personal)
        game.penalize("+2")                     // envoyé sans rien demander
        assertEquals("+2", device("loin").apply { absorb(Cloud(folder("loin"), config).exchange(emptyList(), emptyMap())) }.solves[0].penalty)
        account.signOut()
        assertEquals(AccountUi(true), account.ui.value)
        assertEquals(1, game.session.solves.size)
    }


    @Test fun `sans reseau l'erreur est claire`() {
        val cloud = Cloud(tmp.root, CloudConfig("demo", "cle", auth = "http://127.0.0.1:9/v1/accounts"))
        assertThrows(OfflineException::class.java) { cloud.signIn("preuve") }
    }
}
