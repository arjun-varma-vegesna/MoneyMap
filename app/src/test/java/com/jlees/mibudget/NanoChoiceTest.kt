package com.jlees.mibudget

import com.jlees.mibudget.scan.NanoStatus
import com.jlees.mibudget.scan.NanoStatus.DOWNLOADING
import com.jlees.mibudget.scan.NanoStatus.NEEDS_DOWNLOAD
import com.jlees.mibudget.scan.NanoStatus.READY
import com.jlees.mibudget.scan.NanoStatus.UNKNOWN
import com.jlees.mibudget.scan.NanoStatus.UNSUPPORTED
import com.jlees.mibudget.scan.NanoProblem
import com.jlees.mibudget.scan.nanoProblemDetail
import com.jlees.mibudget.scan.nanoProblemLine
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

    /** 1.0.2: "Couldn't check" said nothing about why; now Android's answer is shown in plain words and in the details. */
    @Test fun whyItCouldntBeCheckedIsSaid() {
        assertEquals("Android's AI service needs an update · update AICore from the Play Store, then tap here", nanoProblemLine(NanoProblem(code = -101)))
        assertEquals("Android's AI service is busy · tap to check again", nanoProblemLine(NanoProblem(code = 9)))
        assertEquals("Android's AI service didn't answer · tap to check again", nanoProblemLine(NanoProblem(timedOut = true)))
        assertEquals("Couldn't check with Android right now · tap to check again", nanoProblemLine(NanoProblem(code = 8)))
        assertEquals("Android's answer: error 8, AICore 3", nanoProblemDetail(NanoProblem(code = 8, aiCore = 3)))
        assertEquals("Android's answer: SecurityException", nanoProblemDetail(NanoProblem(other = "SecurityException")))
        assertEquals(null, nanoProblemDetail(null))
    }
}
