package app.musicplayer.ui.tags

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicplayer.core.library.NameMatch
import app.musicplayer.core.model.Album
import app.musicplayer.ui.common.ArtBox
import app.musicplayer.ui.common.SongArt
import app.musicplayer.ui.theme.Palette

/** One existing value offered by a [NamePicker]. [album] is set for album options, to show the cover and fill other fields. */
data class PickerOption(val name: String, val detail: String, val album: Album? = null)

/**
 * A text field that suggests existing names (artists, albums, album artists) and offers to create a new one,
 * so the same artist or album isn't typed two slightly different ways.
 *
 * [searching] is false while the field still shows its starting value: then the whole list is offered, not just matches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NamePicker(
    label: String,
    noun: String,
    value: String,
    onValueChange: (String) -> Unit,
    options: List<PickerOption>,
    searching: Boolean,
    onPick: (PickerOption) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    helper: String? = null,
    round: Boolean = true,
    extraTrailing: (@Composable () -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val typed = value.trim()
    val matches = remember(options, typed, searching) {
        NameMatch.rank(if (searching) typed else "", options) { it.name }
    }
    val exact = NameMatch.isExact(typed, options.map { it.name })
    val showCreate = searching && typed.isNotEmpty() && !exact
    val artShape: Shape = if (round) CircleShape else RoundedCornerShape(8.dp)

    Column(modifier) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = value,
                onValueChange = { onValueChange(it); expanded = true },
                label = { Text(label) },
                placeholder = { Text(placeholder ?: "Search or add an $noun") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        extraTrailing?.invoke()
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            )
            if (showCreate || matches.isNotEmpty()) {
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.heightIn(max = 360.dp),
                    containerColor = Palette.Surface3,
                ) {
                    if (showCreate) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Box(
                                    Modifier.size(40.dp).border(1.dp, Palette.Accent, artShape),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Add, contentDescription = null, tint = Palette.Accent) }
                            },
                            text = {
                                Column {
                                    Text(
                                        (if (noun == "album") "Create album" else "Add $noun") + " \"$typed\"",
                                        color = Palette.Accent, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text("New $noun", fontSize = 12.sp, color = Palette.TextMuted)
                                }
                            },
                            onClick = { onValueChange(typed); expanded = false },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                        if (matches.isNotEmpty()) HorizontalDivider(color = Palette.Outline)
                    }
                    if (matches.isNotEmpty()) {
                        Text(
                            (if (searching) "EXISTING " else "ALL ") + noun.uppercase() + "S",
                            fontSize = 11.sp, letterSpacing = 1.2.sp, color = Palette.TextMuted, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                        )
                    }
                    matches.forEach { o ->
                        val current = o.name.equals(typed, ignoreCase = true)
                        DropdownMenuItem(
                            leadingIcon = {
                                if (o.album != null) {
                                    SongArt(o.album.songs.firstOrNull(), o.name, 40.dp, shape = artShape)
                                } else {
                                    ArtBox(o.name, o.name, 40.dp, shape = artShape)
                                }
                            },
                            text = {
                                Column {
                                    Text(o.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(o.detail, fontSize = 12.sp, color = Palette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            trailingIcon = if (current) {
                                { Icon(Icons.Rounded.Check, contentDescription = "Current value", tint = Palette.Accent) }
                            } else null,
                            onClick = { onPick(o); expanded = false },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
            }
        }
        if (helper != null && !expanded) {
            Text(helper, fontSize = 12.sp, color = Palette.TextMuted, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        }
    }
}
