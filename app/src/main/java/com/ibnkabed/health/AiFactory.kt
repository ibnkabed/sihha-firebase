package com.ibnkabed.health

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.ondevice.DownloadStatus
import com.google.firebase.ai.ondevice.FirebaseAIOnDevice
import com.google.firebase.ai.ondevice.OnDeviceModelStatus
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.remoteconfig.remoteConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** The contest build: Firebase AI Logic hybrid inference (Gemini Nano on the phone first, Gemini in the cloud otherwise). */
val AiFactory = AiProvider { context ->
    if (BuildConfig.FB_API_KEY.isBlank()) null else runCatching { HybridHealthAi(context) }
        .onFailure { Log.e("HybridHealthAi", "Firebase setup failed", it) }.getOrNull()
}

@OptIn(PublicPreviewAPI::class)
class HybridHealthAi(context: Context) : HealthAi {
    private val tag = "HybridHealthAi"

    init {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FB_API_KEY).setApplicationId(BuildConfig.FB_APP_ID)
                .setProjectId(BuildConfig.FB_PROJECT_ID).setGcmSenderId(BuildConfig.FB_SENDER_ID).build())
        }
        // App Check protects the Gemini API; the contest accepts the debug provider.
        // The App Check debug provider keeps its secret in these preferences; a pre-registered token is seeded once.
        if (BuildConfig.APPCHECK_TOKEN.isNotBlank()) {
            val prefs = context.getSharedPreferences("com.google.firebase.appcheck.debug.store." + FirebaseApp.getInstance().persistenceKey, Context.MODE_PRIVATE)
            if (!prefs.contains("com.google.firebase.appcheck.debug.DEBUG_SECRET"))
                prefs.edit().putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", BuildConfig.APPCHECK_TOKEN).apply()
        }
        Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        // Remote Config can switch the cloud model or the inference mode without a new build.
        Firebase.remoteConfig.setDefaultsAsync(mapOf(CLOUD_MODEL to "gemini-3.5-flash-lite", MODE to "PREFER_ON_DEVICE"))
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { Firebase.remoteConfig.fetchAndActivate().await() }
            prepareOnDevice()
        }
    }

    private fun model(json: Schema? = null): GenerativeModel {
        val rc = Firebase.remoteConfig
        val mode = when (rc.getString(MODE)) {
            "ONLY_ON_DEVICE" -> InferenceMode.ONLY_ON_DEVICE
            "PREFER_IN_CLOUD" -> InferenceMode.PREFER_IN_CLOUD
            "ONLY_IN_CLOUD" -> InferenceMode.ONLY_IN_CLOUD
            else -> InferenceMode.PREFER_ON_DEVICE
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = rc.getString(CLOUD_MODEL).ifBlank { "gemini-3.5-flash-lite" },
            generationConfig = json?.let { s -> generationConfig { responseMimeType = "application/json"; responseSchema = s } },
            onDeviceConfig = OnDeviceConfig(mode = mode),
        )
    }

    /** Downloads Gemini Nano early when the phone supports it, so the first request can stay on the phone. */
    private suspend fun prepareOnDevice() {
        runCatching {
            if (FirebaseAIOnDevice.checkStatus() == OnDeviceModelStatus.DOWNLOADABLE) {
                FirebaseAIOnDevice.download().collect { if (it is DownloadStatus.DownloadCompleted) Log.i(tag, "Gemini Nano ready") }
            }
        }.onFailure { Log.w(tag, "on-device check failed", it) }
    }

    override suspend fun status(): String = runCatching {
        when (FirebaseAIOnDevice.checkStatus()) {
            OnDeviceModelStatus.AVAILABLE -> "Gemini Nano is ready on this phone. Requests stay on the phone; the cloud is the fallback."
            OnDeviceModelStatus.DOWNLOADING -> "Gemini Nano is downloading. Until then, Gemini in the cloud answers."
            OnDeviceModelStatus.DOWNLOADABLE -> "Gemini Nano can be downloaded on this phone. Until then, Gemini in the cloud answers."
            else -> "This phone has no on-device model. Gemini in the cloud answers through Firebase AI Logic."
        }
    }.getOrElse { "On-device status unavailable. Gemini in the cloud answers through Firebase AI Logic." }

    private fun onDevice(r: GenerateContentResponse) = r.inferenceSource.toString().contains("DEVICE", ignoreCase = true)

    private fun lang(l: String) = if (l == "ar") "Arabic" else "English"

    override suspend fun explain(series: TestSeries, language: String): AiAnswer {
        val history = series.results.joinToString("\n") { "${it.date}: ${fmt(it.value)} ${it.unit} (lab range ${rangeText(it)})" }
        val prompt = """
            You help a person understand their own lab results. Write in ${lang(language)}, in 4 to 6 short sentences, plain words.
            Say what the test generally measures, where the latest value sits against the lab's range, and how it moved over time.
            Do not diagnose, do not name diseases as likely, do not recommend doses or treatment. End by suggesting what to ask the doctor.
            Test: ${series.name}
            History (oldest first):
            $history
        """.trimIndent()
        val r = model().generateContent(prompt)
        return AiAnswer(clean(r.text), onDevice(r))
    }

    override suspend fun visitBrief(ruleSummary: String, language: String): AiAnswer {
        val prompt = """
            Turn these personal health notes into a brief for a doctor visit, in ${lang(language)}.
            Three parts: "What changed", "Questions to ask", "Current medications and supplements". Bullets, under 120 words.
            Use only the facts below; do not add diagnoses or advice.
            $ruleSummary
        """.trimIndent()
        val r = model().generateContent(prompt)
        return AiAnswer(clean(r.text), onDevice(r))
    }

    override suspend fun readReport(photo: Bitmap): Pair<List<LabResult>, Boolean> {
        // Every field is a plain string the model copies from the paper; the app parses numbers and limits itself.
        val schema = Schema.obj(mapOf(
            "sample_date" to Schema.string(),
            "results" to Schema.array(Schema.obj(mapOf(
                "test" to Schema.string(), "value" to Schema.string(), "unit" to Schema.string(), "range" to Schema.string(),
            ))),
        ))
        val r = model(schema).generateContent(content {
            image(photo)
            text("""
                This is a photo of a medical lab report. Copy every numeric test result printed on it, exactly as printed.
                test = the test name; value = the result number only; unit = the unit only (for example g/dL);
                range = the reference range text as printed (for example "13.5 - 17.5" or "< 100"), or "" if none.
                sample_date = the sample collection date as YYYY-MM-DD, or "" if none. Do not invent anything.
            """.trimIndent())
        })
        val root = JSONObject(r.text ?: "{}")
        val date = runCatching { LocalDate.parse(root.optString("sample_date")) }.getOrDefault(LocalDate.now())
        val arr = root.optJSONArray("results") ?: JSONArray()
        val num = Regex("""-?\d+(?:[.,]\d+)?""")
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            runCatching {
                val value = num.find(o.getString("value"))!!.value.replace(',', '.').toDouble()
                val range = o.optString("range")
                val nums = num.findAll(range.replace(Regex("""(\d)\s*-\s*(\d)"""), "$1 $2")).map { it.value.replace(',', '.').toDouble() }.toList()
                val (low, high) = when {
                    nums.size >= 2 -> nums[0] to nums[1]
                    nums.size == 1 && (range.contains('<') || range.contains('≤')) -> null to nums[0]
                    nums.size == 1 && (range.contains('>') || range.contains('≥')) -> nums[0] to null
                    else -> null to null
                }
                LabResult(test = o.getString("test").trim(), value = value, unit = o.optString("unit").trim(),
                    low = low, high = high, date = date)
            }.getOrNull()
        }
        return list to onDevice(r)
    }

    /** Answers are shown as plain text: drop markdown emphasis and turn list stars into bullets. */
    private fun clean(s: String?) = s.orEmpty().replace("**", "").replace(Regex("\\*([^*\\n]+)\\*"), "$1").replace(Regex("(?m)^\\s*[*-]\\s+"), "• ").trim()

    companion object {
        const val CLOUD_MODEL = "cloud_model"
        const val MODE = "inference_mode"
    }
}
