package eu.mantinel.trafton.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import eu.mantinel.trafton.audio.AudioCaptureService
import eu.mantinel.trafton.audio.HeadphoneMonitor
import eu.mantinel.trafton.domain.AbcParser
import eu.mantinel.trafton.domain.AbcSong
import eu.mantinel.trafton.domain.CaptureSourceMode
import eu.mantinel.trafton.domain.PitchEvaluationState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val headphoneMonitor = HeadphoneMonitor(application)
    val headphonesConnected: StateFlow<Boolean> = headphoneMonitor.isConnected
    val evaluationState: StateFlow<PitchEvaluationState> = AudioCaptureService.state

    private val _sourceMode = MutableStateFlow(CaptureSourceMode.SYSTEM_AUDIO)
    val sourceMode: StateFlow<CaptureSourceMode> = _sourceMode.asStateFlow()

    private val _selectedFallbackUri = MutableStateFlow<Uri?>(null)
    val selectedFallbackUri: StateFlow<Uri?> = _selectedFallbackUri.asStateFlow()

    private val _selectedFallbackName = MutableStateFlow<String?>(null)
    val selectedFallbackName: StateFlow<String?> = _selectedFallbackName.asStateFlow()

    private val _vocalFilterEnabled = MutableStateFlow(true)
    val vocalFilterEnabled: StateFlow<Boolean> = _vocalFilterEnabled.asStateFlow()

    val songs: List<AbcSong> by lazy {
        val am = application.assets
        am.list("")?.filter { it.endsWith(".abc") }?.sorted()?.mapNotNull { f ->
            runCatching { AbcParser.parse(am.open(f).bufferedReader(Charsets.UTF_8).use { it.readText() }) }.getOrNull()
        }.orEmpty()
    }

    private val _songMode = MutableStateFlow(false)
    val songMode: StateFlow<Boolean> = _songMode.asStateFlow()
    fun setSongMode(on: Boolean) { _songMode.value = on }

    private val _songIndex = MutableStateFlow(0)
    val songIndex: StateFlow<Int> = _songIndex.asStateFlow()
    fun selectSong(i: Int) { _songIndex.value = i }

    fun setSourceMode(mode: CaptureSourceMode) {
        _sourceMode.value = mode
    }

    fun setVocalFilterEnabled(enabled: Boolean) {
        _vocalFilterEnabled.value = enabled
    }

    fun selectFallbackFile(uri: Uri?) {
        _selectedFallbackUri.value = uri
        _selectedFallbackName.value = uri?.let { resolveDisplayName(it) }
        if (uri != null) {
            _sourceMode.value = CaptureSourceMode.LOCAL_FILE
        }
    }

    fun clearFallbackFile() {
        _selectedFallbackUri.value = null
        _selectedFallbackName.value = null
        if (_sourceMode.value == CaptureSourceMode.LOCAL_FILE) {
            _sourceMode.value = CaptureSourceMode.SYSTEM_AUDIO
        }
    }

    fun startWithMediaProjection(resultCode: Int, data: Intent) {
        val ctx = getApplication<Application>()
        val serviceIntent = Intent(ctx, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START_PROJECTION
            putExtra(AudioCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(AudioCaptureService.EXTRA_RESULT_DATA, data)
            putExtra(AudioCaptureService.EXTRA_VOCAL_FILTER, _vocalFilterEnabled.value)
        }
        ctx.startForegroundService(serviceIntent)
    }

    fun startWithFallbackFile() {
        val uri = _selectedFallbackUri.value ?: return
        val ctx = getApplication<Application>()
        val serviceIntent = Intent(ctx, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START_FALLBACK
            putExtra(AudioCaptureService.EXTRA_FALLBACK_URI, uri.toString())
            putExtra(AudioCaptureService.EXTRA_FALLBACK_NAME, _selectedFallbackName.value ?: "Lokálny súbor")
            putExtra(AudioCaptureService.EXTRA_VOCAL_FILTER, _vocalFilterEnabled.value)
        }
        ctx.startForegroundService(serviceIntent)
    }

    fun startMicOnly() {
        val ctx = getApplication<Application>()
        val serviceIntent = Intent(ctx, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_START_MIC_ONLY
        }
        ctx.startForegroundService(serviceIntent)
    }

    fun stopEvaluation() {
        val ctx = getApplication<Application>()
        val serviceIntent = Intent(ctx, AudioCaptureService::class.java).apply {
            action = AudioCaptureService.ACTION_STOP
        }
        ctx.startService(serviceIntent)
    }

    override fun onCleared() {
        headphoneMonitor.release()
        super.onCleared()
    }

    private fun resolveDisplayName(uri: Uri): String {
        val resolver = getApplication<Application>().contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment ?: "audio_subor"
    }
}
