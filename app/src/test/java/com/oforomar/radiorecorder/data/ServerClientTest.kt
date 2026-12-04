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
            val dl = ServerClient.downloadEpisode(
                episodeId = "2026-12-05_prog_1_0600",
                leadMin = 1,
                trailMin = 2,
                output = out,
                httpClient = client,
                baseUrl = base,
                apiToken = token,
            )
            assertEquals(mp3Payload.size.toLong(), dl.bytes)
            assertEquals(RecStatus.PARTIAL, dl.status)
            assertEquals(25, dl.gapSec)
            assertArrayEquals(mp3Payload, out.toByteArray())
            val dlReq = server.takeRequest()
            assertEquals("/api/episodes/2026-12-05_prog_1_0600.mp3?leadMin=1&trailMin=2", dlReq.path)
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
