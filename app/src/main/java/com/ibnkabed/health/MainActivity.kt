package com.ibnkabed.health

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(this)
        val ai = AiFactory.create(applicationContext)
        val wellness = Wellness(this)
        val source = healthSource(applicationContext)
        setContent { HealthTheme { App(store, wellness, source, ai) } }
    }
}

private val Green = Color(0xFF14936C)
private val Amber = Color(0xFFD9822B)
private val Red = Color(0xFFD64545)

@Composable
fun HealthTheme(content: @Composable () -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF4FD1A5), secondary = Color(0xFF8BD3BC))
    else lightColorScheme(primary = Green, secondary = Color(0xFF117A5B), surfaceVariant = Color(0xFFE6F2EC),
        background = Color(0xFFF7FAF8), surface = Color(0xFFF7FAF8), surfaceContainer = Color(0xFFEEF5F1),
        surfaceContainerHighest = Color(0xFFFFFFFF), secondaryContainer = Color(0xFFD5EEE3))
    MaterialTheme(colorScheme = scheme, content = content)
}

private enum class Tab { HOME, RESULTS, DATA, MEDS, MORE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(store: Store, wellness: Wellness, source: HealthSource?, ai: HealthAi?) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var open by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }   // "" = new test, name = add to that test
    var scanned by remember { mutableStateOf<List<LabResult>?>(null) }

    val current = open
    if (current != null) {
        val series = store.seriesOf(current)
        if (series == null) open = null
        else { TestScreen(series, store, ai, onBack = { open = null }, onAdd = { adding = series.name }); }
    } else {
        Scaffold(
            topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) }) },
            bottomBar = {
                NavigationBar {
                    listOf(
                        Triple(Tab.HOME, Icons.Filled.Home, tr("Home", "الرئيسية")),
                        Triple(Tab.RESULTS, Icons.Filled.Science, tr("Results", "التحاليل")),
                        Triple(Tab.DATA, Icons.Filled.MonitorHeart, tr("Data", "البيانات")),
                        Triple(Tab.MEDS, Icons.Filled.Medication, tr("Meds", "الأدوية")),
                        Triple(Tab.MORE, Icons.Filled.Menu, tr("More", "المزيد")),
                    ).forEach { (t, icon, label) ->
                        NavigationBarItem(selected = tab == t, onClick = { tab = t },
                            icon = { Icon(icon, null) }, label = { Text(label, maxLines = 1) })
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    Tab.HOME -> HomeScreen(store, wellness, onOpenTest = { open = it }, onTab = { tab = Tab.entries[it] })
                    Tab.RESULTS -> ResultsScreen(store, ai, onOpen = { open = it }, onAdd = { adding = "" }, onScanned = { scanned = it })
                    Tab.DATA -> DataScreen(wellness, source)
                    Tab.MEDS -> MedsScreen(store)
                    Tab.MORE -> MoreScreen(store, wellness, ai)
                }
            }
        }
    }

    adding?.let { name -> AddResultDialog(store, name, onDone = { adding = null }) }
    scanned?.let { list -> ReviewScanDialog(list, store, onDone = { scanned = null }) }
}

@Composable
private fun levelColor(l: Level) = when (l) {
    Level.LOW -> Amber; Level.HIGH -> Red; Level.NORMAL -> Green; Level.UNKNOWN -> MaterialTheme.colorScheme.outline
}

@Composable
private fun levelText(l: Level) = stringResource(when (l) {
    Level.LOW -> R.string.level_low; Level.HIGH -> R.string.level_high
    Level.NORMAL -> R.string.level_normal; Level.UNKNOWN -> R.string.level_unknown
})

@Composable
private fun LevelChip(l: Level) {
    val c = levelColor(l)
    Text(levelText(l), color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(c.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
}

@Composable
fun ResultsScreen(store: Store, ai: HealthAi?, onOpen: (String) -> Unit, onAdd: () -> Unit, onScanned: (List<LabResult>) -> Unit) {
    val series = store.series()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.ai_failed)
    val none = stringResource(R.string.scan_none)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null || ai == null) return@rememberLauncherForActivityResult
        busy = true; error = null
        scope.launch {
            try {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, _, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.let { scaleDown(it) }
                val (found, _) = ai.readReport(bmp)
                if (found.isEmpty()) error = none else onScanned(found)
            } catch (e: Exception) { error = failed + "\n" + (e.message ?: "") }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAdd) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add_result)) }
            if (ai != null) {
                OutlinedButton(onClick = { pick.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy) {
                    Icon(Icons.Filled.DocumentScanner, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.scan_report))
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        error?.let { Text(it, color = Red, modifier = Modifier.padding(16.dp)) }
        if (series.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.results_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(series, key = { it.name }) { s -> SeriesCard(s) { onOpen(s.name) } }
            }
        }
    }
}

fun scaleDown(b: Bitmap, max: Int = 1600): Bitmap {
    val m = maxOf(b.width, b.height)
    if (m <= max) return b
    val k = max.toFloat() / m
    return Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
}

@Composable
fun SeriesCard(s: TestSeries, onClick: () -> Unit) {
    val r = s.latest
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(fmt(r.value), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = levelColor(r.level()))
                    Spacer(Modifier.width(4.dp))
                    Text(r.unit, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
                }
                Text("${stringResource(R.string.range)} ${rangeText(r)} · ${r.date}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                LevelChip(r.level())
                s.change?.let { c ->
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (c >= 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown, null,
                            Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(" ${signed(c)}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (s.results.size > 1) { Spacer(Modifier.height(6.dp)); Sparkline(s, Modifier.size(width = 90.dp, height = 28.dp)) }
            }
        }
    }
}

@Composable
fun Sparkline(s: TestSeries, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val v = s.results.map { it.value }
        val lo = v.min(); val hi = v.max(); val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val path = Path()
        v.forEachIndexed { i, x ->
            val px = size.width * i / (v.size - 1).coerceAtLeast(1)
            val py = size.height - (size.height * ((x - lo) / span)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
fun HistoryChart(s: TestSeries, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val band = Green.copy(alpha = 0.10f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val v = s.results.map { it.value }
        val r = s.latest
        // Scale to the values; a range limit is drawn only when it is near them (a limit of 400 would flatten values of 30).
        val vSpan = (v.max() - v.min()).takeIf { it > 0 } ?: (v.max() * 0.2).coerceAtLeast(1.0)
        val near = listOfNotNull(r.low, r.high).filter { it >= v.min() - 2 * vSpan && it <= v.max() + 2 * vSpan }
        val all = v + near
        val pad = ((all.max() - all.min()).takeIf { it > 0 } ?: vSpan) * 0.15
        val lo = all.min() - pad; val hi = all.max() + pad; val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun y(x: Double) = size.height - (size.height * ((x - lo) / span)).toFloat()
        if (r.low != null || r.high != null) {
            val top = y(minOf(r.high ?: hi, hi)).coerceAtLeast(0f); val bottom = y(maxOf(r.low ?: lo, lo)).coerceAtMost(size.height)
            if (bottom > top) drawRect(band, Offset(0f, top), Size(size.width, bottom - top))
        }
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height))
        val pts = v.mapIndexed { i, x -> Offset(if (v.size == 1) size.width / 2 else size.width * i / (v.size - 1), y(x)) }
        val path = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
        s.results.forEachIndexed { i, res ->
            val c = when (res.level()) { Level.LOW -> Amber; Level.HIGH -> Red; else -> line }
            drawCircle(c, 5.dp.toPx(), pts[i])
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestScreen(s: TestSeries, store: Store, ai: HealthAi?, onBack: () -> Unit, onAdd: () -> Unit) {
    val scope = rememberCoroutineScope()
    var answer by remember(s.name) { mutableStateOf<AiAnswer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.ai_failed)
    androidx.activity.compose.BackHandler(onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(title = { Text(s.name) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
        })
    }, floatingActionButton = {
        FloatingActionButton(onClick = onAdd) { Icon(Icons.Filled.Add, stringResource(R.string.add_result)) }
    }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt(s.latest.value), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = levelColor(s.latest.level()))
                    Spacer(Modifier.width(6.dp)); Text(s.latest.unit); Spacer(Modifier.weight(1f)); LevelChip(s.latest.level())
                }
                Text("${stringResource(R.string.range)} ${rangeText(s.latest)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { HistoryChart(s, Modifier.fillMaxWidth().height(180.dp)) }
            if (ai != null) item {
                Button(onClick = {
                    busy = true; error = null
                    scope.launch {
                        try { answer = ai.explain(s, Locale.getDefault().language) } catch (e: Exception) { error = failed + "\n" + (e.message ?: "") }
                        busy = false
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.AutoAwesome, null); Spacer(Modifier.width(6.dp))
                    Text(if (busy) stringResource(R.string.thinking) else stringResource(R.string.explain))
                }
                error?.let { Text(it, color = Red) }
                answer?.let { AnswerCard(it) }
            }
            item { Text(stringResource(R.string.history), fontWeight = FontWeight.SemiBold) }
            items(s.results.reversed(), key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${fmt(r.value)} ${r.unit}", fontWeight = FontWeight.Medium, color = levelColor(r.level()))
                        Text(r.date.toString() + if (r.note.isNotBlank()) " · ${r.note}" else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { store.remove(r) }) { Icon(Icons.Filled.DeleteOutline, stringResource(R.string.delete)) }
                }
            }
        }
    }
}

@Composable
fun AnswerCard(a: AiAnswer) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (a.onDevice) Icons.Filled.PhoneAndroid else Icons.Filled.Cloud, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (a.onDevice) R.string.on_device else R.string.in_cloud), fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(a.text)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.disclaimer), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AddResultDialog(store: Store, presetName: String, onDone: () -> Unit) {
    val existing = presetName.takeIf { it.isNotBlank() }?.let { store.seriesOf(it)?.latest }
    var name by remember { mutableStateOf(presetName) }
    var value by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(existing?.unit ?: "") }
    var low by remember { mutableStateOf(existing?.low?.let { fmt(it) } ?: "") }
    var high by remember { mutableStateOf(existing?.high?.let { fmt(it) } ?: "") }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var note by remember { mutableStateOf("") }
    val suggestions = remember(name) {
        if (name.length < 2 || presetName.isNotBlank()) emptyList()
        else (store.series().map { CatalogTest(it.name, it.latest.unit, it.latest.low, it.latest.high) } + CATALOG)
            .distinctBy { it.name.lowercase() }.filter { it.name.contains(name, ignoreCase = true) && !it.name.equals(name, true) }.take(4)
    }
    val valid = name.isNotBlank() && value.toDoubleOrNull() != null && runCatching { LocalDate.parse(date) }.isSuccess
    AlertDialog(onDismissRequest = onDone, title = { Text(stringResource(R.string.add_result)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.test_name)) }, singleLine = true, enabled = presetName.isBlank())
            suggestions.forEach { c ->
                AssistChip(onClick = {
                    name = c.name; unit = c.unit; low = c.low?.let { fmt(it) } ?: ""; high = c.high?.let { fmt(it) } ?: ""
                }, label = { Text("${c.name} (${c.unit})") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value, { value = it }, label = { Text(stringResource(R.string.value)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(unit, { unit = it }, label = { Text(stringResource(R.string.unit)) }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(low, { low = it }, label = { Text(stringResource(R.string.low)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(high, { high = it }, label = { Text(stringResource(R.string.high)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
            OutlinedTextField(date, { date = it }, label = { Text(stringResource(R.string.date)) }, singleLine = true)
            OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.note)) }, singleLine = true)
        }
    }, confirmButton = {
        TextButton(enabled = valid, onClick = {
            store.add(LabResult(test = name.trim(), value = value.toDouble(), unit = unit.trim(), low = low.toDoubleOrNull(),
                high = high.toDoubleOrNull(), date = LocalDate.parse(date), note = note.trim()))
            onDone()
        }) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun ReviewScanDialog(found: List<LabResult>, store: Store, onDone: () -> Unit) {
    val keep = remember { found.map { true }.toMutableStateList() }
    AlertDialog(onDismissRequest = onDone, title = { Text(stringResource(R.string.review_scan)) }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(found.size) { i ->
                val r = found[i]
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { keep[i] = !keep[i] }) {
                    Checkbox(keep[i], { keep[i] = it })
                    Column(Modifier.weight(1f)) {
                        Text(r.test, fontWeight = FontWeight.Medium)
                        Text("${fmt(r.value)} ${r.unit} · ${rangeText(r)} · ${r.date}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LevelChip(r.level())
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = { store.addAll(found.filterIndexed { i, _ -> keep[i] }); onDone() }) { Text(stringResource(R.string.save_all)) }
    }, dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun MedsScreen(store: Store) {
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Button(onClick = { adding = true }, modifier = Modifier.padding(16.dp)) {
            Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add_med))
        }
        if (store.meds.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.meds_empty)) }
        } else {
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(store.meds.sortedByDescending { it.active }, key = { it.id }) { m ->
                    Card(shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (m.supplement) Icons.Filled.Spa else Icons.Filled.Medication, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${m.name} ${m.dose}".trim(), fontWeight = FontWeight.SemiBold)
                                Text(m.schedule, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(m.active, { store.update(m.copy(active = it)) })
                            IconButton(onClick = { store.remove(m) }) { Icon(Icons.Filled.DeleteOutline, stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        }
    }
    if (adding) AddMedDialog(store) { adding = false }
}

@Composable
fun AddMedDialog(store: Store, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var dose by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("") }
    var supplement by remember { mutableStateOf(true) }
    AlertDialog(onDismissRequest = onDone, title = { Text(stringResource(R.string.add_med)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                FilterChip(supplement, { supplement = true }, label = { Text(stringResource(R.string.supplement)) })
                Spacer(Modifier.width(8.dp))
                FilterChip(!supplement, { supplement = false }, label = { Text(stringResource(R.string.medication)) })
            }
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.med_name)) }, singleLine = true)
            OutlinedTextField(dose, { dose = it }, label = { Text(stringResource(R.string.dose)) }, singleLine = true)
            OutlinedTextField(schedule, { schedule = it }, label = { Text(stringResource(R.string.schedule)) }, singleLine = true)
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank(), onClick = {
            store.add(Med(name = name.trim(), dose = dose.trim(), schedule = schedule.trim(), supplement = supplement)); onDone()
        }) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun VisitScreen(store: Store, ai: HealthAi?) {
    val context = LocalContext.current
    val res = context.resources
    val summary = ruleSummary(store) { res.getString(it) }
    val scope = rememberCoroutineScope()
    var answer by remember { mutableStateOf<AiAnswer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.ai_failed)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.visit_title), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.visit_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(shape = RoundedCornerShape(16.dp)) { Text(summary, Modifier.padding(16.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { share(context, answer?.text ?: summary) }) {
                Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.share))
            }
            if (ai != null) Button(enabled = !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    try { answer = ai.visitBrief(summary, Locale.getDefault().language) } catch (e: Exception) { error = failed + "\n" + (e.message ?: "") }
                    busy = false
                }
            }) { Icon(Icons.Filled.AutoAwesome, null); Spacer(Modifier.width(6.dp)); Text(if (busy) stringResource(R.string.thinking) else stringResource(R.string.ai_brief)) }
        }
        error?.let { Text(it, color = Red) }
        answer?.let { AnswerCard(it) }
    }
}

fun share(context: android.content.Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

@Composable
fun AboutScreen(store: Store, ai: HealthAi?) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(ai) { status = ai?.status() }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { context.contentResolver.openOutputStream(it)?.use { o -> o.write(store.exportJson().toByteArray()) } }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { runCatching { context.contentResolver.openInputStream(it)?.use { i -> store.importJson(i.readBytes().decodeToString()) } } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.about_text))
        if (ai != null) {
            Text(stringResource(R.string.about_text_ai))
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.ai_status), fontWeight = FontWeight.SemiBold)
                    Text(status ?: "…")
                }
            }
        }
        OutlinedButton(onClick = { save.launch("health-${LocalDate.now()}.json") }) { Text(stringResource(R.string.export)) }
        OutlinedButton(onClick = { load.launch(arrayOf("application/json")) }) { Text(stringResource(R.string.import_data)) }
        TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.clear_all), color = Red) }
        Text("Copyright (c) 2026 IbnKabed · ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, text = { Text(stringResource(R.string.clear_confirm)) },
        confirmButton = { TextButton(onClick = { store.clear(); confirm = false }) { Text(stringResource(R.string.delete), color = Red) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
}
