package org.home.library.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.home.library.ui.common.CoverThumb
import org.home.library.ui.common.LocationPicker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditBookScreen(viewModel: EditBookViewModel, onDone: () -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(state.done) { if (state.done) onDone() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isNew) "Add book" else "Edit book") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (!state.isNew) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val form = state.form
        val errors = if (state.showErrors) form.errors() else emptyMap()
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CoverThumb(form.coverUrl, form.title.ifBlank { "?" }, width = 72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Title", form.title, errors["title"], "title") { v -> viewModel.update { it.copy(title = v) } }
                    Field("Subtitle", form.subtitle, null, "subtitle") { v -> viewModel.update { it.copy(subtitle = v) } }
                }
            }
            Field("Authors (separate with ;)", form.authors, null, "authors", KeyboardCapitalization.Words) { v -> viewModel.update { it.copy(authors = v) } }
            Field("Publisher", form.publisher, null, "publisher", KeyboardCapitalization.Words) { v -> viewModel.update { it.copy(publisher = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Year", form.year, errors["year"], "year", keyboard = KeyboardType.Number, modifier = Modifier.weight(1f)) { v -> viewModel.update { it.copy(year = v) } }
                Field("Pages", form.pages, errors["pages"], "pages", keyboard = KeyboardType.Number, modifier = Modifier.weight(1f)) { v -> viewModel.update { it.copy(pages = v) } }
            }
            Field("ISBN", form.isbn, errors["isbn"], "isbn", keyboard = KeyboardType.Ascii) { v -> viewModel.update { it.copy(isbn = v) } }
            if (form.upc.isNotEmpty()) {
                Field("UPC", form.upc, errors["upc"], "upc", keyboard = KeyboardType.Number) { v -> viewModel.update { it.copy(upc = v) } }
            }
            Text("Location", style = MaterialTheme.typography.titleSmall)
            LocationPicker(
                location = form.location,
                detail = form.locationDetail,
                onChange = { loc, detail, room -> viewModel.update { it.copy(location = loc, locationDetail = detail, subLocation = room) } },
                error = errors["location"],
                subLocation = form.subLocation,
            )
            Field("Notes", form.notes, null, "notes", singleLine = false) { v -> viewModel.update { it.copy(notes = v) } }
            state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = { viewModel.save() }, modifier = Modifier.fillMaxWidth().testTag("save")) { Text("Save") }
        }
    }

    if (state.duplicates.isNotEmpty()) {
        val first = state.duplicates.first()
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicates,
            title = { Text("Already in your library") },
            text = {
                Text(
                    "You already have \"${first.title}\"" +
                        (if (state.duplicates.size > 1) " (${state.duplicates.size} copies)" else "") +
                        ". Add another copy?",
                )
            },
            confirmButton = { TextButton(onClick = { viewModel.save(confirmDuplicate = true) }) { Text("Add copy") } },
            dismissButton = { TextButton(onClick = viewModel::dismissDuplicates) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this book?") },
            text = { Text("It will be removed from this phone and, after the next sync, from your other devices.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    error: String?,
    tag: String,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboard),
        modifier = modifier.testTag("field-$tag"),
    )
}
