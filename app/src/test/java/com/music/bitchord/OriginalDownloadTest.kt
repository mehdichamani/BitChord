package com.music.bitchord

import com.music.bitchord.data.lyrics.TranslationEngine
import com.music.bitchord.data.model.Song
import com.music.bitchord.download.DownloadJobCodec
import com.music.bitchord.download.DownloadKind
import com.music.bitchord.download.DownloadStore
import com.music.bitchord.download.LyricsTag
import com.music.bitchord.download.Mp3TagWriter
import com.music.bitchord.download.PendingDownload
import com.music.bitchord.download.SavedSongMetadata
import com.music.bitchord.download.recoverableDownloads
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The special download's own bookkeeping: how its jobs are identified in
 * the queue, how they survive a restart, and where its files land.
 */
class OriginalDownloadTest {

    private fun song(id: String) = Song(
        videoId = id,
        title = "Title $id",
        artist = "Artist $id",
        thumbnailUrl = null,
    )

    @Test
    fun ordinaryJobsKeepThePlainVideoId() {
        assertEquals("abc", DownloadKind.NORMAL.jobId("abc"))
        assertEquals("abc#original", DownloadKind.ORIGINAL.jobId("abc"))
    }

    @Test
    fun kindSurvivesTheJournalRoundTrip() {
        val jobs = listOf(
            PendingDownload.from(song("a"), null),
            PendingDownload.from(song("b"), null, kind = DownloadKind.ORIGINAL),
        )
        val decoded = DownloadJobCodec.decode(DownloadJobCodec.encode(jobs))
        assertEquals(DownloadKind.NORMAL, decoded[0].kind)
        assertEquals(DownloadKind.ORIGINAL, decoded[1].kind)
    }

    @Test
    fun journalWrittenBeforeSpecialDownloadsStillDecodes() {
        val old = """[{"videoId":"x","title":"T","artist":"A"}]"""
        val decoded = DownloadJobCodec.decode(old)
        assertEquals(DownloadKind.NORMAL, decoded.single().kind)
    }

    @Test
    fun stoppedDrainRecoversSpecialJobsByTheirJobId() {
        val special = PendingDownload.from(song("s"), null, kind = DownloadKind.ORIGINAL)
        val jobs = linkedMapOf(special.kind.jobId(special.videoId) to special)
        val recovered = recoverableDownloads(setOf("s#original"), jobs)
        assertEquals(listOf("s"), recovered.map { it.videoId })
        assertEquals(DownloadKind.ORIGINAL, recovered.single().kind)
        // The plain id is the ordinary job's, which this journal does not hold.
        assertTrue(recoverableDownloads(setOf("s"), jobs).isEmpty())
    }

    @Test
    fun everyContainerLandsInTheSameMusicFolder() {
        // Direct-path filing under All Files Access: the final MP3 in the
        // public Music folder (raw audio hidden in its .bitchord-raw
        // subfolder), whatever container arrived.
        val expected = "Music/${DownloadStore.FOLDER}"
        assertEquals(expected, DownloadStore.originalRelativePath("webm"))
        assertEquals(expected, DownloadStore.originalRelativePath("flac"))
        assertEquals(expected, DownloadStore.originalRelativePath("m4a"))
        assertEquals(expected, DownloadStore.originalRelativePath("WEBM"))
    }

    @Test
    fun mp3HeaderCarriesTheFullTagSetAndCover() {
        val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x10, 0x20)
        val id3 = Mp3TagWriter.build(
            title = "lovely",
            artist = "Billie Eilish, Khalid",
            album = "Don't Smile at Me",
            trackNumber = 3,
            bilingualLyrics = "[00:20.78]Thought I found a way\n[00:20.78]فکر کردم",
            coverBytes = cover,
            coverMime = "image/jpeg",
            translationEngine = TranslationEngine.GEMINI,
            lyricsSourceLabel = "LRCLIB",
            translationEmbedded = true,
        )
        assertEquals("ID3", String(id3, 0, 3, Charsets.US_ASCII))
        assertEquals(4, id3[3].toInt()) // ID3v2.4
        val declaredSize = ((id3[6].toInt() and 0x7F) shl 21) or
            ((id3[7].toInt() and 0x7F) shl 14) or
            ((id3[8].toInt() and 0x7F) shl 7) or
            (id3[9].toInt() and 0x7F)
        assertEquals(id3.size - 10, declaredSize)
        val text = String(id3, Charsets.UTF_8)
        for (frame in listOf("TIT2", "TPE1", "TPE2", "TALB", "TRCK", "TENC", "COMM", "TXXX", "USLT", "APIC")) {
            assertTrue("$frame missing", text.contains(frame))
        }
        // The quiet provenance: encoder name for tag readers, the credit
        // sentence for a human, custom fields for a machine.
        assertTrue(text.contains("Translated with BitChord app using Gemini API."))
        // The COMM descriptor sits right after the language with no zero
        // byte between: descriptor "BitChord", then its terminator, then text.
        assertTrue(text.contains("engBitChord\u0000Translated with BitChord app using Gemini API."))
        assertTrue(text.contains("Lyrics source: LRCLIB."))
        assertTrue(text.contains("BITCHORD_TRANSLATION_ENGINE"))
        assertTrue(text.contains("BITCHORD_LYRICS_SOURCE"))
        assertTrue(text.contains("gemini-3.5-flash-lite"))
        assertTrue(text.contains("lovely"))
        assertTrue(text.contains("فکر کردم"))
        assertTrue(cover.contentEquals(id3.copyOfRange(id3.size - cover.size, id3.size)))
    }

    @Test
    fun mp3HeaderClaimsNoEngineWhenNothingWasTranslated() {
        val id3 = Mp3TagWriter.build(
            title = "lovely",
            artist = "Billie Eilish, Khalid",
            album = null,
            trackNumber = null,
            bilingualLyrics = "[00:20.78]Thought I found a way",
            coverBytes = null,
            coverMime = null,
            lyricsSourceLabel = "LRCLIB",
        )
        val text = String(id3, Charsets.UTF_8)
        // The encoder stamp is always there; the translation sentence and
        // engine fields are not — nothing in this file was translated.
        assertTrue(text.contains("TENC"))
        assertTrue(!text.contains("COMM"))
        assertTrue(!text.contains("BITCHORD_TRANSLATION_ENGINE"))
        // The lyrics' own source is still credited.
        assertTrue(text.contains("Lyrics source: LRCLIB."))
    }

    @Test
    fun bilingualSheetInterleavesTranslationUnderItsOriginal() {
        val plain = "[00:20.78]Thought I found a way\n[00:24.82]But you never go away"
        val translated = "[00:20.78]فکر کردم راهی پیدا کردم\n[00:24.82]اما تو هرگز نمی‌روی"
        assertEquals(
            "[00:20.78]Thought I found a way\n" +
                "[00:20.78]فکر کردم راهی پیدا کردم\n" +
                "[00:24.82]But you never go away\n" +
                "[00:24.82]اما تو هرگز نمی‌روی",
            LyricsTag.mergeBilingual(plain, translated),
        )
        assertEquals(plain, LyricsTag.mergeBilingual(plain, null))
        assertEquals(plain, LyricsTag.mergeBilingual(plain, ""))
    }

    @Test
    fun sidecarsAreNamedForTheAudioBesideThem() {
        assertEquals("Song.lrc", DownloadStore.sidecarNameFor("Song.flac", null))
        assertEquals("Song.fa.lrc", DownloadStore.sidecarNameFor("Song.webm", "fa"))
        assertEquals(
            "Song (2024).zh-Hans.lrc",
            DownloadStore.sidecarNameFor("Song (2024).m4a", "zh-Hans"),
        )
        assertEquals("NoExt.lrc", DownloadStore.sidecarNameFor("NoExt", null))
    }

    @Test
    fun sidecarLanguageCannotBecomeAPath() {
        val name = DownloadStore.sidecarNameFor("Song.webm", "../evil")
        assertEquals("Song.evil.lrc", name)
        assertTrue('/' !in name && '\\' !in name)
    }

    @Test
    fun metadataWrittenBeforeSidecarsStillDecodes() {
        val json = Json { encodeDefaults = false }
        val meta = SavedSongMetadata(
            videoId = "x",
            title = "T",
            artist = "A",
            thumbnailUrl = null,
            uri = "file:///music/song.flac",
        )
        val decoded = json.decodeFromString(
            SavedSongMetadata.serializer(),
            json.encodeToString(SavedSongMetadata.serializer(), meta),
        )
        assertEquals(null, decoded.sidecarUri)
        assertEquals(null, decoded.translationSidecarUri)
        assertEquals(null, decoded.mp3Uri)
    }
}
