package com.music.bitchord.download

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import com.music.bitchord.data.DebugLog as Log
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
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
 * MP3 at 320 kbps with the platform encoder when the device has one.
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
    private const val BIT_RATE = 320_000

    fun export(input: File, outputPart: File, id3: ByteArray, cacheDir: File) {
        val pcm = File(cacheDir, "mp3-export-${System.nanoTime()}.pcm")
        try {
            val (sampleRate, channels) = decodeToPcm(input, pcm)
            val encoderName = findMp3Encoder()
                ?: error("MP3 encoder is not available on this device")
            Log.d(TAG, "exporting ${input.name} to MP3 with $encoderName")
            FileOutputStream(outputPart).buffered().use { out ->
                if (id3.isNotEmpty()) out.write(id3)
                encodePcm(pcm, out, encoderName, sampleRate, channels)
            }
        } finally {
            pcm.delete()
        }
    }

    /** The first platform MP3 encoder, or null when the device has none. */
    internal fun findMp3Encoder(): String? {
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull()
            ?: return null
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            val types = runCatching { info.supportedTypes }.getOrNull() ?: continue
            if (types.any { it.equals(MediaFormat.MIMETYPE_AUDIO_MPEG, ignoreCase = true) }) {
                return info.name
            }
        }
        return null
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

    private fun encodePcm(
        pcmIn: File,
        out: BufferedOutputStream,
        encoderName: String,
        sampleRate: Int,
        channels: Int,
    ) {
        val encoder = MediaCodec.createByCodecName(encoderName)
        try {
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_MPEG, sampleRate, channels,
            ).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            }
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var finished = false
            FileInputStream(pcmIn).buffered().use { pcm ->
                while (!finished) {
                    if (!inputDone) {
                        val inIndex = encoder.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val buffer = encoder.getInputBuffer(inIndex)
                            if (buffer == null) {
                                encoder.queueInputBuffer(
                                    inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val chunk = ByteArray(buffer.capacity())
                                val read = pcm.read(chunk)
                                if (read <= 0) {
                                    encoder.queueInputBuffer(
                                        inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputDone = true
                                } else {
                                    buffer.clear()
                                    buffer.put(chunk, 0, read)
                                    encoder.queueInputBuffer(inIndex, 0, read, 0, 0)
                                }
                            }
                        }
                    }
                    val outIndex = encoder.dequeueOutputBuffer(info, 0)
                    when (outIndex) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED,
                        MediaCodec.INFO_TRY_AGAIN_LATER,
                        MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED,
                        -> Unit
                        else -> {
                            if (outIndex >= 0) {
                                val buffer = encoder.getOutputBuffer(outIndex)
                                if (buffer != null && info.size > 0) {
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    val bytes = ByteArray(info.size)
                                    buffer.get(bytes)
                                    out.write(bytes)
                                }
                                encoder.releaseOutputBuffer(outIndex, false)
                                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                    finished = true
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
        }
    }
}
