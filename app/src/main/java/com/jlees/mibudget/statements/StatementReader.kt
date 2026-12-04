// Reading a statement file the person picked: what it is, then its rows (or its table, for the columns to be checked).
// PDF pages are drawn (PdfRenderer) and read by the text reader, or by Gemini Nano when it's the scanner and ready;
// pictures the same way. Nothing leaves the phone; drawn pages are temporary files deleted at once.
package com.jlees.mibudget.statements

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.jlees.mibudget.scan.NanoScanner
import com.jlees.mibudget.scan.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

/** What reading a statement came to. */
sealed interface StatementRead {
    /** A CSV or Excel table: its rows once [layout] is confirmed (already, when [remembered] from this bank's last file). */
    data class Table(val table: List<List<String>>, val layout: CsvLayout?, val remembered: Boolean) : StatementRead
    /** Rows read straight away. [pages]: read from pictures (a PDF or screenshot), so Advanced Rescan can read them again. */
    data class Rows(val rows: List<StatementRow>, val printedDebits: Long?, val pages: Boolean, val byAi: Boolean) : StatementRead
    /** A PDF with a password (Android 15 and later can open it with one). [wrong]: the one given didn't work. */
    data class NeedsPassword(val wrong: Boolean) : StatementRead
    data class Problem(val message: String) : StatementRead
}

class StatementReader(
    private val context: Context,
    private val ocr: OcrEngine,
    private val nano: NanoScanner,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val layoutsFile get() = File(context.filesDir, "statements/layouts.json")

    /**
     * Reads [uri]. [password] for a locked PDF; [useAi]: Gemini Nano reads a PDF or picture's pages. [onPage]: a PDF's
     * progress (page, of pages), as each page is started.
     */
    suspend fun read(
        uri: Uri, name: String?, password: String? = null, useAi: Boolean, onPage: (Int, Int) -> Unit = { _, _ -> },
    ): StatementRead = withContext(Dispatchers.IO) {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                java.io.ByteArrayOutputStream().also { com.jlees.mibudget.data.copyCapped(input, it, MAX_BYTES, "too big") }.toByteArray()
            }
        }.getOrNull() ?: return@withContext StatementRead.Problem("Couldn't open that file. It may be too big, or gone.")
        when (StatementKinds.detect(name, bytes.copyOf(minOf(bytes.size, 1024)))) {
            StatementKind.CSV -> table(Csv.parse(String(bytes, Charsets.UTF_8)))
            StatementKind.XLSX -> runCatching { table(Xlsx.table(bytes)) }.getOrElse { StatementRead.Problem("Couldn't read that spreadsheet. Save it as CSV from your bank's site, then try again.") }
            StatementKind.OFX -> rowsOrProblem(Ofx.rows(String(bytes, Charsets.ISO_8859_1)))
            StatementKind.QIF -> rowsOrProblem(Qif.rows(String(bytes, Charsets.ISO_8859_1)))
            StatementKind.PDF -> pdf(bytes, password, useAi, onPage)
            StatementKind.IMAGE -> picture(uri, useAi)
            StatementKind.XLS -> StatementRead.Problem("That's an old Excel file. Save it as .xlsx or CSV from your bank's site, then try again.")
            StatementKind.UNKNOWN -> StatementRead.Problem("mi. Budget can't read that kind of file. Try a CSV, Excel, PDF or OFX statement from your bank.")
        }
    }

    private fun rowsOrProblem(rows: List<StatementRow>) =
        if (rows.isEmpty()) StatementRead.Problem("No transactions found in that file.") else StatementRead.Rows(rows, null, pages = false, byAi = false)

    private fun table(t: List<List<String>>): StatementRead {
        if (t.size < 2) return StatementRead.Problem("No transactions found in that file.")
        val guess = StatementTables.guess(t)
        // this bank's layout from its last file, when its column names are the same
        val remembered = guess?.let { g -> layouts()[StatementTables.signature(t, g)] }
        return StatementRead.Table(t, remembered ?: guess, remembered != null)
    }

    /** Remembers [layout] for files with [table]'s column names (this bank's next statement skips the check). */
    fun remember(table: List<List<String>>, layout: CsvLayout) = runCatching {
        val all = layouts() + (StatementTables.signature(table, layout) to layout)
        layoutsFile.parentFile?.mkdirs()
        com.jlees.mibudget.data.writeAtomically(layoutsFile, json.encodeToString(MapSerializer(String.serializer(), CsvLayout.serializer()), all.entries.toList().takeLast(50).associate { it.key to it.value }))
    }

    private fun layouts(): Map<String, CsvLayout> = runCatching {
        json.decodeFromString(MapSerializer(String.serializer(), CsvLayout.serializer()), layoutsFile.readText())
    }.getOrDefault(emptyMap())

    private suspend fun pdf(bytes: ByteArray, password: String?, ai: Boolean, onPage: (Int, Int) -> Unit): StatementRead {
        val tmp = File(File(context.cacheDir, "scan").apply { mkdirs() }, "statement-${System.nanoTime()}.pdf")
        try {
            tmp.writeBytes(bytes)
            val fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                if (Build.VERSION.SDK_INT >= 35 && password != null) PdfRenderer(fd, android.graphics.pdf.LoadParams.Builder().setPassword(password).build())
                else PdfRenderer(fd)
            } catch (e: SecurityException) {
                fd.close()
                // locked: Android 15+ can open it with the password; older phones need an unlocked copy
                return if (Build.VERSION.SDK_INT >= 35) StatementRead.NeedsPassword(wrong = password != null)
                else StatementRead.Problem("This statement has a password. Save an unlocked copy (from your bank's site or a PDF app), then try again.")
            } catch (e: Exception) {
                fd.close()
                return StatementRead.Problem("Couldn't open that PDF.")
            }
            val lines = ArrayList<String>(); val byPage = ArrayList<Pair<List<StatementRow>, List<String>>>(); var byAi = false
            renderer.use { r ->
                val pages = minOf(r.pageCount, MAX_PAGES)
                for (i in 0 until pages) {
                    onPage(i + 1, pages)
                    val bmp = r.openPage(i).use { page ->
                        val scale = 1800f / page.width.coerceAtLeast(1)
                        Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(Color.WHITE)
                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    try {
                        val pageRows = if (ai) aiRows(bmp) else emptyList()
                        if (pageRows.isNotEmpty()) byAi = true
                        val pageLines = ocr.readBitmap(bmp).lines.map { it.text }
                        lines += pageLines
                        byPage += pageRows to pageLines
                    } finally { bmp.recycle() }
                }
            }
            val rows = StatementLines.pages(byPage, yearOf(lines))
            return if (rows.isEmpty()) StatementRead.Problem("No transactions found in that PDF. If it's a scan, try a clearer copy, or turn on Gemini Nano in Settings › Scanner.")
            else StatementRead.Rows(rows, StatementLines.printedDebits(lines), pages = true, byAi = byAi)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun picture(uri: Uri, ai: Boolean): StatementRead {
        if (ai) {
            val file = ocr.prepareModelImage(uri)
            try {
                val rows = file?.let { f -> nano.read(f, LocalDate.now(), StatementAi.prompt, maxTokens = 2048)?.let { StatementAi.parse(it, LocalDate.now()) } }.orEmpty()
                if (rows.isNotEmpty()) return StatementRead.Rows(rows, null, pages = true, byAi = true)
            } finally { file?.delete() }
        }
        val lines = runCatching { ocr.scan(uri).pages.firstOrNull()?.lines?.map { it.text } }.getOrNull().orEmpty()
        val rows = StatementLines.rows(lines, yearOf(lines))
        return if (rows.isEmpty()) StatementRead.Problem("No transactions found in that picture.")
        else StatementRead.Rows(rows, StatementLines.printedDebits(lines), pages = true, byAi = false)
    }

    /** Gemini Nano reading one drawn page (as a picture), or nothing. */
    private suspend fun aiRows(page: Bitmap): List<StatementRow> {
        val f = File(File(context.cacheDir, "scan").apply { mkdirs() }, "statement-page-${System.nanoTime()}.jpg")
        return try {
            f.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            nano.read(f, LocalDate.now(), StatementAi.prompt, maxTokens = 2048)?.let { StatementAi.parse(it, LocalDate.now()) }.orEmpty()
        } finally { f.delete() }
    }

    /** The statement's year, for dates printed without one: the most common four-digit year on it, else this year's. */
    private fun yearOf(lines: List<String>): Int =
        Regex("""\b(20\d{2})\b""").findAll(lines.joinToString(" ")).map { it.groupValues[1].toInt() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: LocalDate.now().year

    private companion object {
        const val MAX_BYTES = 30L * 1024 * 1024
        const val MAX_PAGES = 30
    }
}
