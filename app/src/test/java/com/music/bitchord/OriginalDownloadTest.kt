package com.music.bitchord

import com.music.bitchord.data.model.Song
import com.music.bitchord.download.DownloadJobCodec
import com.music.bitchord.download.DownloadKind
import com.music.bitchord.download.DownloadStore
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
    fun webmLandsInDownloadsAndEverythingElseInMusic() {
        assertEquals(
            "Download/${DownloadStore.FOLDER}/${DownloadStore.ORIGINAL_FOLDER}",
            DownloadStore.originalRelativePath("webm"),
        )
        assertEquals(
            "Music/${DownloadStore.FOLDER}/${DownloadStore.ORIGINAL_FOLDER}",
            DownloadStore.originalRelativePath("flac"),
        )
        assertEquals(
            "Music/${DownloadStore.FOLDER}/${DownloadStore.ORIGINAL_FOLDER}",
            DownloadStore.originalRelativePath("m4a"),
        )
        assertEquals(
            DownloadStore.originalRelativePath("webm"),
            DownloadStore.originalRelativePath("WEBM"),
        )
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
    }
}
