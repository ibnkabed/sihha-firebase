package com.ibnkabed.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
fun isAr() = LocalConfiguration.current.locales[0].language == "ar"

@Composable
fun tr(en: String, ar: String) = if (isAr()) ar else en

fun Metric.icon(): ImageVector = when (this) {
    Metric.STEPS -> Icons.Filled.DirectionsWalk; Metric.SLEEP -> Icons.Filled.Bedtime; Metric.HEART -> Icons.Filled.Favorite
    Metric.RESTING_HEART -> Icons.Filled.MonitorHeart; Metric.EXERCISE -> Icons.Filled.FitnessCenter; Metric.STRESS -> Icons.Filled.Psychology
    Metric.OXYGEN -> Icons.Filled.Air; Metric.BREATHING -> Icons.Filled.Waves; Metric.SKIN_TEMP -> Icons.Filled.Thermostat
}

fun Metric.format(v: Double): String = when (this) {
    Metric.STEPS -> "%,.0f".format(v)
    Metric.SLEEP -> "%d:%02d".format(v.toInt(), ((v - v.toInt()) * 60).toInt())
    Metric.OXYGEN, Metric.SKIN_TEMP, Metric.BREATHING -> "%.1f".format(v)
    else -> "%.0f".format(v)
}

/** Reads every metric for the last 30 days from the source into the cache. */
suspend fun syncAll(source: HealthSource, wellness: Wellness): String {
    val got = source.metrics.associateWith { runCatching { source.read(it, 30) }.getOrDefault(emptyList()) }.filterValues { it.isNotEmpty() }
    wellness.putSeries(got, source.name + " · " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
    return "${got.size}"
}

@Composable
fun SectionTitle(text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun HomeScreen(store: Store, wellness: Wellness, onOpenTest: (String) -> Unit, onTab: (Int) -> Unit) {
    val ar = isAr()
    val series = store.series()
    val flagged = series.filter { it.latest.level() == Level.LOW || it.latest.level() == Level.HIGH }
    val cache = wellness.cache.value
    val today = LocalDate.now()
    val due = wellness.upcoming.filter { !it.done }.sortedBy { it.due }.take(3)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(tr("At a glance", "نظرة سريعة"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(tr("The latest from every section", "أحدث ما في الأقسام"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { SectionTitle(tr("This week", "بيانات الأسبوع")) { TextButton(onClick = { onTab(2) }) { Text(tr("All data", "كل البيانات")) } } }
        item {
            val shown = listOf(Metric.STEPS, Metric.SLEEP, Metric.RESTING_HEART, Metric.EXERCISE).filter { cache[it]?.isNotEmpty() == true }
            if (shown.isEmpty()) Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { onTab(2) }) {
                Text(tr("Connect your watch data in the Data tab.", "اربط بيانات ساعتك من قسم البيانات."), Modifier.padding(16.dp))
            } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                shown.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { m -> WeekTile(m, cache[m]!!, ar, Modifier.weight(1f)) { onTab(2) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item { SectionTitle(tr("Needs attention", "يحتاج انتباهك")) { TextButton(onClick = { onTab(1) }) { Text(tr("All results", "كل التحاليل")) } } }
        if (flagged.isEmpty()) item { Text(tr("No result outside its range.", "لا نتيجة خارج مداها."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(flagged.take(4), key = { "f" + it.name }) { s -> SeriesCard(s) { onOpenTest(s.name) } }
        item { SectionTitle(tr("Coming up", "القادم")) { TextButton(onClick = { onTab(4) }) { Text(tr("Plan", "خطّط")) } } }
        if (due.isEmpty()) item { Text(tr("No follow-up planned.", "لا متابعة مخطّطة."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(due, key = { it.id }) { u ->
            val days = ChronoUnit.DAYS.between(today, u.due)
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Event, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(u.title, fontWeight = FontWeight.SemiBold); Text(u.due.toString(), fontSize = 12.sp) }
                    Text(if (days < 0) tr("overdue", "متأخر") else if (ar) "بعد $days يوم" else "in $days d",
                        color = if (days < 0) Color(0xFFD64545) else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item { SectionTitle(tr("Taking now", "أتناوله الآن")) { TextButton(onClick = { onTab(3) }) { Text(tr("Meds", "الأدوية")) } } }
        val meds = store.meds.filter { it.active }
        if (meds.isEmpty()) item { Text(tr("Nothing yet.", "لا شيء بعد."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(meds, key = { "m" + it.id }) { m -> Text("• ${m.name} ${m.dose} — ${m.schedule}") }
    }
}

@Composable
fun WeekTile(m: Metric, list: List<DayValue>, ar: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (now, before) = weekMeans(list)
    Card(modifier.clickable(onClick = onClick), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(m.icon(), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp)); Text(m.label(ar), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Text(now?.let { m.format(it) } ?: "—", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(m.unit + " · " + (if (ar) "متوسط 7 أيام" else "7-day avg"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (now != null && before != null && before != 0.0) {
                val ch = (now - before) / before * 100
                Text((if (ch >= 0) "▲ " else "▼ ") + "%.0f%%".format(kotlin.math.abs(ch)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun DataScreen(wellness: Wellness, source: HealthSource?) {
    val ar = isAr()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Metric?>(null) }
    val okText = tr("Updated", "تحدّثت البيانات")
    val failText = tr("Access was not granted.", "لم تُمنح الصلاحية.")
    val sampleText = tr("Sample week added", "أُضيفت بيانات تجريبية")
    val available = remember(source) { source?.available(context) == true }
    val ask = source?.let {
        rememberLauncherForActivityResult(it.permissionContract()) { ok ->
            if (ok) scope.launch { busy = true; syncAll(it, wellness); status = okText; busy = false } else status = failText
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { i -> wellness.importText(i.readBytes().decodeToString()) } }
            .onSuccess { status = (if (ar) "استُورد " else "Imported ") + it + (if (ar) " قيمة" else " values") }.onFailure { status = it.message } }
    }
    val cache = wellness.cache.value
    open?.let { m -> MetricDetail(m, cache[m].orEmpty(), ar) { open = null }; return }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(tr("Data", "البيانات"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(tr("Your watch and phone, day by day", "ساعتك وجوالك، يومًا بيوم"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (ar) "المصدر: " else "Source: ") + (source?.name ?: "—"), fontWeight = FontWeight.SemiBold)
                    Text(when {
                        source == null -> tr("No data service in this build.", "لا خدمة بيانات في هذه النسخة.")
                        !available -> if (ar) "${source.name} غير متاح على هذا الجوال. يمكنك استيراد ملف." else "${source.name} is not available on this phone. You can import a file."
                        else -> if (wellness.syncedAt.value.isBlank()) tr("Not synced yet.", "لم تُجلب البيانات بعد.") else (if (ar) "آخر تحديث: " else "Last update: ") + wellness.syncedAt.value
                    }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (source != null && available) Button(enabled = !busy, onClick = {
                            scope.launch {
                                if (source.granted()) { busy = true; syncAll(source, wellness); status = okText; busy = false } else ask?.launch(Unit)
                            }
                        }) { Icon(Icons.Filled.Sync, null); Spacer(Modifier.width(6.dp)); Text(tr("Sync", "اجلب الآن")) }
                        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/*")) }) { Text(tr("Import file", "استيراد ملف")) }
                    }
                    if (source != null && available && BuildConfig.DEBUG) TextButton(onClick = {
                        scope.launch {
                            if (!source.granted()) { ask?.launch(Unit); return@launch }
                            busy = true; status = if (source.writeSample()) { syncAll(source, wellness); sampleText } else failText; busy = false
                        }
                    }) { Text(tr("Add sample data (demo phone)", "أضف بيانات تجريبية (جوال عرض)"), fontSize = 12.sp) }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    status?.let { Text(it, fontSize = 13.sp) }
                }
            }
        }
        val list = source?.metrics ?: Metric.entries
        items((list + cache.keys).distinct(), key = { it.name }) { m ->
            val values = cache[m].orEmpty()
            Card(Modifier.fillMaxWidth().clickable { open = m }, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(m.icon(), null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.label(ar), fontWeight = FontWeight.SemiBold)
                        val (w, _) = weekMeans(values)
                        Text(w?.let { (if (ar) "متوسط الأسبوع " else "Week avg ") + m.format(it) + " " + m.unit } ?: tr("No data yet", "لا بيانات بعد"),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (values.size > 1) Bars(values.takeLast(7), Modifier.size(width = 90.dp, height = 32.dp))
                }
            }
        }
    }
}

@Composable
fun Bars(values: List<DayValue>, modifier: Modifier) {
    val c = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val max = values.maxOf { it.value }.takeIf { it > 0 } ?: 1.0
        val w = size.width / (values.size * 1.5f)
        values.forEachIndexed { i, v ->
            val h = (size.height * (v.value / max)).toFloat().coerceAtLeast(2f)
            drawRoundRect(c, Offset(i * w * 1.5f, size.height - h), Size(w, h), androidx.compose.ui.geometry.CornerRadius(3f, 3f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricDetail(m: Metric, values: List<DayValue>, ar: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Icon(m.icon(), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp))
            Text(m.label(ar), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        if (values.isEmpty()) { Text(tr("No data yet.", "لا بيانات بعد.")); return@Column }
        val (now, before) = weekMeans(values)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(tr("This week", "هذا الأسبوع") to now, tr("Last week", "الأسبوع الماضي") to before, tr("30 days", "30 يومًا") to values.map { it.value }.average())
                .forEach { (label, v) ->
                    Card(Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(v?.let { m.format(it) } ?: "—", fontSize = 20.sp, fontWeight = FontWeight.Bold); Text(m.unit, fontSize = 11.sp)
                        }
                    }
                }
        }
        Text(tr("Last 30 days", "آخر 30 يومًا"), fontWeight = FontWeight.SemiBold)
        Bars(values.takeLast(30), Modifier.fillMaxWidth().height(160.dp))
        Text(tr("By day", "يومًا بيوم"), fontWeight = FontWeight.SemiBold)
        values.reversed().take(30).forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(d.date.toString(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(m.format(d.value) + " " + m.unit, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun MoreScreen(store: Store, wellness: Wellness, ai: HealthAi?) {
    var page by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = "" }
    when (page) {
        "visit" -> VisitScreen(store, ai)
        "upcoming" -> UpcomingScreen(wellness)
        "profile" -> ProfileScreen(wellness)
        "about" -> AboutScreen(store, ai)
        else -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("More", "المزيد"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            listOf(
                Triple("visit", Icons.Filled.Assignment, tr("Reports and doctor visit", "التقارير وزيارة الطبيب")),
                Triple("upcoming", Icons.Filled.Event, tr("Coming up: tests and follow-ups", "القادم: الفحوصات والمتابعات")),
                Triple("profile", Icons.Filled.Badge, tr("Medical profile", "الملف الطبي")),
                Triple("about", Icons.Filled.Info, tr("About and data", "عن التطبيق والبيانات")),
            ).forEach { (key, icon, label) ->
                Card(Modifier.fillMaxWidth().clickable { page = key }, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp)); Text(label, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun UpcomingScreen(wellness: Wellness) {
    var adding by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(tr("Coming up", "القادم"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Button(onClick = { adding = true }, modifier = Modifier.padding(top = 8.dp)) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text(tr("Plan a test or visit", "خطّط فحصًا أو زيارة")) }
        }
        items(wellness.upcoming.sortedWith(compareBy({ it.done }, { it.due })), key = { it.id }) { u ->
            Card(shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(u.done, { wellness.updateUpcoming(u.copy(done = it)) })
                    Column(Modifier.weight(1f)) {
                        Text(u.title, fontWeight = FontWeight.SemiBold)
                        Text(u.due.toString() + (if (u.note.isNotBlank()) " · ${u.note}" else ""), fontSize = 12.sp,
                            color = if (!u.done && u.due < today) Color(0xFFD64545) else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { wellness.removeUpcoming(u) }) { Icon(Icons.Filled.DeleteOutline, null) }
                }
            }
        }
    }
    if (adding) {
        var title by remember { mutableStateOf("") }
        var due by remember { mutableStateOf(today.plusMonths(3).toString()) }
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { adding = false }, title = { Text(tr("Plan", "خطّط")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(tr("What (e.g. Vitamin D re-test)", "ماذا (مثل: إعادة فيتامين د)")) }, singleLine = true)
                OutlinedTextField(due, { due = it }, label = { Text(tr("When (YYYY-MM-DD)", "متى (YYYY-MM-DD)")) }, singleLine = true)
                OutlinedTextField(note, { note = it }, label = { Text(tr("Note", "ملاحظة")) }, singleLine = true)
            }
        }, confirmButton = {
            TextButton(enabled = title.isNotBlank() && runCatching { LocalDate.parse(due) }.isSuccess, onClick = {
                wellness.addUpcoming(Upcoming(title = title.trim(), due = LocalDate.parse(due), note = note.trim())); adding = false
            }) { Text(tr("Save", "حفظ")) }
        }, dismissButton = { TextButton(onClick = { adding = false }) { Text(tr("Cancel", "إلغاء")) } })
    }
}

@Composable
fun ProfileScreen(wellness: Wellness) {
    var p by remember { mutableStateOf(wellness.profile.value) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Medical profile", "الملف الطبي"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(tr("Kept on this phone; added to the doctor summary.", "يبقى على هذا الجوال، ويُضاف إلى ملخص الطبيب."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(p.bloodType, { p = p.copy(bloodType = it); saved = false }, label = { Text(tr("Blood type", "فصيلة الدم")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(p.conditions, { p = p.copy(conditions = it); saved = false }, label = { Text(tr("Conditions", "الحالات المرضية")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(p.allergies, { p = p.copy(allergies = it); saved = false }, label = { Text(tr("Allergies", "الحساسية")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(p.doctors, { p = p.copy(doctors = it); saved = false }, label = { Text(tr("Doctors and clinics", "الأطباء والعيادات")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(p.notes, { p = p.copy(notes = it); saved = false }, label = { Text(tr("Notes", "ملاحظات")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
        Button(onClick = { wellness.setProfile(p); saved = true }) { Text(if (saved) tr("Saved", "حُفظ") else tr("Save", "حفظ")) }
    }
}
