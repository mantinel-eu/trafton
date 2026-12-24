package eu.mantinel.trafton.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import java.nio.ByteOrder

/**
 * Decodes a local MP3/WAV/M4A file via MediaCodec, plays it to the user's headphones via AudioTrack,
 * and pushes mono 44.1 kHz float PCM chunks into [onFrameDecoded] as the reference track.
 */
class LocalAudioReferencePlayer(
    private val context: Context,
    private val targetSampleRate: Int = 44100,
    private val frameSize: Int = 2048
) {
    fun playAndFeed(
        scope: CoroutineScope,
        uri: Uri,
        onStereoFrameDecoded: (ShortArray) -> Unit
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var audioTrack: AudioTrack? = null

        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
            } ?: return

            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return
            val srcSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            val channelMask = if (channelCount == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val minTrackBuf = AudioTrack.getMinBufferSize(srcSampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(srcSampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(minTrackBuf.coerceAtLeast(frameSize * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .apply { play() }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            val accumStereo = ShortArray(frameSize * 2)
            var accumFrames = 0
            val resampleStep = srcSampleRate.toDouble() / targetSampleRate.toDouble()
            var resampleCursor = 0.0

            while (scope.isActive && !outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)

                        val pcmBytes = ByteArray(bufferInfo.size)
                        outBuf.get(pcmBytes)
                        // AudioTrack.write blocks naturally at real-time playback speed
                        audioTrack.write(pcmBytes, 0, pcmBytes.size)

                        val shortBuf = java.nio.ByteBuffer.wrap(pcmBytes)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                        val totalFrames = shortBuf.remaining() / channelCount

                        // Resample stereo L/R to targetSampleRate (44.1 kHz) so ReferenceVocalIsolator gets full stereo field
                        while (resampleCursor < totalFrames) {
                            val idx = resampleCursor.toInt().coerceIn(0, totalFrames - 1)
                            val left = shortBuf.get(idx * channelCount)
                            val right = if (channelCount > 1) shortBuf.get(idx * channelCount + 1) else left
                            accumStereo[accumFrames * 2] = left
                            accumStereo[accumFrames * 2 + 1] = right
                            accumFrames++
                            if (accumFrames == frameSize) {
                                onStereoFrameDecoded(accumStereo.copyOf())
                                accumFrames = 0
                            }
                            resampleCursor += resampleStep
                        }
                        resampleCursor -= totalFrames
                    }

                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
