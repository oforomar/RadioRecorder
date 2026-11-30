package com.oforomar.radiorecorder.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MediaFilesAndId3Test {

    @Test
    fun safeNameSanitizesInvalidCharactersTrimsFallsBackAndTruncates() {
        assertEquals("حديث الصباح", MediaFiles.safeName("  حديث/الصباح:  "))
        assertEquals("برنامج", MediaFiles.safeName("   /\\:*?\"<>|\n\t   "))
        assertEquals(80, MediaFiles.safeName("أ".repeat(120)).length)
    }

    @Test
    fun fileNameUsesIsoDateAndMp3Extension() {
        val date = LocalDate.of(2026, 10, 18)
        assertEquals("الإسلام والحياة 2026-10-18.mp3", MediaFiles.fileName("الإسلام والحياة", date))
    }

    @Test
    fun foldersDefaultLabelWorksWithoutAndroidRuntime() {
        assertEquals("الموسيقى › إذاعة القرآن › حديث الصباح", Folders.defaultLabel("حديث الصباح"))
    }

    @Test
    fun id3TagBuildsValidId3v23HeaderAndFrames() {
        val bytes = Id3.tag(
            title = "الإسلام والحياة 2026-11-30",
            album = "الإسلام والحياة",
            artist = MediaFiles.ARTIST,
            year = "2026",
        )
        assertTrue(bytes.size > 10)
        assertEquals('I'.code.toByte(), bytes[0])
        assertEquals('D'.code.toByte(), bytes[1])
        assertEquals('3'.code.toByte(), bytes[2])
        assertEquals(3.toByte(), bytes[3]) // ID3v2.3
        assertEquals(0.toByte(), bytes[4])
        assertEquals(0.toByte(), bytes[5])

        val syncSafeSize =
            ((bytes[6].toInt() and 0x7F) shl 21) or
                ((bytes[7].toInt() and 0x7F) shl 14) or
                ((bytes[8].toInt() and 0x7F) shl 7) or
                (bytes[9].toInt() and 0x7F)
        assertEquals(bytes.size - 10, syncSafeSize)

        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("TIT2"))
        assertTrue(ascii.contains("TALB"))
        assertTrue(ascii.contains("TPE1"))
        assertTrue(ascii.contains("TYER"))
    }
}
