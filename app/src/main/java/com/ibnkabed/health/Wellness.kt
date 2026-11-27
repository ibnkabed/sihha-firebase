package com.ibnkabed.health

import android.content.Context
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** The watch sections, as on the owner's desktop Sihha («البيانات»). */
enum class Metric(val en: String, val ar: String, val unit: String, val higherIsBetter: Boolean?) {
    STEPS("Steps", "الخطوات", "steps", true),
    SLEEP("Sleep", "النوم", "h", true),
    HEART("Heart rate", "القلب", "bpm", null),
    RESTING_HEART("Resting heart rate", "نبض الراحة", "bpm", false),
    EXERCISE("Exercise", "التمارين", "min", true),
    STRESS("Stress", "التوتر", "score", false),
    OXYGEN("Blood oxygen", "الأكسجين", "%", true),
    BREATHING("Breathing rate", "التنفس", "/min", null),
    SKIN_TEMP("Skin temperature", "حرارة الجلد", "°C", null);

    fun label(ar: Boolean) = if (ar) this.ar else en
}

data class DayValue(val date: LocalDate, val value: Double)

/** Where watch data comes from: Health Connect (contest build) or HUAWEI Health Kit (AppGallery build). */
interface HealthSource {
    val name: String
    /** Metrics this source can provide at all. */
    val metrics: List<Metric>
    /** True when the platform service exists on this phone. */
    fun available(context: Context): Boolean
    suspend fun granted(): Boolean
    /** The permission request the UI launches; its result tells whether access was granted. */
    fun permissionContract(): ActivityResultContract<Unit, Boolean>
    /** One value per day for the last [days] days (missing days are absent). */
    suspend fun read(metric: Metric, days: Int): List<DayValue>
    /** Writes two weeks of sample data, for a demo phone with no watch. False when the source cannot. */
    suspend fun writeSample(): Boolean = false
}

/** Follow-ups and re-tests the user plans («القادم»). */
data class Upcoming(val id: String = UUID.randomUUID().toString(), val title: String, val due: LocalDate, val note: String = "", val done: Boolean = false)

/** The medical profile («الملف الطبي»). */
data class MedicalProfile(
    val bloodType: String = "", val conditions: String = "", val allergies: String = "",
    val doctors: String = "", val notes: String = "",
)

/** Cached daily values (from the source or an imported file), so the data section works offline. */
class Wellness(context: Context) {
    private val file = File(context.filesDir, "wellness.json")
    val upcoming = mutableStateListOf<Upcoming>()
    val profile = mutableStateOf(MedicalProfile())
    val cache = mutableStateOf<Map<Metric, List<DayValue>>>(emptyMap())
    val syncedAt = mutableStateOf("")

    init { load() }

    fun addUpcoming(u: Upcoming) { upcoming.add(u); save() }
    fun updateUpcoming(u: Upcoming) { val i = upcoming.indexOfFirst { it.id == u.id }; if (i >= 0) upcoming[i] = u; save() }
    fun removeUpcoming(u: Upcoming) { upcoming.removeAll { it.id == u.id }; save() }
    fun setProfile(p: MedicalProfile) { profile.value = p; save() }

    fun putSeries(data: Map<Metric, List<DayValue>>, stamp: String) {
        cache.value = cache.value + data
        syncedAt.value = stamp
        save()
    }

    /** Imports a JSON file {"metric": [{"date": "YYYY-MM-DD", "value": n}]} or CSV lines `metric,date,value`. */
    fun importText(text: String): Int {
        val out = mutableMapOf<Metric, MutableList<DayValue>>()
        val t = text.trim()
        if (t.startsWith("{")) {
            val o = JSONObject(t)
            for (key in o.keys()) {
                val m = Metric.entries.firstOrNull { it.name.equals(key, true) || it.en.equals(key, true) } ?: continue
                val a = o.getJSONArray(key)
                for (i in 0 until a.length()) {
                    val r = a.getJSONObject(i)
                    out.getOrPut(m) { mutableListOf() }.add(DayValue(LocalDate.parse(r.getString("date")), r.getDouble("value")))
                }
            }
        } else {
            t.lines().forEach { line ->
                val p = line.split(',').map { it.trim() }
                val m = Metric.entries.firstOrNull { it.name.equals(p.getOrNull(0), true) || it.en.equals(p.getOrNull(0), true) } ?: return@forEach
                runCatching { out.getOrPut(m) { mutableListOf() }.add(DayValue(LocalDate.parse(p[1]), p[2].toDouble())) }
            }
        }
        val merged = out.mapValues { (m, v) -> ((cache.value[m] ?: emptyList()) + v).associateBy { it.date }.values.sortedBy { it.date } }
        putSeries(merged, "file " + LocalDate.now())
        return out.values.sumOf { it.size }
    }

    private fun save() {
        val o = JSONObject()
        o.put("upcoming", JSONArray().apply {
            upcoming.forEach { u -> put(JSONObject().put("id", u.id).put("title", u.title).put("due", u.due.toString()).put("note", u.note).put("done", u.done)) }
        })
        val p = profile.value
        o.put("profile", JSONObject().put("bloodType", p.bloodType).put("conditions", p.conditions).put("allergies", p.allergies)
            .put("doctors", p.doctors).put("notes", p.notes))
        o.put("cache", JSONObject().apply {
            cache.value.forEach { (m, list) -> put(m.name, JSONArray().apply { list.forEach { put(JSONObject().put("date", it.date.toString()).put("value", it.value)) } }) }
        })
        o.put("syncedAt", syncedAt.value)
        val tmp = File(file.parentFile, "wellness.json.tmp")
        tmp.writeText(o.toString()); tmp.renameTo(file)
    }

    private fun load() {
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(file.readText())
            o.optJSONArray("upcoming")?.let { a ->
                for (i in 0 until a.length()) {
                    val u = a.getJSONObject(i)
                    upcoming.add(Upcoming(u.getString("id"), u.getString("title"), LocalDate.parse(u.getString("due")), u.optString("note"), u.optBoolean("done")))
                }
            }
            o.optJSONObject("profile")?.let { p ->
                profile.value = MedicalProfile(p.optString("bloodType"), p.optString("conditions"), p.optString("allergies"), p.optString("doctors"), p.optString("notes"))
            }
            o.optJSONObject("cache")?.let { c ->
                cache.value = c.keys().asSequence().mapNotNull { k ->
                    val m = Metric.entries.firstOrNull { it.name == k } ?: return@mapNotNull null
                    val a = c.getJSONArray(k)
                    m to (0 until a.length()).map { DayValue(LocalDate.parse(a.getJSONObject(it).getString("date")), a.getJSONObject(it).getDouble("value")) }
                }.toMap()
            }
            syncedAt.value = o.optString("syncedAt")
        }
    }
}

/** Mean of the last 7 days and of the 7 before, for the home cards. */
fun weekMeans(list: List<DayValue>): Pair<Double?, Double?> {
    val today = LocalDate.now()
    val thisWeek = list.filter { it.date > today.minusDays(7) }.map { it.value }
    val lastWeek = list.filter { it.date <= today.minusDays(7) && it.date > today.minusDays(14) }.map { it.value }
    return (thisWeek.takeIf { it.isNotEmpty() }?.average()) to (lastWeek.takeIf { it.isNotEmpty() }?.average())
}
