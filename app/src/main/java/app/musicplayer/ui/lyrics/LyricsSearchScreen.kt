package app.musicplayer.ui.lyrics

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.lyrics.LrcLibTrack
import app.musicplayer.ui.common.formatDuration
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.launch

/** Search LRCLIB by hand and pick a result; the pick is saved as `Song.lrc`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSearchScreen(container: AppContainer, onBack: () -> Unit) {
    val player by container.player.state.collectAsStateWithLifecycle()
    val library by container.library.library.collectAsStateWithLifecycle()
    // Pin the song when the screen opens, so a track change mid-search doesn't save lyrics to the wrong file.
    val song = remember { player.currentKey?.let(library::find) }
    var title by rememberSaveable { mutableStateOf(song?.title.orEmpty()) }
    var artist by rememberSaveable { mutableStateOf(song?.artist.orEmpty()) }
    var results by remember { mutableStateOf<List<LrcLibTrack>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current

    fun runSearch() {
        if (title.isBlank()) return
        focus.clearFocus()
        loading = true
        error = null
        scope.launch {
            try {
                results = container.lyrics.search(title, artist)
            } catch (e: Exception) {
                error = "Search failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { if (results == null) runSearch() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Search lyrics") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (song == null) {
                Text("Nothing is playing.", color = Palette.TextMuted, modifier = Modifier.padding(20.dp))
                return@Column
            }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    artist, { artist = it },
                    label = { Text("Artist") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Picking a result saves it as ${FsPaths.name(song.lrcPath)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = ::runSearch, enabled = title.isNotBlank() && !loading) { Text("Search") }
                }
            }

            Box(Modifier.fillMaxSize().padding(top = 8.dp)) {
                when {
                    loading || saving -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Accent)
                    error != null -> Text(error!!, color = Palette.Error, modifier = Modifier.padding(20.dp))
                    results?.isEmpty() == true -> Text(
                        "No results on LRCLIB. Try a shorter title or leave the artist empty.",
                        color = Palette.TextMuted,
                        modifier = Modifier.padding(20.dp),
                    )
                    results != null -> LazyColumn {
                        items(results!!, key = { it.id }) { track ->
                            ResultRow(track, songDurationMs = song.durationMs) {
                                saving = true
                                scope.launch {
                                    val result = container.lyrics.apply(song, track)
                                    saving = false
                                    result.onSuccess {
                                        Toast.makeText(context, "Saved as ${FsPaths.name(it)}", Toast.LENGTH_SHORT).show()
                                        onBack()
                                    }.onFailure {
                                        error = "Couldn't save: ${it.message}"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(track: LrcLibTrack, songDurationMs: Long, onPick: () -> Unit) {
    val synced = !track.syncedLyrics.isNullOrBlank()
    val preview = remember(track.id) {
        track.toLyrics()?.lines?.map { it.text }?.filter { it.isNotBlank() }?.take(2)?.joinToString(" / ").orEmpty()
    }
    val durationMs = ((track.duration ?: 0.0) * 1000).toLong()
    val durationOff = songDurationMs > 0 && durationMs > 0 && kotlin.math.abs(durationMs - songDurationMs) > 5_000

    Column(
        Modifier.fillMaxWidth().clickable(onClick = onPick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(track.trackName.orEmpty(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                if (synced) "Synced" else "Plain",
                fontSize = 11.sp,
                color = if (synced) Palette.OnAccent else Palette.Text,
                modifier = Modifier
                    .background(if (synced) Palette.Accent else Palette.Surface3, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Text(
            listOfNotNull(track.artistName, track.albumName, durationMs.takeIf { it > 0 }?.let(::formatDuration))
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = if (durationOff) Palette.Error else Palette.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (preview.isNotEmpty()) {
            Text(preview, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
