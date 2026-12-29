package com.music.bitchord.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.lyrics.LyricsTranslation
import com.music.bitchord.data.lyrics.TranslationEngine
import java.io.File
import java.io.FileOutputStream

/**
 * Builds the ID3v2.4 header for a special download's final MP3.
 *
 * Every field the download actually knows: title, artist, album (when the
 * catalogue row carried one), track number (when it carried one) and the
 * cover the transfer already fetched for the raw file's tags. The lyrics
 * are the bilingual sheet — original line, then its translation, at each
 * timestamp — in a USLT frame, which is the field players show for an MP3.
 * There is no year or genre to write: nothing in a downloaded row carries
 * either, and an invented one would be worse than an absent one.
 *
 * Provenance rides along quietly: a TENC naming this app as the encoder, a
 * COMM saying who translated the lyrics and which database they came from,
 * and TXXX fields carrying the same facts for tag readers. None of it is in
 * a field a player shows over the title, and none of it claims an engine
 * the translation did not actually use — [translationEmbedded] gates that
 * sentence, and the engine itself is only written when it is known.
 */
internal object Mp3TagWriter {

    fun build(
        title: String,
        artist: String,
        album: String?,
        trackNumber: Int?,
        bilingualLyrics: String?,
        coverBytes: ByteArray?,
        coverMime: String?,
        translationEngine: TranslationEngine? = null,
        lyricsSourceLabel: String? = null,
        translationEmbedded: Boolean = false,
    ): ByteArray {
        val frames = mutableListOf<Pair<String, ByteArray>>()
        fun textFrame(id: String, text: String) {
            if (text.isNotBlank()) {
                frames += id to (byteArrayOf(3) + text.toByteArray(Charsets.UTF_8))
            }
        }
        textFrame("TIT2", title)
        textFrame("TPE1", artist)
        // No album-artist field exists on a song; the billed artist is the
        // closest honest value, and it is what keeps the track grouped with
        // the rest of its album in players that sort by album artist.
        textFrame("TPE2", artist)
        if (!album.isNullOrBlank()) textFrame("TALB", album)
        if (trackNumber != null && trackNumber > 0) textFrame("TRCK", trackNumber.toString())
        textFrame("TENC", "BitChord")
        // The human-readable credit. The engine sentence is only there when
        // a translation is actually in the USLT below; the source line stands
        // on its own whenever the lyrics' database is known.
        val creditLines = buildList {
            if (translationEmbedded) {
                add(
                    when (translationEngine) {
                        TranslationEngine.GEMINI ->
                            "Translated with BitChord app using Gemini API."
                        TranslationEngine.GOOGLE ->
                            "Translated with BitChord app using Google Translate."
                        null -> "Translated with BitChord app."
                    }
                )
            }
            if (!lyricsSourceLabel.isNullOrBlank()) {
                add("Lyrics source: ${lyricsSourceLabel.trim()}.")
            }
        }
        if (creditLines.isNotEmpty()) {
            // COMM is encoding + language + descriptor + terminator + text:
            // no separator between the language and the descriptor, so the
            // first zero byte belongs to the descriptor alone.
            val body = byteArrayOf(3) +
                "eng".toByteArray(Charsets.US_ASCII) +
                "BitChord".toByteArray(Charsets.UTF_8) +
                byteArrayOf(0) +
                creditLines.joinToString("\n").toByteArray(Charsets.UTF_8)
            frames += "COMM" to body
        }
        // The same facts as custom fields, for readers (and future BitChord
        // builds) that want them without parsing prose.
        fun customFrame(name: String, value: String) {
            if (value.isNotBlank()) {
                val body = byteArrayOf(3) +
                    name.toByteArray(Charsets.UTF_8) +
                    byteArrayOf(0) +
                    value.toByteArray(Charsets.UTF_8)
                frames += "TXXX" to body
            }
        }
        if (translationEmbedded && translationEngine != null) {
            customFrame("BITCHORD_TRANSLATION_ENGINE", translationEngine.name)
            if (translationEngine == TranslationEngine.GEMINI) {
                customFrame("BITCHORD_TRANSLATION_MODEL", LyricsTranslation.GEMINI_MODEL)
            }
        }
        if (!lyricsSourceLabel.isNullOrBlank()) {
            customFrame("BITCHORD_LYRICS_SOURCE", lyricsSourceLabel.trim())
        }
        if (!bilingualLyrics.isNullOrBlank()) {
            val body = byteArrayOf(3) +
                "eng".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0) +
                bilingualLyrics.toByteArray(Charsets.UTF_8)
            frames += "USLT" to body
        }
        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val mime = coverMime?.takeIf { it.isNotBlank() } ?: "image/jpeg"
            val body = byteArrayOf(0) +
                mime.toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0, 3, 0) +
                coverBytes
            frames += "APIC" to body
        }
        if (frames.isEmpty()) return ByteArray(0)
        val payload = frames.fold(ByteArray(0)) { acc, (id, body) ->
            acc + frame(id, body)
        }
        val header = ByteArray(10)
        "ID3".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        header[3] = 4 // version 2.4
        writeSynchsafe(header, 6, payload.size)
        return header + payload
    }

    private fun frame(id: String, body: ByteArray): ByteArray {
        val out = ByteArray(10 + body.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        writeSynchsafe(out, 4, body.size)
        body.copyInto(out, 10)
        return out
    }

    /** Seven usable bits per byte, as ID3 frame sizes are written. */
    private fun writeSynchsafe(into: ByteArray, at: Int, value: Int) {
        into[at] = ((value shr 21) and 0x7F).toByte()
        into[at + 1] = ((value shr 14) and 0x7F).toByte()
        into[at + 2] = ((value shr 7) and 0x7F).toByte()
        into[at + 3] = (value and 0x7F).toByte()
    }
}

/**
 * Turns a special download's raw audio into its final MP3: decode whatever
 * container arrived (Opus, FLAC, AAC…) to PCM with MediaCodec, then encode
 * MP3 at 320 kbps with the bundled LAME — most devices ship MP3 decoders
 * only, so no platform encoder can be relied on.
 *
 * Two passes through a PCM file in the cache rather than one interleaved
 * codec pump: each pass is a single-codec loop that cannot deadlock on
 * buffer starvation, and a few minutes of stereo PCM fits comfortably.
 * The output starts with the [Mp3TagWriter] header; a failure anywhere
 * leaves the caller's `.part` file to be discarded, never a half MP3
 * under the final name.
 */
internal object Mp3Exporter {

    private const val TAG = "BitChord"
    private const val BIT_RATE_KBPS = 320

    /**
     * LAME, bundled: the platform ships MP3 decoders almost everywhere and
     * an encoder almost nowhere (measured on a Galaxy S24 Ultra — its
     * codec XMLs list decoders only), so the encoder this export relies on
     * is the JNI library built in CMakeLists, not a device codec.
     */
    private val libraryLoaded = runCatching { System.loadLibrary("bitchord_mp3") }.isSuccess

    private external fun nativeEncode(
        pcmPath: String,
        mp3Path: String,
        sampleRate: Int,
        channels: Int,
        bitRateKbps: Int,
    ): Int

    fun export(input: File, outputPart: File, id3: ByteArray, cacheDir: File) {
        if (!libraryLoaded) error("MP3 encoder library failed to load")
        val pcm = File(cacheDir, "mp3-export-${System.nanoTime()}.pcm")
        val frames = File(cacheDir, "mp3-frames-${System.nanoTime()}.mp3")
        try {
            val (sampleRate, channels) = decodeToPcm(input, pcm)
            Log.d(TAG, "exporting ${input.name} to MP3")
            val code = nativeEncode(pcm.absolutePath, frames.absolutePath, sampleRate, channels, BIT_RATE_KBPS)
            if (code != 0) error("MP3 encoder failed ($code)")
            FileOutputStream(outputPart).buffered().use { out ->
                if (id3.isNotEmpty()) out.write(id3)
                frames.inputStream().use { it.copyTo(out) }
            }
        } finally {
            pcm.delete()
            frames.delete()
        }
    }

    private fun decodeToPcm(input: File, pcmOut: File): Pair<Int, Int> {
        val extractor = MediaExtractor()
        extractor.setDataSource(input.absolutePath)
        try {
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = candidate
                    break
                }
            }
            val trackFormat = format ?: error("No audio track in ${input.name}")
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: error("Audio track without a codec in ${input.name}")
            var sampleRate = runCatching {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }.getOrDefault(48_000)
            var channels = runCatching {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }.getOrDefault(2)
            extractor.selectTrack(trackIndex)
            val decoder = MediaCodec.createDecoderByType(mime)
            try {
                decoder.configure(trackFormat, null, null, 0)
                decoder.start()
                FileOutputStream(pcmOut).buffered().use { out ->
                    val info = MediaCodec.BufferInfo()
                    var inputDone = false
                    var finished = false
                    while (!finished) {
                        if (!inputDone) {
                            val inIndex = decoder.dequeueInputBuffer(10_000)
                            if (inIndex >= 0) {
                                val buffer = decoder.getInputBuffer(inIndex)
                                val size = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(
                                        inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputDone = true
                                } else {
                                    decoder.queueInputBuffer(
                                        inIndex, 0, size, extractor.sampleTime, 0,
                                    )
                                    extractor.advance()
                                }
                            }
                        }
                        val outIndex = decoder.dequeueOutputBuffer(info, 0)
                        when (outIndex) {
                            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val changed = decoder.outputFormat
                                sampleRate = runCatching {
                                    changed.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }.getOrDefault(sampleRate)
                                channels = runCatching {
                                    changed.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                }.getOrDefault(channels)
                            }
                            MediaCodec.INFO_TRY_AGAIN_LATER,
                            MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED,
                            -> Unit
                            else -> {
                                if (outIndex >= 0) {
                                    val buffer = decoder.getOutputBuffer(outIndex)
                                    if (buffer != null && info.size > 0) {
                                        buffer.position(info.offset)
                                        buffer.limit(info.offset + info.size)
                                        val bytes = ByteArray(info.size)
                                        buffer.get(bytes)
                                        out.write(bytes)
                                    }
                                    decoder.releaseOutputBuffer(outIndex, false)
                                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                        finished = true
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
            }
            return sampleRate to channels
        } finally {
            extractor.release()
        }
    }

}
