package io.github.mrp1xel.cubissimo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Le parcours complet d'une partie, avec un cube simulé (équivalent de tests/test_interface.py). */
@RunWith(RobolectricTestRunner::class)
class GameTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 0.0
    private var resets = 0
    private var distance: Int? = 17                   // réponse du calcul de distance ; null = pas encore arrivée
    private var asked: String? = null
    private val game: Game by lazy {
        Game(tmp.root, { time }, { state, _ -> asked = state; distance?.let { game.onDistance(state, it) } }) { resets++ }
    }
    private val ui get() = game.ui.value

    private fun status(s: LinkStatus) = game.onEvent(CubeEvent.Status(s))
    private fun state(s: String) = game.onEvent(CubeEvent.State(s, time))
    private fun turn(moves: String) = moves.split(" ").forEach { game.onEvent(CubeEvent.Move(it, time)) }
    private fun prepare() {
        status(LinkStatus.READY)
        state(Cube.applyMove(Cube.SOLVED, "R"))
        game.onSolved()
        state(Cube.SOLVED)
    }
    private fun play(seconds: Double, extra: String? = null) {
        turn(MIX)
        game.onMain()
        extra?.let(::turn)
        time += seconds
        turn(BACK)
    }

    @Test fun `le cube doit d'abord etre declare resolu`() {
        game.onMain()
        assertFalse(ui.running)
        status(LinkStatus.READY)
        state(Cube.applyMove(Cube.SOLVED, "R"))
        assertFalse(ui.canGo)
        game.onSolved()
        assertEquals(1, resets)
        assertFalse(ui.calibrated)
        state(Cube.SOLVED)
        assertTrue(ui.calibrated)
        assertFalse(ui.canGo)                   // déjà résolu
        distance = 3
        game.scramble = Scramble("U R2 F L' D".split(" "))
        turn("U R R")
        assertEquals(listOf(StepState.DONE, StepState.DONE, StepState.NEXT, StepState.TODO, StepState.TODO), ui.scramble.map { it.state })
        assertFalse(ui.canGo)                   // pas assez mélangé
        assertTrue("Continue" in ui.message)
    }

    @Test fun `le chrono se debloque quand le melange suffit`() {
        prepare()
        assertEquals(MixUi(0, Tone.RED, "Continue à mélanger", active = true), ui.mix)
        distance = null
        turn(MIX)
        assertEquals(74, ui.mix.score)          // valeur provisoire
        game.onMain()
        assertFalse(ui.running)
        game.onDistance(asked!!, 17)
        assertTrue(ui.canGo && ui.mix.unlocked && ui.mix.tone == Tone.GREEN)
        assertEquals("PRÊT À DÉMARRER", ui.message)
        status(LinkStatus.SCAN)                 // coupure : ni départ, ni perte du score
        assertFalse(ui.canGo)
        status(LinkStatus.READY)
        state(ui.cube!!)
        assertTrue(ui.canGo)
        game.onDistance(asked!!, 12)            // repasse sous 70
        assertFalse(ui.canGo)
        game.onDistance(asked!!, 17)
        game.onMain()
        val score = ui.mix.score
        distance = 5
        turn("R U")
        assertTrue(ui.running)
        assertEquals(score, ui.mix.score)       // figé pendant le chrono
        game.onCancel()
        assertTrue(!ui.canGo && ui.mix.score < Mix.ORANGE)
        turn("U' R' $BACK")
        assertEquals(0, ui.mix.score)
    }

    @Test fun `le chrono part au premier mouvement`() {
        prepare()
        game.onArm()
        assertFalse(ui.armed)                   // pas assez mélangé
        turn(MIX)
        game.onArm()
        assertTrue(ui.armed && !ui.running && "PREMIER MOUVEMENT" in ui.message)
        game.onArm()
        turn("U U'")
        assertFalse(ui.armed || ui.running)     // annulé : tourner ne lance rien
        game.onArm()
        status(LinkStatus.SCAN)
        status(LinkStatus.READY)
        assertFalse(ui.armed)
        state(ui.cube!!)
        game.onArm()
        time = 100.0
        turn(BACK.substringBefore(" "))
        assertTrue(ui.running && !ui.armed)
        assertEquals(100.0, ui.startedAt!!, 0.0)
        time = 130.0
        turn(BACK.substringAfter(" "))
        assertEquals("30,00", ui.times.rows[0].time)
        assertEquals(BACK.split(" ").size.toString(), ui.times.rows[0].moves)
    }

    @Test fun `une coupure pendant la remise a zero la relance`() {
        prepare()
        turn(MIX)
        game.onMain()
        turn("U'")
        status(LinkStatus.SCAN)
        time = 30.0
        game.onMain()                           // « J'ai fini », cube déconnecté
        assertEquals(1, ui.times.count)
        assertEquals("1+", ui.times.rows[0].moves)
        assertEquals(1, resets)
        status(LinkStatus.READY)
        assertEquals(2, resets)
        status(LinkStatus.SCAN)                 // coupe avant la confirmation
        status(LinkStatus.READY)
        assertEquals(3, resets)
        state(Cube.SOLVED)
        assertTrue(ui.calibrated)
    }

    @Test fun `seul un temps battu declenche le feu d'artifice`() {
        prepare()
        play(50.0)
        assertEquals("50,00", ui.times.best)
        assertEquals(0, ui.fireworks)
        play(60.0)
        assertEquals(0, ui.fireworks)
        assertEquals("RÉSOLU — 2e temps sur 2", ui.message)
        assertEquals(2, ui.finished)
        play(40.0)
        assertTrue(ui.fireworks > 0)
        assertTrue("BRAVO" in ui.message)
        assertEquals(listOf(Medal.GOLD, Medal.SILVER, Medal.BRONZE), ui.times.rows.map { it.medal })
        assertEquals("Score 678 · mélange 99 %", ui.times.rows[0].points)
        turn(MIX)
        game.onMain()
        assertEquals(0, ui.fireworks)
        game.onCancel()
        assertEquals(3, ui.times.count)
    }

    @Test fun `le moins de coups se fete et la liste va du meilleur au pire`() {
        prepare()
        play(50.0, "R R'")                      // 20 mouvements
        assertEquals(listOf("20", 1, Average("50,00", "20,0 coups")), listOf(ui.times.fewest, ui.times.fewestNumber, ui.times.overall))
        assertEquals(0, ui.fireworks)           // rien à battre
        play(60.0)                              // plus lent, mais 18 mouvements
        assertTrue(ui.fireworks > 0)
        assertEquals("BRAVO — RECORD DU MOINS DE COUPS : 18 MOUVEMENTS !", ui.message)
        assertEquals(listOf("18", 2, Average("55,00", "19,0 coups")), listOf(ui.times.fewest, ui.times.fewestNumber, ui.times.overall))
        play(70.0)                              // à égalité, le premier garde le record
        assertEquals(0, ui.fireworks)
        assertEquals(listOf(2, Average("1:00,00", "18,7 coups")), listOf(ui.times.fewestNumber, ui.times.overall))
        play(40.0, "R R'")
        assertEquals("BRAVO — NOUVEAU MEILLEUR TEMPS !", ui.message)
        assertEquals(listOf(4, 1, 2, 3), ui.times.rows.map { it.number })
        assertEquals(listOf(2), ui.times.rows.filter { it.fewest }.map { it.number })
        assertEquals(listOf(4), ui.times.rows.filter { it.last }.map { it.number })
        game.penalize("DNF")
        assertEquals(listOf(1, 2, 3, 4), ui.times.rows.map { it.number })
        assertEquals(Average("1:00,00", "18,7 coups"), ui.times.overall)    // sans le DNF
        assertFalse(ui.champion)
    }

    @Test fun `battre les deux records fait un super vainqueur`() {
        prepare()
        play(50.0, "R R'")
        play(40.0)
        assertTrue(ui.champion && ui.fireworks > 0)
        assertEquals("SUPER VAINQUEUR — RECORD DE TEMPS ET DE COUPS !", ui.message)
        play(30.0)                              // seul le temps est battu
        assertFalse(ui.champion)
        assertEquals("BRAVO — NOUVEAU MEILLEUR TEMPS !", ui.message)
        repeat(12) { play(45.0) }
        assertEquals(Average("44,61", "18,1 coups"), ui.times.average15)
    }

    @Test fun `sessions, penalites et reglages`() {
        prepare()
        play(50.0)
        game.penalize("+2")
        assertEquals("52,00 (+2)", ui.times.rows[0].time)
        game.penalize("+2")
        game.addSession("  Soir ")
        assertEquals(0, ui.times.count)
        play(20.0)
        assertEquals(1, ui.times.count)
        game.show("Tous les temps")
        assertEquals(2, ui.times.count)
        play(30.0)
        assertEquals("Aujourd'hui", ui.times.view)
        assertTrue(game.exportName().startsWith("cubissimo-aujourd-hui-"))
        assertNull(game.dark.value)
        game.setDark(true)
        val again = Game(tmp.root, { time }, { _, _ -> }) {}
        assertEquals(true, again.dark.value)
        assertEquals(listOf("Soir"), again.ui.value.times.personal)
        assertEquals(3, again.ui.value.times.count)
        again.removeSession("Soir")
        assertEquals(3, again.session.solves.size)
        again.delete(again.session.solves[0])
        assertEquals(2, again.ui.value.times.count)
    }

    @Test fun `une lecture impossible est ignoree`() {
        prepare()
        state(Cube.SOLVED.replaceRange(0, 1, "D").replaceRange(27, 28, "U"))
        assertEquals(Cube.SOLVED, ui.cube)
    }

    companion object {
        private const val MIX = "U R F L' D B U' R F' L D B' U R' F D' L B"
        private val BACK = MIX.split(" ").reversed().joinToString(" ", transform = ::inverse)
    }
}
