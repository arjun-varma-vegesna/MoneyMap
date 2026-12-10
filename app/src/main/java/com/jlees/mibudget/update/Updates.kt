// App updates and What's New, from GitHub releases (mi. apps update themselves, no store needed). The rules are pure
// functions (unit-tested); the network calls send nothing but the request.
package com.jlees.mibudget.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val apkUrl: String)

/** What to do at launch about What's New. */
enum class WhatsNewStep { SHOW, RECORD, NONE }

sealed interface NoteBlock {
    data class Heading(val text: String) : NoteBlock
    data class Paragraph(val text: String) : NoteBlock
    data class Bullet(val text: String) : NoteBlock
}

/** A release's notes: its tagline (from the "# mi. X.Y.Z: tagline" title) and the rest, in blocks. */
data class ReleaseNotes(val version: String, val tagline: String?, val blocks: List<NoteBlock>)

object Updates {
    private const val REPO = "https://api.github.com/repos/arjun-varma-vegesna/MoneyMap/releases"
    private const val REPO_PATH_PREFIX = "/arjun-varma-vegesna/MoneyMap/releases/"
    private const val MAX_JSON_BYTES = 2L * 1024 * 1024
    private const val MAX_APK_BYTES = 150L * 1024 * 1024
    private const val MAX_REDIRECTS = 5

    /** Whether a launch check should ask GitHub now: 12 hours after a check last found nothing new (or on clock rollback). */
    fun dueForCheck(now: Long, lastNothingNew: Long) =
        now < lastNothingNew || now - lastNothingNew >= 12 * 3_600_000L

    /** True when [candidate] ("v1.2.3", "V1.2.3", "1.2.3-beta") is a higher version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun clean(v: String) = v.trim().let { if (it.startsWith("v", ignoreCase = true)) it.drop(1) else it }.substringBefore('+')
        fun parts(v: String) = clean(v).substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        fun isPreRelease(v: String) = '-' in clean(v)
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        // Same numeric x.y.z: stable release beats pre-release (e.g. 1.2.0 > 1.2.0-beta).
        return !isPreRelease(candidate) && isPreRelease(current)
    }

    /**
     * [lastSeen]: the version whose notes were last shown ("" none yet). An update shows the new version's notes; a new
     * install (walkthrough not done yet at its first start) only records its version: nothing is new to it.
     */
    fun whatsNewStep(lastSeen: String, current: String, walkthroughDone: Boolean): WhatsNewStep = when {
        lastSeen == current -> WhatsNewStep.NONE
        lastSeen.isEmpty() && !walkthroughDone -> WhatsNewStep.RECORD
        else -> WhatsNewStep.SHOW
    }

    private val LINK = Regex("""\[([^\]]+)]\(([^)]+)\)""")

    /**
     * Release notes markdown as blocks: "#" is the title (its tagline kept), "##"/"###" headings, "-"/"*" bullets, other
     * lines paragraphs. Links keep their text. Lines for developers go: a line that's only a link, and the APK's path.
     */
    fun parseNotes(version: String, markdown: String): ReleaseNotes {
        var tagline: String? = null
        val blocks = mutableListOf<NoteBlock>()
        val para = StringBuilder()
        fun clean(s: String) = LINK.replace(s.trim()) { it.groupValues[1] }
        fun endPara() { if (para.isNotBlank()) blocks += NoteBlock.Paragraph(para.toString().trim()); para.clear() }
        for (raw in markdown.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> endPara()
                LINK.matches(line) || line.contains(".apk") -> endPara()
                line.startsWith("# ") -> { endPara(); tagline = line.removePrefix("# ").substringAfter(": ", "").ifBlank { null } }
                line.startsWith("#") -> { endPara(); blocks += NoteBlock.Heading(clean(line.trimStart('#'))) }
                line.startsWith("- ") || line.startsWith("* ") -> { endPara(); blocks += NoteBlock.Bullet(clean(line.drop(2))) }
                else -> para.append(clean(line)).append(' ')
            }
        }
        endPara()
        return ReleaseNotes(version, tagline, blocks)
    }

    /** Opens [url] over HTTPS only, following HTTPS redirects up to [MAX_REDIRECTS] hops and verifying HTTP 200. */
    private fun openHttps(url: String, readTimeoutMs: Int, accept: String? = null): HttpURLConnection {
        var current = URL(url)
        repeat(MAX_REDIRECTS + 1) {
            require(current.protocol.equals("https", ignoreCase = true)) { "Refusing non-HTTPS update URL" }
            val conn = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "Money Map (Android)")
                if (accept != null) setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                require(!loc.isNullOrBlank()) { "Empty redirect" }
                current = URL(current, loc)
            } else if (code == HttpURLConnection.HTTP_OK) {
                return conn
            } else {
                conn.disconnect()
                if (code == HttpURLConnection.HTTP_NOT_FOUND) throw FileNotFoundException(current.toString())
                error("HTTP $code")
            }
        }
        error("Too many redirects")
    }

    private fun get(url: String): JSONObject {
        val conn = openHttps(url, readTimeoutMs = 10_000, accept = "application/vnd.github+json")
        return try {
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { com.jlees.mibudget.data.copyCapped(it, out, MAX_JSON_BYTES, "Release info too large") }
            JSONObject(out.toString(Charsets.UTF_8.name()))
        } finally {
            conn.disconnect()
        }
    }

    internal fun isTrustedApkUrl(raw: String): Boolean = runCatching {
        val u = URL(raw)
        u.protocol.equals("https", ignoreCase = true) &&
            u.host.equals("github.com", ignoreCase = true) &&
            u.path.startsWith(REPO_PATH_PREFIX, ignoreCase = true) &&
            u.path.endsWith(".apk", ignoreCase = true)
    }.getOrDefault(false)

    /** The latest release if newer than [current] and it ships an APK; a failure (offline) is reported, not "up to date". */
    suspend fun check(current: String): Result<Release?> = withContext(Dispatchers.IO) {
        try {
            val json = get("$REPO/latest")
            val tag = json.getString("tag_name")
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it)?.optString("browser_download_url") }
                // only HTTPS APKs served from this repo's GitHub releases
                .firstOrNull(::isTrustedApkUrl)
            val cleanVersion = tag.trim().let { if (it.startsWith("v", ignoreCase = true)) it.drop(1) else it }
            Result.success(if (apk != null && isNewer(tag, current)) Release(cleanVersion, apk) else null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** The notes of the release tagged "v[version]", null when there's no such release (or it has no notes). */
    suspend fun notes(version: String): ReleaseNotes? = withContext(Dispatchers.IO) {
        val safeTag = java.net.URLEncoder.encode("v$version", "UTF-8")
        try {
            get("$REPO/tags/$safeTag").optString("body").takeIf { it.isNotBlank() }?.let { parseNotes(version, it) }
        } catch (_: FileNotFoundException) { null }
    }

    /** Downloads [release]'s APK over HTTPS into the updates cache using a fixed filename (immune to tag path traversal). */
    suspend fun downloadApk(ctx: Context, release: Release): File = withContext(Dispatchers.IO) {
        require(isTrustedApkUrl(release.apkUrl)) { "Untrusted update URL" }
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "mi-budget-update.apk")
        val conn = openHttps(release.apkUrl, readTimeoutMs = 30_000)
        try {
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    com.jlees.mibudget.data.copyCapped(input, out, MAX_APK_BYTES, "Update package is too large")
                }
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        } finally {
            conn.disconnect()
        }
        file
    }

    /** Hands a downloaded APK [file] to Android's package installer. */
    fun launchInstaller(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Downloads the APK into the cache and hands it to Android's installer, which asks first (and, the first time, to
     * allow installs from mi. Budget). It only accepts an update signed with the same key, and the app's data stays.
     */
    suspend fun downloadAndInstall(ctx: Context, release: Release) {
        val file = downloadApk(ctx, release)
        withContext(Dispatchers.Main) { launchInstaller(ctx, file) }
    }
}
