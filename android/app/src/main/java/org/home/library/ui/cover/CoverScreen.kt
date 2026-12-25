package org.home.library.ui.cover

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.Text
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.home.library.data.BookDraft
import org.home.library.lookup.Candidate
import org.home.library.lookup.CoverQuery
import org.home.library.ui.common.CameraDenied
import org.home.library.ui.common.cameraPreview
import org.home.library.ui.common.CoverThumb
import org.home.library.ui.common.WithCameraPermission

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverScreen(viewModel: CoverViewModel, onFound: (BookDraft) -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    DisposableEffect(Unit) { onDispose { recognizer.close() } }
    LaunchedEffect(state) { (state as? CoverState.Found)?.let { onFound(it.draft) } }
    BackHandler { if (!viewModel.back()) onBack() }

    val recognize = { image: InputImage ->
        viewModel.onReading()
        recognizer.process(image)
            .addOnSuccessListener { viewModel.onOcr(it.toOcrLines()) }
            .addOnFailureListener { viewModel.onOcrFailed() }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { recognize(InputImage.fromFilePath(context, it)) }
        Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Photograph cover") },
                navigationIcon = {
                    IconButton(onClick = { if (!viewModel.back()) onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                CoverState.Camera -> CaptureView(
                    onImage = recognize,
                    onPick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onFailed = viewModel::onOcrFailed,
                )
                CoverState.Reading -> Busy("Reading the cover...")
                is CoverState.Query -> QueryForm(s, onSearch = viewModel::search, onRetake = { viewModel.back() })
                is CoverState.Searching -> Busy("Searching for \"${s.query.title}\"...")
                is CoverState.Results -> CandidateList(
                    heading = if (s.candidates.isEmpty()) "No matches for \"${s.query.title}\"." else "Which book is it?",
                    candidates = s.candidates,
                    onChoose = viewModel::choose,
                    footer = {
                        OutlinedButton(onClick = { viewModel.back() }) { Text("Change search") }
                        TextButton(onClick = { viewModel.enterManually(s.query) }) { Text("None of these - enter by hand") }
                    },
                )
                is CoverState.LoadingEditions -> Busy("Finding editions of ${s.work.title}...")
                is CoverState.Editions -> CandidateList(
                    heading = "Which edition? Check the publisher and year on the copyright page.",
                    candidates = s.editions,
                    onChoose = viewModel::choose,
                    footer = { TextButton(onClick = { viewModel.enterManually(CoverQuery(s.work.title, s.work.authors.firstOrNull())) }) { Text("Not listed - enter by hand") } },
                )
                is CoverState.Failed -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Couldn't reach the book services: ${s.message}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.search(s.query.title, s.query.author.orEmpty()) }) { Text("Try again") }
                        OutlinedButton(onClick = { viewModel.enterManually(s.query) }) { Text("Enter by hand") }
                    }
                }
                is CoverState.Found -> Busy("Opening ${s.draft.title}...")
            }
        }
    }
}

@Composable
private fun Busy(text: String) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(Modifier.padding(8.dp))
        Text(text)
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CaptureView(onImage: (InputImage) -> Task<Text>, onPick: () -> Unit, onFailed: () -> Unit) {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<LifecycleCameraController?>(null) }
    Column(Modifier.fillMaxSize()) {
        WithCameraPermission(
            denied = {
                CameraDenied("Camera access is needed to photograph covers. You can choose an existing photo instead.") {
                    Button(onClick = onPick) { Text("Choose photo") }
                }
            },
        ) {
            controller = cameraPreview(Modifier.weight(1f).fillMaxWidth()) { it.setEnabledUseCases(CameraController.IMAGE_CAPTURE) }
        }
        Text(
            "Fill the frame with the front cover, in good light.",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    controller?.takePicture(
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val media = image.image
                                if (media == null) {
                                    image.close()
                                    onFailed()
                                    return
                                }
                                onImage(InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees))
                                    .addOnCompleteListener { image.close() }
                            }

                            override fun onError(exception: ImageCaptureException) = onFailed()
                        },
                    )
                },
                enabled = controller != null,
                modifier = Modifier.weight(1f).testTag("capture"),
            ) { Text("Take photo") }
            OutlinedButton(onClick = onPick, modifier = Modifier.weight(1f)) { Text("Choose photo") }
        }
    }
}

@Composable
private fun QueryForm(state: CoverState.Query, onSearch: (String, String) -> Unit, onRetake: () -> Unit) {
    var title by remember(state) { mutableStateOf(state.title) }
    var author by remember(state) { mutableStateOf(state.author) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (state.noText) "No title could be read from the photo. Type it instead." else "Check what was read from the cover, then search.",
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("cover-title"))
        OutlinedTextField(author, { author = it }, label = { Text("Author (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSearch(title, author) }, enabled = title.isNotBlank()) { Text("Search") }
            OutlinedButton(onClick = onRetake) { Text("Retake photo") }
        }
    }
}

@Composable
private fun CandidateList(heading: String, candidates: List<Candidate>, onChoose: (Candidate) -> Unit, footer: @Composable () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Text(heading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
        items(candidates) { c ->
            Row(
                Modifier.fillMaxWidth().clickable { onChoose(c) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverThumb(c.coverUrl, c.title)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.title + (c.subtitle?.let { ": $it" } ?: ""), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (c.authors.isNotEmpty()) Text(c.authors.joinToString("; "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(c.publisher.ifBlank { null }, c.publishedYear?.toString(), c.isbn13?.let { "ISBN $it" })
                    if (facts.isNotEmpty()) Text(facts.joinToString(" - "), style = MaterialTheme.typography.bodySmall)
                    if (c.workKey != null) Text("Tap to choose an edition", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            HorizontalDivider()
        }
        item { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { footer() } }
    }
}
