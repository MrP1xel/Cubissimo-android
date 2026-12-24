package io.github.mrp1xel.cubissimo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Mêmes scénarios que tests/test_chrono.py. */
class MixTest {
    private fun scrambled(length: Int) = Scramble.generate(length).fold(Cube.SOLVED, Cube::applyMove)

    @Test fun `la distance est exacte jusqu'a 10 mouvements`() {
        assertEquals(0, SOLVER.distance(Cube.SOLVED))
        for ((moves, distance) in listOf(
            "R" to 1, "R L R" to 2, "R U R' U'" to 4, "R2 L2 U2 D2 F2 B2" to 6, "U R2 F L' D B2 U' R" to 8,
            "U R2 F L' D B2 U' R F'" to 9, "U R2 F L' D B2 U' R F' L" to 10,
            List(7) { "R U R' U'" }.joinToString(" ") to 4,         // 28 mouvements, mais l'ordre est 6
            "U R2 F B R B2 R U2 L B2 R U' D' R2 F R' L B2 U2 F2" to Solver.FAR,     // à 20 mouvements, le maximum
        )) assertEquals(moves, distance, SOLVER.distance(apply(Cube.SOLVED, moves)))
    }

    @Test fun `au-dela, elle ne depasse jamais le melange`() {
        for (n in listOf(11, 12, 14, 16, 20)) repeat(5) {
            val distance = SOLVER.distance(scrambled(n), n)
            assertTrue("$distance pour $n", distance in minOf(n, 11) - 3..n)
        }
        // Sans connaître le mélange, la recherche en deux phases doit trouver seule une solution.
        val alone = List(10) { SOLVER.distance(scrambled(11)) }
        assertTrue("$alone", alone.count { it <= 14 } >= 7)
    }

    @Test fun `les mouvements inutiles ne comptent pas`() {
        for ((moves, count) in listOf(
            "R R'" to 0, "R R" to 1, "R R R R" to 0, "R L R'" to 1, "R L R L" to 2, "R U R'" to 3,
            "R U U' R'" to 0, "U D2 U2 D2" to 1, "R2 R" to 1,
        )) {
            val mix = Mix()
            var state = Cube.SOLVED
            for (move in moves.split(" ")) {
                state = Cube.applyMove(state, move)
                mix.follow(state, move)
            }
            assertEquals(moves, count, mix.effective)
        }
    }

    @Test fun `seul un vrai melange passe au vert`() {
        fun scores(n: Int) = List(10) { scrambled(n).let { Mix.score(it, SOLVER.distance(it, n), n) } }
        assertEquals(0, Mix.score(Cube.SOLVED, 0, 0))
        scores(8).let { assertTrue("$it", it.max() < Mix.ORANGE) }  // l'air mélangé, mais 8 mouvements suffisent
        scores(12).let { assertTrue("$it", it.max() < Mix.UNLOCK) }
        scores(20).let { assertTrue("$it", it.min() >= Mix.UNLOCK) }
    }

    @Test fun `le verrou ignore les valeurs provisoires et perimees`() {
        val mix = Mix()
        var state = Cube.SOLVED
        for (move in "U R2 F L' D B2 U' R F' L D2 B' U R' F2 D' L B".split(" ")) {
            state = Cube.applyMove(state, move)
            assertTrue(mix.follow(state, move))
            assertTrue(!mix.unlocked && mix.score < Mix.UNLOCK)
        }
        mix.rate(Cube.applyMove(state, "R"), 17)
        assertFalse(mix.unlocked)
        mix.rate(state, 17)
        assertTrue(mix.unlocked)
        mix.rate(state, 13)                     // un peu sous 75 : reste débloqué
        assertTrue("${mix.score}", mix.unlocked && mix.score in Mix.RELOCK until Mix.UNLOCK)
        mix.rate(state, 12)
        assertFalse("${mix.score}", mix.unlocked)
        mix.rate(state, 13)                     // au-dessus de 70 ne suffit plus
        assertFalse(mix.unlocked)
        mix.follow(apply(state, "R U"))         // vu après une coupure
        assertEquals(Solver.FAR, mix.limit)
        mix.follow(Cube.SOLVED)
        assertTrue(mix.score == 0 && mix.effective == 0)
    }

    @Test fun `le calcul repond pour le dernier etat`() {
        val answers = LinkedBlockingQueue<Pair<String, Int>>()
        val estimator = Estimator({ throw AssertionError(it) }) { state, distance -> answers += state to distance }
        val states = "R U F".split(" ").runningFold(Cube.SOLVED, Cube::applyMove).drop(1)
        states.forEach { estimator.ask(it, 17) }
        var last = answers.poll(30, TimeUnit.SECONDS)
        while (last != null && last.first != states.last()) last = answers.poll(30, TimeUnit.SECONDS)
        assertEquals(states.last() to 3, last)
        estimator.close()
    }

    companion object {
        val SOLVER by lazy { Solver() }
    }
}
