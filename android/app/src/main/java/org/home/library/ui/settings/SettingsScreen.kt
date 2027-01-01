package org.home.library.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.home.library.BuildConfig
import org.home.library.ui.common.LocationPicker
import org.home.library.ui.exchange.ExchangeSection
import org.home.library.ui.exchange.ExchangeViewModel
import org.home.library.ui.sync.SyncSection
import org.home.library.ui.sync.SyncViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, sync: SyncViewModel, exchange: ExchangeViewModel, onPair: () -> Unit, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        val current = settings ?: return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Default location", style = MaterialTheme.typography.titleMedium)
            Text("New books start here. Saving a book also makes its location the default for the next one, " +
                    "so you can shelve a room at a time.", style = MaterialTheme.typography.bodyMedium)
            LocationPicker(
                location = current.defaultLocation,
                detail = current.defaultLocationDetail.orEmpty(),
                onChange = viewModel::setDefaultLocation,
                subLocation = current.defaultSubLocation,
            )
            HorizontalDivider()
            Text("Google Books", style = MaterialTheme.typography.titleMedium)
            Text(
                "Optional. Open Library is always used; with a Google Books API key the app also asks Google Books " +
                    "when Open Library is missing a book or details.",
                style = MaterialTheme.typography.bodyMedium,
            )
            var key by remember(current.googleBooksApiKey) { mutableStateOf(current.googleBooksApiKey.orEmpty()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { viewModel.setGoogleBooksKey(key) }, enabled = key != current.googleBooksApiKey.orEmpty()) { Text("Save") }
            }
            HorizontalDivider()
            SyncSection(sync, onPair)
            HorizontalDivider()
            ExchangeSection(exchange)
            HorizontalDivider()
            Text("About", style = MaterialTheme.typography.titleMedium)
            Text(
                "Home Library ${BuildConfig.VERSION_NAME}. MIT License, copyright 2026 The Home Library authors. " +
                    "Book data from Open Library (openlibrary.org).",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
