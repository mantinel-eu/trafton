package eu.mantinel.trafton.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.mantinel.trafton.audio.PianoPlayer
import eu.mantinel.trafton.audio.PianoSynth
import eu.mantinel.trafton.domain.AbcSong
import eu.mantinel.trafton.domain.PitchEvaluationState
import eu.mantinel.trafton.domain.StaffClef
import eu.mantinel.trafton.domain.StaffNotation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val BPM = 72f
private const val COUNT_IN_BEATS = 4f
private const val TOLERANCE_SEMITONES = 0.5f

/** Sing-along mode: song picker, ABC import/export, scrolling staff (notes + chords + lyrics) and live score. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongSection(
    songs: List<AbcSong>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onImportAbc: (Uri) -> Unit,
    onExportAbc: (Uri) -> Unit,
    onDeleteCustomSong: () -> Unit,
    abcNotice: String?,
    onDismissNotice: () -> Unit,
    state: PitchEvaluationState,
    onFinished: () -> Unit
) {
    val importAbcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportAbc(uri)
    }

    val exportAbcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onExportAbc(uri)
    }

    if (songs.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Žiadne piesne (*.abc)", color = TrafTonPalette.TextSecondary)
            OutlinedButton(
                onClick = { importAbcLauncher.launch(arrayOf("*/*")) },
                shape = CircleShape,
                border = BorderStroke(2.dp, TrafTonPalette.Primary)
            ) {
                Text("↑ Nahrať .abc z telefónu", fontWeight = FontWeight.Bold)
            }
        }
        return
    }
    val song = songs[selected.coerceIn(songs.indices)]
    val vocal by rememberUpdatedState(state.currentVocalNote)
    val finishedCb by rememberUpdatedState(onFinished)
    var beat by remember { mutableFloatStateOf(-COUNT_IN_BEATS) }
    var hit by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    val trail = remember { mutableStateListOf<Pair<Float, Float>>() }
    val pianoPlayer = remember { PianoPlayer() }

    DisposableEffect(Unit) {
        onDispose { pianoPlayer.stop() }
    }

    LaunchedEffect(song) {
        pianoPlayer.stop()
        isPreviewPlaying = false
        beat = -COUNT_IN_BEATS; hit = 0; total = 0; trail.clear()
    }
    LaunchedEffect(state.isRunning, song) {
        if (!state.isRunning) return@LaunchedEffect
        pianoPlayer.stop()
        isPreviewPlaying = false
        beat = -COUNT_IN_BEATS; hit = 0; total = 0; trail.clear()
        val t0 = SystemClock.elapsedRealtime()
        while (true) {
            delay(40)
            beat = -COUNT_IN_BEATS + (SystemClock.elapsedRealtime() - t0) * BPM / 60000f
            val target = song.noteAt(beat)?.midi
            if (target != null) {
                total++
                val v = vocal?.midiFloat
                if (v != null) {
                    // octave-folded error so any voice range can sing the melody
                    val err = Math.floorMod(((v - target + 6f) * 1000).toInt(), 12000) / 1000f - 6f
                    if (abs(err) <= TOLERANCE_SEMITONES) hit++
                    trail += beat to (target + err)
                    if (trail.size > 300) trail.removeAt(0)
                }
            }
            if (beat > song.totalBeats + 1f) {
                finishedCb()
                break
            }
        }
    }

    LaunchedEffect(isPreviewPlaying, song) {
        if (!isPreviewPlaying) return@LaunchedEffect
        trail.clear()
        beat = 0f
        val pcm = withContext(Dispatchers.Default) { PianoSynth.renderSongPcm(song, BPM) }
        if (!isPreviewPlaying || pcm.isEmpty()) {
            isPreviewPlaying = false
            return@LaunchedEffect
        }
        pianoPlayer.playPcm(pcm)
        val t0 = SystemClock.elapsedRealtime()
        while (isPreviewPlaying) {
            delay(40)
            beat = (SystemClock.elapsedRealtime() - t0) * BPM / 60000f
            if (beat > song.totalBeats + 0.8f) {
                pianoPlayer.stop()
                isPreviewPlaying = false
                beat = -COUNT_IN_BEATS
                break
            }
        }
    }

    val percent = if (total > 0) hit * 100 / total else 0

    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            OutlinedButton(
                onClick = { menuOpen = true },
                enabled = !state.isRunning && !isPreviewPlaying,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("♪ ${song.title}  ▾", maxLines = 1, fontWeight = FontWeight.Bold)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                songs.forEachIndexed { i, s ->
                    val label = if (s.isCustom) "★ ${s.title}" else s.title
                    DropdownMenuItem(text = { Text(label) }, onClick = { onSelect(i); menuOpen = false })
                }
            }
        }
        OutlinedButton(
            onClick = {
                if (isPreviewPlaying) {
                    pianoPlayer.stop()
                    isPreviewPlaying = false
                    beat = -COUNT_IN_BEATS
                } else {
                    isPreviewPlaying = true
                }
            },
            enabled = !state.isRunning,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(if (isPreviewPlaying) "■ Stop" else "▶ Klavír", maxLines = 1, fontWeight = FontWeight.Bold)
        }
    }

    val controlsEnabled = !state.isRunning && !isPreviewPlaying
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = { importAbcLauncher.launch(arrayOf("*/*")) },
            enabled = controlsEnabled,
            shape = CircleShape,
            border = BorderStroke(1.5.dp, if (controlsEnabled) TrafTonPalette.Primary else TrafTonPalette.Border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = TrafTonPalette.Surface,
                contentColor = TrafTonPalette.TextPrimary
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text("↑ Nahrať .abc", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = { exportAbcLauncher.launch(song.suggestedFileName()) },
            enabled = controlsEnabled,
            shape = CircleShape,
            border = BorderStroke(1.5.dp, if (controlsEnabled) TrafTonPalette.Secondary else TrafTonPalette.Border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = TrafTonPalette.Surface,
                contentColor = TrafTonPalette.TextPrimary
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text("↓ Uložiť .abc", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        if (song.isCustom) {
            OutlinedButton(
                onClick = onDeleteCustomSong,
                enabled = controlsEnabled,
                shape = CircleShape,
                border = BorderStroke(1.5.dp, if (controlsEnabled) TrafTonPalette.Error else TrafTonPalette.Border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = TrafTonPalette.Surface,
                    contentColor = TrafTonPalette.Error
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("✕ Zmazať", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (abcNotice != null) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = TrafTonPalette.PrimarySoft),
            border = BorderStroke(1.dp, TrafTonPalette.Primary.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text(
                    text = abcNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = TrafTonPalette.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismissNotice) {
                    Text("OK", fontWeight = FontWeight.Bold, color = TrafTonPalette.PrimaryDark)
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${song.meter} • ${BPM.toInt()} BPM", style = MaterialTheme.typography.titleSmall)
        Text("Zhoda: $percent %", style = MaterialTheme.typography.titleSmall, color = TrafTonPalette.PrimaryDark)
    }

    SongStaff(song = song, beat = beat, trail = trail, sungNow = vocal != null, modifier = Modifier.fillMaxWidth().height(230.dp))

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.Surface),
        border = BorderStroke(1.dp, TrafTonPalette.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Text piesne", style = MaterialTheme.typography.labelMedium, color = TrafTonPalette.TextSecondary)
            Text(
                song.lyricLines.joinToString("\n") { it.replace("-", "") },
                style = MaterialTheme.typography.bodyMedium,
                color = TrafTonPalette.TextPrimary
            )
        }
    }
}

@Composable
private fun SongStaff(
    song: AbcSong,
    beat: Float,
    trail: List<Pair<Float, Float>>,
    sungNow: Boolean,
    modifier: Modifier = Modifier
) {
    val clef = remember(song) { StaffNotation.selectClef(song.notes.mapNotNull { it.midi?.toFloat() }) }
    val clefPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(47, 60, 94); typeface = Typeface.SERIF } }
    val chordPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(160, 80, 95); typeface = Typeface.DEFAULT_BOLD } }
    val lyricPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(47, 60, 94) } }
    val countPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(197, 123, 133); typeface = Typeface.DEFAULT_BOLD } }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.Surface),
        border = BorderStroke(1.dp, TrafTonPalette.Border),
        modifier = modifier
    ) {
        Canvas(Modifier.fillMaxWidth().height(230.dp)) {
            val w = size.width
            val gap = 14.dp.toPx() // distance between staff lines
            val half = gap / 2
            val bottomStep = clef.bottomLineStep
            val bottomY = 130.dp.toPx()
            val topY = bottomY - 4 * gap
            val gutter = 40.dp.toPx()
            val playX = w / 2f
            val ppb = 64.dp.toPx()
            val headW = gap * 1.25f
            val headH = gap * 0.9f
            fun stepY(step: Float) = bottomY - (step - bottomStep) * half
            fun beatX(b: Float) = playX + (b - beat) * ppb

            chordPaint.textSize = 16.sp.toPx()
            lyricPaint.textSize = 15.sp.toPx()
            clefPaint.textSize = gap * 5.2f
            countPaint.textSize = 40.sp.toPx()

            for (l in 0..4) {
                val y = bottomY - l * gap
                drawLine(TrafTonPalette.TextSecondary.copy(alpha = 0.5f), Offset(8f, y), Offset(w - 8f, y), 1.8f)
            }

            clipRect(left = gutter) {
                // bar lines
                for (b in song.bars) {
                    val x = beatX(b)
                    drawLine(TrafTonPalette.TextSecondary.copy(alpha = 0.6f), Offset(x, topY), Offset(x, bottomY), 1.8f)
                }
                for (n in song.notes) {
                    val x = beatX(n.startBeat)
                    val xEnd = beatX(n.startBeat + n.beats)
                    if (xEnd < gutter - 20f || x > w + 20f) continue
                    val active = beat >= n.startBeat && beat < n.startBeat + n.beats
                    val color = when {
                        active -> TrafTonPalette.Primary
                        beat >= n.startBeat + n.beats -> TrafTonPalette.TextSecondary
                        else -> TrafTonPalette.Secondary
                    }
                    n.chord?.let {
                        drawContext.canvas.nativeCanvas.drawText(it, x - headW / 2, 26.dp.toPx(), chordPaint)
                    }
                    n.lyric?.let {
                        lyricPaint.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        drawContext.canvas.nativeCanvas.drawText(it, x - headW / 2, bottomY + 6 * gap + 6.dp.toPx(), lyricPaint)
                    }
                    val midi = n.midi
                    if (midi == null) { // rest
                        drawLine(color, Offset(x, stepY(bottomStep + 4f)), Offset(x + ppb * minOf(n.beats, 1f) * 0.5f, stepY(bottomStep + 4f)), 5f, StrokeCap.Round)
                        continue
                    }
                    val step = StaffNotation.integerMidiToDiatonicStep(midi).let { s ->
                        // sharps/flats share the natural note's staff position
                        val semi = Math.floorMod(midi, 12)
                        if (semi in intArrayOf(1, 3, 6, 8, 10)) kotlin.math.floor(s) else s
                    }.let { if (n.accidental == "♭") kotlin.math.ceil(it + 0.5f) else it }
                    val y = stepY(step)
                    // ledger lines
                    var ls = bottomStep - 2
                    while (ls >= step - 0.1f) { drawLine(color, Offset(x - headW, stepY(ls.toFloat())), Offset(x + headW * 1.6f, stepY(ls.toFloat())), 2f); ls -= 2 }
                    ls = bottomStep + 10
                    while (ls <= step + 0.1f) { drawLine(color, Offset(x - headW, stepY(ls.toFloat())), Offset(x + headW * 1.6f, stepY(ls.toFloat())), 2f); ls += 2 }
                    val tl = Offset(x, y - headH / 2)
                    if (n.beats < 2f) drawOval(color, tl, Size(headW, headH)) else drawOval(color, tl, Size(headW, headH), style = Stroke(2.5f))
                    if (n.beats in listOf(0.75f, 1.5f, 3f)) drawCircle(color, 2.5f, Offset(x + headW + 6f, y))
                    if (n.accidental.isNotEmpty()) {
                        drawContext.canvas.nativeCanvas.drawText(n.accidental, x - headW, y + 5.dp.toPx(), chordPaint)
                    }
                    if (n.beats < 4f) {
                        val up = step < bottomStep + 4f
                        val sx = if (up) x + headW else x
                        val ey = if (up) y - gap * 3.4f else y + gap * 3.4f
                        drawLine(color, Offset(sx, y), Offset(sx, ey), 2.5f)
                        if (n.beats < 1f) drawLine(color, Offset(sx, ey), Offset(sx + gap * 0.8f, ey + (if (up) gap else -gap)), 3f, StrokeCap.Round)
                    }
                }
                // sung pitch trail
                var prev: Pair<Float, Float>? = null
                for (p in trail) {
                    val x = beatX(p.first)
                    if (x < gutter) { prev = p; continue }
                    val y = stepY(StaffNotation.midiToDiatonicStep(p.second))
                    prev?.let { q ->
                        if (p.first - q.first < 0.3f) drawLine(TrafTonPalette.Success, Offset(beatX(q.first), stepY(StaffNotation.midiToDiatonicStep(q.second))), Offset(x, y), 4f, StrokeCap.Round)
                    }
                    prev = p
                }
                if (sungNow) trail.lastOrNull()?.takeIf { beat - it.first < 0.4f }?.let {
                    drawCircle(TrafTonPalette.Success, 8f, Offset(playX, stepY(StaffNotation.midiToDiatonicStep(it.second))))
                }
                drawLine(TrafTonPalette.Primary.copy(alpha = 0.5f), Offset(playX, 34.dp.toPx()), Offset(playX, bottomY + 6 * gap), 2f)
            }
            drawContext.canvas.nativeCanvas.drawText(clef.symbol, 8f, stepY(bottomStep + 4f) + clefPaint.textSize * 0.34f, clefPaint)
            if (beat < 0f) {
                drawContext.canvas.nativeCanvas.drawText("${kotlin.math.ceil(-beat).toInt()}", w - 60.dp.toPx(), 52.dp.toPx(), countPaint)
            }
        }
    }
}
