package org.home.library.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

/** The "Sync with computer" part of Settings. */
@Composable
fun SyncSection(viewModel: SyncViewModel, onPair: () -> Unit) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val s = ui.state
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sync with computer", style = MaterialTheme.typography.titleMedium)
        if (!s.paired) {
            Text(
                "Keep this phone and the Home Library desktop app in step. On the computer open Preferences, " +
                    "Phones, Pair a Phone, then scan the code it shows.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onPair, modifier = Modifier.testTag("pair")) { Text("Pair with computer") }
        } else {
            Text("Paired with ${s.serverName ?: s.baseUrl}", style = MaterialTheme.typography.bodyMedium)
            Text(syncStatus(s.lastSyncAt, s.lastSent, s.lastReceived, ui.pending), style = MaterialTheme.typography.bodySmall)
            s.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::syncNow, enabled = !ui.busy, modifier = Modifier.testTag("sync-now")) {
                    Text(if (ui.busy) "Syncing..." else "Sync now")
                }
                OutlinedButton(onClick = viewModel::unpair) { Text("Unpair") }
            }
        }
    }
    if (ui.confirmReset != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissReset,
            title = { Text("The computer's library changed") },
            text = {
                Text(
                    "The library on the computer was replaced or reset. Sync again from the start? " +
                        "Nothing is lost: books on both sides are merged.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmReset) { Text("Sync from start") } },
            dismissButton = { TextButton(onClick = viewModel::dismissReset) { Text("Not now") } },
        )
    }
}

/** "Last synced <when>: sent 1 change. 2 changes waiting to send", or "...: nothing new to send or receive". */
fun syncStatus(lastSyncAt: Long?, sent: Int?, received: Int?, pending: Int): String {
    fun changes(n: Int) = "$n change${if (n == 1) "" else "s"}"
    val last = if (lastSyncAt == null) {
        "Not synced yet"
    } else {
        val result = when {
            sent == null || received == null -> null
            sent == 0 && received == 0 -> "nothing new to send or receive"
            else -> listOfNotNull(
                sent.takeIf { it > 0 }?.let { "sent ${changes(it)}" },
                received.takeIf { it > 0 }?.let { "received ${changes(it)}" },
            ).joinToString(", ")
        }
        "Last synced " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastSyncAt)) +
            (result?.let { ": $it" } ?: "")
    }
    return if (pending > 0) "$last. ${changes(pending)} waiting to send" else last
}
