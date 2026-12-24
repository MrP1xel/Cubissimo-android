package io.github.mrp1xel.cubissimo

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

/** Suit le mélange depuis le dernier cube résolu et le note de 0 à 100 (équivalent de src/mix.py). */
class Mix {
    private var state = Cube.SOLVED
    private val turns = mutableListOf<Pair<Char, Int>>()    // mouvements effectifs : face, quarts de tour
    private var complete = true                 // tous les mouvements ont été vus
    private var distance = 0
    var score = 0
        private set
    var unlocked = false                        // seulement sur une distance calculée
        private set
    val effective get() = turns.size

    /** Le mélange fait à l'envers est une solution, si tous ses mouvements sont connus. */
    val limit get() = if (complete) min(Solver.FAR, turns.size) else Solver.FAR

    fun reset() {
        state = Cube.SOLVED
        turns.clear()
        complete = true
        distance = 0
        score = 0
        unlocked = false
    }

    /** Ajoute un mouvement : les inverses s'annulent, les rotations d'une même face fusionnent. */
    private fun turn(move: String) {
        val quarters = when (move.drop(1)) { "" -> 1; "2" -> 2; else -> 3 }
        for (i in turns.indices.reversed()) {
            val (face, done) = turns[i]
            if (face == move[0]) {
                val sum = (done + quarters) % 4
                if (sum == 0) turns.removeAt(i) else turns[i] = face to sum
                return
            }
            // Deux faces opposées se croisent sans effet, les autres non.
            if (Scramble.axis(face.toString()) != Scramble.axis(move)) break
        }
        turns += move[0] to quarters
    }

    /** Nouvel état du cube. Renvoie vrai s'il faut recalculer la distance. */
    fun follow(new: String, move: String? = null): Boolean {
        if (new == state) return false
        if (new == Cube.SOLVED) {
            reset()
            return false
        }
        if (move != null && Cube.applyMove(state, move) == new) turn(move)
        else complete = false                   // mouvements faits pendant une coupure
        state = new
        // En attendant le calcul : un mouvement change la distance de 1 au plus, et rien ne se débloque.
        distance = min(distance + 1, limit)
        score = compute()
        if (!unlocked) score = min(score, UNLOCK - 1)
        return true
    }

    /** Distance calculée pour cet état ; sans effet si le cube a tourné depuis. */
    fun rate(rated: String, value: Int) {
        if (rated != state || state == Cube.SOLVED) return
        distance = value
        score = compute()
        unlocked = score >= if (unlocked) RELOCK else UNLOCK
    }

    private fun compute() = score(state, distance, max(turns.size, distance))

    companion object {
        const val UNLOCK = 75
        const val RELOCK = 70                   // l'écart évite que le bouton clignote quand le score oscille autour du seuil
        const val ORANGE = 50                   // en dessous, le mélange est insuffisant
        private const val SHORT = 12            // solution trop courte : le score reste dans le rouge
        private const val TURNS = 18            // mouvements effectifs attendus

        private val PIECES = Cube.STICKERS.indices.groupBy { Cube.STICKERS[it].position }.values.filter { it.size > 1 }
        private val PAIRS = (0 until 54).flatMap { i ->
            listOfNotNull((i to i + 1).takeIf { i % 3 < 2 }, (i to i + 3).takeIf { i % 9 < 6 })
        }

        /** Désordre visuel, de 0 (résolu) à 1. Un état aléatoire a en moyenne 18 pièces, 40 facettes et 60 paires en désordre. */
        private fun disorder(state: String): Double {
            val displaced = PIECES.count { p -> p.map { state[it] }.toSet() != p.map { Cube.SOLVED[it] }.toSet() }
            val wrong = state.indices.count { state[it] != Cube.SOLVED[it] }
            val broken = PAIRS.count { (a, b) -> state[a] != state[b] }
            return (min(1.0, displaced / 18.0) + min(1.0, wrong / 40.0) + min(1.0, broken / 60.0)) / 3
        }

        fun score(state: String, distance: Int, turns: Int): Int {
            // Les mouvements situés sous SHORT ne rapportent rien : c'est au-delà que le mélange devient difficile.
            val far = ((distance - SHORT + 1) / (Solver.FAR - SHORT + 1.0)).coerceIn(0.0, 1.0)
            val total = (40 * disorder(state) + 40 * far + 20 * min(1.0, turns / TURNS.toDouble()) + 1e-9).toInt()
            return if (distance < SHORT) min(total, ORANGE - 1) else total
        }
    }
}

/** Calcule les distances dans son propre fil ; seul le dernier état demandé compte. emit est appelé depuis ce fil. */
class Estimator(private val log: (String) -> Unit, private val emit: (String, Int) -> Unit) {
    private val worker = Executors.newSingleThreadExecutor { work -> Thread(work, "melange").apply { priority = Thread.MIN_PRIORITY } }
    private val wanted = AtomicReference<Pair<String, Int>?>()
    private var solver: Solver? = null

    init {
        worker.execute {                        // ses tables prennent un instant
            solver = runCatching { Solver() }.onFailure { log("solveur indisponible : $it") }.getOrNull()
        }
    }

    fun ask(state: String, limit: Int) {
        if (wanted.getAndSet(state to limit) == null) worker.execute(::work)
    }

    private fun work() {
        val (state, limit) = wanted.getAndSet(null) ?: return
        // Sans réponse, le chrono resterait bloqué.
        val distance = runCatching { solver?.distance(state, limit) }.onFailure { log("distance de $state : $it") }.getOrNull()
        emit(state, distance ?: limit)
    }

    fun close() {
        worker.shutdown()
    }
}
