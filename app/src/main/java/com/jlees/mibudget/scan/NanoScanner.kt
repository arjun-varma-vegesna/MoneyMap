package com.jlees.mibudget.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.generationConfig
import com.google.mlkit.genai.prompt.modelConfig
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.LocalDate

/** Gemini Nano availability on this phone. */
/** [UNKNOWN]: the phone's AI service didn't answer this time (busy, updating) — not the same as unsupported. */
enum class NanoStatus {
    UNSUPPORTED, NEEDS_DOWNLOAD, DOWNLOADING, READY, UNKNOWN;

    /** Won't change while the app runs: no need to keep checking. */
    val settled get() = this == READY || this == UNSUPPORTED
}

/**
 * Why AICore couldn't be asked about Gemini Nano, as it answered: its [code] (a `GenAiException.ErrorCode`), its own
 * [aiCore] code, or [timedOut] when it didn't answer at all; [other] names any other failure.
 */
data class NanoProblem(val code: Int? = null, val aiCore: Int? = null, val timedOut: Boolean = false, val other: String? = null)

/** What Settings › Scanner says when Gemini Nano couldn't be checked: plain words, and what to do. Pure. */
fun nanoProblemLine(p: NanoProblem?): String = when {
    p == null -> "Couldn't check with Android right now · tap to check again"
    p.timedOut -> "Android's AI service didn't answer · tap to check again"
    p.code == -101 -> "Android's AI service needs an update · update AICore from the Play Store, then tap here"
    p.code == 604 -> "Your phone needs a system update first · then tap to check again"
    p.code == 9 -> "Android's AI service is busy · tap to check again"
    p.code == 30 -> "Android answers only while mi. Budget is open · tap to check again"
    p.code == 501 -> "Not enough free space for Gemini Nano · free some up, then tap here"
    p.code == 27 -> "Android paused AI use to save battery · try again later"
    else -> "Couldn't check with Android right now · tap to check again"
}

/** The raw answer, for the row's details and a bug report ("Android's answer: error 8, AICore 3"), or null. Pure. */
fun nanoProblemDetail(p: NanoProblem?): String? = when {
    p == null -> null
    p.timedOut -> "Android's answer: none in 15 seconds"
    p.code != null -> "Android's answer: error ${p.code}" + (p.aiCore?.let { ", AICore $it" } ?: "")
    p.other != null -> "Android's answer: ${p.other}"
    else -> null
}

/**
 * Which model to use, from AICore's answer about each (in the order asked, best model first; null = couldn't ask):
 * the best answer wins (ready, then being fetched, then fetchable), the earlier model on a tie. "Unsupported" counts
 * only when every model was answered: with any unanswered, it's [NanoStatus.UNKNOWN]. Returns the status and the index
 * of the model to use.
 */
internal fun pickNano(answers: List<NanoStatus?>): Pair<NanoStatus, Int> {
    fun rank(s: NanoStatus) = when (s) {
        NanoStatus.READY -> 4; NanoStatus.DOWNLOADING -> 3; NanoStatus.NEEDS_DOWNLOAD -> 2; NanoStatus.UNSUPPORTED -> 1; NanoStatus.UNKNOWN -> 0
    }
    val best = answers.withIndex().filter { it.value != null }.maxByOrNull { rank(it.value!!) * 10 - it.index }
        ?: return NanoStatus.UNKNOWN to 0
    if (best.value == NanoStatus.UNSUPPORTED && answers.any { it == null }) return NanoStatus.UNKNOWN to 0
    return best.value!! to best.index
}

/**
 * Gemini Nano through ML Kit's GenAI Prompt API. The model belongs to the phone (Android's
 * AICore service), so mi. Budget doesn't download or store anything; on supported phones that
 * haven't fetched it yet, AICore downloads it itself.
 */
class NanoScanner(private val context: android.content.Context) {
    /** Gemini Nano reads for the app: it's the scanner picked in Settings › Scanner, and ready on this phone. */
    suspend fun readyAsScanner(settings: com.jlees.mibudget.data.SettingsRepository): Boolean =
        settings.current().scanEngine == ScanEngine.GEMINI_NANO && status() == NanoStatus.READY

    /**
     * One client per model AICore may offer: the full model first (it reads best), then the fast one, since a phone (or
     * a newer Gemini Nano) can offer only one of them. The best one the phone has is used ([chosen]).
     */
    private val clients = listOf(ModelPreference.FULL to "full", ModelPreference.FAST to "fast").map { (p, name) ->
        name to lazy { Generation.getClient(generationConfig { modelConfig = modelConfig { preference = p } }) }
    }
    @Volatile private var chosen = 0
    /** Whether [status] has found which model to use yet. */
    @Volatile private var checked = false
    /** Why the last check couldn't ask AICore (shown in Settings › Scanner), or null once one was answered. */
    @Volatile var problem: NanoProblem? = null
        private set
    private val model get() = clients[chosen].second.value

    /**
     * Asks AICore about each model and keeps the best answer: ready, then being fetched, then fetchable. A check that
     * fails (AICore busy or updating, a newer phone it can't answer yet) is retried once; if any check failed and none
     * succeeded, it's [NanoStatus.UNKNOWN], never "unsupported", so nobody's scanner is switched off over a hiccup.
     * Each answer goes to the phone's own log (tag "mi-budget"), so "it's not offered" can be diagnosed.
     */
    suspend fun status(): NanoStatus {
        // No AICore on this phone at all (most phones before 2024): nothing to ask
        if (!hasAiCore()) { android.util.Log.i(TAG, "Gemini Nano: no AICore on this phone"); return NanoStatus.UNSUPPORTED }
        val answers = mutableListOf<NanoStatus?>()
        for ((name, client) in clients) {
            answers += check(name, client)
            if (answers.last() == NanoStatus.READY) break // the best there is: no need to ask about the others
        }
        val (result, at) = pickNano(answers)
        if (result != NanoStatus.UNKNOWN) { chosen = at; checked = true; problem = null }
        android.util.Log.i(TAG, "Gemini Nano: $result (using the ${clients[chosen].first} model)")
        return result
    }

    private fun hasAiCore(): Boolean = runCatching {
        context.packageManager.getApplicationInfo("com.google.android.aicore", 0).enabled
    }.getOrDefault(false)

    /** One model's status, or null when AICore couldn't be asked (after one retry). */
    private suspend fun check(name: String, client: Lazy<GenerativeModel>): NanoStatus? {
        repeat(2) { attempt ->
            try {
                val code = kotlinx.coroutines.withTimeoutOrNull(15_000L) { client.value.checkStatus() }
                if (code != null) {
                    val s = when (code) {
                        FeatureStatus.AVAILABLE -> NanoStatus.READY
                        FeatureStatus.DOWNLOADABLE -> NanoStatus.NEEDS_DOWNLOAD
                        FeatureStatus.DOWNLOADING -> NanoStatus.DOWNLOADING
                        FeatureStatus.UNAVAILABLE -> NanoStatus.UNSUPPORTED
                        else -> null
                    }
                    android.util.Log.i(TAG, "Gemini Nano ($name model): AICore says $code")
                    return s
                }
                android.util.Log.w(TAG, "Gemini Nano ($name model): AICore didn't answer in 15 s")
                problem = NanoProblem(timedOut = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val g = e as? GenAiException
                android.util.Log.w(TAG, "Gemini Nano ($name model): check failed (error ${g?.errorCode}, AICore ${g?.aiCoreErrorCode})", e)
                problem = if (g != null) NanoProblem(g.errorCode, g.aiCoreErrorCode) else NanoProblem(other = e.javaClass.simpleName)
            }
            if (attempt == 0) kotlinx.coroutines.delay(500)
        }
        return null
    }

    /** Asks the phone to fetch Gemini Nano. Emits progress ("12 MB downloaded"), then "done", or "failed". */
    fun download(): Flow<String> = kotlinx.coroutines.flow.flow {
        if (!checked) status()
        model.download().collect { s ->
            emit(when (s) {
                is DownloadStatus.DownloadStarted -> "Starting…"
                is DownloadStatus.DownloadProgress -> "${s.totalBytesDownloaded / 1_000_000} MB downloaded"
                DownloadStatus.DownloadCompleted -> "done"
                is DownloadStatus.DownloadFailed -> "failed" // AICore's own message is for developers, not shown
            })
        }
    }

    suspend fun warmUp() {
        if (!checked) status()
        runCatching { model.warmup() }
    }

    /** Asks Gemini Nano about text alone (a payment text the rules couldn't read); its reply, or null. */
    suspend fun askText(prompt: String): String? {
        if (!checked) status()
        return try {
            kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                model.generateContent(generateContentRequest(TextPart(prompt)) { temperature = 0.1f; topK = 1; maxOutputTokens = 256 })
                    .candidates.firstOrNull()?.text
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Gemini Nano couldn't read the text", e)
            null
        }
    }

    /**
     * Reads the picture (vision only). If this phone's Gemini Nano can't take images, it returns
     * null and the scan simply uses the Standard reader's result.
     */
    suspend fun read(image: File, today: LocalDate, prompt: String? = null, maxTokens: Int = 256): String? {
        if (!checked) status() // which model this phone has (the full one, or only the fast one)
        val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decode(image) } ?: return null
        var finished = false
        val viaImage = try {
            // A stuck answer shouldn't leave the scan spinning forever: after 30 s, fall back to Standard.
            kotlinx.coroutines.withTimeoutOrNull(30_000L) {
                val reply = model.generateContent(
                    generateContentRequest(ImagePart(bitmap), TextPart(prompt ?: SmartScanParser.prompt(today))) {
                        temperature = 0.1f
                        topK = 1
                        maxOutputTokens = maxTokens
                    }
                ).candidates.firstOrNull()?.text
                // Mark finished inside the timeout block so empty/null replies still recycle the bitmap.
                finished = true
                reply
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            finished = true
            android.util.Log.w(TAG, "Gemini Nano couldn't read the picture; the Standard reader's result is used", e)
            null
        } finally {
            // Freed once Gemini Nano is done with it. After a timeout or cancel it may still be
            // reading the picture, so it's left to the garbage collector instead.
            if (finished) bitmap.recycle()
        }
        return viaImage?.takeIf { it.isNotBlank() }
    }

    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) sample *= 2
        return runCatching { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull()
    }

    private companion object { const val TAG = "mi-budget" }
}
