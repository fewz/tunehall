package app.musicplayer.ui.lyrics

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.lyrics.LyricsDraft
import app.musicplayer.core.model.Song
import app.musicplayer.core.tags.BatchEdit
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class EditorMode { Text, Sync }

/**
 * Edit lyrics as text, or sync them line by line while the song plays ("tap to sync").
 * Saves to `Song.lrc` next to the song.
 */
@Composable
fun LyricsEditorScreen(container: AppContainer, onClose: () -> Unit) {
    val player by container.player.state.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    // Pin the song: if playback moves on, edits still belong to the song that was opened.
    val song = remember { player.currentKey?.let(library::find) }
    if (song == null) {
        Box(Modifier.fillMaxSize().background(Palette.PlayerBackground), contentAlignment = Alignment.Center) {
            Text("Nothing is playing.", color = Palette.TextMuted)
        }
        LaunchedEffect(Unit) { onClose() }
        return
    }
    LyricsEditor(container, song, onClose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsEditor(container: AppContainer, song: Song, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val initial = remember {
        val stored = container.lyrics.currentText(song.key)
        if (stored.isNullOrBlank()) {
            LyricsDraft(meta = buildMap {
                put("ti", song.title)
                if (song.artist.isNotBlank()) put("ar", song.artist)
                if (song.album.isNotBlank()) put("al", song.album)
            })
        } else LyricsDraft.parse(stored)
    }
    val savedText = remember { initial.toLrc() }

    var mode by remember { mutableStateOf(if (initial.lines.isEmpty()) EditorMode.Text else EditorMode.Sync) }
    var draft by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf(bodyText(initial)) }
    val history = remember { mutableStateListOf<Pair<LyricsDraft, Int>>() }
    var target by remember { mutableIntStateOf(initial.nextUnsynced().coerceAtLeast(0)) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmPartial by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var embed by remember { mutableStateOf(false) }

    /** The draft as it is right now, whichever mode is showing. */
    fun current(): LyricsDraft = if (mode == EditorMode.Text) fromBody(text, draft) else draft
    val dirty = current().toLrc() != savedText

    fun change(newDraft: LyricsDraft) {
        history.add(draft to target)
        if (history.size > 100) history.removeAt(0)
        draft = newDraft
    }

    fun switchTo(newMode: EditorMode) {
        if (newMode == mode) return
        if (newMode == EditorMode.Sync) {
            val parsed = fromBody(text, draft)
            if (parsed != draft) change(parsed)
            target = draft.nextUnsynced().coerceAtLeast(0)
        } else {
            text = bodyText(draft)
        }
        mode = newMode
    }

    fun save() {
        val final = current()
        saving = true
        scope.launch {
            val text = final.toLrc()
            val result = container.lyrics.saveText(song, text)
            saving = false
            result.onSuccess {
                // Embedding rewrites the whole song, so it goes to the background tag queue.
                if (embed) container.tagEdits.enqueue(listOf(song), BatchEdit(), lyrics = text)
                Toast.makeText(context, "Saved as ${FsPaths.name(it)}", Toast.LENGTH_SHORT).show()
                onClose()
            }.onFailure {
                Toast.makeText(context, "Couldn't save: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    BackHandler(enabled = dirty) { confirmDiscard = true }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.PlayerBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Top bar: discard · title · save
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (dirty) confirmDiscard = true else onClose() }) {
                Icon(Icons.Rounded.Close, contentDescription = "Discard and close")
            }
            Column(Modifier.weight(1f)) {
                Text("Edit lyrics", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = { if (current().isPartlySynced) confirmPartial = true else save() },
                enabled = !saving && !current().isBlank,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(if (saving) "Saving…" else "Save") }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            SegmentedButton(mode == EditorMode.Text, { switchTo(EditorMode.Text) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Text") }
            SegmentedButton(mode == EditorMode.Sync, { switchTo(EditorMode.Sync) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Tap to sync") }
        }
        Text(
            "Saves to ${song.lrcPath}",
            fontSize = 11.sp, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Row(
            Modifier.fillMaxWidth().toggleable(value = embed, onValueChange = { embed = it }).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = embed, onCheckedChange = null)
            Text("Also embed in the music file", fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        }

        when (mode) {
            EditorMode.Text -> TextMode(text, onText = { text = it }, modifier = Modifier.weight(1f))
            EditorMode.Sync -> SyncMode(
                container = container,
                song = song,
                draft = draft,
                target = target,
                canUndo = history.isNotEmpty(),
                onTarget = { target = it },
                onChange = ::change,
                onUndo = {
                    val (previous, previousTarget) = history.removeAt(history.lastIndex)
                    draft = previous
                    target = previousTarget.coerceIn(0, draft.lines.size)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits to these lyrics will be lost.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text("Discard", color = Palette.Error) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
    if (confirmPartial) {
        val d = current()
        AlertDialog(
            onDismissRequest = { confirmPartial = false },
            title = { Text("Save partly synced lyrics?") },
            text = {
                Text("${d.syncedCount} of ${d.lines.size} lines have a time. Lines without one won't show while the song plays, but they're kept in the file so you can finish syncing later.")
            },
            confirmButton = { TextButton(onClick = { confirmPartial = false; save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { confirmPartial = false }) { Text("Keep editing") } },
        )
    }
}

/** Text mode shows the lines with their timestamps but without the header tags. */
private fun bodyText(draft: LyricsDraft): String =
    draft.copy(meta = emptyMap(), offsetMs = 0).toLrc().trimEnd('\n')

/** Reads the text box back, keeping the header tags and offset from [base] unless the text sets them. */
private fun fromBody(text: String, base: LyricsDraft): LyricsDraft {
    val parsed = LyricsDraft.parse(text)
    return parsed.copy(
        meta = base.meta + parsed.meta,
        offsetMs = if (text.contains("[offset:", ignoreCase = true)) parsed.offsetMs else base.offsetMs,
    )
}

@Composable
private fun TextMode(text: String, onText: (String) -> Unit, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = { Text("Paste or type lyrics, one line per line") },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp, color = Palette.Text),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Palette.Outline),
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Text(
            "Plain lines without timestamps are saved as unsynced lyrics. Switch to \"Tap to sync\" to add times.",
            fontSize = 12.sp, color = Palette.TextMuted,
            modifier = Modifier.padding(vertical = 10.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SyncMode(
    container: AppContainer,
    song: Song,
    draft: LyricsDraft,
    target: Int,
    canUndo: Boolean,
    onTarget: (Int) -> Unit,
    onChange: (LyricsDraft) -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier,
) {
    val player by container.player.state.collectAsStateWithLifecycle()
    val isThisSong = player.currentKey == song.key

    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            now = SystemClock.elapsedRealtime()
            delay(50)
        }
        now = SystemClock.elapsedRealtime()
    }
    val position = if (isThisSong) player.positionAt(now) else 0L
    // The line that would be highlighted right now, using the times set so far.
    val playingIndex = if (!isThisSong) -1 else draft.lines.indices.lastOrNull { i ->
        draft.lines[i].timeMs?.let { it <= position + draft.offsetMs } == true
    } ?: -1

    val listState = rememberLazyListState()
    LaunchedEffect(target) {
        if (draft.lines.isNotEmpty()) listState.animateScrollToItem((target - 2).coerceIn(0, draft.lines.lastIndex))
    }

    Column(modifier) {
        if (draft.lines.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No lyrics yet. Add the text in the Text tab first.", color = Palette.TextMuted)
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(draft.lines) { i, line ->
                    val isTarget = i == target
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (isTarget) Palette.Surface2 else Palette.PlayerBackground)
                            .combinedClickable(
                                onClick = { onTarget(i) },
                                onLongClick = { line.timeMs?.let { container.player.seekTo((it - draft.offsetMs).coerceAtLeast(0)) } },
                            )
                            .heightIn(min = 48.dp)
                            .padding(start = 0.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(4.dp).heightIn(min = 48.dp).background(if (isTarget) Palette.Accent else Palette.PlayerBackground))
                        Text(
                            line.timeMs?.let { formatStamp(it) } ?: "--:--.--",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = if (line.timeMs != null) Palette.Accent else Palette.TextMuted,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp),
                        )
                        Text(
                            line.text.ifEmpty { "♪ (instrumental)" },
                            color = when {
                                i == playingIndex -> Palette.Accent
                                line.text.isEmpty() -> Palette.TextMuted
                                else -> Palette.Text
                            },
                            fontWeight = if (isTarget) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (isTarget && line.timeMs != null) {
                            TextButton(onClick = { onChange(draft.clearTime(i)) }) { Text("Clear", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }

        // Transport and offset
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { container.player.seekTo((position - 2_000).coerceAtLeast(0)) }, enabled = isThisSong) {
                Text("−2s")
            }
            FilledIconButton(
                onClick = { if (isThisSong) container.player.togglePlay() else container.player.playSongs(listOf(song)) },
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Palette.Surface3, contentColor = Palette.Text),
            ) {
                Icon(if (player.isPlaying && isThisSong) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (player.isPlaying) "Pause" else "Play")
            }
            TextButton(onClick = { container.player.seekTo(position + 2_000) }, enabled = isThisSong) {
                Text("+2s")
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onChange(draft.withOffset(draft.offsetMs - 100)) }) {
                Text("−", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Offset", fontSize = 11.sp, color = Palette.TextMuted)
                Text("%+.1f s".format(draft.offsetMs / 1000.0), fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            }
            IconButton(onClick = { onChange(draft.withOffset(draft.offsetMs + 100)) }) {
                Text("+", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Undo + the big stamp button
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onUndo, enabled = canUndo) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Undo", modifier = Modifier.padding(start = 4.dp))
            }
            val done = target >= draft.lines.size
            Button(
                onClick = {
                    onChange(draft.stamp(target, position)) // records the current target for undo
                    onTarget(target + 1)
                },
                enabled = isThisSong && !done && draft.lines.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                modifier = Modifier.weight(1f).heightIn(min = 60.dp),
            ) {
                Icon(Icons.Rounded.TouchApp, contentDescription = null)
                Text(
                    when {
                        !isThisSong -> "Play this song to sync"
                        done -> "All lines done — tap Save"
                        else -> "Tap as line ${target + 1} starts"
                    },
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

private fun formatStamp(ms: Long): String {
    val m = ms / 60_000
    val s = (ms / 1000) % 60
    val cs = (ms % 1000) / 10
    return "%02d:%02d.%02d".format(m, s, cs)
}
