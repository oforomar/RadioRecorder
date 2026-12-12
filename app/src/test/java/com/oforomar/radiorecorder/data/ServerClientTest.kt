package com.oforomar.radiorecorder.data

import com.oforomar.radiorecorder.model.RecStatus
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

class ServerClientTest {

    @Test
    fun fetchStatusScheduleEpisodesAndDownloadSendBearerTokenAndParseResponses() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"connected":true,"lastByteAt":"2026-12-05T10:00:00Z","archiveDays":3,"availableDates":["2026-12-05","2026-12-04"],"freeDiskBytes":90000000000,"lastError":""}""",
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"date":"2026-12-05","updatedAt":"2026-12-05T01:30:00Z","availableDates":["2026-12-05"],"programs":[{"episodeId":"2026-12-05_prog_1_0600","id":"prog_1","title":"القرآن المجود","airDate":"2026-12-05","hour":6,"minute":0,"durationMin":45,"startEpochMs":1000,"endEpochMs":2000,"available":true,"status":"OK","bytes":2500000,"gapSec":0}]}""",
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"episodes":[{"episodeId":"2026-12-05_prog_1_0600","id":"prog_1","title":"القرآن المجود","airDate":"2026-12-05","hour":6,"minute":0,"durationMin":45,"startEpochMs":1000,"endEpochMs":2000,"bytes":2500000,"gapSec":25,"status":"PARTIAL"}]}""",
                ),
            )
            val mp3Payload = "ID3\u0003\u0000FAKE-MP3-DATA".toByteArray()
            server.enqueue(
                MockResponse()
                    .addHeader("Content-Type", "audio/mpeg")
                    .addHeader("X-Recording-Status", "PARTIAL")
                    .addHeader("X-Recording-Gap-Sec", "25")
                    .setBody(okio.Buffer().write(mp3Payload)),
            )
            server.start()

            val client = OkHttpClient()
            val base = server.url("/").toString()
            val token = "tok_123"

            val status = ServerClient.fetchStatus(httpClient = client, baseUrl = base, apiToken = token)
            assertTrue(status.connected)
            assertEquals(3, status.archiveDays)
            assertEquals("Bearer tok_123", server.takeRequest().getHeader("Authorization"))

            val feed = ServerClient.fetchSchedule(date = "2026-12-05", httpClient = client, baseUrl = base, apiToken = token)
            assertEquals("2026-12-05", feed.date)
            assertEquals(1, feed.programs.size)
            assertTrue(feed.programs[0].available)
            val schedReq = server.takeRequest()
            assertEquals("/api/schedule?date=2026-12-05", schedReq.path)

            val eps = ServerClient.fetchEpisodes(
                scheduleId = "prog_1",
                title = "القرآن المجود",
                slotMinutes = 360,
                days = 7,
                leadMin = 1,
                trailMin = 2,
                httpClient = client,
                baseUrl = base,
                apiToken = token,
            )
            assertEquals(1, eps.size)
            assertEquals(RecStatus.PARTIAL, eps[0].status)
            assertEquals(25, eps[0].gapSec)
            server.takeRequest()

            val out = ByteArrayOutputStream()
            val progressCalls = mutableListOf<Pair<Long, Long>>()
            var callCreatedCount = 0
            val dl = ServerClient.downloadEpisode(
                episodeId = "2026-12-05_prog_1_0600",
                leadMin = 1,
                trailMin = 2,
                output = out,
                onProgress = { dlBytes, totalBytes -> progressCalls.add(dlBytes to totalBytes) },
                onCallCreated = { callCreatedCount++ },
                httpClient = client,
                baseUrl = base,
                apiToken = token,
            )
            assertEquals(mp3Payload.size.toLong(), dl.bytes)
            assertEquals(RecStatus.PARTIAL, dl.status)
            assertEquals(25, dl.gapSec)
            assertArrayEquals(mp3Payload, out.toByteArray())
            assertEquals(1, callCreatedCount)
            assertTrue(progressCalls.isNotEmpty())
            assertEquals(mp3Payload.size.toLong(), progressCalls.last().first)
            assertEquals(mp3Payload.size.toLong(), progressCalls.last().second)
            val dlReq = server.takeRequest()
            assertEquals("/api/episodes/2026-12-05_prog_1_0600.mp3?leadMin=1&trailMin=2", dlReq.path)
            assertEquals("identity", dlReq.getHeader("Accept-Encoding"))
        }
    }

    @Test
    fun fetchCatalogAndEpisodesSendAndParseRollingMetadataAndSanitizeNullUuid() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "date":"all",
                      "todayDate":"2026-12-05",
                      "hasToday":true,
                      "updatedAt":"2026-12-05T00:05:00Z",
                      "availableDates":["2026-12-05","2026-12-03"],
                      "programs":[
                        {
                          "episodeId":"2026-12-03_prog_iqra_1715",
                          "id":"prog_iqra",
                          "radioProgrammeId":"uuid-iqra",
                          "title":"اقرؤا القرآن",
                          "airDate":"2026-12-03",
                          "hour":17,
                          "minute":15,
                          "durationMin":30,
                          "observedDays":74,
                          "singleDailySlot":true,
                          "distinctTimes":["17:15","19:00"],
                          "airsToday":false,
                          "available":true,
                          "status":"OK",
                          "bytes":1200000
                        },
                        {
                          "episodeId":"2026-12-05_prog_null_0600",
                          "id":"prog_null",
                          "radioProgrammeId":"null",
                          "title":"برنامج",
                          "airDate":"2026-12-05",
                          "hour":6,
                          "minute":0,
                          "durationMin":15
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"episodes":[{"episodeId":"2026-12-03_prog_iqra_1715","id":"prog_iqra","radioProgrammeId":"uuid-iqra","title":"اقرؤا القرآن","airDate":"2026-12-03","hour":17,"minute":15,"durationMin":30,"startEpochMs":1000,"endEpochMs":2000,"bytes":1200000,"gapSec":0,"status":"OK","singleDailySlot":true}]}""",
                ),
            )
            server.start()

            val client = OkHttpClient()
            val base = server.url("/").toString()

            val catalog = ServerClient.fetchSchedule(date = "all", httpClient = client, baseUrl = base, apiToken = "t")
            assertEquals("all", catalog.date)
            assertEquals("2026-12-05", catalog.todayDate)
            assertTrue(catalog.hasToday)
            assertEquals(2, catalog.programs.size)

            val nullUuidItem = catalog.programs[0] // 06:00
            assertEquals("", nullUuidItem.radioProgrammeId)
            val iqra = catalog.programs[1] // 17:15
            assertEquals("uuid-iqra", iqra.radioProgrammeId)
            assertEquals(74, iqra.observedDays)
            assertTrue(iqra.singleDailySlot)
            assertEquals(listOf(17 to 15, 19 to 0), iqra.distinctTimes)
            assertEquals(false, iqra.airsToday)
            assertEquals("/api/schedule?date=all", server.takeRequest().path)

            val eps = ServerClient.fetchEpisodes(
                scheduleId = "prog_iqra",
                title = "اقرؤا القرآن",
                slotMinutes = 1035,
                days = 14,
                leadMin = 1,
                trailMin = 2,
                radioProgrammeId = "uuid-iqra",
                singleDailySlot = true,
                httpClient = client,
                baseUrl = base,
                apiToken = "t",
            )
            assertEquals(1, eps.size)
            assertEquals("uuid-iqra", eps[0].radioProgrammeId)
            assertTrue(eps[0].singleDailySlot)
            val epReqPath = server.takeRequest().path!!
            assertTrue(epReqPath.contains("radioProgrammeId=uuid-iqra"))
            assertTrue(epReqPath.contains("singleDailySlot=true"))
        }
    }

    @Test
    fun authErrorsMapToClearArabicMessages() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401))
            server.start()
            try {
                ServerClient.fetchStatus(
                    httpClient = OkHttpClient(),
                    baseUrl = server.url("/").toString(),
                    apiToken = "wrong",
                )
                fail("Expected 401 ServerException")
            } catch (e: ServerClient.ServerException) {
                assertEquals(401, e.code)
                assertTrue(ServerClient.describeError(e).contains("رمز الخادم"))
            }
        }
    }
}
