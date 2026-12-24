package io.github.mrp1xel.cubissimo

import kotlin.math.min

/**
 * Distance estimée jusqu'au cube résolu (équivalent de src/solver.py).
 *
 * Jusqu'à EXACT mouvements, la distance est exacte : on cherche un point commun entre les états proches du cube et
 * ceux proches du cube résolu. Au-delà, c'est la meilleure solution trouvée en deux phases (méthode de Kociemba).
 * Phase 1 : amener le cube dans le sous-groupe G1 = <U, D, R2, L2, F2, B2>. Phase 2 : le résoudre sans en sortir.
 */
class Solver {
    // --- États à 5 mouvements ou moins du cube résolu, du plus proche au plus lointain : une facette par pièce ---

    private val near = ByteArray((NEAR.last() + 1) * SIZE)      // une ligne de plus, pour l'état en cours d'examen
    private val known = LongArray(1 shl 21)     // table de hachage : empreinte, et distance dans les 3 derniers bits

    init {
        for (k in 0 until SIZE) near[k] = Tracker.KEY[k].toByte()
        remember(0, 0)
        var count = 1
        for (depth in 1 until NEAR.size) {
            val end = count
            for (row in (if (depth == 1) 0 else NEAR[depth - 2]) until end) for (move in MOVES) {
                for (k in 0 until SIZE) near[count * SIZE + k] = move[near[row * SIZE + k].toInt()]
                if (remember(count, depth)) count++
            }
            check(count == NEAR[depth])
        }
    }

    /** Range l'état de cette ligne ; faux s'il était déjà connu. */
    private fun remember(row: Int, depth: Int): Boolean {
        val h = fingerprint(Tracker.IDENTITY, row)
        val slot = slot(h)
        if (known[slot] != 0L) return false
        known[slot] = h or depth.toLong()
        return true
    }

    /** Empreinte de l'état p suivi des mouvements d'une ligne ; les 3 derniers bits sont à zéro. */
    private fun fingerprint(p: Perm, row: Int): Long {
        var h = 0L
        for (k in 0 until SIZE) h += Tracker.WEIGHTS[k * 54 + p[near[row * SIZE + k].toInt()]]
        return h and 7L.inv()
    }

    /** Case de cette empreinte, ou la case vide où elle irait. */
    private fun slot(h: Long): Int {
        var i = (h ushr 43).toInt()
        while (known[i] != 0L && known[i] and 7L.inv() != h) i = (i + 1) and (known.size - 1)
        return i
    }

    /** Distance exacte, ou null au-delà de EXACT mouvements. */
    private fun exact(p: Perm): Int? {
        var best = EXACT + 1
        for (depth in NEAR.indices) {
            for (row in (if (depth == 0) 0 else NEAR[depth - 1]) until NEAR[depth]) {
                val found = known[slot(fingerprint(p, row))]
                if (found != 0L) best = min(best, depth + (found and 7).toInt())
            }
            if (best <= 2 * depth + 1) break    // plus près, il aurait déjà été trouvé
        }
        return best.takeIf { it <= EXACT }
    }

    // --- Coordonnées : numéro du résultat après chacun des mouvements ---

    private val twist = table(2187, MOVES.size) { n, m ->
        val o = digits(n, 3, 8)
        number(3, 7) { (o[CORNER_MOVES[m].piece[it]] + CORNER_MOVES[m].turn[it]) % 3 }
    }
    private val flip = table(2048, MOVES.size) { n, m ->
        val o = digits(n, 2, 12)
        number(2, 11) { (o[EDGE_MOVES[m].piece[it]] + EDGE_MOVES[m].turn[it]) % 2 }
    }
    private val slice = table(495, MOVES.size) { n, m ->
        SLICES.indexOf(mask { SLICES[n] shr EDGE_MOVES[m].piece[it] and 1 == 1 })
    }
    private val corners = permutations(8) { m -> CORNER_MOVES[m].piece }
    private val edges = permutations(8) { m -> EDGE_MOVES[m].piece.copyOf(8) }
    private val middle = permutations(4) { m -> IntArray(4) { EDGE_MOVES[m].piece[8 + it] - 8 } }

    private val twistSlice = prune(twist, slice, MOVES.size)
    private val flipSlice = prune(flip, slice, MOVES.size)
    private val cornersMiddle = prune(corners, middle, G1.size)
    private val edgesMiddle = prune(edges, middle, G1.size)

    /**
     * Nombre de mouvements estimé pour résoudre un état de 54 caractères, au plus FAR.
     * limit = longueur d'une solution déjà connue, par exemple le mélange fait à l'envers.
     */
    fun distance(state: String, limit: Int = FAR): Int {
        val p = requireNotNull(Tracker.toPermOrNull(state)) { "état impossible : $state" }
        val top = min(limit, FAR)
        return exact(p) ?: if (top > EXACT + 1) Search(p, top).run() else top
    }

    private inner class Search(p: Perm, private var best: Int) {
        private val corner = Pieces(p, CORNERS)
        private val edge = Pieces(p, EDGES)
        private val path = IntArray(FAR)
        private var nodes = 0
        private val over get() = nodes > NODES || best == EXACT + 1

        fun run(): Int {
            val t = number(3, 7) { corner.turn[it] }
            val f = number(2, 11) { edge.turn[it] }
            val s = SLICES.indexOf(mask { edge.piece[it] >= 8 })
            var length = 0
            while (length < best && !over) phase1(t, f, s, 0, length++)
            return best
        }

        private fun phase1(t: Int, f: Int, s: Int, done: Int, length: Int) {
            val left = length - done
            if (over || maxOf(twistSlice[t * 495 + s], flipSlice[f * 495 + s]) > left) return
            nodes++
            if (left == 0) {
                // Finir par un mouvement de G1 reviendrait à y être entré plus tôt.
                if (done == 0 || path[done - 1] !in G1) phase2(length)
                return
            }
            val last = if (done == 0) -1 else path[done - 1]
            for (m in MOVES.indices) {
                if (!useful(last, m)) continue
                path[done] = m
                phase1(twist[t * MOVES.size + m].toInt(), flip[f * MOVES.size + m].toInt(), slice[s * MOVES.size + m].toInt(), done + 1, length)
            }
        }

        private fun phase2(length: Int) {
            var c = corner.piece
            var e = edge.piece
            for (i in 0 until length) {
                val cm = CORNER_MOVES[path[i]].piece
                val em = EDGE_MOVES[path[i]].piece
                val before = c
                val beforeE = e
                c = IntArray(8) { before[cm[it]] }
                e = IntArray(12) { beforeE[em[it]] }
            }
            nodes += length
            val a = rank(c)
            val b = rank(e.copyOf(8))
            val m = rank(IntArray(4) { e[8 + it] - 8 })
            // Chaque solution trouvée raccourcit la suivante.
            while (!over && finish(a, b, m, best - 1 - length, -1)) best = length + used
        }

        private var used = 0                    // longueur de la phase 2 trouvée

        private fun finish(c: Int, e: Int, m: Int, left: Int, last: Int, done: Int = 0): Boolean {
            if (over || maxOf(cornersMiddle[c * 24 + m], edgesMiddle[e * 24 + m]) > left) return false
            nodes++
            if (c == 0 && e == 0 && m == 0) {
                used = done
                return true
            }
            for (i in G1.indices) {
                if (useful(last, G1[i]) && finish(
                        corners[c * G1.size + i].toInt() and 0xFFFF, edges[e * G1.size + i].toInt() and 0xFFFF,
                        middle[m * G1.size + i].toInt(), left - 1, G1[i], done + 1,
                    )
                ) return true
            }
            return false
        }
    }

    /** Pièce et orientation à chaque emplacement. */
    private class Pieces(p: Perm, places: List<List<Int>>) {
        val piece = IntArray(places.size) { i -> places.indexOfFirst { p[places[i][0]].toInt() in it } }
        val turn = IntArray(places.size) { i -> places[i].indexOfFirst { p[it].toInt() == places[piece[i]][0] } }
    }

    companion object {
        const val FAR = 17                      // un état aléatoire est à 17 mouvements ou plus : inutile de chercher au-delà
        const val EXACT = 10
        private const val NODES = 700_000       // taille maximale d'une recherche, pour répondre en une fraction de seconde
        private val NEAR = intArrayOf(1, 19, 262, 3502, 46741, 621649)      // nombre d'états à 0, 1, … 5 mouvements ou moins
        private val SIZE = Tracker.KEY.size

        private val MOVES = Tracker.MOVES.values.toList()                   // U U2 U' R R2 R' F…
        private val G1 = MOVES.indices.filter { it / 3 % 3 == 0 || it % 3 == 1 }.toIntArray()

        /** Écarte deux mouvements de suite sur une même face, et l'un des deux ordres pour des faces opposées. */
        private fun useful(last: Int, m: Int) = last < 0 || last / 3 != m / 3 && last / 3 != m / 3 + 3

        // Facettes de chaque pièce : d'abord celle de référence, puis dans le sens horaire. La tranche du milieu est en dernier.
        private val CORNERS = pieces(3)
        private val EDGES = pieces(2)
        private val CORNER_MOVES = MOVES.map { Pieces(it, CORNERS) }
        private val EDGE_MOVES = MOVES.map { Pieces(it, EDGES) }

        private fun pieces(size: Int): List<List<Int>> {
            fun face(i: Int) = Cube.FACES[i / 9]
            return Cube.STICKERS.indices.groupBy { Cube.STICKERS[it].position }.values.filter { it.size == size }.map { piece ->
                val sorted = piece.sortedBy { "UDFBRL".indexOf(face(it)) }  // référence : U ou D, sinon F ou B
                if (size == 2) return@map sorted
                val (a, b, c) = sorted.map { Cube.STICKERS[it].normal }
                val way = a.x * (b.y * c.z - b.z * c.y) - a.y * (b.x * c.z - b.z * c.x) + a.z * (b.x * c.y - b.y * c.x)
                if (way > 0) listOf(sorted[0], sorted[2], sorted[1]) else sorted
            }.sortedBy { face(it[0]) !in "UD" }
        }

        private inline fun mask(chosen: (Int) -> Boolean) = (0 until 12).sumOf { if (chosen(it)) 1 shl it else 0 }

        /** Emplacements possibles des 4 arêtes du milieu ; le numéro 0 est celui du cube résolu. */
        private val SLICES = (0 until 4096).filter { it.countOneBits() == 4 }.sortedDescending()

        /** Toutes les orientations ; la dernière se déduit des autres. */
        private fun digits(n: Int, base: Int, size: Int): IntArray {
            val out = IntArray(size)
            var rest = n
            for (i in 0 until size - 1) {
                out[i] = rest % base
                rest /= base
            }
            out[size - 1] = (base - out.sum() % base) % base
            return out
        }

        private inline fun number(base: Int, size: Int, digit: (Int) -> Int): Int {
            var n = 0
            for (i in size - 1 downTo 0) n = n * base + digit(i)
            return n
        }

        private fun rank(perm: IntArray): Int {
            var n = 0
            for (i in perm.indices) {
                var smaller = 0
                for (j in i + 1 until perm.size) if (perm[j] < perm[i]) smaller++
                n = n * (perm.size - i) + smaller
            }
            return n
        }

        private fun unrank(n: Int, size: Int): IntArray {
            val digits = IntArray(size)
            var rest = n
            for (i in size - 1 downTo 0) {
                digits[i] = rest % (size - i)
                rest /= size - i
            }
            val left = (0 until size).toMutableList()
            return IntArray(size) { left.removeAt(digits[it]) }
        }

        private inline fun table(count: Int, moves: Int, next: (Int, Int) -> Int) =
            ShortArray(count * moves) { next(it / moves, it % moves).toShort() }

        /** Permutations de size pièces après chaque mouvement de G1. */
        private inline fun permutations(size: Int, move: (Int) -> IntArray): ShortArray {
            val sources = G1.map { move(it) }
            val out = ShortArray((1..size).reduce(Int::times) * G1.size)
            for (n in 0 until out.size / G1.size) {
                val perm = unrank(n, size)
                sources.forEachIndexed { i, from -> out[n * G1.size + i] = rank(IntArray(size) { perm[from[it]] }).toShort() }
            }
            return out
        }

        /** Nombre minimal de mouvements pour ramener à zéro deux coordonnées à la fois. */
        private fun prune(a: ShortArray, b: ShortArray, moves: Int): ByteArray {
            val width = b.size / moves
            val out = ByteArray(a.size / moves * width) { 99 }
            val queue = IntArray(out.size)
            out[0] = 0
            var end = 1
            var i = 0
            while (i < end) {
                val from = queue[i++]
                val x = from / width * moves
                val y = from % width * moves
                for (m in 0 until moves) {
                    val to = (a[x + m].toInt() and 0xFFFF) * width + b[y + m]
                    if (out[to] == 99.toByte()) {
                        out[to] = (out[from] + 1).toByte()
                        queue[end++] = to
                    }
                }
            }
            return out
        }
    }
}
