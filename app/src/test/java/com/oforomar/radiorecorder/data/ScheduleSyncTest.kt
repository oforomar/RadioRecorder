package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ScheduleSyncTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test
    fun parseApiTimeMinutesHandlesAmPmBoundariesAndInvalidInput() {
        assertEquals(0, ScheduleSync.parseApiTimeMinutes("12:00 AM"))
        assertEquals(30, ScheduleSync.parseApiTimeMinutes("12:30 am"))
        assertEquals(6 * 60, ScheduleSync.parseApiTimeMinutes("06:00 AM"))
        assertEquals(12 * 60, ScheduleSync.parseApiTimeMinutes("12:00 PM"))
        assertEquals(12 * 60 + 48, ScheduleSync.parseApiTimeMinutes("12:48 PM"))
        assertEquals(23 * 60 + 59, ScheduleSync.parseApiTimeMinutes("11:59 PM"))
        assertNull(ScheduleSync.parseApiTimeMinutes("00:00 AM"))
        assertNull(ScheduleSync.parseApiTimeMinutes("13:00 PM"))
        assertNull(ScheduleSync.parseApiTimeMinutes("25:99 PM"))
        assertNull(ScheduleSync.parseApiTimeMinutes(""))
    }

    @Test
    fun parseApiFeedFiltersDedupesSortsAndHandlesMidnightWraparound() {
        val fixedNow = Instant.parse("2026-11-30T10:00:00Z")
        val feed = ScheduleSync.parseApiFeed(
            raw = fixture("misrquran_get_by_day.json"),
            fallbackDate = LocalDate.of(2026, 1, 1),
            now = fixedNow,
        )

        assertEquals("2026-11-30", feed.date)
        assertEquals(fixedNow.toString(), feed.updatedAt)
        // Expected 5 valid items:
        // 00:00 تلاوة منتصف الليل (30m)
        // 06:00 القرآن المجود (45m)
        // 12:00 الإسلام والحياة (48m, whitespace normalized & duplicate removed)
        // 20:30 القرآن المجود (45m)
        // 23:50 ابتهال (20m across midnight to 00:10)
        assertEquals(5, feed.programs.size)
        assertEquals("تلاوة منتصف الليل", feed.programs[0].title)
        assertEquals(0, feed.programs[0].hour)
        assertEquals(30, feed.programs[0].durationMin)

        assertEquals("القرآن المجود", feed.programs[1].title)
        assertEquals(6, feed.programs[1].hour)

        assertEquals("الإسلام والحياة", feed.programs[2].title)
        assertEquals(12, feed.programs[2].hour)
        assertEquals(48, feed.programs[2].durationMin)

        assertEquals("القرآن المجود", feed.programs[3].title)
        assertEquals(20, feed.programs[3].hour)
        assertEquals(30, feed.programs[3].minute)
        assertEquals(feed.programs[1].id, feed.programs[3].id)

        assertEquals("ابتهال", feed.programs[4].title)
        assertEquals(23, feed.programs[4].hour)
        assertEquals(50, feed.programs[4].minute)
        assertEquals(20, feed.programs[4].durationMin)
    }

    @Test
    fun parseApiFeedRejectsFailureFlagOrMissingData() {
        try {
            ScheduleSync.parseApiFeed("""{"isSuccess": false, "data": []}""")
            fail("Expected failure when isSuccess=false")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("failure"))
        }

        try {
            ScheduleSync.parseApiFeed("""{"isSuccess": true}""")
            fail("Expected failure when data is missing")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("Missing"))
        }
    }

    @Test
    fun cacheSerializationRoundTrip() {
        val original = ScheduleSync.parseApiFeed(
            raw = fixture("misrquran_get_by_day.json"),
            now = Instant.parse("2026-11-30T10:00:00Z"),
        )
        val roundTripped = ScheduleSync.parseCachedFeed(ScheduleSync.serializeFeed(original))
        assertEquals(original, roundTripped)
    }

    @Test
    fun circularMinuteDiffHandlesMidnightWraparound() {
        assertEquals(0, ScheduleSync.circularMinuteDiff(600, 600))
        assertEquals(20, ScheduleSync.circularMinuteDiff(23 * 60 + 50, 10))
        assertEquals(20, ScheduleSync.circularMinuteDiff(10, 23 * 60 + 50))
        assertEquals(720, ScheduleSync.circularMinuteDiff(0, 720))
    }

    @Test
    fun computeProgramUpdatesMatchesOnlySpecificSlotWithinDriftLimit() {
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")
        val ibtihalId = ScheduleSync.makeProgramId("ابتهال")
        val feed = ScheduleFeed(
            date = "2026-11-30",
            updatedAt = "2026-11-30T10:00:00Z",
            programs = listOf(
                ScheduleItem(quranId, "القرآن المجود", hour = 6, minute = 15, durationMin = 50),
                ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45),
                ScheduleItem(ibtihalId, "ابتهال", hour = 0, minute = 5, durationMin = 15),
            ),
        )

        val morningQuran = Program(id = 1, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 45, scheduleId = quranId, slotMinutes = 6 * 60)
        val eveningQuranUnchanged = Program(id = 2, name = "القرآن المجود", hour = 20, minute = 30, durationMin = 45, scheduleId = quranId, slotMinutes = 20 * 60 + 30)
        val midnightIbtihal = Program(id = 3, name = "ابتهال", hour = 23, minute = 50, durationMin = 20, scheduleId = ibtihalId, slotMinutes = 23 * 60 + 50)
        val tooFarDrift = Program(id = 4, name = "القرآن المجود", hour = 14, minute = 0, durationMin = 30, scheduleId = quranId, slotMinutes = 14 * 60)
        val manualProgram = Program(id = 5, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 30, scheduleId = "")
        val missingProgram = Program(id = 6, name = "برنامج أسبوعي", hour = 10, minute = 0, durationMin = 30, scheduleId = "prog_missing", slotMinutes = 600)

        val updates = ScheduleSync.computeProgramUpdates(
            listOf(morningQuran, eveningQuranUnchanged, midnightIbtihal, tooFarDrift, manualProgram, missingProgram),
            feed,
        )

        assertEquals(4, updates.size)

        val updatedMorning = updates.first { it.id == 1L }
        assertEquals(6, updatedMorning.hour)
        assertEquals(15, updatedMorning.minute)
        assertEquals(50, updatedMorning.durationMin)
        assertEquals(6 * 60 + 15, updatedMorning.slotMinutes)
        assertEquals("", updatedMorning.skippedDate)

        val updatedMidnight = updates.first { it.id == 3L }
        assertEquals(0, updatedMidnight.hour)
        assertEquals(5, updatedMidnight.minute)
        assertEquals(15, updatedMidnight.durationMin)
        assertEquals(5, updatedMidnight.slotMinutes)
        assertEquals("", updatedMidnight.skippedDate)

        val skippedTooFar = updates.first { it.id == 4L }
        assertEquals(14, skippedTooFar.hour)
        assertEquals(0, skippedTooFar.minute)
        assertEquals(30, skippedTooFar.durationMin)
        assertEquals(14 * 60, skippedTooFar.slotMinutes)
        assertEquals("2026-11-30", skippedTooFar.skippedDate)

        val skippedMissing = updates.first { it.id == 6L }
        assertEquals(10, skippedMissing.hour)
        assertEquals(0, skippedMissing.minute)
        assertEquals(30, skippedMissing.durationMin)
        assertEquals(600, skippedMissing.slotMinutes)
        assertEquals("2026-11-30", skippedMissing.skippedDate)
    }

    @Test
    fun computeProgramUpdatesClearsSkipWhenProgramReappearsAndAvoidsRedundantSkips() {
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")
        val feed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "2026-12-01T01:30:00Z",
            programs = listOf(
                ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45),
            ),
        )

        val returnedProgram = Program(
            id = 1,
            name = "القرآن المجود",
            hour = 20,
            minute = 30,
            durationMin = 45,
            scheduleId = quranId,
            slotMinutes = 20 * 60 + 30,
            skippedDate = "2026-11-30",
        )
        val alreadySkippedToday = Program(
            id = 2,
            name = "برنامج أسبوعي",
            hour = 10,
            minute = 0,
            durationMin = 30,
            scheduleId = "prog_missing",
            slotMinutes = 600,
            skippedDate = "2026-12-01",
        )

        val updates = ScheduleSync.computeProgramUpdates(listOf(returnedProgram, alreadySkippedToday), feed)
        assertEquals(1, updates.size)
        assertEquals(1L, updates[0].id)
        assertEquals("", updates[0].skippedDate)

        // Blank feed date never marks missing programs skipped.
        val blankDateFeed = feed.copy(date = "")
        val blankUpdates = ScheduleSync.computeProgramUpdates(
            listOf(alreadySkippedToday.copy(skippedDate = "")),
            blankDateFeed,
        )
        assertTrue(blankUpdates.isEmpty())
    }

    @Test
    fun findMatchingProgramDistinguishesRepeatedTitlesBySlot() {
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")
        val saved = listOf(
            Program(id = 1, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 45, scheduleId = quranId, slotMinutes = 6 * 60),
        )
        val morningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 6, minute = 30, durationMin = 45)
        val eveningSlot = ScheduleItem(quranId, "القرآن المجود", hour = 20, minute = 30, durationMin = 45)

        assertNotNull(ScheduleSync.findMatchingProgram(saved, morningSlot))
        assertNull(ScheduleSync.findMatchingProgram(saved, eveningSlot))
    }

    @Test
    fun fetchFeedPostsJsonWithExpectedHeadersAndHandlesErrors() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody(fixture("misrquran_get_by_day.json")),
            )
            server.start()

            val feed = ScheduleSync.fetchFeed(
                httpClient = OkHttpClient(),
                url = server.url("/api/RadioProgrammeSchedule/GetByDay").toString(),
            )
            assertEquals(5, feed.programs.size)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("{}", recorded.body.readUtf8())
            assertEquals("https://misrquran.gov.eg", recorded.getHeader("Origin"))
            assertEquals("application/json", recorded.getHeader("Accept"))

            // Non-200 error
            server.enqueue(MockResponse().setResponseCode(503))
            try {
                ScheduleSync.fetchFeed(httpClient = OkHttpClient(), url = server.url("/fail").toString())
                fail("Expected HTTP 503 failure")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("HTTP 503"))
            }

            // Empty schedule error
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"isSuccess": true, "data": []}"""))
            try {
                ScheduleSync.fetchFeed(httpClient = OkHttpClient(), url = server.url("/empty").toString())
                fail("Expected empty schedule failure")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("Empty schedule"))
            }
        }
    }
}
