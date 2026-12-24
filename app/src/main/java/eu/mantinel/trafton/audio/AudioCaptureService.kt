package eu.mantinel.trafton.audio

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import eu.mantinel.trafton.domain.CaptureSourceMode
import eu.mantinel.trafton.domain.DspVocalBandIsolator
import eu.mantinel.trafton.domain.PassthroughIsolator
import eu.mantinel.trafton.domain.PitchComparator
import eu.mantinel.trafton.domain.PitchEvaluationState
import eu.mantinel.trafton.domain.PitchNote
import eu.mantinel.trafton.domain.ReferenceVocalIsolator
import eu.mantinel.trafton.domain.YinPitchDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureJob: Job? = null
    private var fallbackJob: Job? = null
    private var mediaProjection: MediaProjection? = null

    @Volatile
    private var latestFallbackNote: PitchNote? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val vocalFilter = intent.getBooleanExtra(EXTRA_VOCAL_FILTER, true)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    startForegroundWithTypes(includeMediaProjection = true)
                    startCaptureSession(
                        sourceMode = CaptureSourceMode.SYSTEM_AUDIO,
                        resultCode = resultCode,
                        resultData = resultData,
                        fallbackUri = null,
                        fallbackName = null,
                        vocalFilter = vocalFilter
                    )
                } else {
                    stopSelf()
                }
            }

            ACTION_START_FALLBACK -> {
                val uriStr = intent.getStringExtra(EXTRA_FALLBACK_URI)
                val fileName = intent.getStringExtra(EXTRA_FALLBACK_NAME)
                val vocalFilter = intent.getBooleanExtra(EXTRA_VOCAL_FILTER, true)
                if (uriStr != null) {
                    startForegroundWithTypes(includeMediaProjection = false)
                    startCaptureSession(
                        sourceMode = CaptureSourceMode.LOCAL_FILE,
                        resultCode = Activity.RESULT_CANCELED,
                        resultData = null,
                        fallbackUri = Uri.parse(uriStr),
                        fallbackName = fileName,
                        vocalFilter = vocalFilter
                    )
                } else {
                    stopSelf()
                }
            }

            ACTION_START_MIC_ONLY -> {
                startForegroundWithTypes(includeMediaProjection = false)
                startCaptureSession(
                    sourceMode = CaptureSourceMode.MIC_ONLY,
                    resultCode = Activity.RESULT_CANCELED,
                    resultData = null,
                    fallbackUri = null,
                    fallbackName = null,
                    vocalFilter = false
                )
            }

            ACTION_STOP -> {
                stopCaptureSession()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopCaptureSession()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundWithTypes(includeMediaProjection: Boolean) {
        createNotificationChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Traf Tón")
            .setContentText("Prebieha analýza intonácie spevu v reálnom čase")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setColor(0xFFC57B85.toInt())
            .setOngoing(true)
            .build()

        val fgsType = if (includeMediaProjection) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }

        startForeground(NOTIFICATION_ID, notification, fgsType)
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureSession(
        sourceMode: CaptureSourceMode,
        resultCode: Int,
        resultData: Intent?,
        fallbackUri: Uri?,
        fallbackName: String?,
        vocalFilter: Boolean
    ) {
        stopCaptureSession(markFinished = false)

        val useFallback = sourceMode == CaptureSourceMode.LOCAL_FILE && fallbackUri != null
        _state.value = PitchEvaluationState(
            isRunning = true,
            isFinished = false,
            sourceMode = sourceMode,
            usingFallbackFile = useFallback,
            fallbackFileName = fallbackName,
            vocalFilterEnabled = vocalFilter,
            history = emptyList()
        )

        val vocalDetector = YinPitchDetector(SAMPLE_RATE, FRAME_SIZE, silenceThresholdDb = -42f)
        val refDetector = YinPitchDetector(SAMPLE_RATE, FRAME_SIZE, silenceThresholdDb = -48f)
        val vocalIsolator: ReferenceVocalIsolator = if (vocalFilter) {
            DspVocalBandIsolator(SAMPLE_RATE)
        } else {
            PassthroughIsolator()
        }
        val comparator = PitchComparator()

        if (sourceMode == CaptureSourceMode.LOCAL_FILE && fallbackUri != null) {
            val player = LocalAudioReferencePlayer(applicationContext, SAMPLE_RATE, FRAME_SIZE)
            val fallbackMono = FloatArray(FRAME_SIZE)
            fallbackJob = serviceScope.launch {
                player.playAndFeed(this, fallbackUri) { stereoShorts ->
                    vocalIsolator.isolateToMono(stereoShorts, FRAME_SIZE, fallbackMono)
                    latestFallbackNote = refDetector.detect(fallbackMono)
                }
            }
        } else if (sourceMode == CaptureSourceMode.SYSTEM_AUDIO && resultData != null) {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, resultData)
        }

        captureJob = serviceScope.launch {
            val minMicBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 4)

            val minStereoBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 8)

            val micRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minMicBuf
            )

            // Capture reference playback in STEREO so ReferenceVocalIsolator can extract Mid (center vocals) vs Side
            val playbackRecord = mediaProjection?.let { projection ->
                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minStereoBuf)
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .build()
            }

            val micShorts = ShortArray(FRAME_SIZE)
            val refStereoShorts = ShortArray(FRAME_SIZE * 2)
            val micFloats = FloatArray(FRAME_SIZE)
            val refFloats = FloatArray(FRAME_SIZE)
            var silentRefFrames = 0

            try {
                micRecord.startRecording()
                playbackRecord?.startRecording()

                while (isActive) {
                    val micRead = readFully(micRecord, micShorts, FRAME_SIZE)
                    if (micRead < FRAME_SIZE) continue

                    YinPitchDetector.shortToFloatPcm(micShorts, FRAME_SIZE, micFloats)
                    val vocalNote = vocalDetector.detect(micFloats)

                    val refNote = when {
                        playbackRecord != null -> {
                            val refRead = readFully(playbackRecord, refStereoShorts, FRAME_SIZE * 2)
                            if (refRead == FRAME_SIZE * 2) {
                                vocalIsolator.isolateToMono(refStereoShorts, FRAME_SIZE, refFloats)
                                val rmsDb = YinPitchDetector.calculateRmsDb(refFloats)
                                if (rmsDb < -65f) silentRefFrames++ else silentRefFrames = 0
                                refDetector.detect(refFloats)
                            } else {
                                null
                            }
                        }
                        sourceMode == CaptureSourceMode.LOCAL_FILE -> {
                            silentRefFrames = 0
                            latestFallbackNote
                        }
                        else -> {
                            silentRefFrames = 0
                            null
                        }
                    }

                    val now = System.currentTimeMillis()
                    val frame = comparator.compare(now, refNote, vocalNote)
                    val score = comparator.runningScorePercent
                    // Warn after ~3 seconds of pure digital silence on MediaProjection (DRM block like Spotify)
                    val drmSilentWarning = sourceMode == CaptureSourceMode.SYSTEM_AUDIO && silentRefFrames > 65

                    _state.update { prev ->
                        val updatedHistory = (prev.history + frame).takeLast(MAX_HISTORY_FRAMES)
                        prev.copy(
                            currentScorePercent = score,
                            currentVocalNote = vocalNote,
                            currentRefNote = refNote,
                            currentCentError = frame.centError,
                            referenceSilentWarning = drmSilentWarning,
                            history = updatedHistory
                        )
                    }
                }
            } finally {
                runCatching { micRecord.stop() }
                runCatching { micRecord.release() }
                runCatching { playbackRecord?.stop() }
                runCatching { playbackRecord?.release() }
            }
        }
    }

    private fun readFully(record: AudioRecord, buffer: ShortArray, targetSamples: Int): Int {
        var total = 0
        while (total < targetSamples) {
            val read = record.read(buffer, total, targetSamples - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun stopCaptureSession(markFinished: Boolean = true) {
        captureJob?.cancel()
        captureJob = null
        fallbackJob?.cancel()
        fallbackJob = null
        latestFallbackNote = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        if (markFinished) {
            _state.update { prev ->
                if (!prev.isRunning) prev
                else prev.copy(
                    isRunning = false,
                    isFinished = true,
                    finalScorePercent = prev.currentScorePercent
                )
            }
        }
    }

    private fun createNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Hodnotenie spevu",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    companion object {
        const val SAMPLE_RATE = 44100
        const val FRAME_SIZE = 2048 // ~46.4 ms per frame (~21.5 fps)
        private const val MAX_HISTORY_FRAMES = 180 // ~8.3 seconds scrolling window
        private const val CHANNEL_ID = "pitch_capture_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START_PROJECTION = "eu.mantinel.trafton.START_PROJECTION"
        const val ACTION_START_FALLBACK = "eu.mantinel.trafton.START_FALLBACK"
        const val ACTION_START_MIC_ONLY = "eu.mantinel.trafton.START_MIC_ONLY"
        const val ACTION_STOP = "eu.mantinel.trafton.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_FALLBACK_URI = "extra_fallback_uri"
        const val EXTRA_FALLBACK_NAME = "extra_fallback_name"
        const val EXTRA_VOCAL_FILTER = "extra_vocal_filter"

        private val _state = MutableStateFlow(PitchEvaluationState())
        val state: StateFlow<PitchEvaluationState> = _state.asStateFlow()
    }
}
