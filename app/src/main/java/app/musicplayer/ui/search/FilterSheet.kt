package app.musicplayer.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicplayer.core.library.NameMatch
import app.musicplayer.core.model.Facet
import app.musicplayer.ui.theme.Palette

/**
 * Picks genres or tags from a list that can be long: a search box, the selected ones pinned on top,
 * then everything else with the most-used first. Changes apply right away; the footer only closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    title: String,
    noun: String,
    items: List<Facet>,
    selected: List<String>,
    resultCount: Int,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    prefix: String = "",
    headerExtra: (@Composable () -> Unit)? = null,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val byCount = remember(items) { items.sortedWith(compareByDescending<Facet> { it.songCount }.thenBy { it.name.lowercase() }) }
    fun isSelected(name: String) = selected.any { it.equals(name, ignoreCase = true) }
    val matches = NameMatch.rank(query, byCount, limit = Int.MAX_VALUE) { it.name }
    val pinned = matches.filter { isSelected(it.name) }
    val others = matches.filterNot { isSelected(it.name) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Palette.Surface2) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 8.dp).heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 22.sp, modifier = Modifier.weight(1f))
                headerExtra?.invoke()
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search ${items.size} $noun") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Clear search") }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Palette.Surface3,
                    unfocusedContainerColor = Palette.Surface3,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )

            LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                if (query.isBlank() && pinned.isNotEmpty()) {
                    label("SELECTED")
                    rows(pinned, checked = true, prefix, onToggle)
                    label("ALL ${noun.uppercase()} · MOST SONGS FIRST")
                    rows(others, checked = false, prefix, onToggle)
                } else {
                    // While searching, keep matches in one list so a checked one doesn't jump around.
                    items(matches, key = { it.name.lowercase() }) { f ->
                        FacetRow(f, isSelected(f.name), prefix) { onToggle(f.name) }
                    }
                }
                if (matches.isEmpty()) {
                    item {
                        Text(
                            "No $noun match \"${query.trim()}\"",
                            color = Palette.TextMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = Palette.Divider)
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onClear, enabled = selected.isNotEmpty()) { Text("Clear") }
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Show $resultCount song${if (resultCount == 1) "" else "s"}") }
            }
        }
    }
}

private fun LazyListScope.label(text: String) {
    item(key = "label:$text") {
        Text(
            text,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            color = Palette.TextMuted,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
        )
    }
}

private fun LazyListScope.rows(list: List<Facet>, checked: Boolean, prefix: String, onToggle: (String) -> Unit) {
    items(list, key = { (if (checked) "on:" else "off:") + it.name.lowercase() }) { f ->
        FacetRow(f, checked, prefix) { onToggle(f.name) }
    }
}

@Composable
private fun FacetRow(facet: Facet, checked: Boolean, prefix: String, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(checkedColor = Palette.Accent, checkmarkColor = Palette.OnAccent),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(prefix + facet.name, modifier = Modifier.weight(1f))
        Text("${facet.songCount} song${if (facet.songCount == 1) "" else "s"}", fontSize = 12.sp, color = Palette.TextMuted)
    }
}
