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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import eu.mantinel.trafton.R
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
            TrafTonTheme {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PitchEvaluatorScreen(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val headphonesConnected by vm.headphonesConnected.collectAsStateWithLifecycle()
    val state by vm.evaluationState.collectAsStateWithLifecycle()
    val sourceMode by vm.sourceMode.collectAsStateWithLifecycle()
    val fallbackUri by vm.selectedFallbackUri.collectAsStateWithLifecycle()
    val fallbackName by vm.selectedFallbackName.collectAsStateWithLifecycle()
    val vocalFilterEnabled by vm.vocalFilterEnabled.collectAsStateWithLifecycle()
    val songMode by vm.songMode.collectAsStateWithLifecycle()
    val songIndex by vm.songIndex.collectAsStateWithLifecycle()
    val songs by vm.songs.collectAsStateWithLifecycle()
    val abcNotice by vm.abcNotice.collectAsStateWithLifecycle()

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
        if (songMode) vm.startMicOnly() else when (sourceMode) {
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
    val canStart = state.isRunning || songMode || sourceMode == CaptureSourceMode.MIC_ONLY || headphonesConnected

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TrafTonPalette.BgMain)
            .systemBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppBrandHeader(isRunning = state.isRunning)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ModeChip(selected = !songMode, enabled = !state.isRunning, label = "Hodnotenie", onClick = { vm.setSongMode(false) })
                ModeChip(selected = songMode, enabled = !state.isRunning, label = "Spievanie podľa piesní", onClick = { vm.setSongMode(true) })
            }

            if (songMode) {
                SongSection(
                    songs = songs,
                    selected = songIndex,
                    onSelect = vm::selectSong,
                    onImportAbc = vm::importAbcSong,
                    onExportAbc = vm::exportSelectedAbcSong,
                    onDeleteCustomSong = vm::deleteSelectedCustomSong,
                    abcNotice = abcNotice,
                    onDismissNotice = vm::clearAbcNotice,
                    state = state,
                    onFinished = vm::stopEvaluation
                )
            } else {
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
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = TrafTonPalette.WarningSoft),
                    border = BorderStroke(1.dp, TrafTonPalette.Warning),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Upozornenie: Zo systémového zvuku prichádza ticho (DRM blokovanie v Spotify/YouTube Music). Zvoľte režim Lokálny MP3/WAV alebo Len mikrofón.",
                        color = TrafTonPalette.TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            ScoreCard(state = state, activeMode = if (state.isRunning) state.sourceMode else sourceMode)

            // 1. Graf zhody (Comparison Pitch Graph)
            SectionHeader(
                title = "1. Graf zhody intonácie",
                badge = "Porovnanie (oktávovo)"
            )
            PitchGraphCanvas(
                history = state.history,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
            )
            GraphLegend()

            // 2. Nezávislý graf speváka na hudobnej osnove (Staroružová #C57B85 — krivka hlasu)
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
                lineColor = TrafTonPalette.Primary,
                emptyHint = "Čakám na hlas z mikrofónu…",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            )

            // 3. Nezávislý graf originálu na hudobnej osnove (Tmavomodrá #2F3C5E — cieľová zóna tónu)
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
                lineColor = TrafTonPalette.Secondary,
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
        }

        // Primary CTA button: #C57B85 fill, #FFFFFF text, full pill shape (--radius-full)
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
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRunning) TrafTonPalette.Error else TrafTonPalette.Primary,
                contentColor = Color.White,
                disabledContainerColor = TrafTonPalette.Border,
                disabledContentColor = TrafTonPalette.TextSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
        ) {
            Text(
                text = when {
                    state.isRunning -> "STOP HODNOTENIA"
                    songMode -> "ŠTART SPEVU (podľa not)"
                    !canStart -> "Pripojte slúchadlá (alebo Len mikrofón)"
                    sourceMode == CaptureSourceMode.MIC_ONLY -> "ŠTART (Len mikrofón – bez podkladu)"
                    sourceMode == CaptureSourceMode.LOCAL_FILE && fallbackUri == null -> "Vybrať MP3/WAV a spustiť"
                    sourceMode == CaptureSourceMode.LOCAL_FILE -> "ŠTART (Lokálny podmaz + Mikrofón)"
                    else -> "ŠTART (Systémový zvuk + Mikrofón)"
                },
                style = MaterialTheme.typography.labelLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun AppBrandHeader(isRunning: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_trafton_logo),
                contentDescription = "Traf Tón logo",
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, TrafTonPalette.Border, RoundedCornerShape(12.dp))
            )
            Column {
                Text(
                    text = "Traf Tón",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Tréning intonácie a spevu",
                    style = MaterialTheme.typography.labelMedium,
                    color = TrafTonPalette.TextSecondary
                )
            }
        }

        if (isRunning) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(TrafTonPalette.PrimarySoft)
                    .border(1.dp, TrafTonPalette.Primary, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(TrafTonPalette.Primary)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "NAŽIVO",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = TrafTonPalette.PrimaryDark
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionHeader(title: String, badge: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(TrafTonPalette.PrimarySoft)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = TrafTonPalette.PrimaryDark
            )
        }
    }
}

@Composable
private fun HeadphoneStatusBanner(connected: Boolean, micOnlyMode: Boolean) {
    val ok = connected || micOnlyMode
    val bgColor = if (ok) TrafTonPalette.SuccessSoft else TrafTonPalette.ErrorSoft
    val borderColor = if (ok) TrafTonPalette.Success.copy(alpha = 0.4f) else TrafTonPalette.Error.copy(alpha = 0.45f)
    val dotColor = if (ok) TrafTonPalette.Success else TrafTonPalette.Error
    val label = when {
        connected -> "Slúchadlá pripojené (ochrana proti spätnej väzbe aktívna)"
        micOnlyMode -> "Režim Len mikrofón (bez prehrávania podkladu – slúchadlá voliteľné)"
        else -> "Slúchadlá nepripojené – pripojte slúchadlá alebo prepnite na Len mikrofón"
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TrafTonPalette.TextPrimary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceModeSelector(
    sourceMode: CaptureSourceMode,
    selectedFileName: String?,
    isRunning: Boolean,
    onSelectMode: (CaptureSourceMode) -> Unit,
    onPickFile: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ModeChip(
                selected = sourceMode == CaptureSourceMode.SYSTEM_AUDIO,
                enabled = !isRunning,
                label = "Systémový zvuk",
                onClick = { onSelectMode(CaptureSourceMode.SYSTEM_AUDIO) }
            )
            ModeChip(
                selected = sourceMode == CaptureSourceMode.LOCAL_FILE,
                enabled = !isRunning,
                label = "MP3/WAV",
                onClick = { onSelectMode(CaptureSourceMode.LOCAL_FILE) }
            )
            ModeChip(
                selected = sourceMode == CaptureSourceMode.MIC_ONLY,
                enabled = !isRunning,
                label = "Len mikrofón",
                onClick = { onSelectMode(CaptureSourceMode.MIC_ONLY) }
            )
        }

        if (sourceMode == CaptureSourceMode.LOCAL_FILE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TrafTonPalette.SecondarySoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = selectedFileName?.let { "Súbor: $it" } ?: "Nie je vybraný žiadny audio súbor",
                    style = MaterialTheme.typography.labelMedium,
                    color = TrafTonPalette.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                // Secondary button spec: #FFFFFF fill, 2dp solid #C57B85 border, #2F3C5E text, pill shape
                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !isRunning,
                    shape = CircleShape,
                    border = BorderStroke(2.dp, if (!isRunning) TrafTonPalette.Primary else TrafTonPalette.Border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = TrafTonPalette.Surface,
                        contentColor = TrafTonPalette.TextPrimary,
                        disabledContainerColor = TrafTonPalette.SecondarySoft,
                        disabledContentColor = TrafTonPalette.TextSecondary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Zmeniť súbor",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
internal fun ModeChip(
    selected: Boolean,
    enabled: Boolean,
    label: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = TrafTonPalette.Surface,
            labelColor = TrafTonPalette.TextSecondary,
            selectedContainerColor = TrafTonPalette.PrimarySoft,
            selectedLabelColor = TrafTonPalette.TextPrimary,
            disabledContainerColor = TrafTonPalette.SecondarySoft,
            disabledLabelColor = TrafTonPalette.TextSecondary.copy(alpha = 0.6f),
            disabledSelectedContainerColor = TrafTonPalette.PrimarySoft.copy(alpha = 0.6f)
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = TrafTonPalette.Border,
            selectedBorderColor = TrafTonPalette.Primary,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.5.dp
        ),
        label = {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    )
}

@Composable
private fun VocalIsolationToggle(
    enabled: Boolean,
    isRunning: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.Surface),
        border = BorderStroke(1.dp, TrafTonPalette.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DSP izolácia vokálu z podmazu (Mid + 160–3400 Hz)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = TrafTonPalette.TextPrimary
                )
                Text(
                    text = "Potlačí basgitaru, kopák a bočné gitary v stereo mixe",
                    style = MaterialTheme.typography.labelSmall,
                    color = TrafTonPalette.TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                enabled = !isRunning,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TrafTonPalette.Primary,
                    checkedBorderColor = TrafTonPalette.Primary,
                    uncheckedThumbColor = TrafTonPalette.TextSecondary,
                    uncheckedTrackColor = TrafTonPalette.SecondarySoft,
                    uncheckedBorderColor = TrafTonPalette.Border
                )
            )
        }
    }
}

@Composable
private fun ScoreCard(state: PitchEvaluationState, activeMode: CaptureSourceMode) {
    val isMicOnly = activeMode == CaptureSourceMode.MIC_ONLY
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.PrimarySoft),
        border = BorderStroke(1.dp, TrafTonPalette.Primary.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = when {
                        isMicOnly -> "AKTUÁLNY TÓN SPEVU"
                        state.isFinished -> "ZÁVEREČNÉ SKÓRE"
                        else -> "AKTUÁLNA ZHODA"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = TrafTonPalette.TextSecondary
                )
                if (isMicOnly) {
                    Text(
                        text = state.currentVocalNote?.let {
                            StaffNotation.formatNoteName(it.nearestMidi)
                        } ?: "--",
                        fontFamily = NunitoFontFamily,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (state.currentVocalNote != null) TrafTonPalette.Primary else TrafTonPalette.TextPrimary
                    )
                } else {
                    val displayedScore = if (state.isFinished) {
                        state.finalScorePercent ?: state.currentScorePercent
                    } else {
                        state.currentScorePercent
                    }
                    Text(
                        text = "$displayedScore %",
                        fontFamily = NunitoFontFamily,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                            displayedScore >= 80 -> TrafTonPalette.Success
                            displayedScore >= 50 -> TrafTonPalette.Warning
                            else -> TrafTonPalette.Error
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
                    Text(
                        text = "Originál: $refLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TrafTonPalette.TextPrimary
                    )
                }
                Text(
                    text = "Spevák: $vocalLabel ($centsLabel)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TrafTonPalette.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun PitchGraphCanvas(
    history: List<PitchFrame>,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.Surface),
        border = BorderStroke(1.dp, TrafTonPalette.Border),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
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
                        color = if (isOctaveC) TrafTonPalette.TextSecondary.copy(alpha = 0.35f) else TrafTonPalette.Border,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (isOctaveC) 2f else 1f,
                        cap = StrokeCap.Round
                    )
                }

                if (history.size < 2) return@Canvas
                val maxPoints = 180
                val stepX = w / (maxPoints - 1).toFloat()
                val startOffset = (maxPoints - history.size).coerceAtLeast(0)

                // Reference target tone curve in Deep Navy (#2F3C5E)
                val refStroke = 2.5.dp.toPx()
                for (i in 1 until history.size) {
                    val prevRef = history[i - 1].referenceNote?.midiFloat
                    val currRef = history[i].referenceNote?.midiFloat
                    if (prevRef != null && currRef != null) {
                        val x1 = (startOffset + i - 1) * stepX
                        val x2 = (startOffset + i) * stepX
                        drawLine(
                            color = TrafTonPalette.Secondary.copy(alpha = 0.72f),
                            start = Offset(x1, midiToY(prevRef)),
                            end = Offset(x2, midiToY(currRef)),
                            strokeWidth = refStroke,
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Singer comparison curve in semantic muted palette (#5B9A8B / #E0A458 / #C85A5A)
                val vocalStroke = 3.dp.toPx()
                for (i in 1 until history.size) {
                    val prevFrame = history[i - 1]
                    val currFrame = history[i]
                    val prevVocal = prevFrame.octaveAlignedVocalMidi
                    val currVocal = currFrame.octaveAlignedVocalMidi

                    if (prevVocal != null && currVocal != null) {
                        val color = when (currFrame.quality) {
                            PitchQuality.IN_TUNE -> TrafTonPalette.Success
                            PitchQuality.SLIGHTLY_OFF -> TrafTonPalette.Warning
                            PitchQuality.OUT_OF_TUNE -> TrafTonPalette.Error
                            PitchQuality.UNVOICED -> TrafTonPalette.TextSecondary
                        }
                        val x1 = (startOffset + i - 1) * stepX
                        val x2 = (startOffset + i) * stepX
                        drawLine(
                            color = color,
                            start = Offset(x1, midiToY(prevVocal)),
                            end = Offset(x2, midiToY(currVocal)),
                            strokeWidth = vocalStroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}

/**
 * Independent musical 5-line staff graph (Treble 𝄞 or Bass 𝄢 clef) with ledger lines,
 * monoline rounded continuous pitch curve, and live note label (e.g. F♯4) on the active phrase head.
 */
@Composable
private fun MusicalStaffGraphCanvas(
    notes: List<PitchNote?>,
    clef: StaffClef,
    lineColor: Color,
    emptyHint: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val nunitoBold = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.nunito_bold) }.getOrNull()
    }
    val clefPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(47, 60, 94) // #2F3C5E Deep Navy
            textSize = 72f
            typeface = Typeface.SERIF
        }
    }
    val stepLabelPaint = remember(nunitoBold) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(131, 131, 131) // #838383 Muted Grey
            textSize = 23f
            typeface = nunitoBold ?: Typeface.MONOSPACE
        }
    }
    val activeNotePaint = remember(nunitoBold) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(47, 60, 94) // #2F3C5E Deep Navy
            textSize = 27f
            typeface = nunitoBold ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val hasAnyVoicedNote = remember(notes) { notes.any { it != null } }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = TrafTonPalette.Surface),
        border = BorderStroke(1.dp, TrafTonPalette.Border),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val leftGutter = 56f
                val rightGutter = 68f
                val plotWidth = (w - leftGutter - rightGutter).coerceAtLeast(10f)

                val bottomLine = clef.bottomLineStep
                val topLine = bottomLine + 8
                val minStep = (bottomLine - 5).toFloat()
                val maxStep = (topLine + 5).toFloat()
                val stepSpan = maxStep - minStep

                fun stepToY(step: Float): Float {
                    val norm = ((step - minStep) / stepSpan).coerceIn(0f, 1f)
                    return h - (norm * h)
                }

                // Faint ledger guide lines (#E5E7EB)
                val ledgerSteps = listOf(bottomLine - 4, bottomLine - 2, topLine + 2, topLine + 4)
                for (ls in ledgerSteps) {
                    val y = stepToY(ls.toFloat())
                    drawLine(
                        color = TrafTonPalette.Border,
                        start = Offset(leftGutter, y),
                        end = Offset(w - rightGutter, y),
                        strokeWidth = 1.2f,
                        cap = StrokeCap.Round
                    )
                }

                // 5 solid musical staff lines in muted grey (#838383 @ 45% alpha)
                for (lineIdx in 0..4) {
                    val step = (bottomLine + lineIdx * 2).toFloat()
                    val y = stepToY(step)
                    drawLine(
                        color = TrafTonPalette.TextSecondary.copy(alpha = 0.45f),
                        start = Offset(8f, y),
                        end = Offset(w - 8f, y),
                        strokeWidth = 1.8f,
                        cap = StrokeCap.Round
                    )
                }

                // Draw Clef symbol and reference line names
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

                // Short local ledger lines where voiced notes exceed the 5-line staff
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
                                    color = TrafTonPalette.TextSecondary.copy(alpha = 0.7f),
                                    start = Offset(x - 6f, ly),
                                    end = Offset(x + 6f, ly),
                                    strokeWidth = 2f,
                                    cap = StrokeCap.Round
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
                                    color = TrafTonPalette.TextSecondary.copy(alpha = 0.7f),
                                    start = Offset(x - 6f, ly),
                                    end = Offset(x + 6f, ly),
                                    strokeWidth = 2f,
                                    cap = StrokeCap.Round
                                )
                            }
                            s += 2
                        }
                    }
                }

                // Monoline rounded continuous pitch curve (--icon-stroke-width: 2.5dp)
                val curveStroke = 2.6.dp.toPx()
                var latestVoicedIndex = -1
                for (i in notes.indices) {
                    if (notes[i] != null) latestVoicedIndex = i
                    if (i == 0) continue
                    val prev = notes[i - 1]
                    val curr = notes[i]
                    if (prev != null && curr != null) {
                        if (abs(curr.midiFloat - prev.midiFloat) <= 14f) {
                            val x1 = leftGutter + (startOffset + i - 1) * stepX
                            val x2 = leftGutter + (startOffset + i) * stepX
                            val y1 = stepToY(StaffNotation.midiToDiatonicStep(prev.midiFloat))
                            val y2 = stepToY(StaffNotation.midiToDiatonicStep(curr.midiFloat))
                            drawLine(
                                color = lineColor,
                                start = Offset(x1, y1),
                                end = Offset(x2, y2),
                                strokeWidth = curveStroke,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                // Highlight latest voiced note head + note name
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
                    color = TrafTonPalette.TextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GraphLegend() {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LegendDot(color = TrafTonPalette.Secondary, text = "Originál")
        LegendDot(color = TrafTonPalette.Success, text = "Čisto (±50 ct)")
        LegendDot(color = TrafTonPalette.Warning, text = "Blízko (±100 ct)")
        LegendDot(color = TrafTonPalette.Error, text = "Mimo tónu")
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = TrafTonPalette.TextSecondary
        )
    }
}

private fun formatSignedCents(cents: Float): String {
    val rounded = cents.roundToInt()
    val sign = if (rounded >= 0) "+" else ""
    return "$sign$rounded ct"
}
