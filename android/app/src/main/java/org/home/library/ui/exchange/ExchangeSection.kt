package org.home.library.ui.exchange

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The "Backup and transfer" part of Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExchangeSection(viewModel: ExchangeViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let { viewModel.export(it.toString(), "csv") }
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { viewModel.export(it.toString(), "json") }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.import(it.toString()) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Backup and transfer", style = MaterialTheme.typography.titleMedium)
        Text(
            "CSV opens in a spreadsheet; edit it and import it again to apply your changes. JSON is a complete backup.",
            style = MaterialTheme.typography.bodyMedium,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { exportCsv.launch("library-$stamp.csv") }, enabled = !ui.busy) { Text("Export CSV") }
            OutlinedButton(onClick = { exportJson.launch("library-$stamp.json") }, enabled = !ui.busy) { Text("Export JSON") }
            OutlinedButton(onClick = { importFile.launch(arrayOf("text/*", "application/json", "application/octet-stream")) }, enabled = !ui.busy) {
                Text("Import")
            }
        }
    }
    ui.result?.let { result ->
        AlertDialog(
            onDismissRequest = viewModel::resultShown,
            title = { Text("Backup and transfer") },
            text = { Text(result) },
            confirmButton = { TextButton(onClick = viewModel::resultShown) { Text("OK") } },
        )
    }
}
