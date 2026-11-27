package com.ibnkabed.health

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs

/** One lab value as printed on a report. Reference limits come from the user's own lab report. */
data class LabResult(
    val id: String = UUID.randomUUID().toString(),
    val test: String,
    val value: Double,
    val unit: String,
    val low: Double?,
    val high: Double?,
    val date: LocalDate,
    val note: String = "",
)

data class Med(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val dose: String,
    val schedule: String,
    val supplement: Boolean,
    val active: Boolean = true,
)

enum class Level { LOW, NORMAL, HIGH, UNKNOWN }

fun LabResult.level(): Level = when {
    low == null && high == null -> Level.UNKNOWN
    low != null && value < low -> Level.LOW
    high != null && value > high -> Level.HIGH
    else -> Level.NORMAL
}

/** Common tests with typical adult ranges, only to prefill the form; the user's own report always wins. */
data class CatalogTest(val name: String, val unit: String, val low: Double?, val high: Double?)

val CATALOG = listOf(
    CatalogTest("Vitamin D (25-OH)", "ng/mL", 30.0, 100.0),
    CatalogTest("Vitamin B12", "pg/mL", 200.0, 900.0),
    CatalogTest("Ferritin", "ng/mL", 30.0, 400.0),
    CatalogTest("Hemoglobin", "g/dL", 13.5, 17.5),
    CatalogTest("HbA1c", "%", 4.0, 5.6),
    CatalogTest("Fasting glucose", "mg/dL", 70.0, 99.0),
    CatalogTest("LDL cholesterol", "mg/dL", null, 100.0),
    CatalogTest("HDL cholesterol", "mg/dL", 40.0, null),
    CatalogTest("Triglycerides", "mg/dL", null, 150.0),
    CatalogTest("TSH", "mIU/L", 0.4, 4.0),
    CatalogTest("Creatinine", "mg/dL", 0.7, 1.3),
    CatalogTest("ALT", "U/L", 7.0, 56.0),
    CatalogTest("CRP", "mg/L", null, 5.0),
    CatalogTest("Uric acid", "mg/dL", 3.4, 7.0),
)

/** A test's history, newest last. */
data class TestSeries(val name: String, val results: List<LabResult>) {
    val latest get() = results.last()
    val previous get() = results.getOrNull(results.size - 2)
    /** Percent change from the previous value, or null with one value. */
    val change: Double? get() = previous?.let { p -> if (p.value == 0.0) null else (latest.value - p.value) / abs(p.value) * 100 }
}

class Store(context: Context) {
    private val file = File(context.filesDir, "health.json")
    val results = mutableStateListOf<LabResult>()
    val meds = mutableStateListOf<Med>()

    init { load() }

    fun series(): List<TestSeries> = results.groupBy { it.test.trim().lowercase() }
        .map { (_, list) -> TestSeries(list.first().test.trim(), list.sortedBy { it.date }) }
        .sortedWith(compareBy<TestSeries> { it.latest.level() == Level.NORMAL || it.latest.level() == Level.UNKNOWN }
            .thenByDescending { it.latest.date })

    fun seriesOf(name: String) = series().firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun add(r: LabResult) { results.add(r); save() }
    fun addAll(list: List<LabResult>) { results.addAll(list); save() }
    fun remove(r: LabResult) { results.removeAll { it.id == r.id }; save() }
    fun add(m: Med) { meds.add(m); save() }
    fun update(m: Med) { val i = meds.indexOfFirst { it.id == m.id }; if (i >= 0) meds[i] = m; save() }
    fun remove(m: Med) { meds.removeAll { it.id == m.id }; save() }
    fun clear() { results.clear(); meds.clear(); save() }

    fun exportJson(): String = toJson().toString(2)

    fun importJson(text: String) {
        val o = JSONObject(text)
        results.clear(); meds.clear()
        fromJson(o)
        save()
    }

    private fun toJson() = JSONObject().apply {
        put("version", 1)
        put("results", JSONArray().apply {
            results.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id); put("test", r.test); put("value", r.value); put("unit", r.unit)
                    r.low?.let { put("low", it) }; r.high?.let { put("high", it) }
                    put("date", r.date.toString()); put("note", r.note)
                })
            }
        })
        put("meds", JSONArray().apply {
            meds.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id); put("name", m.name); put("dose", m.dose); put("schedule", m.schedule)
                    put("supplement", m.supplement); put("active", m.active)
                })
            }
        })
    }

    private fun fromJson(o: JSONObject) {
        o.optJSONArray("results")?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.getJSONObject(i)
                results.add(LabResult(
                    id = r.optString("id", UUID.randomUUID().toString()),
                    test = r.getString("test"), value = r.getDouble("value"), unit = r.optString("unit"),
                    low = if (r.has("low")) r.getDouble("low") else null,
                    high = if (r.has("high")) r.getDouble("high") else null,
                    date = LocalDate.parse(r.getString("date")), note = r.optString("note"),
                ))
            }
        }
        o.optJSONArray("meds")?.let { a ->
            for (i in 0 until a.length()) {
                val m = a.getJSONObject(i)
                meds.add(Med(
                    id = m.optString("id", UUID.randomUUID().toString()), name = m.getString("name"),
                    dose = m.optString("dose"), schedule = m.optString("schedule"),
                    supplement = m.optBoolean("supplement"), active = m.optBoolean("active", true),
                ))
            }
        }
    }

    private fun load() {
        if (!file.exists()) return
        runCatching { fromJson(JSONObject(file.readText())) }
    }

    private fun save() {
        val tmp = File(file.parentFile, "health.json.tmp")
        tmp.writeText(toJson().toString())
        tmp.renameTo(file)
    }
}

/** The visit summary without any model: what is out of range, what moved, what is taken. */
fun ruleSummary(store: Store, s: (Int) -> String): String {
    val series = store.series()
    val out = series.filter { it.latest.level() == Level.LOW || it.latest.level() == Level.HIGH }
    val moved = series.filter { (it.change?.let { c -> abs(c) >= 10 } ?: false) }
    val meds = store.meds.filter { it.active }
    return buildString {
        appendLine(s(R.string.sum_out))
        if (out.isEmpty()) appendLine("• " + s(R.string.sum_none))
        out.forEach { t -> appendLine("• ${t.name}: ${fmt(t.latest.value)} ${t.latest.unit} (${rangeText(t.latest)}) — ${t.latest.date}") }
        appendLine()
        appendLine(s(R.string.sum_moved))
        if (moved.isEmpty()) appendLine("• " + s(R.string.sum_none))
        moved.forEach { t -> appendLine("• ${t.name}: ${fmt(t.previous!!.value)} → ${fmt(t.latest.value)} ${t.latest.unit} (${signed(t.change!!)}%)") }
        appendLine()
        appendLine(s(R.string.sum_meds))
        if (meds.isEmpty()) appendLine("• " + s(R.string.sum_none))
        meds.forEach { m -> appendLine("• ${m.name} ${m.dose} — ${m.schedule}") }
    }.trim()
}

fun fmt(v: Double): String = if (v == Math.floor(v) && abs(v) < 1e7) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')
fun signed(v: Double) = (if (v > 0) "+" else "") + "%.0f".format(v)
fun rangeText(r: LabResult) = when {
    r.low != null && r.high != null -> "${fmt(r.low)}–${fmt(r.high)}"
    r.low != null -> "≥ ${fmt(r.low)}"
    r.high != null -> "≤ ${fmt(r.high)}"
    else -> "—"
}
