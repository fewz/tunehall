package app.musicplayer.ui.sound

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.tags.ReplayGainMode
import app.musicplayer.playback.AudioConfig
import app.musicplayer.playback.EqCapabilities
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Equalizer, bass boost, virtualizer, ReplayGain and playback speed. Changes apply right away. */
@Composable
fun SoundScreen(container: AppContainer, onBack: () -> Unit) {
    val config by container.audioSettings.config.collectAsStateWithLifecycle()
    var caps by remember { mutableStateOf<EqCapabilities?>(null) }
    var probed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        caps = withContext(Dispatchers.IO) { container.eqCapabilities }
        probed = true
    }
    fun update(t: (AudioConfig) -> AudioConfig) = container.audioSettings.update(t)

    Column(Modifier.fillMaxSize().background(Palette.Background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text("Equalizer", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Switch(
                checked = config.eqEnabled,
                onCheckedChange = { on -> update { it.copy(eqEnabled = on) } },
                enabled = caps != null,
                modifier = Modifier.padding(end = 12.dp),
            )
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val c = caps
            when {
                !probed -> Text("Checking this phone's equalizer…", color = Palette.TextMuted, fontSize = 13.sp)
                c == null -> Text("This phone has no built-in equalizer. ReplayGain and speed below still work.", color = Palette.TextMuted, fontSize = 13.sp)
                else -> Equalizer(c, config, ::update)
            }

            Section("ReplayGain")
            Text("Evens out loudness using the ReplayGain tags in your files (songs without them play as is).", fontSize = 12.sp, color = Palette.TextMuted)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ReplayGainMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = config.replayGain == mode,
                        onClick = { update { it.copy(replayGain = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(i, ReplayGainMode.entries.size),
                    ) { Text(mode.name) }
                }
            }
            if (config.replayGain != ReplayGainMode.Off) {
                LabeledSlider(
                    label = "Pre-amp",
                    valueText = "%+.1f dB".format(config.preampDb),
                    value = config.preampDb,
                    range = -12f..6f,
                    onChange = { v -> update { it.copy(preampDb = (v * 2).roundToInt() / 2f) } },
                )
            }

            Section("Playback speed")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                    FilterChip(
                        selected = config.speed == s,
                        onClick = { update { it.copy(speed = s) } },
                        label = { Text("${s}×".replace(".0×", "×")) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.Accent, selectedLabelColor = Palette.OnAccent),
                    )
                }
            }
            LabeledSlider(
                label = "Speed",
                valueText = "%.2f×".format(config.speed),
                value = config.speed,
                range = 0.5f..2f,
                onChange = { v -> update { it.copy(speed = (v * 20).roundToInt() / 20f) } },
            )
            Box(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Equalizer(caps: EqCapabilities, config: AudioConfig, update: ((AudioConfig) -> AudioConfig) -> Unit) {
    val enabled = config.eqEnabled
    val levels = caps.bandCentersHz.indices.map { config.bandLevels.getOrNull(it) ?: 0 }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        (listOf(AudioConfig.CUSTOM) + caps.presets.keys).forEach { name ->
            FilterChip(
                selected = config.preset == name,
                enabled = enabled,
                onClick = {
                    update { cfg ->
                        val preset = caps.presets[name]
                        if (preset != null) cfg.copy(preset = name, bandLevels = preset) else cfg.copy(preset = AudioConfig.CUSTOM)
                    }
                },
                label = { Text(name) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.Accent, selectedLabelColor = Palette.OnAccent),
            )
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        caps.bandCentersHz.forEachIndexed { band, hz ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("%+.0f".format(levels[band] / 100f), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (enabled) Palette.Text else Palette.TextMuted)
                VerticalSlider(
                    value = levels[band].toFloat(),
                    range = caps.minLevel.toFloat()..caps.maxLevel.toFloat(),
                    enabled = enabled,
                    onChange = { v ->
                        update { cfg ->
                            val list = caps.bandCentersHz.indices.map { cfg.bandLevels.getOrNull(it) ?: 0 }.toMutableList()
                            list[band] = (v / 100).roundToInt() * 100 // whole dB steps
                            cfg.copy(bandLevels = list, preset = AudioConfig.CUSTOM)
                        }
                    },
                )
                Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", fontSize = 11.sp, color = Palette.TextMuted)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "System equalizer · this phone offers ${caps.bandCentersHz.size} bands, ±${caps.maxLevel / 100} dB",
            fontSize = 12.sp, color = Palette.TextMuted, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { update { it.copy(bandLevels = emptyList(), preset = AudioConfig.CUSTOM) } }, enabled = enabled) { Text("Reset") }
    }

    if (caps.bassBoost) {
        LabeledSlider("Bass boost", "${config.bassBoost / 10}%", config.bassBoost.toFloat(), 0f..1000f, enabled) { v ->
            update { it.copy(bassBoost = v.roundToInt()) }
        }
    }
    if (caps.virtualizer) {
        LabeledSlider("Virtualizer", "${config.virtualizer / 10}%", config.virtualizer.toFloat(), 0f..1000f, enabled) { v ->
            update { it.copy(virtualizer = v.roundToInt()) }
        }
    }
    if (!enabled) Text("Turn the equalizer on (top right) to change these.", fontSize = 12.sp, color = Palette.TextMuted)
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(), fontSize = 11.sp, letterSpacing = 1.2.sp, color = Palette.TextMuted, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(label, modifier = Modifier.weight(1f), color = if (enabled) Palette.Text else Palette.TextMuted)
            Text(valueText, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Palette.TextMuted)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, enabled = enabled)
    }
}

/** A Material slider turned on its side: dragging up raises the band. */
@Composable
private fun VerticalSlider(value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit) {
    Box(Modifier.width(44.dp).height(200.dp), contentAlignment = Alignment.Center) {
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(inactiveTrackColor = Palette.Surface3),
            modifier = Modifier
                .graphicsLayer {
                    rotationZ = 270f
                    transformOrigin = TransformOrigin(0f, 0f)
                }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(
                        Constraints(
                            minWidth = constraints.minHeight,
                            maxWidth = constraints.maxHeight,
                            minHeight = constraints.minWidth,
                            maxHeight = constraints.maxWidth,
                        )
                    )
                    layout(placeable.height, placeable.width) { placeable.place(-placeable.width, 0) }
                }
                .width(200.dp)
                .height(44.dp),
        )
    }
}
