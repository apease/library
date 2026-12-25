package org.home.library.ui.scan

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.CameraController
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import org.home.library.data.BookDraft
import org.home.library.lookup.Symbology
import org.home.library.ui.common.CameraDenied
import org.home.library.ui.common.cameraPreview
import org.home.library.ui.common.WithCameraPermission
import androidx.compose.ui.platform.LocalContext

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(viewModel: ScanViewModel, onFound: (BookDraft) -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(state) { (state as? ScanState.Found)?.let { onFound(it.draft) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scan barcode") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = { typing = true }, modifier = Modifier.testTag("type-isbn")) { Text("Type ISBN") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            WithCameraPermission(
                denied = {
                    CameraDenied("Camera access is needed to scan barcodes. You can still type the ISBN.") {
                        Button(onClick = { typing = true }) { Text("Type ISBN") }
                    }
                },
            ) {
                BarcodeCamera(onBarcode = viewModel::onBarcode, modifier = Modifier.fillMaxSize())
            }
            StatusCard(state, viewModel, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
    if (typing) {
        TypeIsbnDialog(onDismiss = { typing = false }, onSubmit = { text -> viewModel.onTypedIsbn(text).also { if (it) typing = false } })
    }
}

@Composable
private fun StatusCard(state: ScanState, viewModel: ScanViewModel, modifier: Modifier) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                is ScanState.Scanning -> {
                    Text("Point the camera at the barcode on the back cover.")
                    state.hint?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                is ScanState.LookingUp -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Looking up ISBN ${state.isbn13}...")
                }
                is ScanState.UpcOnly -> {
                    Text("That's a store barcode (UPC ${state.upc}), which can't identify the edition.", style = MaterialTheme.typography.titleSmall)
                    Text("Scan the ISBN barcode instead - usually inside the front cover or on the copyright page - or type the ISBN.")
                }
                is ScanState.NotFound -> {
                    Text("No book found for ISBN ${state.isbn13}.", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::enterManually) { Text("Enter details") }
                        OutlinedButton(onClick = viewModel::scanAgain) { Text("Scan again") }
                    }
                }
                is ScanState.Failed -> {
                    Text("Couldn't reach the book services: ${state.message}", style = MaterialTheme.typography.titleSmall)
                    if (state.saved) {
                        Text("Saved. Retry from the book list when you're back online.")
                        OutlinedButton(onClick = viewModel::scanAgain) { Text("Scan another") }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = viewModel::saveForLater) { Text("Save for later") }
                            OutlinedButton(onClick = viewModel::enterManually) { Text("Enter details") }
                        }
                    }
                }
                is ScanState.Found -> Text("Found ${state.draft.title}")
            }
        }
    }
}

@Composable
private fun TypeIsbnDialog(onDismiss: () -> Unit, onSubmit: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Type the ISBN") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; invalid = false },
                label = { Text("ISBN-10 or ISBN-13") },
                isError = invalid,
                supportingText = if (invalid) ({ Text("That isn't a valid ISBN") }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.testTag("isbn-input"),
            )
        },
        confirmButton = { TextButton(onClick = { invalid = !onSubmit(text) }, enabled = text.isNotBlank()) { Text("Look up") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Live preview that reports each EAN-13 or UPC-A barcode ML Kit decodes. */
@OptIn(ExperimentalGetImage::class)
@Composable
private fun BarcodeCamera(onBarcode: (Symbology, String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onBarcode)
    val scanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_UPC_A).build())
    }
    DisposableEffect(Unit) { onDispose { scanner.close() } }
    cameraPreview(modifier) { controller ->
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(ContextCompat.getMainExecutor(context)) { proxy ->
            val media = proxy.image
            if (media == null) {
                proxy.close()
                return@setImageAnalysisAnalyzer
            }
            scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                .addOnSuccessListener { codes ->
                    codes.firstNotNullOfOrNull { code -> code.rawValue?.let { code.format to it } }?.let { (format, raw) ->
                        callback(if (format == Barcode.FORMAT_UPC_A) Symbology.UPC_A else Symbology.EAN_13, raw)
                    }
                }
                .addOnCompleteListener { proxy.close() }
        }
    }
}
