package app.inkwell.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.inkwell.data.video.VideoStream
import app.inkwell.ui.theme.InkType

@Composable
private fun SheetChip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) accent else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(text, color = Color.White, style = InkType.callout) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, style = InkType.caption, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Playback speed, quality, resize, loop and sleep timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    state: PlayerUiState, accent: Color,
    streams: List<VideoStream>, selected: Int, failed: Set<Int>, onSelectStream: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
) {
    if (!state.showSettings) return
    ModalBottomSheet(
        onDismissRequest = { state.showSettings = false; state.poke() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF1C1C1E),
        contentColor = Color.White,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Section("Playback speed") {
                listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v ->
                    SheetChip(if (v == 1f) "Normal" else "${v}x".replace(".0x", "x"), state.speed == v, accent) { onSpeed(v) }
                }
            }
            if (streams.size > 1) Section("Quality") {
                streams.forEachIndexed { i, s -> SheetChip(s.label + if (i in failed) " ✕" else "", i == selected, accent) { onSelectStream(i) } }
            }
            Section("Resize") {
                listOf("Fit" to RESIZE_FIT, "Fill" to RESIZE_FILL, "Zoom" to RESIZE_ZOOM).forEach { (n, m) ->
                    SheetChip(n, state.resizeMode == m, accent) { state.resizeMode = m }
                }
            }
            Section("Sleep timer") {
                listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "60 min").forEach { (m, n) ->
                    SheetChip(n, state.sleepMinutes == m, accent) { state.sleepMinutes = m }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Loop video", style = InkType.body, color = Color.White, modifier = Modifier.weight(1f))
                Switch(state.loop, { state.loop = it }, colors = SwitchDefaults.colors(checkedTrackColor = accent))
            }
        }
    }
}
