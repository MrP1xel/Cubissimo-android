package io.github.mrp1xel.cubissimo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.LocalDate
import java.util.IdentityHashMap
import java.util.Locale

/** État de la liaison ; tout sauf READY veut dire que le cube n'est pas connecté. */
enum class LinkStatus(val label: String, val advice: String) {
    PERMISSION("Bluetooth non autorisé", "Autorise l'accès Bluetooth pour trouver ton cube"),
    BLUETOOTH_OFF("Bluetooth désactivé", "Active le Bluetooth du téléphone"),
    LOCATION_OFF("Localisation désactivée", "Active la localisation : cette version d'Android l'exige pour chercher le cube"),
    SCAN("Recherche du cube…", "Tourne une face pour réveiller le cube"),
    CONNECT("Connexion…", "Connexion au cube…"),
    READY("Cube connecté", ""),
}

/** Événement de la liaison Bluetooth ; at = instant de réception, en secondes. */
sealed interface CubeEvent {
    data class Status(val status: LinkStatus) : CubeEvent
    data class Move(val move: String, val at: Double) : CubeEvent
    data class State(val state: String, val at: Double) : CubeEvent
    data class Battery(val percent: Int) : CubeEvent
}

enum class Medal(val label: String) { GOLD("Médaille d'or"), SILVER("Médaille d'argent"), BRONZE("Médaille de bronze") }

enum class StepState { TODO, NEXT, DONE }
data class ScrambleStep(val move: String, val state: StepState)

data class TimeRow(
    val solve: Solve,
    val number: Int,
    val time: String,
    val detail: String,
    val moves: String,
    val speed: String,
    val medal: Medal?,                          // les trois meilleurs temps
    val points: String,
    val fewest: Boolean,                        // moins de mouvements
    val last: Boolean,                          // partie la plus récente
)

data class Average(val time: String = "–", val moves: String = "– coups")

data class TimesUi(
    val view: String = "",
    val personal: List<String> = emptyList(),
    val best: String = "–",
    val fewest: String = "–",
    val fewestNumber: Int? = null,              // la partie qui a demandé le moins de mouvements
    val overall: Average = Average(),
    val average5: Average = Average(),
    val average15: Average = Average(),
    val count: Int = 0,
    val rows: List<TimeRow> = emptyList(),
)

enum class Tone { RED, ORANGE, GREEN }

data class MixUi(
    val score: Int = 0,
    val tone: Tone = Tone.RED,
    val verdict: String = "En attente du cube",
    val active: Boolean = false,
    val unlocked: Boolean = false,
)

data class GameUi(
    val status: LinkStatus = LinkStatus.SCAN,
    val battery: Int? = null,
    val alert: String = "",
    val startedAt: Double? = null,
    val elapsed: Double = 0.0,
    val message: String = "",
    val ready: Boolean = false,
    val scramble: List<ScrambleStep> = emptyList(),
    val cube: String? = null,
    val mix: MixUi = MixUi(),
    val canGo: Boolean = false,
    val armed: Boolean = false,                 // le chrono partira au premier mouvement
    val calibrated: Boolean = false,
    val fireworks: Int = 0,                     // change à chaque record battu ; 0 = rien à fêter
    val champion: Boolean = false,              // record de temps et de coups battus par la même partie
    val finished: Int = 0,                      // change à chaque partie finie : sa ligne clignote
    val times: TimesUi = TimesUi(),
) {
    val running get() = startedAt != null
    val connected get() = status == LinkStatus.READY
}

/** Règles de l'application, sans Android : reçoit les événements du cube et les gestes, publie ce qu'il faut afficher. */
class Game(
    folder: File,
    private val clock: () -> Double,
    private val estimate: (state: String, limit: Int) -> Unit,  // la réponse arrive par onDistance
    private val resetSolved: () -> Unit,
) {
    private val settings = Settings(folder)
    val session = Session(folder, clock)
    private var status = LinkStatus.SCAN
    private var battery: Int? = null
    private var waitingReset = false            // réinitialisation demandée, en attente de confirmation
    private var needReset = false               // à demander dès que le cube sera reconnecté
    private var armed = false                   // le chrono partira au premier mouvement
    private var view = FIXED[0]
    private var record: Solve? = null           // dernier temps s'il a battu un record
    private var champion = false
    var onChange: () -> Unit = {}               // le joueur a ajouté, pénalisé ou supprimé un temps
    private var praise = ""                     // et la phrase qui le dit
    private var records = 0
    private var finished = 0
    private var fireworks = 0
    private var times = TimesUi()
    internal var scramble = Scramble()
    private val mix = Mix()

    private val _ui = MutableStateFlow(GameUi())
    val ui: StateFlow<GameUi> = _ui.asStateFlow()
    private val _dark = MutableStateFlow(settings.dark)
    val dark: StateFlow<Boolean?> = _dark.asStateFlow()

    init {
        refreshTimes()
        refresh()
    }

    // --- Cube ---

    fun onEvent(event: CubeEvent) {
        val s = session
        val count = s.solves.size
        when (event) {
            is CubeEvent.Status -> {
                status = event.status
                s.setConnected(status == LinkStatus.READY)
                if (!s.connected) {
                    armed = false               // le premier mouvement pourrait passer inaperçu
                    needReset = needReset || waitingReset
                    waitingReset = false
                } else if (needReset) {
                    askReset()
                }
            }
            is CubeEvent.Battery -> battery = event.percent
            is CubeEvent.Move -> {
                if (armed) start(event.at)
                s.onMove(event.move, event.at)
            }
            is CubeEvent.State -> {
                if (Tracker.toPermOrNull(event.state) == null) return     // lecture abîmée : la suivante arrive dans 2 s
                s.onState(event.state, event.at)
                if (waitingReset && event.state == Cube.SOLVED) {
                    waitingReset = false
                    s.calibrate()
                }
            }
        }
        if (s.solves.size != count) {
            afterSolve()
            onChange()
        }
        followMix((event as? CubeEvent.Move)?.move)
        refresh()
    }

    /** Met à jour le score de mélange. Pendant le chrono, il garde sa valeur de départ. */
    private fun followMix(move: String? = null) {
        val cube = session.state
        if (!session.calibrated || cube == null) mix.reset()
        else if (!session.running && mix.follow(cube, move)) estimate(cube, mix.limit)
    }

    fun onDistance(state: String, distance: Int) {
        if (!session.running) mix.rate(state, distance)
        refresh()
    }

    /** Le chrono reste bloqué tant que le cube n'est pas assez mélangé. */
    private val canGo get() = session.canGo && mix.unlocked

    private fun askReset() {
        needReset = !session.connected
        waitingReset = session.connected
        if (session.connected) resetSolved()
    }

    // --- Gestes ---

    /** Le grand bouton : démarre le chrono, ou l'arrête à la main. */
    fun onMain() {
        if (session.running) onSolved() else if (start(clock())) refresh()
    }

    private fun start(now: Double): Boolean {
        armed = false
        if (!canGo || !session.go(now, mix.score)) return false
        fireworks = 0
        return true
    }

    /** « Cube mélangé » : le chrono partira au premier mouvement. Un second appui annule. */
    fun onArm() {
        armed = !armed && canGo
        refresh()
    }

    fun onCancel() {
        session.cancel()
        followMix()
        refresh()
    }

    /** Le joueur affirme que le cube est résolu : fin manuelle si le chrono tourne. */
    fun onSolved() {
        armed = false
        if (session.running) {
            session.finish()
            afterSolve()
            onChange()
        } else {
            session.clearResult()
        }
        askReset()
        followMix()
        refresh()
    }

    fun newScramble() {
        scramble = Scramble()
        refresh()
    }

    /** S'applique au dernier temps de la liste affichée. */
    fun penalize(penalty: String) {
        val solve = visibleSolves().lastOrNull() ?: return
        if (session.running) return
        session.penalize(solve, penalty)
        refreshTimes()
        refresh()
        onChange()
    }

    fun delete(solve: Solve) {
        session.delete(solve)
        refreshTimes()
        refresh()
        onChange()
    }

    /** Des temps d'un autre appareil arrivent, peut-être dans des sessions inconnues ici. */
    fun absorb(document: String) {
        val known = session.solves.mapNotNull { it.session }.toSet()
        if (!session.absorb(document)) return
        val new = session.solves.mapNotNull { it.session }.toSet() - known - settings.sessions.toSet() - FIXED.toSet()
        if (new.isNotEmpty()) settings.sessions += new.sorted()
        refreshTimes()
        refresh()
    }

    fun setDark(value: Boolean) {
        settings.dark = value
        _dark.value = value
    }

    // --- Sessions ---

    fun show(name: String) {
        view = name
        session.name = name.takeIf { it !in FIXED }
        refreshTimes()
        refresh()
    }

    fun addSession(text: String) {
        val name = text.trim().take(40)
        if (name.isEmpty()) return
        if (name !in FIXED && name !in settings.sessions) settings.sessions += name
        show(name)
    }

    /** Ses temps restent dans « Tous les temps ». */
    fun removeSession(name: String) {
        settings.sessions -= name
        show(if (view == name) FIXED[0] else view)
    }

    fun visibleSolves(): List<Solve> = when (view) {
        "Aujourd'hui" -> solvesOf(LocalDate.now())
        "Hier" -> solvesOf(LocalDate.now().minusDays(1))
        "Tous les temps" -> session.solves
        else -> session.solves.filter { it.session == view }
    }

    private fun solvesOf(day: LocalDate) = session.solves.filter { it.date.startsWith(day.toString()) }

    fun exportText() = export(visibleSolves(), view)

    fun exportName(): String {
        val name = view.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), "-").trim('-').ifEmpty { "session" }
        return "cubissimo-$name-${LocalDate.now()}.cub"
    }

    /** À appeler au retour dans l'application : « Aujourd'hui » a pu changer de jour. */
    fun onResume() {
        refreshTimes()
        refresh()
    }

    // --- Affichage ---

    private fun afterSolve() {
        finished++
        scramble = Scramble()
        if (view == "Hier" || view == "Tous les temps") show(FIXED[0])  // sinon le nouveau temps irait dans une autre liste
        refreshTimes()
        val last = session.last
        // Il faut un temps à battre : le tout premier d'une liste n'est pas un exploit.
        val lists = listOf(visibleSolves(), session.solves)
        val faster = lists.any { it.size > 1 && best(it) === last }
        val shorter = lists.any { countable(it).size > 1 && fewest(it) === last }
        if (last != null && (faster || shorter)) {
            record = last
            champion = faster && shorter
            praise = when {
                champion -> "SUPER VAINQUEUR — RECORD DE TEMPS ET DE COUPS !"
                faster -> "BRAVO — NOUVEAU MEILLEUR TEMPS !"
                else -> "BRAVO — RECORD DU MOINS DE COUPS : ${last.moves} MOUVEMENTS !"
            }
            fireworks = ++records
        }
    }

    /** Phrase d'état, et si elle doit ressortir en vert. */
    private fun message(): Pair<String, Boolean> {
        val s = session
        val last = s.last
        return when {
            s.running && s.dropped -> "C'EST PARTI — ${s.moves} MOUVEMENTS\nAprès une coupure, appuie sur « J'ai fini » si le chrono ne s'arrête pas" to false
            s.running -> "C'EST PARTI — ${s.moves} MOUVEMENTS" to false
            status == LinkStatus.PERMISSION || status == LinkStatus.BLUETOOTH_OFF || status == LinkStatus.LOCATION_OFF -> status.advice to false
            needReset -> "Garde le cube résolu, j'attends la reconnexion" to false
            !s.connected -> status.advice to false
            waitingReset -> "Lecture de l'état du cube…" to false
            !s.calibrated -> "Résous le cube, puis appuie sur « Mon cube est résolu »" to false
            armed -> "PRÊT — DÉPART AU PREMIER MOUVEMENT" to true
            s.canGo && !mix.unlocked -> "Continue à mélanger pour débloquer le chrono" to false
            s.canGo && s.tracker.gaps > 0 -> "PRÊT À DÉMARRER\nLe cube s'est éteint, l'affichage peut être décalé" to true
            s.canGo -> "PRÊT À DÉMARRER" to true
            last != null && last === record -> praise to true
            last != null -> "RÉSOLU — ${place(last)}${if (last.approximate) ", fin vue après une coupure" else ""}" to true
            else -> "Cube résolu, à toi de le mélanger" to false
        }
    }

    private fun place(solve: Solve): String {
        val rank = times.rows.indexOfFirst { it.solve === solve } + 1
        return if (rank == 0) "temps enregistré" else "$rank${if (rank == 1) "er" else "e"} temps sur ${times.count}"
    }

    private fun mixUi(): MixUi {
        val s = session
        val active = s.calibrated && s.connected
        return MixUi(
            score = mix.score,
            // Vert tant que le chrono est débloqué, même si le score redescend un peu sous le seuil.
            tone = if (mix.unlocked) Tone.GREEN else if (mix.score >= Mix.ORANGE) Tone.ORANGE else Tone.RED,
            verdict = when {
                s.running -> "Chrono en cours"
                !active -> "En attente du cube"
                mix.unlocked -> "Prêt — chrono débloqué"
                else -> "Continue à mélanger"
            },
            active = active,
            unlocked = mix.unlocked,
        )
    }

    private fun refresh() {
        val s = session
        val cube = s.state
        if (s.calibrated && cube != null && !s.running) scramble.follow(cube)
        val follow = s.calibrated && !scramble.off && !s.running
        val (message, ready) = message()
        val power = battery
        _ui.value = GameUi(
            status = status,
            battery = power,
            alert = when {
                s.running && !s.connected -> "Coupure du cube : le chrono continue, reconnexion en cours…"
                power != null && power <= 30 -> "Pile du cube faible ($power %) : change-la, cela peut causer des coupures"
                else -> ""
            },
            startedAt = s.started,
            elapsed = s.elapsed,
            message = message,
            ready = ready,
            scramble = scramble.moves.mapIndexed { i, move ->
                ScrambleStep(move, when {
                    follow && i < scramble.done -> StepState.DONE
                    follow && i == scramble.done -> StepState.NEXT
                    else -> StepState.TODO
                })
            },
            cube = cube,
            mix = mixUi(),
            canGo = canGo,
            armed = armed,
            calibrated = s.calibrated,
            fireworks = fireworks,
            champion = champion,
            finished = finished,
            times = times,
        )
    }

    private fun refreshTimes() {
        val solves = visibleSolves()
        val record = best(solves)
        val short = fewest(solves)
        val podium = medals(solves)
        // Numéro de partie, dans l'ordre où elles ont été jouées ; deux parties identiques restent distinctes.
        val numbers = IdentityHashMap<Solve, Int>()
        solves.forEachIndexed { i, solve -> numbers[solve] = i + 1 }
        times = TimesUi(
            view = view,
            personal = settings.sessions,
            best = fmt(record?.value),
            fewest = short?.moves?.toString() ?: "–",
            fewestNumber = short?.let(numbers::get),
            overall = averages(overall(solves), averageMoves(solves)),
            average5 = averages(average(solves, 5), averageMoves(solves, 5)),
            average15 = averages(average(solves, 15), averageMoves(solves, 15)),
            count = solves.size,
            rows = ranked(solves).map { row(numbers.getValue(it), it, podium.indexOfFirst { best -> best === it }, it === short, it === solves.last()) },
        )
    }

    private fun averages(time: Double?, moves: Double?) =
        Average(fmt(time), (moves?.let { String.format(Locale.FRENCH, "%.1f", it) } ?: "–") + " coups")

    private fun row(number: Int, solve: Solve, rank: Int, fewest: Boolean, last: Boolean): TimeRow {
        val d = solve.date
        return TimeRow(
            solve = solve,
            number = number,
            time = (if (solve.approximate) "≈ " else "") + fmt(solve.value) + (if (solve.penalty == "+2") " (+2)" else ""),
            detail = "${d.substring(8, 10)}/${d.substring(5, 7)}/${d.substring(0, 4)} à ${d.substring(11, 16)}" +
                (if (solve.manual) ", arrêté à la main" else "") + (if (solve.dropped) ", avec coupure" else ""),
            // Après une coupure, des mouvements manquent : le total est un minimum et la vitesse serait fausse.
            moves = "${solve.moves}" + if (solve.dropped) "+" else "",
            speed = if (solve.dropped || solve.time == 0.0) "–" else String.format(Locale.FRENCH, "%.2f", solve.moves / solve.time),
            medal = Medal.entries.getOrNull(rank),
            points = pointsText(solve),
            fewest = fewest,
            last = last,
        )
    }

    companion object {
        val FIXED = listOf("Aujourd'hui", "Hier", "Tous les temps")
    }
}
