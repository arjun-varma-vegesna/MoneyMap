// Reading and writing what mi. Budget keeps: whole-file saves that can't be left half-written, and forgiving reads of
// saved names and dates (an old or hand-edited file falls back instead of failing).
package com.jlees.mibudget.data

import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * Replaces [file] with [text]: written to a temporary file, flushed to the disk, then renamed over the old one, so a
 * crash or power loss leaves either the old file or the new one, never an empty or partial one.
 */
fun writeAtomically(file: File, text: String) {
    val dir = file.parentFile?.apply { mkdirs() } ?: File(".")
    val tmp = File.createTempFile("${file.name}.", ".tmp", dir)
    try {
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        try {
            java.nio.file.Files.move(
                tmp.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(
                tmp.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
    } catch (t: Throwable) {
        tmp.delete()
        throw t
    }
}

/** The enum value saved as [name], or [default] for a missing or unknown one. */
inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

/** An ISO date ("2026-11-26"), or null for a missing or unreadable one. */
fun isoDate(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * What to tell the user about a failure: mi. Budget's own messages (raised with `error()`/`require()`), else [fallback],
 * so raw library text ("Unexpected JSON token at offset 12", "ENOSPC") never reaches the screen.
 */
fun Throwable.readable(fallback: String): String =
    if (this is kotlinx.serialization.SerializationException || this is NumberFormatException) fallback
    else (this as? IllegalStateException ?: this as? IllegalArgumentException)?.message ?: fallback

/**
 * Copies [input] to [out], a chunk at a time, failing with [tooBig] past [limit] bytes: a file from outside (a backup,
 * a statement, a zip's part) can be far bigger than it says, and is never read whole first.
 */
fun copyCapped(input: java.io.InputStream, out: java.io.OutputStream, limit: Long, tooBig: String): Long {
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return total
        total += n
        if (total > limit) error(tooBig)
        out.write(buf, 0, n)
    }
}
