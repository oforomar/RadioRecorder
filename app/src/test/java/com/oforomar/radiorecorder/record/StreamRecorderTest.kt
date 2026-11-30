package com.oforomar.radiorecorder.record

import com.oforomar.radiorecorder.model.RecStatus
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.time.LocalDate
import javax.net.ssl.SSLException

class StreamRecorderTest {

    private fun makeSession(endAt: Long) = Session(
        RecordRequest(
            programId = 1L,
            name = "اختبار",
            endAt = endAt,
            airDate = LocalDate.of(2026, 11, 30),
            test = false,
        ),
    )

    @Test
    fun copyStreamWritesAudioBytesCleanlyUntilEndAt() {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "audio/mpeg")
                    .setBody(Buffer().write(payload)),
            )
            server.start()

            var now = 1_000L
            val session = makeSession(endAt = 5_000L)
            val collected = ByteArrayOutputStream()
            // Simulate reaching endAt right as audio finishes so no reconnect gap is counted.
            val output = object : OutputStream() {
                override fun write(b: Int) {
                    collected.write(b)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    collected.write(b, off, len)
                    if (collected.size() >= payload.size) now = session.endAt
                }
            }

            val res = StreamRecorder.copyStream(
                client = OkHttpClient(),
                url = server.url("/stream.mp3").toString(),
                session = session,
                output = output,
                nowMs = { now },
                sleepUntil = { _, until -> now = until },
            )

            assertEquals(payload.size.toLong(), session.bytes)
            assertArrayEquals(payload, collected.toByteArray())
            assertEquals(0L, res.gapMs)
            assertFalse(session.connected)
        }
    }

    @Test
    fun copyStreamReconnectsAfterTransientHttpErrorAndAccountsGap() {
        val chunk = ByteArray(512) { 0x5A }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "audio/mpeg")
                    .setBody(Buffer().write(chunk)),
            )
            server.start()

            var now = 10_000L
            val session = makeSession(endAt = 30_000L)
            val collected = ByteArrayOutputStream()
            val output = object : OutputStream() {
                override fun write(b: Int) {
                    collected.write(b)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    collected.write(b, off, len)
                    if (collected.size() >= chunk.size) now = session.endAt
                }
            }

            val res = StreamRecorder.copyStream(
                client = OkHttpClient(),
                url = server.url("/live").toString(),
                session = session,
                output = output,
                nowMs = { now },
                sleepUntil = { _, until -> now = until },
                backoffMs = longArrayOf(2_000L, 5_000L),
            )

            assertEquals(2, server.requestCount)
            assertEquals(chunk.size.toLong(), session.bytes)
            assertArrayEquals(chunk, collected.toByteArray())
            // First attempt failed at t=10_000, backoff slept 2_000ms until t=12_000, then connected.
            assertEquals(2_000L, res.gapMs)
            assertTrue(res.lastError.contains("HTTP 503"))
        }
    }

    @Test
    fun copyStreamRejectsHtmlAndPlaylistContentTypes() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody("<html>not audio</html>"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                    .setBody("#EXTM3U"),
            )
            server.start()

            for (path in listOf("/html", "/playlist")) {
                val now = 0L
                val session = makeSession(endAt = 1_000L)
                val out = ByteArrayOutputStream()
                val res = StreamRecorder.copyStream(
                    client = OkHttpClient(),
                    url = server.url(path).toString(),
                    session = session,
                    output = out,
                    nowMs = { now },
                    sleepUntil = { s, _ -> s.stop() },
                )
                assertEquals(0L, session.bytes)
                assertEquals(0, out.size())
                assertTrue(res.lastError.contains("لا يعيد صوتاً"))
            }
        }
    }

    @Test
    fun determineStatusCoversStoppedPartialAndOk() {
        assertEquals(RecStatus.STOPPED, StreamRecorder.determineStatus(stopped = true, gapMs = 0L))
        assertEquals(RecStatus.STOPPED, StreamRecorder.determineStatus(stopped = true, gapMs = 60_000L))
        assertEquals(RecStatus.OK, StreamRecorder.determineStatus(stopped = false, gapMs = 15_000L))
        assertEquals(RecStatus.PARTIAL, StreamRecorder.determineStatus(stopped = false, gapMs = 15_001L))
    }

    @Test
    fun describeErrorProducesExpectedArabicMessages() {
        assertTrue(StreamRecorder.describeError(UnknownHostException("no dns")).contains("الإنترنت"))
        assertTrue(StreamRecorder.describeError(SocketTimeoutException("timeout")).contains("بطيء"))
        assertTrue(StreamRecorder.describeError(UnknownServiceException("cleartext")).contains("غير آمن"))
        assertTrue(StreamRecorder.describeError(SSLException("tls")).contains("الآمن"))
        assertTrue(StreamRecorder.describeError(IOException("HTTP 404")).contains("HTTP 404"))
        assertTrue(StreamRecorder.describeError(IOException("unsupported content type text/plain")).contains("لا يعيد صوتاً"))
    }
}
