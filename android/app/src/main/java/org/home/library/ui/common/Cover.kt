package org.home.library.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** Cover thumbnail, or the title's first letter on a tinted card when there is no cover. */
@Composable
fun CoverThumb(url: String?, title: String, width: Dp = 48.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    val box = modifier.size(width, width * 1.5f).clip(shape)
    if (url == null) {
        Box(box.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(title.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    } else {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = box.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}
