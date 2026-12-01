package com.jlees.mibudget

import com.jlees.mibudget.scan.NanoStatus
import com.jlees.mibudget.scan.NanoStatus.DOWNLOADING
import com.jlees.mibudget.scan.NanoStatus.NEEDS_DOWNLOAD
import com.jlees.mibudget.scan.NanoStatus.READY
import com.jlees.mibudget.scan.NanoStatus.UNKNOWN
import com.jlees.mibudget.scan.NanoStatus.UNSUPPORTED
import com.jlees.mibudget.scan.pickNano
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which Gemini Nano model mi. Budget uses: the full one if AICore has it, else the fast one (1.0.1, Pixel 11 Pro). */
class NanoChoiceTest {
    private fun pick(vararg a: NanoStatus?) = pickNano(a.toList())

    @Test fun theFullModelWhenItsReady() = assertEquals(READY to 0, pick(READY))

    @Test fun theFastModelWhenOnlyItIsOffered() {
        assertEquals(READY to 1, pick(UNSUPPORTED, READY))
        assertEquals(NEEDS_DOWNLOAD to 1, pick(UNSUPPORTED, NEEDS_DOWNLOAD))
    }

    @Test fun aReadyModelBeatsOneStillToFetch() {
        assertEquals(READY to 1, pick(NEEDS_DOWNLOAD, READY))
        assertEquals(DOWNLOADING to 0, pick(DOWNLOADING, NEEDS_DOWNLOAD))
    }

    @Test fun aFailedCheckIsNeverTakenAsUnsupported() {
        assertEquals(UNKNOWN to 0, pick(null, null))
        assertEquals(UNKNOWN to 0, pick(null, UNSUPPORTED)) // the full model couldn't be asked: don't switch anyone off
        assertEquals(READY to 1, pick(null, READY))
        assertEquals(UNSUPPORTED to 0, pick(UNSUPPORTED, UNSUPPORTED))
    }
}
