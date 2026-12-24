package io.github.mrp1xel.cubissimo

import java.util.Random

/** Un état est une permutation p : la facette vue en i est celle qui se trouve en p[ i ] sur un cube résolu. */
typealias Perm = ByteArray

/**
 * Suivi de l'état réel du cube malgré les coupures (équivalent de src/tracker.py).
 *
 * Quand le cube perd son alimentation, il redémarre avec un vieil état mémorisé, puis compte correctement.
 * Son état absolu est donc faux après une coupure, mais les différences entre deux lectures restent justes.
 * S'il manque peu de mouvements entre deux morceaux connus, on les déduit : voir docs/PROTOCOLE.md.
 *
 * Si le cube a beaucoup tourné avant le retour de la liaison, son état ne dit plus d'où il est reparti, ni même
 * s'il s'est éteint. On suit alors toutes les explications possibles : une seule peut mener à un cube résolu.
 */
class Tracker {
    private var lastRaw: Perm? = null           // dernier état annoncé par le cube, mouvements compris
    private var boot = IDENTITY                 // état que le cube recharge quand il redémarre
    private var restarts = listOf<Perm>()       // états déjà lus après un redémarrage, proches les uns des autres
    private var fresh = true                    // la prochaine lecture est la première d'une connexion
    private var tracks = listOf<Track>()        // explications possibles, la plus probable d'abord

    val gaps get() = tracks.firstOrNull()?.closed?.size ?: 0

    /** raw = état annoncé par le cube alors qu'il est réellement résolu. */
    fun calibrate(raw: Perm) {
        tracks = listOf(Track(emptyList(), raw, 0))
        lastRaw = raw
    }

    fun disconnected() {
        fresh = true
    }

    fun move(name: String) {
        val raw = lastRaw
        if (fresh || raw == null) return        // l'état lu juste après la connexion inclura ce mouvement
        val m = MOVES.getValue(name)
        lastRaw = mul(raw, m)
        tracks.forEach { it.move(m) }
    }

    fun read(state: String) {
        val raw = toPerm(state)
        val last = lastRaw
        if (last == null) {                     // jamais calibré : on croit le cube
            calibrate(IDENTITY)
            boot = raw
        } else if (fresh && !raw.contentEquals(last)) {
            reconnected(last, raw)
        }
        tracks.forEach { it.read(raw) }
        lastRaw = raw
        fresh = false
    }

    /** Le cube a-t-il redémarré ? Si oui, un nouveau morceau commence après un trou. */
    private fun reconnected(last: Perm, raw: Perm) {
        val atBoot = near(boot, raw)
        val following = near(last, raw)
        val seen = restarts.any { near(it, raw) }
        if (following && !atBoot && !seen) return
        restarts = (restarts + raw).takeLast(4)
        val first = listOf(boot, IDENTITY).firstOrNull { near(it, raw) } ?: if (seen) raw else boot
        val ways = mutableListOf(first to 0)    // point de départ du cube, et doute
        val unsure = !atBoot && (following || !seen)    // le cube a trop tourné pour en être sûr
        if (unsure) {
            for (way in listOf(boot to 1, IDENTITY to 1, raw to 2)) {
                if (ways.none { it.first.contentEquals(way.first) }) ways += way
            }
        }
        // Simple coupure de la liaison. Un cube redémarré sur l'état résolu ne doit pas arrêter le chrono.
        val wait = if (near(IDENTITY, raw)) MIN_MOVES else 0
        val all = tracks.flatMap { t ->
            ways.map { (start, doubt) -> { Track(t.closed + t.current, start, t.doubt + doubt) } to t.doubt + doubt } +
                if (unsure) listOf({ t.unbroken(wait); t } to t.doubt + 1) else emptyList()
        }.sortedBy { it.second }
        // Au-delà, les recherches ralentiraient l'application.
        tracks = all.take(if (gaps < 4) 8 else 3).map { (make, _) -> make() }
    }

    /** Meilleure estimation, exacte tant qu'aucun mouvement n'a été perdu. */
    val state get() = tracks.first().run { toState((closed + current).fold(IDENTITY, ::mul)) }

    fun solved() = tracks.any { it.solved() }

    /** Une explication possible des coupures : des morceaux connus, séparés par des trous. */
    private class Track(val closed: List<Perm>, private val anchor: Perm, var doubt: Int) {
        var current = IDENTITY                  // morceau en cours, qui commence à l'état annoncé anchor
            private set
        private var count = 0
        private var wait = if (closed.isEmpty()) 0 else MIN_MOVES     // mouvements à voir avant de conclure
        private var left: Hashes? = null
        private var right = ByteArray(0)        // une facette par pièce : KEY.size octets par ligne

        init {
            if (closed.size in 1..MAX_GAPS) {
                val half = (closed.size + 1) / 2
                // closed[0]·X·closed[1]·X … X = current⁻¹ ; on coupe le produit en deux moitiés comparables
                left = Hashes(products(closed.take(half) + IDENTITY))
                val rows = products(listOf(IDENTITY) + closed.drop(half).reversed().map(::inv) + IDENTITY)
                right = ByteArray(rows.size / 54 * KEY.size) { rows[it / KEY.size * 54 + KEY[it % KEY.size]] }
            }
        }

        fun move(m: Perm) {
            current = mul(current, m)
            count++
        }

        fun read(raw: Perm) {
            current = mul(inv(anchor), raw)
        }

        /** La liaison a été coupée, mais le cube a continué à compter. */
        fun unbroken(moves: Int) {
            doubt++
            count = 0
            if (closed.isEmpty()) wait = moves
        }

        fun solved(): Boolean {
            if (count < wait) return false
            if (closed.isEmpty()) return current.contentEquals(IDENTITY)
            val known = left ?: return false
            val back = inv(current)
            for (row in right.indices step KEY.size) {
                var h = 0L
                for (k in KEY.indices) h += WEIGHTS[k * 54 + back[right[row + k].toInt()]]
                if (h in known) return true
            }
            return false
        }
    }

    /** Ensemble d'empreintes : un filtre évite presque toutes les recherches dans le tableau trié. */
    private class Hashes(rows: ByteArray) {
        private val sorted = LongArray(rows.size / 54) { hash(rows, it * 54) }.apply { sort() }
        private val filter = LongArray(1 shl 16).also { f ->
            for (h in sorted) f[slot(h)] = f[slot(h)] or (1L shl (h and 63).toInt())
        }

        private fun slot(h: Long) = (h ushr 48).toInt()

        operator fun contains(h: Long) =
            filter[slot(h)] ushr (h and 63).toInt() and 1L == 1L && sorted.binarySearch(h) >= 0
    }

    companion object {
        private const val HALF = 3              // mouvements perdus retrouvables : 2 × HALF au total
        private const val MIN_MOVES = 8         // trop près d'une coupure, plusieurs explications seraient possibles
        private const val MAX_GAPS = 12         // au-delà, la recherche serait trop lourde pour un téléphone

        val IDENTITY: Perm = ByteArray(54) { it.toByte() }

        private fun mul(p: Perm, q: Perm): Perm = ByteArray(54) { p[q[it].toInt()] }

        private fun inv(p: Perm): Perm = ByteArray(54).also { r -> p.forEachIndexed { i, x -> r[x.toInt()] = i.toByte() } }

        internal val MOVES: Map<String, Perm> = buildMap {
            for ((face, turn) in Cube.TURNS) {
                var p = IDENTITY
                for (suffix in listOf("", "2", "'")) {
                    p = mul(p, turn)
                    put(face + suffix, p)
                }
            }
        }

        private val PIECES = Cube.STICKERS.indices.groupBy { Cube.STICKERS[it].position }.values
        private val HOME = PIECES.flatMap { piece ->
            val colors = piece.map { Cube.SOLVED[it] }.toSet()
            piece.map { (colors to Cube.SOLVED[it]) to it.toByte() }
        }.toMap()

        /** null si les couleurs lues ne forment pas un vrai cube. */
        fun toPermOrNull(state: String): Perm? {
            val r = ByteArray(54)
            for (piece in PIECES) {
                val colors = piece.map { state[it] }.toSet()
                for (i in piece) r[i] = HOME[colors to state[i]] ?: return null
            }
            return r.takeIf { it.toSet().size == 54 }      // sinon une même pièce apparaît deux fois
        }

        private fun toPerm(state: String) = requireNotNull(toPermOrNull(state)) { "état impossible : $state" }

        private fun toState(p: Perm) = String(CharArray(54) { Cube.SOLVED[p[it].toInt()] })

        internal val KEY = PIECES.filter { it.size > 1 }.map { it.min() }.toIntArray()   // une facette par pièce suffit
        internal val WEIGHTS = Random(1).let { r -> LongArray(KEY.size * 54) { r.nextLong() } }

        private fun hash(rows: ByteArray, start: Int): Long {
            var h = 0L
            for (k in KEY.indices) h += WEIGHTS[k * 54 + rows[start + KEY[k]]]
            return h
        }

        /** États à exactement 0, 1, … HALF mouvements du cube résolu. */
        private val LAYERS: List<List<Perm>> = buildList {
            add(listOf(IDENTITY))
            val seen = hashSetOf(hash(IDENTITY, 0))
            repeat(HALF) {
                add(last().flatMap { p -> MOVES.values.map { mul(p, it) } }.filter { seen.add(hash(it, 0)) })
            }
        }
        private val BALL = LAYERS.flatten()
        private val BALL_HASHES = BALL.mapTo(HashSet()) { hash(it, 0) }

        /** b est-il à 6 mouvements ou moins de a ? */
        private fun near(a: Perm, b: Perm): Boolean {
            val d = mul(inv(a), b)
            return BALL.any { hash(mul(d, it), 0) in BALL_HASHES }
        }

        /** Tous les produits known[0]·X·known[1]·X…, avec HALF mouvements inconnus au plus en tout ; 54 octets par ligne. */
        private fun products(known: List<Perm>): ByteArray {
            var levels = List(HALF + 1) { if (it == 0) known[0] else ByteArray(0) }
            for (k in known.drop(1)) {
                val steps = LAYERS.map { layer -> layer.map { mul(it, k) } }
                levels = List(HALF + 1) { w ->
                    val out = ByteArray((0..w).sumOf { levels[w - it].size * steps[it].size })
                    var o = 0
                    for (a in 0..w) {
                        val rows = levels[w - a]
                        for (row in rows.indices step 54) for (step in steps[a]) for (i in 0 until 54) {
                            out[o++] = rows[row + step[i]]
                        }
                    }
                    out
                }
            }
            return levels.reduce(ByteArray::plus)
        }
    }
}
