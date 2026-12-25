package io.github.mrp1xel.cubissimo

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

/** Fusion des temps de plusieurs appareils, sans réseau. Même règle et même document que src/sync.py sous Linux. */
object Sync {
    private const val FORMAT = "cubissimo-sync"

    /** Identifie une partie sur tous les appareils : ces trois valeurs ne changent jamais. */
    fun key(solve: Solve) = "${solve.date}|${(solve.time * 100).roundToLong()}|${solve.moves}"

    fun document(solves: List<Solve>, deleted: Map<String, Long>): String = JSONObject()
        .put("format", FORMAT).put("version", 1)
        .put("resolutions", JSONArray(solves.map { it.toJson() })).put("supprimes", JSONObject(deleted)).toString()

    /**
     * Réunit nos temps et ceux d'un document reçu : temps par date, et suppressions.
     * Une suppression est définitive. Si une pénalité diffère, la modification la plus récente gagne.
     * Nos propres objets sont gardés tels quels tant que l'autre appareil n'a rien de plus récent.
     */
    fun merge(solves: List<Solve>, deleted: Map<String, Long>, document: String): Pair<List<Solve>, Map<String, Long>> {
        val other = JSONObject(document)
        require(other.optString("format") == FORMAT && other.optInt("version") == 1) { "document de synchronisation inconnu" }
        val all = readDeleted(other.getJSONObject("supprimes")) + deleted
        val array = other.getJSONArray("resolutions")
        val found = LinkedHashMap<String, Solve>()
        for (solve in solves + List(array.length()) { Solve.fromJson(array.getJSONObject(it)) }) {
            val key = key(solve)
            val known = found[key]
            if (key !in all && (known == null || AGE.compare(solve, known) > 0)) found[key] = solve
        }
        return found.values.sortedBy { it.date } to all
    }

    fun readDeleted(o: JSONObject): Map<String, Long> = o.keys().asSequence().associateWith(o::getLong)

    private val AGE = compareBy<Solve>({ it.modified }, { it.penalty.orEmpty() })
}
