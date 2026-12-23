package dev.jtrack.app.ui.history

import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.data.RoundDatabase
import dev.jtrack.app.data.RoundRepository
import dev.jtrack.app.pipeline.ShownRound
import dev.jtrack.app.pipeline.shownRoundOf
import dev.jtrack.app.ui.SwitchRow
import dev.jtrack.app.ui.dashboard.RoundDashboard
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.APP_WEB
import dev.jtrack.core.game.DEFAULT_HISTORY_CHARTS
import dev.jtrack.core.game.HistoryChartId
import dev.jtrack.core.game.HistoryFilter
import dev.jtrack.core.game.RoundEdit
import dev.jtrack.core.game.RoundRecord
import dev.jtrack.core.game.SHOWN_ROUNDS
import dev.jtrack.core.game.choiceGroups
import dev.jtrack.core.game.filterRounds
import dev.jtrack.core.game.hasOlderRounds
import dev.jtrack.core.game.historyKpis
import dev.jtrack.core.game.historyRowCells
import dev.jtrack.core.game.patternsOf
import dev.jtrack.core.game.practiceDays
import dev.jtrack.core.game.roundCardNumbers
import dev.jtrack.core.game.roundsOf
import dev.jtrack.core.game.trendCharts
import dev.jtrack.core.game.usableFilter
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The test tag of the scrolling list. */
const val HISTORY_LIST = "history-list"

/** The test tag of the sheet that chooses the charts. */
const val CHARTS_SHEET = "charts-sheet"

private val TOUCH_MIN = 48.dp
private val LINK = Color(0xFFD0BCFF)
private val PANEL = Color(0xF0101014)
private val CARD = Color(0xFF1C1C24)
private val MUTED = Color(0xFFB8B8C4)
private const val BYTES_PER_MB = 1_048_576.0
private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** When a round ended, in the phone's language and time zone. */
fun roundDate(record: RoundRecord): String = dateFormat.format(Instant.ofEpochMilli(record.endedAtMs).atZone(ZoneId.systemDefault()))

/** Chips that read on the history's dark panel: light labels when not selected. */
@Composable
internal fun chipColors() = FilterChipDefaults.filterChipColors(labelColor = Color.White, disabledLabelColor = Color(0xFF6C6C78))

/** The storage line: how many rounds, how much room they take, and that Export is the backup. */
fun storageText(
    rounds: Int,
    bytes: Long,
): String =
    "$rounds rounds saved on this phone, ${"%.1f".format(
        java.util.Locale.US,
        bytes / BYTES_PER_MB,
    )} MB. They are not in Android's backup: Export keeps a copy."

/**
 * The history (Android SPEC N7 slice 5): totals tiles, filters, the [charts] chosen, and the newest rounds, each
 * with Open (its dashboard), Edit (balls and pattern) and Delete; also Export, Import and Clear. What is shown is
 * made by the core `HistoryView` (the web app's history, ported and checked against it).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    repo: RoundRepository,
    note: String?,
    textScale: Float,
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    charts: Set<HistoryChartId> = DEFAULT_HISTORY_CHARTS,
    onChart: (HistoryChartId, Boolean) -> Unit = { _, _ -> },
    today: LocalDate = LocalDate.now(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<RoundRecord>?>(null) }
    var detailed by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var reloads by remember { mutableIntStateOf(0) }
    var storage by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<Int?>(null) }
    var openNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reloads, note) {
        picked = null // an index into the rounds shown, which a reload may change
        val records = repo.records()
        all = records
        detailed = repo.withDetail()
        storage = storageText(records.size, RoundDatabase.sizeBytes(context))
    }
    var appChoice by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf(HistoryFilter()) }
    var showAll by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Long?>(null) }
    var opened by remember { mutableStateOf<ShownRound?>(null) }
    var deleting by remember { mutableStateOf<RoundRecord?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var choosingCharts by remember { mutableStateOf(false) }
    val exportFile =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(onExport) }
    val importFile =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImport) }

    // Back closes a past round's dashboard first, then the history.
    BackHandler { if (opened != null) opened = null else onClose() }
    opened?.let {
        RoundDashboard(it, null, textScale, { opened = null }, modifier, title = roundDate(it.round.record))
        return
    }
    val records = all
    // The two apps' scores are not comparable, so one app's rounds at a time: this app's, unless it has none.
    val apps =
        records
            ?.map { it.app ?: APP_WEB }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    val app = appChoice?.takeIf { it in apps } ?: if (APP_ANDROID in apps || apps.isEmpty()) APP_ANDROID else apps.first()
    val ofApp = roundsOf(records.orEmpty(), app)
    val usable = usableFilter(ofApp, filter)
    val shown = filterRounds(ofApp, usable)
    val practice = remember(records, app) { practiceDays(ofApp, ZoneId.systemDefault()) }

    Column(modifier.background(PANEL).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Round history",
                color = Color.White,
                fontSize = 22.sp * textScale,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { choosingCharts = true }, modifier = Modifier.heightIn(min = TOUCH_MIN)) {
                Text("Charts", color = LINK, fontSize = 15.sp * textScale)
            }
            Button(onClick = onClose, modifier = Modifier.heightIn(min = TOUCH_MIN)) { Text("Done") }
        }
        LazyColumn(Modifier.fillMaxSize().testTag(HISTORY_LIST), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (records == null) {
                item { Text("Loading…", color = MUTED, fontSize = 15.sp * textScale) }
            } else if (ofApp.isEmpty()) {
                item {
                    val where = if (app == APP_ANDROID) "" else " from the web app"
                    Text("No rounds$where yet. Finish a round and it is saved here.", color = MUTED, fontSize = 15.sp * textScale)
                }
            }
            if (apps.size > 1) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Played in", color = MUTED, fontSize = 14.sp * textScale)
                        for ((id, label) in listOf(APP_ANDROID to "This app", APP_WEB to "The web app")) {
                            if (id !in apps) continue
                            FilterChip(
                                selected = app == id,
                                onClick = {
                                    appChoice = id
                                    picked = null
                                    filter = HistoryFilter()
                                    showAll = false
                                    editing = null
                                },
                                colors = chipColors(),
                                label = { Text(label, fontSize = 15.sp * textScale) },
                                modifier = Modifier.heightIn(min = TOUCH_MIN),
                            )
                        }
                    }
                }
            }
            if (ofApp.isNotEmpty()) {
                items(choiceGroups(ofApp, usable), key = { it.title }) { group ->
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                        Text(
                            group.title,
                            color = MUTED,
                            fontSize = 14.sp * textScale,
                            modifier = Modifier.heightIn(min = TOUCH_MIN).padding(end = 4.dp).semantics {},
                        )
                        for (choice in group.choices) {
                            FilterChip(
                                selected = choice.pressed,
                                enabled = choice.enabled,
                                onClick = {
                                    filter = choice.apply
                                    editing = null
                                    picked = null
                                },
                                colors = chipColors(),
                                label = { Text(choice.text, fontSize = 15.sp * textScale) },
                                modifier = Modifier.heightIn(min = TOUCH_MIN),
                            )
                        }
                    }
                }
            }
            if (ofApp.isNotEmpty() && shown.isEmpty()) {
                item { Text("No rounds match.", color = MUTED, fontSize = 15.sp * textScale) }
            }
            if (shown.isNotEmpty()) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (kpi in historyKpis(shown)) {
                            Column(Modifier.background(CARD, MaterialTheme.shapes.medium).padding(12.dp)) {
                                Text(
                                    kpi.value,
                                    color = Color.White,
                                    fontSize = 24.sp * textScale,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(kpi.label, color = MUTED, fontSize = 13.sp * textScale)
                                kpi.note?.let { Text(it, color = MUTED, fontSize = 12.sp * textScale, fontFamily = FontFamily.Monospace) }
                            }
                        }
                    }
                }
                items(trendCharts(shown, charts), key = { it.id.name }) { chart ->
                    TrendChartCard(chart, shown, picked, { picked = it }, textScale)
                }
            }
            if (ofApp.isNotEmpty() && HistoryChartId.PRACTICE in charts) {
                item(key = HistoryChartId.PRACTICE.name) { PracticeCalendar(practice, today, textScale) }
            }
            if (shown.isNotEmpty()) {
                val newest = shown.indices.reversed().take(if (showAll) shown.size else SHOWN_ROUNDS)
                items(newest, key = { shown[it].endedAtMs }) { index ->
                    val r = shown[index]
                    RoundCard(
                        r,
                        textScale,
                        highlighted = picked == index,
                        canOpen = r.endedAtMs in detailed,
                        editing = editing == r.endedAtMs,
                        patterns = patternsOf(ofApp),
                        onOpen = {
                            scope.launch {
                                opened = repo.shownRoundOf(r)
                                openNote = if (opened == null) "That round's dashboard cannot be read." else null
                            }
                        },
                        onEdit = { editing = r.endedAtMs },
                        onCancelEdit = { editing = null },
                        onSave = { change ->
                            scope.launch {
                                repo.edit(r.endedAtMs, change)
                                editing = null
                                reloads++
                            }
                        },
                        onDelete = { deleting = r },
                    )
                }
                if (shown.size > SHOWN_ROUNDS) {
                    item {
                        OutlinedButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_MIN)) {
                            Text(if (showAll) "Show the newest $SHOWN_ROUNDS only" else "Show all ${shown.size} rounds")
                        }
                    }
                }
                if (hasOlderRounds(shown)) {
                    item {
                        Text(
                            "Rounds saved before this version have no spread, drop or tempo numbers (–).",
                            color = MUTED,
                            fontSize = 13.sp * textScale,
                        )
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { exportFile.launch("j-trak-history-${java.time.LocalDate.now()}.json") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_MIN),
                    ) { Text("Export history") }
                    OutlinedButton(
                        onClick = { importFile.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_MIN),
                    ) { Text("Import history") }
                    OutlinedButton(
                        onClick = { clearing = true },
                        enabled = !records.isNullOrEmpty(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_MIN),
                    ) { Text("Delete all rounds") }
                    openNote?.let { Text(it, color = Color.Yellow, fontSize = 14.sp * textScale) }
                    note?.let {
                        Text(
                            it,
                            color = Color.White,
                            fontSize = 14.sp * textScale,
                            modifier =
                                Modifier.semantics {
                                    liveRegion =
                                        LiveRegionMode.Polite
                                },
                        )
                    }
                    Text(storage, color = MUTED, fontSize = 13.sp * textScale)
                }
            }
        }
    }
    if (choosingCharts) ChartsSheet(charts, onChart) { choosingCharts = false }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this round?") },
            text = {
                Text(
                    if (r.throws == 0) {
                        "The round of ${roundDate(r)} has no throws (probably started by mistake)."
                    } else {
                        "The round of ${roundDate(r)} is deleted with its saved dashboard."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        scope.launch {
                            repo.delete(r.endedAtMs)
                            reloads++
                        }
                    },
                    modifier = Modifier.heightIn(min = TOUCH_MIN),
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleting = null },
                    modifier = Modifier.heightIn(min = TOUCH_MIN),
                ) { Text("Keep it") }
            },
        )
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Delete all rounds?") },
            text = {
                Text(
                    "Every saved round is deleted, with its saved dashboard, including the other app's imported rounds. Export first to keep a copy.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearing = false
                        scope.launch {
                            repo.clear()
                            reloads++
                        }
                    },
                    modifier = Modifier.heightIn(min = TOUCH_MIN),
                ) { Text("Delete all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    onClick = { clearing = false },
                    modifier = Modifier.heightIn(min = TOUCH_MIN),
                ) { Text("Keep them") }
            },
        )
    }
}

/** Which charts the history shows: a switch for each, saved as it is changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChartsSheet(
    charts: Set<HistoryChartId>,
    onChart: (HistoryChartId, Boolean) -> Unit,
    close: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState()).testTag(CHARTS_SHEET)) {
            Text("Charts to show", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            for (id in HistoryChartId.entries) SwitchRow(id.title, id in charts) { onChart(id, it) }
        }
    }
}

/** When a card says a round ended: short, as "Dec 20, 2:32 PM" in the phone's language. */
private val cardDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdjmm"))

/**
 * One round in two lines, when and what, then the numbers, with icon buttons to open its dashboard, edit its balls
 * and pattern, and delete it. The other numbers are on its dashboard.
 */
@Composable
private fun RoundCard(
    r: RoundRecord,
    textScale: Float,
    highlighted: Boolean,
    canOpen: Boolean,
    editing: Boolean,
    patterns: List<String>,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSave: (RoundEdit) -> Unit,
    onDelete: () -> Unit,
) {
    val cells = historyRowCells(r)
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (highlighted) Color(0xFF2C2C3C) else CARD, MaterialTheme.shapes.medium)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 0.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                val ended = cardDateFormat.format(Instant.ofEpochMilli(r.endedAtMs).atZone(ZoneId.systemDefault()))
                val what = listOf(cells[0], r.balls?.let { "$it balls" }, r.pattern).filterNotNull().joinToString(" · ")
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) { append(ended) }
                        withStyle(SpanStyle(color = MUTED)) { append(" · $what") }
                    },
                    fontSize = 14.sp * textScale,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    roundCardNumbers(cells),
                    color = Color.White,
                    fontSize = 13.sp * textScale,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canOpen) {
                IconButton(onClick = onOpen) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open", tint = LINK)
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit", tint = LINK) }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
        if (editing) {
            Column(Modifier.padding(end = 12.dp, bottom = 8.dp)) { EditRound(r, patterns, textScale, onSave, onCancelEdit) }
        }
    }
}
