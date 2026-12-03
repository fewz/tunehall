package app.musicplayer.ui.tags

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.AlertDialog
import app.musicplayer.tags.TagSaveResult
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicplayer.AppContainer
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.NameMatch
import app.musicplayer.core.model.Song
import app.musicplayer.core.tags.BatchEdit
import app.musicplayer.core.tags.ListChange
import app.musicplayer.tags.CoverChange
import app.musicplayer.ui.common.ArtBox
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** One text field. In batch mode a field whose songs disagree starts empty and is left alone unless typed in. */
@Stable
private class Field(val label: String, val keyboard: KeyboardType = KeyboardType.Text) {
    var initial by mutableStateOf("")
    var value by mutableStateOf("")
    var mixed by mutableStateOf(false)
    var touched by mutableStateOf(false)

    fun reset(initial: String, mixed: Boolean) {
        this.initial = initial
        this.mixed = mixed
        if (!touched) value = initial
    }

    /** null = keep each song's own value. */
    fun change(): String? = when {
        !touched -> null
        mixed -> value.trim()
        value.trim() == initial.trim() -> null
        else -> value.trim()
    }
}

/** Genres or custom tags: values present on the songs, minus removed, plus added. */
@Stable
private class ChipSet {
    val present = mutableStateListOf<Pair<String, Int>>() // value to number of songs that have it
    val added = mutableStateListOf<String>()
    val removed = mutableStateListOf<String>()

    fun load(songs: List<Song>, values: (Song) -> List<String>) {
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        songs.forEach { s -> values(s).forEach { v -> counts[v.lowercase()] = v to ((counts[v.lowercase()]?.second ?: 0) + 1) } }
        present.clear(); present.addAll(counts.values)
    }

    fun shown(): List<Pair<String, Int?>> =
        present.filterNot { (v, _) -> removed.any { it.equals(v, true) } }.map { it.first to it.second } +
            added.map { it to null }

    fun add(value: String) {
        val v = value.trim()
        if (v.isEmpty()) return
        if (removed.removeAll { it.equals(v, true) } && present.any { (p, _) -> p.equals(v, true) }) return
        if (present.none { (p, _) -> p.equals(v, true) } && added.none { it.equals(v, true) }) added.add(v)
    }

    fun remove(value: String) {
        if (!added.removeAll { it.equals(value, true) }) removed.add(value)
    }

    fun change() = ListChange(add = added.toList(), remove = removed.toSet())
}

@Composable
fun TagEditorScreen(container: AppContainer, onClose: () -> Unit) {
    val library by container.library.library.collectAsStateWithLifecycle()
    val songs = remember { container.tagEdits.selectedSongs(library) }
    if (songs.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    TagEditor(container, songs, onClose)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(container: AppContainer, songs: List<Song>, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library by container.library.library.collectAsStateWithLifecycle()
    val sources by container.sources.collectAsStateWithLifecycle()
    val single = songs.size == 1

    val title = remember { Field("Title") }
    val artist = remember { Field("Artist") }
    val album = remember { Field("Album") }
    val albumArtist = remember { Field("Album artist") }
    val year = remember { Field("Year", KeyboardType.Number) }
    val track = remember { Field("Track") }
    val disc = remember { Field("Disc") }
    val composer = remember { Field("Composer") }
    val genres = remember { ChipSet() }
    val tags = remember { ChipSet() }

    var loading by remember { mutableStateOf(single) }
    var currentCover by remember { mutableStateOf<Bitmap?>(null) }
    var cover by remember { mutableStateOf<CoverChange?>(null) }
    var newCoverPreview by remember { mutableStateOf<Bitmap?>(null) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var albumFilled by remember { mutableStateOf(false) }

    // Existing names to pick from, so one artist or album isn't spelled two ways.
    val artistOptions = remember(library) {
        library.artists.filter { it.name != Library.UNKNOWN_ARTIST }
            .map { PickerOption(it.name, "${plural(it.albumCount, "album")} · ${plural(it.songCount, "song")}") }
    }
    val albumOptions = remember(library) {
        library.albums.filter { it.name != Library.UNKNOWN_ALBUM }.map { a ->
            val detail = listOfNotNull(a.artist, a.year?.toString(), plural(a.songs.size, "song")).joinToString(" · ")
            PickerOption(a.name, detail, a)
        }
    }
    val albumArtistOptions = remember(library) {
        library.albumArtists.map { PickerOption(it.name, plural(it.albumCount, "album")) }
    }

    fun common(values: List<String>): Pair<String, Boolean> {
        val distinct = values.map { it.trim() }.distinct()
        return if (distinct.size == 1) distinct[0] to false else "" to true
    }

    // Start from the index; for one song, then refresh from the file itself (composer and cover aren't indexed).
    LaunchedEffect(Unit) {
        common(songs.map { it.title }).let { (v, m) -> title.reset(v, m) }
        common(songs.map { it.artist }).let { (v, m) -> artist.reset(v, m) }
        common(songs.map { it.album }).let { (v, m) -> album.reset(v, m) }
        common(songs.map { it.albumArtist }).let { (v, m) -> albumArtist.reset(v, m) }
        common(songs.map { it.year?.toString().orEmpty() }).let { (v, m) -> year.reset(v, m) }
        common(songs.map { it.track?.toString().orEmpty() }).let { (v, m) -> track.reset(v, m) }
        common(songs.map { it.disc?.toString().orEmpty() }).let { (v, m) -> disc.reset(v, m) }
        composer.reset("", !single)
        genres.load(songs) { it.genres }
        tags.load(songs) { it.tags }
        if (single) {
            runCatching { container.tagEdits.readFromFile(songs[0]) }
                .onSuccess { (t, coverBytes) ->
                    t.title?.let { title.reset(it, false) }
                    artist.reset(t.artist.orEmpty(), false)
                    album.reset(t.album.orEmpty(), false)
                    albumArtist.reset(t.albumArtist.orEmpty(), false)
                    year.reset(t.year?.toString().orEmpty(), false)
                    track.reset(t.track?.toString().orEmpty(), false)
                    disc.reset(t.disc?.toString().orEmpty(), false)
                    composer.reset(t.composer.orEmpty(), false)
                    currentCover = coverBytes?.let { withContext(Dispatchers.Default) { decodeThumb(it) } }
                }
                .onFailure { errors = listOf("Couldn't read the file: ${it.message}") }
            loading = false
        }
    }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val prepared = withContext(Dispatchers.IO) { runCatching { prepareCover(context, uri) }.getOrNull() }
            if (prepared == null) {
                Toast.makeText(context, "Couldn't read that image", Toast.LENGTH_SHORT).show()
            } else {
                cover = prepared.first
                newCoverPreview = prepared.second
            }
        }
    }

    val fields = listOf(title, artist, album, albumArtist, year, track, disc, composer)
    fun buildEdit() = BatchEdit(
        title = title.change()?.takeIf { it.isNotEmpty() || !single }, // a song always keeps a title
        artist = artist.change(),
        album = album.change(),
        albumArtist = albumArtist.change(),
        year = year.change(),
        track = track.change(),
        disc = disc.change(),
        composer = composer.change(),
        genres = genres.change(),
        tags = tags.change(),
    )
    val dirty = fields.any { it.change() != null } || !genres.change().isEmpty || !tags.change().isEmpty || cover != null

    // Saving: Idle → Saving → Done (success closes the editor; failures stay to retry).
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TagSaveResult?>(null) }
    var backgrounded by remember { mutableStateOf(false) }
    val writeState by container.tagEdits.state.collectAsStateWithLifecycle()

    fun save() {
        val edit = buildEdit()
        errors = edit.validate()
        if (errors.isNotEmpty()) return
        if (edit.isEmpty && cover == null) { onClose(); return }
        saving = true
        result = null
        backgrounded = false
        container.tagEdits.enqueue(songs, edit, cover, notify = { backgrounded }) { r ->
            saving = false
            if (backgrounded) return@enqueue
            if (r.failures.isEmpty()) {
                // Success: a toast is enough, no dialog in the way.
                val text = if (r.saved == 1) "Tags saved" else "Saved tags of ${r.saved} songs"
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                onClose()
            } else {
                result = r
            }
        }
    }

    BackHandler(enabled = dirty && !saving) { confirmDiscard = true }
    BackHandler(enabled = saving) { /* wait for the save, or use "Continue in background" */ }

    Column(Modifier.fillMaxSize().background(Palette.Background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (dirty) confirmDiscard = true else onClose() }) { Icon(Icons.Rounded.Close, contentDescription = "Discard and close") }
            Text(
                if (single) "Edit tags" else "Edit ${songs.size} songs",
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            Button(
                onClick = ::save,
                enabled = !loading && !saving,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text("Save") }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header: cover + file info
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val shown = newCoverPreview ?: currentCover.takeIf { cover != CoverChange.Remove }
                if (shown != null) {
                    Image(shown.asImageBitmap(), contentDescription = "Cover", contentScale = ContentScale.Crop,
                        modifier = Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)))
                } else {
                    val seed = songs[0].album.ifBlank { songs[0].title }
                    ArtBox(seed, seed, 76.dp, shape = RoundedCornerShape(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    val sourceName = sources.firstOrNull { it.id == songs[0].sourceId }?.name.orEmpty()
                    Text(
                        if (single) "${songs[0].fileName} · ${formatSize(songs[0].size)} · $sourceName"
                        else "${songs.size} songs · ${formatSize(songs.sumOf { it.size })}",
                        fontSize = 12.sp, color = Palette.TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text("Change cover", fontSize = 13.sp)
                        }
                        if (cover != null) {
                            TextButton(onClick = { cover = null; newCoverPreview = null }) { Text("Undo", fontSize = 13.sp) }
                        } else if (currentCover != null || !single) {
                            TextButton(onClick = { cover = CoverChange.Remove; newCoverPreview = null }) { Text("Remove", fontSize = 13.sp, color = Palette.Error) }
                        }
                    }
                    if (cover == CoverChange.Remove) Text("Cover will be removed", fontSize = 12.sp, color = Palette.Error)
                }
            }

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Palette.Accent)
                    Text("Reading tags from the file…", fontSize = 12.sp, color = Palette.TextMuted)
                }
            }
            errors.forEach { Text(it, color = Palette.Error, fontSize = 13.sp) }
            if (!single) {
                Text(
                    "Empty fields marked \"Different values\" are left as they are on each song. Saving copies each song to the phone and back, so large batches over Wi-Fi take a while.",
                    fontSize = 12.sp, color = Palette.TextMuted,
                )
            }

            TextField(title)
            PickerField(artist, "artist", artistOptions)
            PickerField(
                album, "album", albumOptions, round = false,
                note = if (albumFilled) "Album artist and year filled in from this album" else null,
                onEdit = { albumFilled = false },
            ) { picked ->
                picked.album?.let { a ->
                    if (a.artist != Library.UNKNOWN_ARTIST) { albumArtist.value = a.artist; albumArtist.touched = true }
                    a.year?.let { year.value = it.toString(); year.touched = true }
                    albumFilled = true
                }
            }
            PickerField(albumArtist, "album artist", albumArtistOptions)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(year, Modifier.weight(1f))
                TextField(track, Modifier.weight(1f))
                TextField(disc, Modifier.weight(1f))
            }
            TextField(composer)

            ChipEditor("Genres", genres, songs.size, prefix = "", suggestions = library.genres.map { it.name })
            ChipEditor("Custom tags", tags, songs.size, prefix = "# ", suggestions = library.tags.map { it.name })
            Box(Modifier.padding(bottom = 24.dp))
        }
    }

    if (saving && !backgrounded) {
        SavingDialog(
            count = songs.size,
            done = (writeState.done - (writeState.total - songs.size)).coerceIn(0, songs.size),
            current = writeState.current,
            onBackground = { backgrounded = true; onClose() },
        )
    }
    result?.let { r ->
        AlertDialog(
            onDismissRequest = { result = null },
            icon = { Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Palette.Error) },
            title = { Text(if (r.saved == 0) "Couldn't save tags" else "Saved ${r.saved} of ${r.saved + r.failures.size} songs") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    r.failures.take(10).forEach { (file, reason) ->
                        Column {
                            Text(file, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(reason, fontSize = 13.sp, color = Palette.TextMuted)
                        }
                    }
                    if (r.failures.size > 10) Text("…and ${r.failures.size - 10} more", fontSize = 13.sp, color = Palette.TextMuted)
                }
            },
            confirmButton = { TextButton(onClick = { result = null }) { Text("OK") } },
            dismissButton = if (r.saved > 0) ({ TextButton(onClick = { result = null; onClose() }) { Text("Close editor") } }) else null,
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onClose() }) { Text("Discard", color = Palette.Error) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }
}

@Composable
private fun TextField(field: Field, modifier: Modifier = Modifier.fillMaxWidth()) {
    OutlinedTextField(
        value = field.value,
        onValueChange = { field.value = it; field.touched = true },
        label = { Text(field.label) },
        placeholder = { if (field.mixed && !field.touched) Text("Different values") },
        trailingIcon = {
            if (field.touched && field.mixed) {
                IconButton(onClick = { field.touched = false; field.value = field.initial }) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Keep each song's ${field.label.lowercase()}")
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = field.keyboard, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

/** A [Field] shown as a [NamePicker]: pick an existing name or type a new one. */
@Composable
private fun PickerField(
    field: Field,
    noun: String,
    options: List<PickerOption>,
    round: Boolean = true,
    note: String? = null,
    onEdit: () -> Unit = {},
    onPicked: (PickerOption) -> Unit = {},
) {
    val typed = field.value.trim()
    val isNew = field.touched && typed.isNotEmpty() && !NameMatch.isExact(typed, options.map { it.name })
    NamePicker(
        label = field.label,
        noun = noun,
        value = field.value,
        onValueChange = { field.value = it; field.touched = true; onEdit() },
        options = options,
        searching = field.touched,
        onPick = { o -> field.value = o.name; field.touched = true; onPicked(o) },
        placeholder = if (field.mixed && !field.touched) "Different values" else null,
        helper = note ?: if (isNew) "New $noun \"$typed\" will be created" else null,
        round = round,
        extraTrailing = if (field.touched && field.mixed) {
            {
                IconButton(onClick = { field.touched = false; field.value = field.initial; onEdit() }) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Keep each song's ${field.label.lowercase()}")
                }
            }
        } else null,
    )
}

private fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipEditor(label: String, set: ChipSet, songCount: Int, prefix: String, suggestions: List<String>) {
    var input by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        Text(label.uppercase(), fontSize = 11.sp, letterSpacing = 1.2.sp, color = Palette.TextMuted, fontWeight = FontWeight.SemiBold)
        val shown = set.shown()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { (value, count) ->
                val partial = count != null && count < songCount
                InputChip(
                    selected = !partial,
                    onClick = { set.remove(value) },
                    label = { Text(prefix + value + if (partial) "  ($count/$songCount)" else "") },
                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Remove $value", modifier = Modifier.size(16.dp)) },
                    colors = InputChipDefaults.inputChipColors(selectedContainerColor = Palette.Surface3),
                )
            }
            if (shown.isEmpty()) Text("None", fontSize = 13.sp, color = Palette.TextMuted)
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = { Text("Add ${label.lowercase().removeSuffix("s")}") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { set.add(input); input = "" }),
            trailingIcon = {
                if (input.isNotBlank()) TextButton(onClick = { set.add(input); input = "" }) { Text("Add") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        val have = shown.map { it.first.lowercase() }.toSet()
        val matches = suggestions
            .filter { it.lowercase() !in have && (input.isBlank() || it.contains(input.trim(), ignoreCase = true)) }
            .take(12)
        if (matches.isNotEmpty()) {
            Text("Suggestions", fontSize = 12.sp, color = Palette.TextMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                matches.forEach { s ->
                    AssistChip(
                        onClick = { set.add(s); input = "" },
                        label = { Text("+ $prefix$s") },
                        colors = AssistChipDefaults.assistChipColors(labelColor = Palette.TextMuted),
                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = Palette.Outline),
                    )
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${max(1, bytes / 1024)} KB"
}

private fun decodeThumb(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Reads a picked image; big ones are scaled to 1000 px and saved as JPEG so songs don't grow by megabytes. */
private fun prepareCover(context: android.content.Context, uri: Uri): Pair<CoverChange, Bitmap>? {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val mime = context.contentResolver.getType(uri)
    val small = bytes.size <= 1_000_000 && max(bitmap.width, bitmap.height) <= 1200 && (mime == "image/jpeg" || mime == "image/png")
    if (small) return CoverChange.Replace(bytes, mime!!) to bitmap
    val scale = 1000f / max(bitmap.width, bitmap.height)
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
    return CoverChange.Replace(out.toByteArray(), "image/jpeg") to scaled
}

@Composable
private fun SavingDialog(count: Int, done: Int, current: String?, onBackground: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(if (count == 1) "Saving tags…" else "Saving tags ($done of $count)…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (count == 1) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = Palette.Accent)
                        Text("Writing to the file on the server", fontSize = 13.sp, color = Palette.TextMuted)
                    }
                } else {
                    LinearProgressIndicator(
                        progress = { if (count > 0) done.toFloat() / count else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Palette.Accent,
                        trackColor = Palette.Surface3,
                    )
                    current?.let { Text(it, fontSize = 13.sp, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        },
        confirmButton = {
            if (count > 1) TextButton(onClick = onBackground) { Text("Continue in background") }
        },
    )
}

