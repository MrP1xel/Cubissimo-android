package io.github.mrp1xel.cubissimo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.json.JSONArray
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Mêmes scénarios que test_synchronisation dans tests/test_chrono.py sous Linux. */
@RunWith(RobolectricTestRunner::class)
class SyncTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun solve(day: Int, time: Double) = Solve("2026-12-${day}T10:00:00", time, 60)
    private fun device(name: String, vararg solves: Solve): Session {
        val folder = File(tmp.root, name).apply { mkdirs() }
        File(folder, "temps.json").writeText(JSONArray(solves.map { it.toJson() }).toString())
        return Session(folder) { 0.0 }
    }

    @Test fun `deux appareils finissent avec les memes temps`() {
        val a = device("a", solve(20, 50.1), solve(22, 40.0))
        val b = device("b", solve(21, 45.0), solve(22, 40.0))
        fun swap(): List<Double> {
            repeat(2) { b.absorb(a.document()); a.absorb(b.document()) }
            assertEquals(a.solves, b.solves)
            return a.solves.map { it.time }
        }
        val mine = a.solves[0]
        assertEquals(listOf(50.1, 45.0, 40.0), swap())      // par date, la partie commune une seule fois
        assertSame(mine, a.solves[0])
        assertFalse(a.absorb(b.document()))
        a.penalize(a.solves[1], "+2")
        swap()
        assertEquals("+2", b.solves[1].penalty)
        Thread.sleep(5)
        b.penalize(b.solves[1], "+2")
        swap()
        assertEquals(null, a.solves[1].penalty)             // retrait plus récent que la pose
        b.delete(b.solves[0])
        assertEquals(listOf(45.0, 40.0), swap())            // ne revient pas depuis l'autre appareil
        val again = Session(File(tmp.root, "a")) { 0.0 }
        assertEquals(listOf(45.0, 40.0), again.solves.map { it.time })
        assertEquals(1, again.deleted.size)
        assertThrows(IllegalArgumentException::class.java) { a.absorb("{}") }
        assertEquals(2, a.solves.size)
    }

    /** Document écrit par la version Linux : les clés doivent être identiques des deux côtés. */
    @Test fun `un document de la version Linux est compris`() {
        val a = device("a", solve(20, 50.1))
        a.absorb("""{"format": "cubissimo-sync", "version": 1, "resolutions": [
            {"date": "2026-12-21T10:00:00", "temps": 57.29, "mouvements": 60, "approximatif": false, "manuel": false,
             "coupure": false, "penalite": "+2", "modifie": 1798200000000}],
            "supprimes": {"2026-12-20T10:00:00|5010|60": 1798200000000}}""")
        assertEquals(listOf("2026-12-21T10:00:00|5729|60"), a.solves.map(Sync::key))
        assertEquals(1798200000000, a.solves[0].modified)
    }
}
