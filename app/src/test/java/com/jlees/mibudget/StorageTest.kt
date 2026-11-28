package com.jlees.mibudget

import com.jlees.mibudget.data.enumOr
import com.jlees.mibudget.data.isoDate
import com.jlees.mibudget.data.readable
import com.jlees.mibudget.data.writeAtomically
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.plural
import com.jlees.mibudget.scan.NanoStatus
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class StorageTest {
    @Test fun writeAtomicallyReplacesTheFileAndLeavesNoTemp() {
        val dir = Files.createTempDirectory("mi").toFile()
        val f = File(dir, "sub/settings.json")
        writeAtomically(f, "one")
        writeAtomically(f, "two")
        assertEquals("two", f.readText())
        assertFalse(File(f.path + ".tmp").exists())
        dir.deleteRecursively()
    }

    @Test fun enumOrAndIsoDateFallBack() {
        assertEquals(CycleUnit.YEAR, enumOr("YEAR", CycleUnit.MONTH))
        assertEquals(CycleUnit.MONTH, enumOr("FORTNIGHT", CycleUnit.MONTH))
        assertEquals(CycleUnit.MONTH, enumOr<CycleUnit>(null, CycleUnit.MONTH))
        assertEquals(LocalDate.of(2026, 11, 26), isoDate("2026-11-26"))
        assertNull(isoDate("26/11/2026"))
        assertNull(isoDate(null))
    }

    @Test fun onlyOurOwnMessagesAreShown() {
        assertEquals("Not a mi. Budget backup", IllegalArgumentException("Not a mi. Budget backup").readable("x"))
        assertEquals("Couldn't save", IllegalStateException("Couldn't save").readable("x"))
        assertEquals("x", SerializationException("Unexpected JSON token at offset 12").readable("x"))
        assertEquals("x", NumberFormatException("For input string: \"a\"").readable("x"))
        assertEquals("x", java.io.IOException("ENOSPC (No space left on device)").readable("x"))
    }

    @Test fun pluralsAgree() {
        assertEquals("1 purchase", plural(1, "purchase"))
        assertEquals("2 purchases", plural(2, "purchase"))
        assertEquals("1 category", plural(1, "category", "categories"))
        assertEquals("0 categories", plural(0, "category", "categories"))
    }

    @Test fun nanoCheckingStopsOnceSettled() {
        assertTrue(NanoStatus.READY.settled)
        assertTrue(NanoStatus.UNSUPPORTED.settled)
        assertFalse(NanoStatus.DOWNLOADING.settled)
        assertFalse(NanoStatus.NEEDS_DOWNLOAD.settled)
        assertFalse(NanoStatus.UNKNOWN.settled)
    }
}
