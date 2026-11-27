package com.ibnkabed.health

import android.content.Context
import android.graphics.Bitmap

/** A model's answer and where it ran: on the phone (Gemini Nano) or in the cloud (Gemini). */
data class AiAnswer(val text: String, val onDevice: Boolean)

/** AI features. Only the contest build has them; the HUAWEI build gets null from [AiFactory]. */
interface HealthAi {
    /** One line for the user: is the on-device model ready, downloading, or unavailable (cloud only). */
    suspend fun status(): String

    /** Plain-language explanation of one test's history. No diagnosis. */
    suspend fun explain(series: TestSeries, language: String): AiAnswer

    /** A short brief to hand a doctor, written from the rule summary. */
    suspend fun visitBrief(ruleSummary: String, language: String): AiAnswer

    /** Reads the values printed on a photographed lab report, for the user to review before saving. */
    suspend fun readReport(photo: Bitmap): Pair<List<LabResult>, Boolean>
}

fun interface AiProvider { fun create(context: Context): HealthAi? }
