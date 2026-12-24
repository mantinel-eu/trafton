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
import java.io.File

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

    private val customAbcDir: File = File(application.filesDir, "custom_abc").apply { mkdirs() }

    private val _songs = MutableStateFlow(loadAllSongs())
    val songs: StateFlow<List<AbcSong>> = _songs.asStateFlow()

    private val _abcNotice = MutableStateFlow<String?>(null)
    val abcNotice: StateFlow<String?> = _abcNotice.asStateFlow()
    fun clearAbcNotice() { _abcNotice.value = null }

    private val _songMode = MutableStateFlow(false)
    val songMode: StateFlow<Boolean> = _songMode.asStateFlow()
    fun setSongMode(on: Boolean) { _songMode.value = on }

    private val _songIndex = MutableStateFlow(0)
    val songIndex: StateFlow<Int> = _songIndex.asStateFlow()
    fun selectSong(i: Int) {
        val list = _songs.value
        _songIndex.value = if (list.isEmpty()) 0 else i.coerceIn(list.indices)
    }

    private fun loadAllSongs(): List<AbcSong> {
        val am = getApplication<Application>().assets
        val builtIn = am.list("")?.filter { it.endsWith(".abc") }?.sorted()?.mapNotNull { f ->
            runCatching {
                val text = am.open(f).bufferedReader(Charsets.UTF_8).use { it.readText() }
                AbcParser.parse(text, fallbackTitle = f.removeSuffix(".abc"), isCustom = false).takeIf { it.notes.isNotEmpty() }
            }.getOrNull()
        }.orEmpty()

        val custom = customAbcDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("abc", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.mapNotNull { file ->
                runCatching {
                    val text = file.readText(Charsets.UTF_8)
                    AbcParser.parse(
                        text = text,
                        fallbackTitle = file.nameWithoutExtension,
                        isCustom = true,
                        storageFileName = file.name
                    ).takeIf { it.notes.isNotEmpty() }
                }.getOrNull()
            }.orEmpty()

        return builtIn + custom
    }

    fun importAbcSong(uri: Uri) {
        val app = getApplication<Application>()
        val displayName = resolveDisplayName(uri)
        val rawText = runCatching {
            app.contentResolver.openInputStream(uri)?.use { stream ->
                // Limit to 256 KB to prevent accidental import of non-ABC binary files
                val bytes = stream.readNBytes(256 * 1024)
                String(bytes, Charsets.UTF_8)
            }
        }.getOrNull()

        if (rawText.isNullOrBlank()) {
            _abcNotice.value = "Nepodarilo sa načítať ABC súbor."
            return
        }

        val parsed = runCatching {
            AbcParser.parse(rawText, fallbackTitle = displayName.removeSuffix(".abc"), isCustom = true)
        }.getOrNull()

        if (parsed == null || parsed.notes.none { it.midi != null }) {
            _abcNotice.value = "Súbor neobsahuje platné ABC noty."
            return
        }

        val targetFileName = parsed.suggestedFileName()
        val destFile = File(customAbcDir, targetFileName)
        runCatching {
            destFile.writeText(rawText, Charsets.UTF_8)
        }.onFailure {
            _abcNotice.value = "Chyba pri ukladaní piesne do aplikácie."
            return
        }

        val reloaded = loadAllSongs()
        _songs.value = reloaded
        val newIndex = reloaded.indexOfLast { it.isCustom && it.storageFileName == targetFileName }
            .let { if (it >= 0) it else reloaded.lastIndex.coerceAtLeast(0) }
        _songIndex.value = newIndex
        _abcNotice.value = "Nahraná pieseň: ${parsed.title}"
    }

    fun exportSelectedAbcSong(uri: Uri) {
        val list = _songs.value
        if (list.isEmpty()) return
        val song = list[_songIndex.value.coerceIn(list.indices)]
        val content = song.rawAbc
        if (content.isBlank()) {
            _abcNotice.value = "Vybraná pieseň nemá zdrojový ABC zápis."
            return
        }
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("OutputStream null")
        }.onSuccess {
            _abcNotice.value = "Pieseň „${song.title}“ bola uložená do telefónu (.abc)."
        }.onFailure {
            _abcNotice.value = "Nepodarilo sa uložiť ABC súbor do telefónu."
        }
    }

    fun deleteSelectedCustomSong() {
        val list = _songs.value
        if (list.isEmpty()) return
        val song = list[_songIndex.value.coerceIn(list.indices)]
        val fileName = song.storageFileName ?: return
        if (!song.isCustom) return

        runCatching { File(customAbcDir, fileName).delete() }
        val reloaded = loadAllSongs()
        _songs.value = reloaded
        _songIndex.value = _songIndex.value.coerceIn(0, (reloaded.size - 1).coerceAtLeast(0))
        _abcNotice.value = "Odstránená vlastná pieseň: ${song.title}"
    }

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
        return uri.lastPathSegment ?: "piesen.abc"
    }
}
