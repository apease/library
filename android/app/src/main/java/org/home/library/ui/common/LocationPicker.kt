package org.home.library.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import org.home.library.data.Location
import org.home.library.ui.edit.detailPrompt

val Location.label: String
    get() = when (this) {
        Location.HOME -> "Home"
        Location.WORK -> "Work"
        Location.RANCH -> "Ranch"
        Location.LOANED -> "Loaned"
        Location.OTHER -> "Other"
    }

/** "Loaned: Alice", "Other: Storage unit", "Home: Bedroom" or just "Home". */
fun locationText(location: Location, detail: String?, subLocation: String? = null): String = when {
    location.requiresDetail && !detail.isNullOrBlank() -> "${location.label}: $detail"
    subLocation != null && subLocation in location.subLocations -> "${location.label}: ${Location.SUB_LOCATION_LABELS[subLocation]}"
    else -> location.label
}

/**
 * Chooses one of the five locations and, for locations that have rooms, a
 * room (tap the chosen room again to clear it). Choosing Loaned or Other asks
 * for the extra text in a dialog and only takes effect once some is entered.
 * [onChange] receives the location, its detail and its room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocationPicker(
    location: Location,
    detail: String,
    onChange: (Location, String, String?) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    subLocation: String? = null,
) {
    fun roomFor(target: Location) = subLocation?.takeIf { target == location && it in target.subLocations }
    var asking by remember { mutableStateOf<Location?>(null) }
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in Location.entries) {
                FilterChip(
                    selected = option == location,
                    onClick = { if (option.requiresDetail) asking = option else onChange(option, "", roomFor(option)) },
                    label = { Text(option.label) },
                    modifier = Modifier.testTag("location-${option.code}"),
                )
            }
        }
        if (location.subLocations.isNotEmpty()) {
            Text("Room", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (room in location.subLocations) {
                    FilterChip(
                        selected = room == subLocation,
                        onClick = { onChange(location, detail, room.takeUnless { it == subLocation }) },
                        label = { Text(Location.SUB_LOCATION_LABELS.getValue(room)) },
                        modifier = Modifier.testTag("room-$room"),
                    )
                }
            }
        }
        if (location.requiresDetail) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = detail.ifBlank { "(not given)" },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).testTag("location-detail"),
                )
                TextButton(onClick = { asking = location }) { Text("Change") }
            }
        }
        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    asking?.let { target ->
        DetailDialog(
            location = target,
            initial = if (target == location) detail else "",
            onConfirm = { text ->
                asking = null
                onChange(target, text, roomFor(target))
            },
            onDismiss = { asking = null },
        )
    }
}

@Composable
private fun DetailDialog(location: Location, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(detailPrompt(location)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(if (location == Location.LOANED) "Name, and date if you like" else "e.g. Storage unit") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().testTag("location-detail-input"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank(), modifier = Modifier.testTag("location-detail-ok")) {
                Text("OK")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
