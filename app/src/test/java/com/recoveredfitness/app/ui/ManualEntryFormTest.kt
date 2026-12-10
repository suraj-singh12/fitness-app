package com.recoveredfitness.app.ui

import com.recoveredfitness.core.domain.ActivityType
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualEntryFormTest {
    private val utc = ZoneId.of("UTC")
    private val ok = ManualEntryForm(ActivityType.RUN, "2025-03-31", "07:30", "1", "15", "12,5", "", "Easy", "", 4)

    @Test fun `a filled form becomes an input in the given zone and accepts a decimal comma`() {
        val (input, problem) = ok.parse(utc)
        assertNull(problem)
        assertEquals(1_743_406_200_000L, input!!.startedAtMillis)
        assertEquals(75 * 60_000L, input.durationMillis); assertEquals(12_500.0, input.distanceMeters!!, 1e-9)
        assertNull(input.elevationGainMeters); assertEquals(4, input.sessionRpe)
        // the same wall clock time in another zone is a different instant
        assertEquals(input.startedAtMillis - 2 * 3_600_000L, ok.parse(ZoneId.of("Europe/Berlin")).first!!.startedAtMillis)
    }

    @Test fun `bad text gives a specific message and no input`() {
        assertEquals("Date must look like 2025-03-31", ok.copy(date = "31/03/2025").parse(utc).second)
        assertEquals("Start time must look like 07:30", ok.copy(time = "half past").parse(utc).second)
        assertEquals("Hours must be a whole number", ok.copy(hours = "1.5").parse(utc).second)
        assertEquals("Minutes must be a whole number", ok.copy(minutes = "x").parse(utc).second)
        assertEquals("Distance must be a number", ok.copy(distanceKm = "far").parse(utc).second)
        assertEquals("Climb must be a number", ok.copy(climbMeters = "NaN").parse(utc).second)
        assertEquals("Duration cannot be negative", ok.copy(hours = "-1").parse(utc).second)
        assertNull(ok.copy(date = "").parse(utc).first)
    }

    @Test fun `a single digit hour in the start time is accepted`() {
        assertNotNull(ok.copy(time = "7:30").parse(utc).first)
    }

    @Test fun `blank optional fields mean not entered and a zero duration is left to the builder`() {
        val (input, _) = ok.copy(distanceKm = "", climbMeters = " ", hours = "", minutes = "").parse(utc)
        assertNull(input!!.distanceMeters); assertEquals(0L, input.durationMillis)
        assertTrue(ManualEntryForm.starting(1_743_406_200_000L, utc).let { it.date == "2025-03-31" && it.time == "06:30" })
    }
}
