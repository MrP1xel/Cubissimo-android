package io.github.mrp1xel.cubissimo

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private const val DIGITS = "tnum"       // chiffres de même largeur : le chrono ne tremble pas
private val ROUND = RoundedCornerShape(12.dp)

@Composable
fun MainScreen(
    ui: GameUi, dark: Boolean, snackbar: SnackbarHostState, game: Game,
    onFix: () -> Unit, onExport: () -> Unit, onJournal: () -> Unit, account: Account? = null,
    identify: suspend () -> String = { "" },
) {
    val online = account?.ui?.collectAsState()?.value ?: AccountUi()
    var signing by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var flat by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var celebrated by rememberSaveable { mutableIntStateOf(0) }
    var shown by rememberSaveable { mutableIntStateOf(0) }      // dernière partie dont la ligne a clignoté

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg)) {
        val wide = maxWidth >= 700.dp           // tablette, ou téléphone à l'horizontale
        Scaffold(
            containerColor = colors.bg,
            topBar = { TopBar(ui, dark, online, game, onExport, onJournal, { signing = true }.takeIf { online.available }) { naming = true } },
            bottomBar = {
                if (!wide && !ui.running) NavigationBar(containerColor = colors.bar) {
                    Tab(page == 0, R.drawable.ic_timer, "Chrono") { page = 0 }
                    Tab(page == 1, R.drawable.ic_list, "Temps") { page = 1 }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            val inside = Modifier.padding(padding).fillMaxSize()
            when {
                wide -> Row(inside) {
                    TimerPage(ui, game, flat, { flat = it }, onFix, Modifier.weight(1.2f))
                    TimesPage(ui, game, online.status, shown, { shown = it }, { naming = true }, Modifier.weight(1f))
                }
                ui.running || page == 0 -> TimerPage(ui, game, flat, { flat = it }, onFix, inside)
                else -> TimesPage(ui, game, online.status, shown, { shown = it }, { naming = true }, inside)
            }
        }
        Fireworks(ui.fireworks, ui.champion, celebrated, { celebrated = it }, Modifier.fillMaxSize())
    }
    if (signing && account != null) AccountDialog(online, account, identify) { signing = false }
    if (naming) SessionDialog({ naming = false }) { naming = false; page = 1; game.addSession(it) }
}

@Composable
private fun RowScope.Tab(selected: Boolean, icon: Int, text: String, onClick: () -> Unit) {
    NavigationBarItem(selected, onClick, icon = { Icon(painterResource(icon), null) }, label = { Text(text) })
}

@Composable
private fun TopBar(
    ui: GameUi, dark: Boolean, online: AccountUi, game: Game,
    onExport: () -> Unit, onJournal: () -> Unit, onAccount: (() -> Unit)?, onSession: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.background(colors.bar)) {
        Row(
            Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(if (dark) R.drawable.logo_sombre else R.drawable.logo_clair), null, Modifier.size(32.dp))
            Column(Modifier.widthIn(max = 150.dp).padding(start = 10.dp)) {
                Text("Cubissimo", maxLines = 1, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                online.name?.let { Text(it, color = colors.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(Modifier.weight(1f).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                Text(
                    "● " + ui.status.label, color = if (ui.connected) colors.good else colors.dim,
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                ui.battery?.let { Text("Pile $it %", color = colors.dim, fontSize = 12.sp) }
            }
            if (online.name != null && onAccount != null) IconButton(onAccount, enabled = !ui.running) { Avatar(online, 32.dp) }
            Box {
                IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_more), "Menu", tint = colors.text) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun entry(text: String, enabled: Boolean = true, action: () -> Unit) =
                        DropdownMenuItem({ Text(text) }, { menu = false; action() }, enabled = enabled)
                    entry(if (dark) "Thème clair" else "Thème sombre") { game.setDark(!dark) }
                    onAccount?.let { entry("Compte en ligne", !ui.running, it) }
                    entry("Nouvelle session", !ui.running, onSession)
                    entry("Exporter « ${ui.times.view} »", ui.times.count > 0 && !ui.running, onExport)
                    entry("Enregistrer le journal du cube", !ui.running, onJournal)
                }
            }
        }
        HorizontalDivider(color = colors.line)
    }
}

// --- Chrono ---

@Composable
private fun TimerPage(ui: GameUi, game: Game, flat: Boolean, onFlat: (Boolean) -> Unit, onFix: () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val screen = maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = screen).padding(16.dp),
            Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            val small = screen < 560.dp         // petit téléphone, ou à l'horizontale : le bouton doit rester visible
            if (!ui.running) ScrambleCard(ui.scramble, small)
            Chrono(ui, small)
            // La jauge est alors plus bas dans la page : le score se lit ici.
            val score = if (small && ui.mix.score > 0 && !ui.mix.unlocked) " (${ui.mix.score} %)" else ""
            Text(
                ui.message + score, color = if (ui.ready) colors.good else colors.dim, fontSize = 15.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            if (ui.alert.isNotEmpty()) {
                Text(ui.alert, color = colors.bad, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            if (ui.running) RunningButtons(game) else IdleButtons(ui, game, onFix)
            CubeCard(ui, flat, onFlat)
            if (!ui.running) Stats(ui.times)
        }
    }
}

@Composable
private fun ScrambleCard(steps: List<ScrambleStep>, small: Boolean) {
    val good = colors.good
    val lines = steps.chunked((steps.size + 1) / 2).map { half ->
        buildAnnotatedString {
            half.forEachIndexed { i, step ->
                if (i > 0) append("  ")
                val style = when (step.state) {
                    StepState.DONE -> SpanStyle(color = good)
                    StepState.NEXT -> SpanStyle(fontWeight = FontWeight.ExtraBold, textDecoration = TextDecoration.Underline)
                    StepState.TODO -> SpanStyle()
                }
                withStyle(style) { append(step.move) }
            }
        }
    }
    Card(Modifier.fillMaxWidth(), Alignment.CenterHorizontally) {
        for (line in lines) Text(line, color = colors.text, fontSize = if (small) 14.sp else 17.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Chrono(ui: GameUi, small: Boolean) {
    var seconds by remember(ui.startedAt, ui.elapsed) {
        mutableDoubleStateOf(ui.startedAt?.let { now() - it } ?: ui.elapsed)
    }
    LaunchedEffect(ui.startedAt) {
        val start = ui.startedAt ?: return@LaunchedEffect
        while (true) withFrameNanos { seconds = now() - start }
    }
    val size = when {
        small -> 60
        seconds >= 600 -> 68
        seconds >= 60 -> 80
        else -> 100
    }
    Text(
        fmt(seconds), Modifier.semantics { if (ui.running) contentDescription = "Chrono en marche" },
        color = if (ui.running) colors.accent else colors.text, maxLines = 1, softWrap = false,
        style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.04).sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = DIGITS),
    )
}

/** Boutons géants : on lâche le cube et on appuie sans viser. */
@Composable
private fun RunningButtons(game: Game) {
    Primary("J'ai fini", Modifier.fillMaxWidth().height(120.dp), size = 26) { game.onMain() }
    Secondary("Annuler", Modifier.heightIn(min = 48.dp)) { game.onCancel() }
}

@Composable
private fun IdleButtons(ui: GameUi, game: Game, onFix: () -> Unit) {
    val wide = Modifier.fillMaxWidth().height(60.dp)
    when (ui.status) {
        LinkStatus.PERMISSION -> Primary("Autoriser le Bluetooth", wide, onClick = onFix)
        LinkStatus.BLUETOOTH_OFF -> Primary("Activer le Bluetooth", wide, onClick = onFix)
        LinkStatus.LOCATION_OFF -> Primary("Activer la localisation", wide, onClick = onFix)
        else -> {
            // Tant que le cube n'a pas appris l'état résolu, c'est la première chose à faire.
            if (ui.connected && !ui.calibrated) {
                Primary("Mon cube est résolu", wide) { game.onSolved() }
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    val half = Modifier.weight(1f).height(60.dp)
                    Primary("Démarrer", half, ui.canGo) { game.onMain() }
                    if (ui.armed) Primary("Annuler", half) { game.onArm() }
                    else Secondary("Cube mélangé", half, ui.canGo) { game.onArm() }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Secondary("Nouveau mélange", Modifier.weight(1f)) { game.newScramble() }
        if (ui.connected && ui.calibrated) Secondary("Mon cube est résolu", Modifier.weight(1f)) { game.onSolved() }
    }
}

@Composable
private fun CubeCard(ui: GameUi, flat: Boolean, onFlat: (Boolean) -> Unit) {
    val line by animateColorAsState(if (ui.canGo) colors.goodBar else colors.line, tween(RING))
    Box(Modifier.fillMaxWidth()) {
        Card(Modifier.fillMaxWidth(), Alignment.CenterHorizontally, BorderStroke(if (ui.canGo) 3.dp else 1.dp, line)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!flat, { onFlat(false) }, { Text("Vue 3D") })
                FilterChip(flat, { onFlat(true) }, { Text("Patron") })
            }
            CubeView(ui.cube, flat, Modifier.fillMaxWidth().height(200.dp).ring(ui.mix.unlocked, colors.goodBar))
            Gauge(ui.mix)
        }
        AnimatedVisibility(ui.canGo, Modifier.align(Alignment.TopEnd).padding(12.dp), fadeIn(tween(RING)), fadeOut(tween(RING))) {
            Icon(
                painterResource(R.drawable.ic_check), "Cube bien mélangé",
                Modifier.size(36.dp).clip(CircleShape).background(colors.goodBar).padding(7.dp), Color.White,
            )
        }
    }
}

// --- Temps ---

@Composable
private fun TimesPage(
    ui: GameUi, game: Game, status: String, shown: Int, onShown: (Int) -> Unit, onSession: () -> Unit, modifier: Modifier,
) {
    val times = ui.times
    val list = rememberLazyListState()
    val glow = remember { Animatable(0f) }
    LaunchedEffect(ui.finished) {
        if (ui.finished == shown) return@LaunchedEffect
        onShown(ui.finished)
        val row = times.rows.indexOfFirst { it.last }
        if (row < 0) return@LaunchedEffect
        val top = if (status.isEmpty()) 4 else 5                    // éléments avant la première ligne
        list.scrollToItem(top + row, -list.layoutInfo.viewportSize.height / 3)
        try {
            repeat(BLINKS) {
                glow.animateTo(1f, tween(400))
                glow.animateTo(0f, tween(400))
            }
        } finally {
            withContext(NonCancellable) { glow.snapTo(0f) }
        }
    }
    var deleting by remember { mutableStateOf<TimeRow?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    LazyColumn(modifier, list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Game.FIXED + times.personal) { name ->
                    FilterChip(name == times.view, { game.show(name) }, { Text(name) }, enabled = !ui.running)
                }
                item { FilterChip(false, onSession, { Text("+ Session") }, enabled = !ui.running) }
            }
        }
        if (status.isNotEmpty()) item { Text(status, color = colors.dim, fontSize = 13.sp) }
        item { Stats(times) }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                val enabled = times.count > 0 && !ui.running
                Secondary("+2", Modifier.weight(1f), enabled) { game.penalize("+2") }
                Secondary("DNF", Modifier.weight(1f), enabled) { game.penalize("DNF") }
            }
            Text(
                "Pour le dernier temps. +2 : ajoute 2 secondes, si une face est restée mal alignée. " +
                    "DNF : résolution non terminée. Réappuie pour annuler.",
                Modifier.padding(top = 6.dp), color = colors.dim, fontSize = 13.sp,
            )
        }
        if (times.rows.isEmpty()) {
            item {
                Text(
                    "Aucun temps dans cette session", Modifier.fillMaxWidth().padding(24.dp),
                    color = colors.dim, textAlign = TextAlign.Center,
                )
            }
        } else {
            item { Heading() }
            items(times.rows) { row -> Line(row, !ui.running, { if (row.last) glow.value else 0f }) { deleting = row } }
        }
        if (times.view in times.personal) {
            item { TextButton({ removing = times.view }, enabled = !ui.running) { Text("Retirer cette session") } }
        }
    }
    deleting?.let { row ->
        Confirm("Supprimer ce temps ?", "${row.time}, le ${row.detail}", "Supprimer", { deleting = null }) { game.delete(row.solve) }
    }
    removing?.let { name ->
        Confirm("Retirer « $name » ?", "Ses temps restent dans « Tous les temps ».", "Retirer", { removing = null }) {
            game.removeSession(name)
        }
    }
}

@Composable
private fun Stats(times: TimesUi) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(times.best, "MEILLEUR", times.best != "–")
            Stat(times.fewest, "MOINS DE COUPS" + (times.fewestNumber?.let { " #$it" } ?: ""), times.fewestNumber != null)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(times.overall.time, "MOYENNE TOTALE", moves = times.overall.moves)
            Stat(times.count.toString(), "RÉSOLUTIONS", moves = "")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(times.average5.time, "MOYENNE DE 5", moves = times.average5.moves)
            Stat(times.average15.time, "MOYENNE DE 15", moves = times.average15.moves)
        }
    }
}

@Composable
private fun RowScope.Stat(value: String, name: String, record: Boolean = false, moves: String? = null) {
    Column(
        Modifier.weight(1f).clip(ROUND).background(if (record) colors.goodBg else colors.card)
            .border(if (record) 2.dp else 1.dp, if (record) colors.good else colors.line, ROUND).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value, color = if (record) colors.good else colors.text, maxLines = 1,
            style = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = DIGITS),
        )
        Text(name, color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (moves != null) Text(moves, color = colors.dim, fontSize = 12.sp)     // vide : garde la hauteur de sa voisine
    }
}

@Composable
private fun Heading() {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 48.dp)) {
        val style = TextStyle(color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("TEMPS", Modifier.weight(1f), style = style)
        Text("MOUV.", Modifier.width(56.dp), style = style, textAlign = TextAlign.End)
        Text("MOUV./S", Modifier.width(66.dp), style = style, textAlign = TextAlign.End)
    }
}

@Composable
private fun Line(row: TimeRow, enabled: Boolean, glow: () -> Float, onDelete: () -> Unit) {
    val record = row.medal == Medal.GOLD
    val color = if (record) colors.good else colors.text
    Row(
        Modifier.fillMaxWidth().clip(ROUND).background(if (record) colors.goodBg else colors.card)
            .drawBehind { drawRect(GLOW, alpha = glow() * .55f) }.border(1.dp, if (record) colors.good else colors.line, ROUND).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val numbers = TextStyle(color = color, fontSize = 15.sp, fontFeatureSettings = DIGITS)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#${row.number} · ${row.time}", style = numbers, fontWeight = FontWeight.Bold)
                row.medal?.let { MedalIcon(it) }
            }
            if (row.fewest) Text("Moins de coups", color = colors.good, fontSize = 12.sp)
            if (row.last) Text("Dernière partie", color = colors.dim, fontSize = 12.sp)
            Text(row.detail, color = colors.dim, fontSize = 12.sp)
            Text(row.points, color = colors.dim, fontSize = 11.sp)
        }
        Text(row.moves, Modifier.width(56.dp), style = numbers, textAlign = TextAlign.End)
        Text(row.speed, Modifier.width(66.dp), style = numbers, textAlign = TextAlign.End)
        IconButton(onDelete, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_delete), "Supprimer le temps ${row.number}", tint = colors.dim)
        }
    }
}

private const val BLINKS = 10
private val GLOW = Color(0xFFFFC107)

private val METALS = mapOf(
    Medal.GOLD to (Color(0xFFFFCA28) to Color(0xFFC79100)),
    Medal.SILVER to (Color(0xFFCFD8DC) to Color(0xFF8A979E)),
    Medal.BRONZE to (Color(0xFFD99058) to Color(0xFF97572A)),
)

@Composable
private fun MedalIcon(medal: Medal) {
    val (metal, edge) = METALS.getValue(medal)
    Box(
        Modifier.size(22.dp).background(metal, CircleShape).border(2.dp, edge, CircleShape)
            .clearAndSetSemantics { contentDescription = medal.label },
        Alignment.Center,
    ) {
        // Taille fixe : le chiffre doit tenir dans la médaille même avec de grands caractères.
        val size = with(LocalDensity.current) { 12.dp.toSp() }
        Text("${medal.ordinal + 1}", color = Color(0xFF1C1C1E), fontSize = size, lineHeight = size, fontWeight = FontWeight.ExtraBold)
    }
}

// --- Compte en ligne ---

@Composable
private fun AccountDialog(ui: AccountUi, account: Account, identify: suspend () -> String, onClose: () -> Unit) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    val close = { account.clearMessage(); onClose() }
    val wide = Modifier.fillMaxWidth()
    AlertDialog(
        close, { TextButton(close) { Text("Fermer") } }, title = { Text("Compte en ligne") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                if (ui.email == null) {
                    Text("Retrouve tes temps sur tous tes appareils. Ceux de cet appareil seront ajoutés à ton compte.")
                    Answer(ui)
                    Primary("Continuer avec Google", wide, !ui.busy) { deleting = false; account.signIn(identify) }
                } else if (deleting) {
                    Text(
                        "Supprimer le compte en ligne ? Les temps en ligne seront effacés. Ceux de tes appareils restent. " +
                            "Google te demandera de confirmer ton compte.",
                    )
                    Answer(ui)
                    Primary("Supprimer", wide, !ui.busy) { account.delete(identify) }
                    Secondary("Annuler", wide, !ui.busy) { account.clearMessage(); deleting = false }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(ui, 52.dp)
                        Column {
                            Text(ui.name.orEmpty(), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            if (ui.name != ui.email) Text(ui.email, color = colors.dim, fontSize = 13.sp)
                        }
                    }
                    if (ui.status.isNotEmpty()) Text(ui.status, color = colors.dim)
                    Answer(ui)
                    Primary("Synchroniser maintenant", wide, !ui.busy) { account.request() }
                    Secondary("Se déconnecter", wide, !ui.busy) { account.signOut() }
                    Secondary("Supprimer le compte en ligne", wide, !ui.busy) { deleting = true }
                }
            }
        },
    )
}

/** La photo du compte, ou l'initiale du joueur. */
@Composable
private fun Avatar(ui: AccountUi, size: Dp) {
    val image = remember(ui.photo) { ui.photo?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    val shape = Modifier.size(size).clip(CircleShape)
    if (image != null) {
        Image(image, "Compte de ${ui.name}", shape, contentScale = ContentScale.Crop)
    } else {
        Box(shape.background(colors.button).semantics { contentDescription = "Compte de ${ui.name}" }, Alignment.Center) {
            Text(ui.name.orEmpty().take(1).uppercase(), color = Color.White, fontSize = (size.value * .45f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Answer(ui: AccountUi) {
    val text = if (ui.busy) "Un instant…" else ui.message
    if (text.isNotEmpty()) Text(text, color = if (ui.failed) colors.bad else colors.text, fontSize = 14.sp)
}

// --- Éléments communs ---

@Composable
private fun Card(
    modifier: Modifier, alignment: Alignment.Horizontal, border: BorderStroke = BorderStroke(1.dp, colors.line),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.clip(ROUND).background(colors.card).border(border, ROUND).padding(12.dp),
        Arrangement.spacedBy(4.dp), alignment, content,
    )
}

@Composable
private fun Primary(text: String, modifier: Modifier, enabled: Boolean = true, size: Int = 18, onClick: () -> Unit) {
    val palette = ButtonDefaults.buttonColors(containerColor = colors.button, contentColor = Color.White)
    Button(onClick, modifier, enabled, ROUND, palette) { Text(text, fontSize = size.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Secondary(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = ButtonDefaults.outlinedButtonColors(containerColor = colors.card, contentColor = colors.text)
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled, ROUND, palette,
        border = BorderStroke(1.dp, colors.line), contentPadding = PaddingValues(8.dp),
    ) { Text(text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onClose, { TextButton({ onClose(); onConfirm() }) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text("Annuler") } }, title = { Text(title) }, text = { Text(text) },
    )
}

@Composable
private fun SessionDialog(onClose: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onClose, { TextButton({ onCreate(name) }, enabled = name.isNotBlank()) { Text("Créer") } },
        dismissButton = { TextButton(onClose) { Text("Annuler") } },
        title = { Text("Nouvelle session") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Les prochains temps y seront rangés.")
                OutlinedTextField(name, { name = it }, placeholder = { Text("Entraînement du soir") }, singleLine = true)
            }
        },
    )
}
