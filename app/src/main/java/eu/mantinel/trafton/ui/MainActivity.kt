package eu.mantinel.trafton.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import eu.mantinel.trafton.domain.CaptureSourceMode
import eu.mantinel.trafton.domain.PitchEvaluationState
import eu.mantinel.trafton.domain.PitchFrame
import eu.mantinel.trafton.domain.PitchNote
import eu.mantinel.trafton.domain.PitchQuality
import eu.mantinel.trafton.domain.StaffClef
import eu.mantinel.trafton.domain.StaffNotation
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PitchEvaluatorScreen()
                }
            }
        }
    }
}

@Composable
fun PitchEvaluatorScreen(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val headphonesConnected by vm.headphonesConnected.collectAsStateWithLifecycle()
    val state by vm.evaluationState.collectAsStateWithLifecycle()
    val sourceMode by vm.sourceMode.collectAsStateWithLifecycle()
    val fallbackUri by vm.selectedFallbackUri.collectAsStateWithLifecycle()
    val fallbackName by vm.selectedFallbackName.collectAsStateWithLifecycle()
    val vocalFilterEnabled by vm.vocalFilterEnabled.collectAsStateWithLifecycle()

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            vm.startWithMediaProjection(result.resultCode, result.data!!)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.selectFallbackFile(uri)
        }
    }

    val startSelectedMode = {
        when (sourceMode) {
            CaptureSourceMode.MIC_ONLY -> vm.startMicOnly()
            CaptureSourceMode.LOCAL_FILE -> {
                if (fallbackUri != null) {
                    vm.startWithFallbackFile()
                } else {
                    filePickerLauncher.launch(arrayOf("audio/*"))
                }
            }
            CaptureSourceMode.SYSTEM_AUDIO -> {
                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            startSelectedMode()
        }
    }

    // Headphones are strictly required when playing/capturing reference audio to prevent acoustic feedback;
    // in MIC_ONLY mode without accompaniment there is no speaker playback loop, so start is always allowed.
    val canStart = state.isRunning || sourceMode == CaptureSourceMode.MIC_ONLY || headphonesConnected

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Traf Tón",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HeadphoneStatusBanner(
                connected = headphonesConnected,
                micOnlyMode = sourceMode == CaptureSourceMode.MIC_ONLY
            )

            SourceModeSelector(
                sourceMode = sourceMode,
                selectedFileName = fallbackName,
                isRunning = state.isRunning,
                onSelectMode = { mode ->
                    vm.setSourceMode(mode)
                    if (mode == CaptureSourceMode.LOCAL_FILE && fallbackUri == null) {
                        filePickerLauncher.launch(arrayOf("audio/*"))
                    }
                },
                onPickFile = { filePickerLauncher.launch(arrayOf("audio/*")) }
            )

            if (sourceMode != CaptureSourceMode.MIC_ONLY) {
                VocalIsolationToggle(
                    enabled = vocalFilterEnabled,
                    isRunning = state.isRunning,
                    onToggle = { vm.setVocalFilterEnabled(it) }
                )
            }

            if (state.referenceSilentWarning) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF5C2B00)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Upozornenie: Zo systémového zvuku prichádza ticho (DRM blokovanie v Spotify/YouTube Music). Zvoľte režim Lokálny MP3/WAV alebo Len mikrofón.",
                        color = Color(0xFFFFD59E),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            ScoreCard(state = state, activeMode = if (state.isRunning) state.sourceMode else sourceMode)

            // 1. Graf zhody (Comparison Pitch Graph)
            SectionHeader(
                title = "1. Graf zhody intonácie",
                badge = "Porovnanie (oktávovo zarovnané)"
            )
            PitchGraphCanvas(
                history = state.history,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
            )
            GraphLegend()

            // 2. Nezávislý graf speváka na hudobnej osnove
            val vocalNotesSeries = remember(state.history) {
                state.history.map { it.vocalNote }
            }
            val vocalClef = remember(vocalNotesSeries) {
                StaffNotation.selectClef(vocalNotesSeries.mapNotNull { it?.midiFloat })
            }
            val currentVocalLabel = state.currentVocalNote?.let {
                "${StaffNotation.formatNoteName(it.nearestMidi)} (${formatSignedCents(it.centOffset)})"
            } ?: "--"

            SectionHeader(
                title = "2. Tón speváka (notová osnova)",
                badge = "${vocalClef.symbol} ${if (vocalClef == StaffClef.TREBLE) "Husľový" else "Basový"} • $currentVocalLabel"
            )
            MusicalStaffGraphCanvas(
                notes = vocalNotesSeries,
                clef = vocalClef,
                lineColor = Color(0xFF66BB6A),
                emptyHint = "Čakám na hlas z mikrofónu…",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            )

            // 3. Nezávislý graf originálu na hudobnej osnove
            val refNotesSeries = remember(state.history) {
                state.history.map { it.referenceNote }
            }
            val refClef = remember(refNotesSeries) {
                StaffNotation.selectClef(refNotesSeries.mapNotNull { it?.midiFloat })
            }
            val currentRefLabel = state.currentRefNote?.let {
                "${StaffNotation.formatNoteName(it.nearestMidi)} (${formatSignedCents(it.centOffset)})"
            } ?: "--"

            SectionHeader(
                title = "3. Tón originálu (notová osnova)",
                badge = "${refClef.symbol} ${if (refClef == StaffClef.TREBLE) "Husľový" else "Basový"} • $currentRefLabel"
            )
            MusicalStaffGraphCanvas(
                notes = refNotesSeries,
                clef = refClef,
                lineColor = Color(0xFF64B5F6),
                emptyHint = if ((if (state.isRunning) state.sourceMode else sourceMode) == CaptureSourceMode.MIC_ONLY) {
                    "Režim bez podkladu (len mikrofón)"
                } else {
                    "Žiadny tón v podmaze"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            )
        }

        Button(
            onClick = {
                if (state.isRunning) {
                    vm.stopEvaluation()
                } else {
                    val hasMic = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (hasMic) {
                        startSelectedMode()
                    } else {
                        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            perms.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        permissionLauncher.launch(perms.toTypedArray())
                    }
                }
            },
            enabled = canStart,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRunning) Color(0xFFD32F2F) else Color(0xFF2E7D32)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = when {
                    state.isRunning -> "STOP HODNOTENIA"
                    !canStart -> "Pripojte slúchadlá (alebo zvoľte Len mikrofón)"
                    sourceMode == CaptureSourceMode.MIC_ONLY -> "ŠTART (Len mikrofón – bez podkladu)"
                    sourceMode == CaptureSourceMode.LOCAL_FILE && fallbackUri == null -> "Vybrať MP3/WAV a spustiť"
                    sourceMode == CaptureSourceMode.LOCAL_FILE -> "ŠTART (Lokálny podmaz + Mikrofón)"
                    else -> "ŠTART (Systémový zvuk + Mikrofón)"
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, badge: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun HeadphoneStatusBanner(connected: Boolean, micOnlyMode: Boolean) {
    val ok = connected || micOnlyMode
    val bgColor = if (ok) Color(0xFF1B3B22) else Color(0xFF4A1C1C)
    val dotColor = if (ok) Color(0xFF4CAF50) else Color(0xFFEF5350)
    val label = when {
        connected -> "Slúchadlá pripojené (ochrana proti spätnej väzbe aktívna)"
        micOnlyMode -> "Režim Len mikrofón (bez prehrávania podkladu – slúchadlá voliteľné)"
        else -> "Slúchadlá nepripojené – pripojte slúchadlá alebo prepnite na Len mikrofón"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SourceModeSelector(
    sourceMode: CaptureSourceMode,
    selectedFileName: String?,
    isRunning: Boolean,
    onSelectMode: (CaptureSourceMode) -> Unit,
    onPickFile: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = sourceMode == CaptureSourceMode.SYSTEM_AUDIO,
                onClick = { onSelectMode(CaptureSourceMode.SYSTEM_AUDIO) },
                enabled = !isRunning,
                label = { Text("Systémový zvuk", fontSize = 12.sp) }
            )
            FilterChip(
                selected = sourceMode == CaptureSourceMode.LOCAL_FILE,
                onClick = { onSelectMode(CaptureSourceMode.LOCAL_FILE) },
                enabled = !isRunning,
                label = { Text("MP3/WAV", fontSize = 12.sp) }
            )
            FilterChip(
                selected = sourceMode == CaptureSourceMode.MIC_ONLY,
                onClick = { onSelectMode(CaptureSourceMode.MIC_ONLY) },
                enabled = !isRunning,
                label = { Text("Len mikrofón", fontSize = 12.sp) }
            )
        }

        if (sourceMode == CaptureSourceMode.LOCAL_FILE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = selectedFileName?.let { "Súbor: $it" } ?: "Nie je vybraný žiadny audio súbor",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onPickFile, enabled = !isRunning) {
                    Text("Zmeniť súbor", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun VocalIsolationToggle(
    enabled: Boolean,
    isRunning: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "DSP izolácia vokálu z podmazu (Mid + 160–3400 Hz)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Potlačí basgitaru, kopák a bočné gitary v stereo mixe",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            enabled = !isRunning
        )
    }
}

@Composable
private fun ScoreCard(state: PitchEvaluationState, activeMode: CaptureSourceMode) {
    val isMicOnly = activeMode == CaptureSourceMode.MIC_ONLY
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = when {
                        isMicOnly -> "REŽIM SPEVU"
                        state.isFinished -> "ZÁVEREČNÉ SKÓRE"
                        else -> "AKTUÁLNA ZHODA"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isMicOnly) {
                    Text(
                        text = state.currentVocalNote?.let {
                            StaffNotation.formatNoteName(it.nearestMidi)
                        } ?: "--",
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF66BB6A)
                    )
                } else {
                    val displayedScore = if (state.isFinished) {
                        state.finalScorePercent ?: state.currentScorePercent
                    } else {
                        state.currentScorePercent
                    }
                    Text(
                        text = "$displayedScore %",
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                            displayedScore >= 80 -> Color(0xFF4CAF50)
                            displayedScore >= 50 -> Color(0xFFFFA726)
                            else -> Color(0xFFEF5350)
                        }
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                val refLabel = state.currentRefNote?.let { StaffNotation.formatNoteName(it.nearestMidi) } ?: "--"
                val vocalLabel = state.currentVocalNote?.let { StaffNotation.formatNoteName(it.nearestMidi) } ?: "--"
                val centsLabel = if (isMicOnly) {
                    state.currentVocalNote?.let { formatSignedCents(it.centOffset) } ?: "-- ct"
                } else {
                    state.currentCentError?.let { formatSignedCents(it) } ?: "-- ct"
                }

                if (!isMicOnly) {
                    Text(text = "Originál: $refLabel", style = MaterialTheme.typography.bodyMedium)
                }
                Text(text = "Spevák: $vocalLabel ($centsLabel)", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PitchGraphCanvas(
    history: List<PitchFrame>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF12161F))
            .padding(8.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val voicedMidis = history.mapNotNull { it.referenceNote?.midiFloat ?: it.octaveAlignedVocalMidi }
            val centerMidi = if (voicedMidis.isNotEmpty()) voicedMidis.average().toFloat() else 60f
            val minMidi = centerMidi - 13f
            val maxMidi = centerMidi + 13f
            val midiSpan = (maxMidi - minMidi).coerceAtLeast(1f)

            fun midiToY(midi: Float): Float {
                val norm = ((midi - minMidi) / midiSpan).coerceIn(0f, 1f)
                return h - (norm * h)
            }

            val firstGrid = minMidi.roundToInt()
            val lastGrid = maxMidi.roundToInt()
            for (m in firstGrid..lastGrid) {
                val y = midiToY(m.toFloat())
                val isOctaveC = (m % 12 == 0)
                drawLine(
                    color = if (isOctaveC) Color(0x33FFFFFF) else Color(0x14FFFFFF),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = if (isOctaveC) 2f else 1f
                )
            }

            if (history.size < 2) return@Canvas
            val maxPoints = 180
            val stepX = w / (maxPoints - 1).toFloat()
            val startOffset = (maxPoints - history.size).coerceAtLeast(0)

            for (i in 1 until history.size) {
                val prevRef = history[i - 1].referenceNote?.midiFloat
                val currRef = history[i].referenceNote?.midiFloat
                if (prevRef != null && currRef != null) {
                    val x1 = (startOffset + i - 1) * stepX
                    val x2 = (startOffset + i) * stepX
                    drawLine(
                        color = Color(0xFF90CAF9),
                        start = Offset(x1, midiToY(prevRef)),
                        end = Offset(x2, midiToY(currRef)),
                        strokeWidth = 4.5f,
                        cap = StrokeCap.Round
                    )
                }
            }

            for (i in 1 until history.size) {
                val prevFrame = history[i - 1]
                val currFrame = history[i]
                val prevVocal = prevFrame.octaveAlignedVocalMidi
                val currVocal = currFrame.octaveAlignedVocalMidi

                if (prevVocal != null && currVocal != null) {
                    val color = when (currFrame.quality) {
                        PitchQuality.IN_TUNE -> Color(0xFF4CAF50)
                        PitchQuality.SLIGHTLY_OFF -> Color(0xFFFFA726)
                        PitchQuality.OUT_OF_TUNE -> Color(0xFFEF5350)
                        PitchQuality.UNVOICED -> Color(0xFF9E9E9E)
                    }
                    val x1 = (startOffset + i - 1) * stepX
                    val x2 = (startOffset + i) * stepX
                    drawLine(
                        color = color,
                        start = Offset(x1, midiToY(prevVocal)),
                        end = Offset(x2, midiToY(currVocal)),
                        strokeWidth = 5.5f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

/**
 * Independent musical 5-line staff graph (Treble 𝄞 or Bass 𝄢 clef) with ledger lines,
 * continuous pitch curve in time, and live note label (e.g. F♯4) on the active phrase head.
 */
@Composable
private fun MusicalStaffGraphCanvas(
    notes: List<PitchNote?>,
    clef: StaffClef,
    lineColor: Color,
    emptyHint: String,
    modifier: Modifier = Modifier
) {
    val clefPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(215, 230, 235, 245)
            textSize = 72f
            typeface = Typeface.SERIF
        }
    }
    val stepLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(140, 200, 210, 225)
            textSize = 22f
            typeface = Typeface.MONOSPACE
        }
    }
    val activeNotePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val hasAnyVoicedNote = remember(notes) { notes.any { it != null } }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF141923))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val leftGutter = 56f
            val rightGutter = 68f
            val plotWidth = (w - leftGutter - rightGutter).coerceAtLeast(10f)

            // 5 main staff lines span bottomLineStep .. bottomLineStep + 8 (step parity matches bottomLineStep).
            // Display window covers 5 ledger steps below (e.g. A3 in Treble) to 5 ledger steps above (e.g. D6 in Treble).
            val bottomLine = clef.bottomLineStep
            val topLine = bottomLine + 8
            val minStep = (bottomLine - 5).toFloat()
            val maxStep = (topLine + 5).toFloat()
            val stepSpan = maxStep - minStep

            fun stepToY(step: Float): Float {
                val norm = ((step - minStep) / stepSpan).coerceIn(0f, 1f)
                return h - (norm * h)
            }

            // Faint ledger guide lines across plot area (every 2 diatonic steps above/below the 5-line staff)
            val ledgerSteps = listOf(bottomLine - 4, bottomLine - 2, topLine + 2, topLine + 4)
            for (ls in ledgerSteps) {
                val y = stepToY(ls.toFloat())
                drawLine(
                    color = Color(0x18FFFFFF),
                    start = Offset(leftGutter, y),
                    end = Offset(w - rightGutter, y),
                    strokeWidth = 1f
                )
            }

            // Draw the 5 solid musical staff lines
            for (lineIdx in 0..4) {
                val step = (bottomLine + lineIdx * 2).toFloat()
                val y = stepToY(step)
                drawLine(
                    color = Color(0x75FFFFFF),
                    start = Offset(8f, y),
                    end = Offset(w - 8f, y),
                    strokeWidth = 1.8f
                )
            }

            // Draw Clef symbol and reference line names on the left
            val clefSymbol = clef.symbol
            val middleLineY = stepToY((bottomLine + 4).toFloat())
            drawContext.canvas.nativeCanvas.apply {
                clefPaint.textSize = (h * 0.42f).coerceIn(48f, 84f)
                drawText(clefSymbol, 10f, middleLineY + clefPaint.textSize * 0.34f, clefPaint)

                val bottomLabel = if (clef == StaffClef.TREBLE) "E4" else "G2"
                val topLabel = if (clef == StaffClef.TREBLE) "F5" else "A3"
                drawText(topLabel, w - rightGutter + 8f, stepToY(topLine.toFloat()) + 7f, stepLabelPaint)
                drawText(bottomLabel, w - rightGutter + 8f, stepToY(bottomLine.toFloat()) + 7f, stepLabelPaint)
            }

            if (notes.isEmpty()) return@Canvas
            val maxPoints = 180
            val stepX = plotWidth / (maxPoints - 1).toFloat()
            val startOffset = (maxPoints - notes.size).coerceAtLeast(0)

            // Draw short local ledger lines where voiced notes exceed the 5-line staff (e.g. Middle C4 = step 35 in Treble)
            val lineParity = ((bottomLine % 2) + 2) % 2
            for (i in notes.indices) {
                val note = notes[i] ?: continue
                val step = StaffNotation.midiToDiatonicStep(note.midiFloat)
                val x = leftGutter + (startOffset + i) * stepX

                if (step <= bottomLine - 1.5f) {
                    var s = bottomLine - 2
                    val minReached = floor(step).toInt()
                    while (s >= minReached) {
                        if (((s % 2) + 2) % 2 == lineParity) {
                            val ly = stepToY(s.toFloat())
                            drawLine(
                                color = Color(0x99FFFFFF),
                                start = Offset(x - 6f, ly),
                                end = Offset(x + 6f, ly),
                                strokeWidth = 2f
                            )
                        }
                        s -= 2
                    }
                } else if (step >= topLine + 1.5f) {
                    var s = topLine + 2
                    val maxReached = ceil(step).toInt()
                    while (s <= maxReached) {
                        if (((s % 2) + 2) % 2 == lineParity) {
                            val ly = stepToY(s.toFloat())
                            drawLine(
                                color = Color(0x99FFFFFF),
                                start = Offset(x - 6f, ly),
                                end = Offset(x + 6f, ly),
                                strokeWidth = 2f
                            )
                        }
                        s += 2
                    }
                }
            }

            // Draw continuous pitch curve on the diatonic staff
            var latestVoicedIndex = -1
            for (i in notes.indices) {
                if (notes[i] != null) latestVoicedIndex = i
                if (i == 0) continue
                val prev = notes[i - 1]
                val curr = notes[i]
                if (prev != null && curr != null) {
                    // Break line across large octave jumps (> 14 semitones in 1 frame) to keep staff clean
                    if (abs(curr.midiFloat - prev.midiFloat) <= 14f) {
                        val x1 = leftGutter + (startOffset + i - 1) * stepX
                        val x2 = leftGutter + (startOffset + i) * stepX
                        val y1 = stepToY(StaffNotation.midiToDiatonicStep(prev.midiFloat))
                        val y2 = stepToY(StaffNotation.midiToDiatonicStep(curr.midiFloat))
                        drawLine(
                            color = lineColor,
                            start = Offset(x1, y1),
                            end = Offset(x2, y2),
                            strokeWidth = 5f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // Highlight latest voiced note head + note name (e.g., F♯4)
            if (latestVoicedIndex >= 0) {
                val latest = notes[latestVoicedIndex]!!
                val headX = leftGutter + (startOffset + latestVoicedIndex) * stepX
                val headY = stepToY(StaffNotation.midiToDiatonicStep(latest.midiFloat))
                drawCircle(
                    color = lineColor,
                    radius = 6.5f,
                    center = Offset(headX, headY)
                )
                val label = StaffNotation.formatNoteName(latest.nearestMidi)
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    (headX + 10f).coerceAtMost(w - rightGutter + 6f),
                    (headY - 8f).coerceIn(22f, h - 8f),
                    activeNotePaint
                )
            }
        }

        if (!hasAnyVoicedNote) {
            Text(
                text = emptyHint,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0x88FFFFFF)
            )
        }
    }
}

@Composable
private fun GraphLegend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        LegendDot(color = Color(0xFF90CAF9), text = "Originál")
        LegendDot(color = Color(0xFF4CAF50), text = "Čisto (±50 ct)")
        LegendDot(color = Color(0xFFFFA726), text = "Mierne (±100 ct)")
        LegendDot(color = Color(0xFFEF5350), text = "Falošne")
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = text, style = MaterialTheme.typography.labelSmall)
    }
}

private fun formatSignedCents(cents: Float): String {
    val rounded = cents.roundToInt()
    val sign = if (rounded >= 0) "+" else ""
    return "$sign$rounded ct"
}
