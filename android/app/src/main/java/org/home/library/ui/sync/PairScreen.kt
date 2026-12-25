package org.home.library.ui.sync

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import org.home.library.ui.common.CameraDenied
import org.home.library.ui.common.WithCameraPermission
import org.home.library.ui.common.cameraPreview

/** Scan the desktop's pairing QR code, or type the text shown under it. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairScreen(viewModel: SyncViewModel, onDone: () -> Unit, onBack: () -> Unit) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(ui.paired) { if (ui.paired) onDone() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pair with computer") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = { typing = true }, modifier = Modifier.testTag("type-code")) { Text("Type code") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            WithCameraPermission(
                denied = {
                    CameraDenied("Camera access is needed to scan the pairing code. You can type it instead.") {
                        Button(onClick = { typing = true }) { Text("Type code") }
                    }
                },
            ) {
                if (!ui.busy) QrCamera(onCode = viewModel::pair, modifier = Modifier.fillMaxSize())
            }
            Card(Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.busy) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator()
                            Text("Contacting the computer...")
                        }
                    } else {
                        Text("On the computer: Preferences, Phones, Pair a Phone. Then point this camera at the code.")
                    }
                    ui.pairError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (typing) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typing = false },
            title = { Text("Type the pairing code") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("libsync://...") },
                    modifier = Modifier.testTag("pair-code"),
                )
            },
            confirmButton = {
                TextButton(onClick = { typing = false; viewModel.pair(text) }, enabled = text.isNotBlank()) { Text("Pair") }
            },
            dismissButton = { TextButton(onClick = { typing = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrCamera(onCode: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onCode)
    val scanner = remember { BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) }
    var handled by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { scanner.close() } }
    cameraPreview(modifier) { controller ->
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(ContextCompat.getMainExecutor(context)) { proxy ->
            val media = proxy.image
            if (media == null || handled) {
                proxy.close()
                return@setImageAnalysisAnalyzer
            }
            scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                .addOnSuccessListener { codes ->
                    codes.firstNotNullOfOrNull { it.rawValue?.takeIf { v -> v.startsWith("libsync://") } }?.let {
                        handled = true
                        callback(it)
                    }
                }
                .addOnCompleteListener { proxy.close() }
        }
    }
}
