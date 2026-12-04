package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.model.WeeklySchedule
import com.oforomar.radiorecorder.model.bit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.DayOfWeek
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
    fun parseApiFeedExtractsRadioProgrammeIdAndHandlesNull() {
        val raw = """
            {
              "isSuccess": true,
              "data": [
                {
                  "day": "2026-11-30T00:00:00",
                  "radioProgrammeId": "8d8b7d42-9c3c-4e85-b10a-0f8c09c849f1",
                  "title": "اقرؤا القرآن",
                  "fromTime": "05:15 PM",
                  "toTime": "05:45 PM"
                },
                {
                  "day": "2026-11-30T00:00:00",
                  "radioProgrammeId": null,
                  "title": "ابتهال",
                  "fromTime": "06:00 PM",
                  "toTime": "06:15 PM"
                }
              ]
            }
        """.trimIndent()
        val feed = ScheduleSync.parseApiFeed(raw, fallbackDate = LocalDate.of(2026, 11, 30))
        assertEquals(2, feed.programs.size)
        assertEquals("8d8b7d42-9c3c-4e85-b10a-0f8c09c849f1", feed.programs[0].radioProgrammeId)
        assertEquals("", feed.programs[1].radioProgrammeId)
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
    fun mergeIntoWeeklyMaintainsRollingSevenDayWindowAndRoundTripsCache() {
        val today = LocalDate.of(2026, 12, 7)
        val tooOld = ScheduleFeed("2026-11-30", "t0", listOf(ScheduleItem("p1", "قديم", 8, 0, 30)))
        val dayMinus6 = ScheduleFeed("2026-12-01", "t1", listOf(ScheduleItem("p2", "يوم ١", 9, 0, 30, "uuid-1")))
        val future = ScheduleFeed("2026-12-08", "t2", listOf(ScheduleItem("p3", "غد", 10, 0, 30)))
        val existing = WeeklySchedule(
            days = mapOf(tooOld.date to tooOld, dayMinus6.date to dayMinus6, future.date to future),
            updatedAt = "t0",
        )
        val todayFeed = ScheduleFeed("2026-12-07", "t3", listOf(ScheduleItem("p4", "اليوم", 12, 0, 45, "uuid-4")))
        val fixedNow = Instant.parse("2026-12-07T00:05:00Z")

        val merged = ScheduleSync.mergeIntoWeekly(existing, listOf(todayFeed), today = today, now = fixedNow)
        assertEquals(setOf("2026-12-07", "2026-12-01"), merged.days.keys)
        assertEquals(fixedNow.toString(), merged.updatedAt)

        val roundTripped = ScheduleSync.parseCachedWeekly(ScheduleSync.serializeWeekly(merged))
        assertEquals(merged, roundTripped)
        assertEquals("uuid-4", roundTripped.feedFor("2026-12-07")!!.programs.first().radioProgrammeId)
    }

    @Test
    fun missingDatesForWeekOnlyRequestsUncachedDatesAndFetchDateRangeRunsInParallel() = runTest {
        val today = LocalDate.of(2026, 12, 7)
        val cachedDays = (0..6).filter { it % 2 == 0 }.associate { offset ->
            val d = today.minusDays(offset.toLong()).toString()
            d to ScheduleFeed(d, "t", listOf(ScheduleItem("p", "برنامج", 10, 0, 30)))
        }
        val existing = WeeklySchedule(days = cachedDays)

        val missing = ScheduleSync.missingDatesForWeek(existing, today = today, force = false, todayStale = false)
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 6),
                LocalDate.of(2026, 12, 4),
                LocalDate.of(2026, 12, 2),
            ),
            missing,
        )

        val forced = ScheduleSync.missingDatesForWeek(existing, today = today, force = true)
        assertEquals(7, forced.size)

        // Verify parallel fetchDateRange for previous-week dates [today-13 .. today-7] via MockWebServer.
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val reqDate = JSONObject(request.body.readUtf8()).getString("date")
                    if (reqDate == "2026-11-26") {
                        return MockResponse().setResponseCode(500)
                    }
                    val body = """
                        {
                          "isSuccess": true,
                          "data": [
                            {
                              "day": "${reqDate}T00:00:00",
                              "radioProgrammeId": "uuid-$reqDate",
                              "title": "برنامج $reqDate",
                              "fromTime": "05:00 PM",
                              "toTime": "05:30 PM"
                            }
                          ]
                        }
                    """.trimIndent()
                    return MockResponse().setResponseCode(200).setBody(body)
                }
            }
            server.start()

            val prevDates = (7..13).map { today.minusDays(it.toLong()) }
            val results = ScheduleSync.fetchDateRange(
                dates = prevDates,
                httpClient = OkHttpClient(),
                url = server.url("/GetByDay").toString(),
            )
            assertEquals(7, results.size)
            assertTrue(results[LocalDate.of(2026, 11, 26)]!!.isFailure)
            val okCount = results.values.count { it.isSuccess }
            assertEquals(6, okCount)
            assertEquals("2026-11-30", results[LocalDate.of(2026, 11, 30)]!!.getOrThrow().date)
        }
    }

    @Test
    fun aggregateWeeklySlotsCollapsesUniqueMultiTimeShowsAndClustersRepeatedTitles() {
        val sun = LocalDate.of(2026, 11, 29) // Sunday
        val mon = LocalDate.of(2026, 11, 30) // Monday
        val tue = LocalDate.of(2026, 12, 1)  // Tuesday
        val thu = LocalDate.of(2026, 12, 3)  // Thursday (today)

        val iqraId = ScheduleSync.makeProgramId("اقرؤا القرآن")
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")

        val feeds = mapOf(
            sun.toString() to ScheduleFeed(
                date = sun.toString(),
                updatedAt = "t",
                programs = listOf(
                    ScheduleItem(quranId, "القرآن المجود", 6, 0, 45, "uuid-quran"),
                    ScheduleItem(quranId, "القرآن المجود", 6, 40, 20, "uuid-quran"), // same-day within 90m -> must NOT merge!
                    ScheduleItem(iqraId, "اقرؤا القرآن", 17, 15, 30, "uuid-iqra"),
                    ScheduleItem(quranId, "القرآن المجود", 20, 30, 45, "uuid-quran"),
                ),
            ),
            mon.toString() to ScheduleFeed(
                date = mon.toString(),
                updatedAt = "t",
                programs = listOf(
                    ScheduleItem(quranId, "القرآن المجود", 6, 10, 45, "uuid-quran"),
                    ScheduleItem(quranId, "القرآن المجود", 20, 45, 45, "uuid-quran"),
                ),
            ),
            tue.toString() to ScheduleFeed(
                date = tue.toString(),
                updatedAt = "t",
                programs = listOf(
                    // >90m shift from 17:15 -> 18:57 (102 minutes): still collapses into ONE slot!
                    ScheduleItem(iqraId, "اقرؤا القرآن", 18, 57, 30, "uuid-iqra"),
                ),
            ),
            thu.toString() to ScheduleFeed(
                date = thu.toString(),
                updatedAt = "t",
                programs = listOf(
                    ScheduleItem(iqraId, "اقرؤا القرآن", 17, 15, 30, "uuid-iqra"),
                    ScheduleItem(quranId, "القرآن المجود", 20, 30, 45, "uuid-quran"),
                ),
            ),
        )

        val slots = ScheduleSync.aggregateWeeklySlots(feeds, todayDate = thu)

        // Unique once-per-day show collapses into 1 slot despite >90m Tuesday shift.
        val iqraSlots = slots.filter { it.title == "اقرؤا القرآن" }
        assertEquals(1, iqraSlots.size)
        val iqra = iqraSlots.first()
        assertTrue(iqra.singleDailySlot)
        assertTrue(iqra.airsToday)
        assertEquals(17, iqra.hour)
        assertEquals(15, iqra.minute)
        assertEquals(
            DayOfWeek.SUNDAY.bit() or DayOfWeek.TUESDAY.bit() or DayOfWeek.THURSDAY.bit(),
            iqra.observedDays,
        )
        assertEquals(listOf(17 to 15, 18 to 57), iqra.distinctTimes)

        // Repeated-per-day title produces 3 distinct slots: 06:00/06:10, 06:40 (never merged with 06:00!), and 20:30/20:45.
        val quranSlots = slots.filter { it.title == "القرآن المجود" }
        assertEquals(3, quranSlots.size)
        assertTrue(quranSlots.all { !it.singleDailySlot })

        val eveningQuran = quranSlots.first { it.hour == 20 }
        assertTrue(eveningQuran.airsToday)
        assertEquals(
            DayOfWeek.SUNDAY.bit() or DayOfWeek.MONDAY.bit() or DayOfWeek.THURSDAY.bit(),
            eveningQuran.observedDays,
        )
    }

    @Test
    fun aggregateWeeklySlotsCollapsesPrayerTimeJitterButPreservesGenuineShifts() {
        val sat = LocalDate.of(2026, 11, 28)
        val sun = LocalDate.of(2026, 11, 29)
        val mon = LocalDate.of(2026, 11, 30)
        val tue = LocalDate.of(2026, 12, 1)
        val wed = LocalDate.of(2026, 12, 2) // today

        val familyId = ScheduleSync.makeProgramId("الأسرة والمجتمع")
        val feeds = mapOf(
            sat.toString() to ScheduleFeed(sat.toString(), "t", listOf(ScheduleItem(familyId, "الأسرة والمجتمع", 12, 47, 30, "uuid-family"))),
            sun.toString() to ScheduleFeed(sun.toString(), "t", listOf(ScheduleItem(familyId, "الأسرة والمجتمع", 12, 48, 30, "uuid-family"))),
            mon.toString() to ScheduleFeed(mon.toString(), "t", listOf(ScheduleItem(familyId, "الأسرة والمجتمع", 12, 50, 30, "uuid-family"))),
            tue.toString() to ScheduleFeed(tue.toString(), "t", listOf(ScheduleItem(familyId, "الأسرة والمجتمع", 13, 30, 30, "uuid-family"))),
            wed.toString() to ScheduleFeed(wed.toString(), "t", listOf(ScheduleItem(familyId, "الأسرة والمجتمع", 12, 49, 30, "uuid-family"))),
        )

        val slots = ScheduleSync.aggregateWeeklySlots(feeds, todayDate = wed)
        assertEquals(1, slots.size)
        val family = slots.first()
        // Today's exact time (12:49) is preserved as the cluster representative for 12:47/12:48/12:49/12:50,
        // while the 41-minute shift to 13:30 stays distinct.
        assertEquals(listOf(12 to 49, 13 to 30), family.distinctTimes)

        // Two distinct radioProgrammeIds with identical title and startMinutes on different days keep distinct keys.
        val sameTitleFeeds = mapOf(
            mon.toString() to ScheduleFeed(mon.toString(), "t", listOf(ScheduleItem("prog_x", "برنامج مشترك", 10, 0, 30, "uuid-a"))),
            tue.toString() to ScheduleFeed(tue.toString(), "t", listOf(ScheduleItem("prog_x", "برنامج مشترك", 10, 0, 30, "uuid-b"))),
        )
        val sharedSlots = ScheduleSync.aggregateWeeklySlots(sameTitleFeeds, todayDate = tue)
        assertEquals(2, sharedSlots.size)
        assertEquals(2, sharedSlots.map { it.key }.distinct().size)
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
        val eveningQuranAlreadyConfirmed = Program(
            id = 2, name = "القرآن المجود", hour = 20, minute = 30, durationMin = 45,
            scheduleId = quranId, slotMinutes = 20 * 60 + 30, confirmedDate = "2026-11-30",
        )
        val midnightIbtihal = Program(id = 3, name = "ابتهال", hour = 23, minute = 50, durationMin = 20, scheduleId = ibtihalId, slotMinutes = 23 * 60 + 50)
        val tooFarDrift = Program(id = 4, name = "القرآن المجود", hour = 14, minute = 0, durationMin = 30, scheduleId = quranId, slotMinutes = 14 * 60)
        val manualProgram = Program(id = 5, name = "القرآن المجود", hour = 6, minute = 0, durationMin = 30, scheduleId = "")
        val missingProgram = Program(id = 6, name = "برنامج أسبوعي", hour = 10, minute = 0, durationMin = 30, scheduleId = "prog_missing", slotMinutes = 600)

        val updates = ScheduleSync.computeProgramUpdates(
            listOf(morningQuran, eveningQuranAlreadyConfirmed, midnightIbtihal, tooFarDrift, manualProgram, missingProgram),
            feed,
        )

        assertEquals(4, updates.size)

        val updatedMorning = updates.first { it.id == 1L }
        assertEquals(6, updatedMorning.hour)
        assertEquals(15, updatedMorning.minute)
        assertEquals(50, updatedMorning.durationMin)
        assertEquals(6 * 60 + 15, updatedMorning.slotMinutes)
        assertEquals("", updatedMorning.skippedDate)
        assertEquals("2026-11-30", updatedMorning.confirmedDate)

        val updatedMidnight = updates.first { it.id == 3L }
        assertEquals(0, updatedMidnight.hour)
        assertEquals(5, updatedMidnight.minute)
        assertEquals(15, updatedMidnight.durationMin)
        assertEquals(5, updatedMidnight.slotMinutes)
        assertEquals("", updatedMidnight.skippedDate)
        assertEquals("2026-11-30", updatedMidnight.confirmedDate)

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

        // Running sync a second time on the same day is a no-op.
        val secondRun = ScheduleSync.computeProgramUpdates(updates, feed)
        assertTrue(secondRun.isEmpty())
    }

    @Test
    fun computeProgramUpdatesFollowsLargeShiftForSingleDailySlotOnlyWhenSingleCandidate() {
        val iqraId = ScheduleSync.makeProgramId("اقرؤا القرآن")
        val iqraSingle = Program(
            id = 1,
            name = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            scheduleId = iqraId,
            radioProgrammeId = "uuid-iqra",
            slotMinutes = 17 * 60 + 15,
            observedDays = DayOfWeek.SUNDAY.bit() or DayOfWeek.THURSDAY.bit(),
            singleDailySlot = true,
        )

        // Tuesday: shifted 102 minutes to 18:57 with only 1 candidate -> follows shift and learns Tuesday!
        val tuesdayFeed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "t",
            programs = listOf(ScheduleItem(iqraId, "اقرؤا القرآن", 18, 57, 35, "uuid-iqra")),
        )
        val tuesdayUpdates = ScheduleSync.computeProgramUpdates(listOf(iqraSingle), tuesdayFeed)
        assertEquals(1, tuesdayUpdates.size)
        val shifted = tuesdayUpdates.first()
        assertEquals(18, shifted.hour)
        assertEquals(57, shifted.minute)
        assertEquals(35, shifted.durationMin)
        assertEquals(18 * 60 + 57, shifted.slotMinutes)
        assertEquals("2026-12-01", shifted.confirmedDate)
        assertEquals("", shifted.skippedDate)
        assertTrue((shifted.observedDays and DayOfWeek.TUESDAY.bit()) != 0)

        // Two candidates on same day both >90m away -> does NOT blindly guess; marks skipped.
        val ambiguousFeed = ScheduleFeed(
            date = "2026-12-02",
            updatedAt = "t",
            programs = listOf(
                ScheduleItem(iqraId, "اقرؤا القرآن", 8, 0, 30, "uuid-iqra"),
                ScheduleItem(iqraId, "اقرؤا القرآن", 22, 0, 30, "uuid-iqra"),
            ),
        )
        val ambiguousUpdates = ScheduleSync.computeProgramUpdates(listOf(iqraSingle), ambiguousFeed)
        assertEquals(1, ambiguousUpdates.size)
        assertEquals("2026-12-02", ambiguousUpdates.first().skippedDate)

        // Same >90m shift when singleDailySlot = false -> does NOT follow; marks skipped.
        val multiSlot = iqraSingle.copy(singleDailySlot = false)
        val nonSingleUpdates = ScheduleSync.computeProgramUpdates(listOf(multiSlot), tuesdayFeed)
        assertEquals(1, nonSingleUpdates.size)
        assertEquals("2026-12-01", nonSingleUpdates.first().skippedDate)
    }

    @Test
    fun computeProgramUpdatesMatchesByRadioProgrammeIdFirstThenArabicNormalizedTitle() {
        val renamedFeed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "t",
            programs = listOf(
                ScheduleItem("prog_new_title", "اقرأ القرآن - حلقة خاصة", 17, 30, 40, "uuid-iqra"),
                ScheduleItem("prog_islam_new", "الإسلام والحياة", 15, 10, 48, "uuid-islam"),
            ),
        )

        val byRadioId = Program(
            id = 1,
            name = "اقرؤا القرآن",
            hour = 17,
            minute = 15,
            durationMin = 30,
            scheduleId = "prog_old",
            radioProgrammeId = "uuid-iqra",
            slotMinutes = 17 * 60 + 15,
            singleDailySlot = true,
        )
        val byNormalizedTitle = Program(
            id = 2,
            name = "الاسلام والحياه", // no hamza / ha instead of ta-marbuta
            hour = 15,
            minute = 5,
            durationMin = 48,
            scheduleId = "prog_unmatched_hash",
            slotMinutes = 15 * 60 + 5,
            singleDailySlot = true,
        )

        val updates = ScheduleSync.computeProgramUpdates(listOf(byRadioId, byNormalizedTitle), renamedFeed)
        assertEquals(2, updates.size)

        val u1 = updates.first { it.id == 1L }
        assertEquals(17, u1.hour)
        assertEquals(30, u1.minute)
        assertEquals(40, u1.durationMin)
        assertEquals("2026-12-01", u1.confirmedDate)

        val u2 = updates.first { it.id == 2L }
        assertEquals(15, u2.hour)
        assertEquals(10, u2.minute)
        assertEquals("uuid-islam", u2.radioProgrammeId)
        assertEquals("2026-12-01", u2.confirmedDate)
    }

    @Test
    fun computeProgramUpdatesLocksAwaitingScheduleOnFirstAppearance() {
        val awaiting = ProgramActions.buildAwaitingProgram("حديث الروح")
        assertTrue(awaiting.awaitingSchedule)

        // Absent on day 1 -> stays awaiting with no update.
        val absentFeed = ScheduleFeed(
            date = "2026-11-30",
            updatedAt = "t",
            programs = listOf(ScheduleItem("prog_other", "برنامج آخر", 10, 0, 30)),
        )
        assertTrue(ScheduleSync.computeProgramUpdates(listOf(awaiting), absentFeed).isEmpty())

        // Appears on day 2 -> locks onto time/duration/slot/radioProgrammeId and clears awaitingSchedule!
        val appearFeed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "t",
            programs = listOf(
                ScheduleItem("prog_hadith", "حَدِيثُ الرُّوح", 21, 30, 25, "uuid-hadith"),
            ),
        )
        val updates = ScheduleSync.computeProgramUpdates(listOf(awaiting), appearFeed)
        assertEquals(1, updates.size)
        val locked = updates.first()
        assertFalse(locked.awaitingSchedule)
        assertEquals(21, locked.hour)
        assertEquals(30, locked.minute)
        assertEquals(25, locked.durationMin)
        assertEquals(21 * 60 + 30, locked.slotMinutes)
        assertEquals("prog_hadith", locked.scheduleId)
        assertEquals("uuid-hadith", locked.radioProgrammeId)
        assertTrue(locked.singleDailySlot)
        assertEquals("2026-12-01", locked.confirmedDate)
        assertEquals("", locked.skippedDate)
    }

    @Test
    fun computeProgramUpdatesClearsSkipWhenProgramReappearsAndAvoidsRedundantSkips() {
        val quranId = ScheduleSync.makeProgramId("القرآن المجود")
        val feed = ScheduleFeed(
            date = "2026-12-01",
            updatedAt = "2026-12-01T00:05:00Z",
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
        assertEquals("2026-12-01", updates[0].confirmedDate)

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
    fun fetchFeedPostsExplicitDateValidatesDateMatchAndHandlesErrors() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody(fixture("misrquran_get_by_day.json")),
            )
            server.start()

            val targetDate = LocalDate.of(2026, 11, 30)
            val feed = ScheduleSync.fetchFeed(
                date = targetDate,
                httpClient = OkHttpClient(),
                url = server.url("/api/RadioProgrammeSchedule/GetByDay").toString(),
            )
            assertEquals(5, feed.programs.size)
            assertEquals("2026-11-30", feed.date)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("""{"date":"2026-11-30"}""", recorded.body.readUtf8())
            assertEquals("https://misrquran.gov.eg", recorded.getHeader("Origin"))
            assertEquals("application/json", recorded.getHeader("Accept"))

            // Date mismatch error (API still serving yesterday's schedule after midnight)
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody(fixture("misrquran_get_by_day.json")),
            )
            try {
                ScheduleSync.fetchFeed(
                    date = LocalDate.of(2026, 12, 1),
                    httpClient = OkHttpClient(),
                    url = server.url("/mismatch").toString(),
                )
                fail("Expected date mismatch failure")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("mismatch"))
            }

            // Non-200 error
            server.enqueue(MockResponse().setResponseCode(503))
            try {
                ScheduleSync.fetchFeed(
                    date = targetDate,
                    httpClient = OkHttpClient(),
                    url = server.url("/fail").toString(),
                )
                fail("Expected HTTP 503 failure")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("HTTP 503"))
            }

            // Empty schedule error
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"isSuccess": true, "data": []}"""))
            try {
                ScheduleSync.fetchFeed(
                    date = targetDate,
                    httpClient = OkHttpClient(),
                    url = server.url("/empty").toString(),
                )
                fail("Expected empty schedule failure")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("Empty schedule"))
            }
        }
    }
}
