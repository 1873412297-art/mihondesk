package mihon.companion.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import mihon.companion.CompanionLog

/** Manga cover at the usual 2:3 ratio; falls back to the title's first letter on paper. */
@Composable
fun Cover(url: String?, title: String, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.small
    val normalizedUrl = remember(url) { normalizeCoverUrl(url) }
    var loaded by remember(normalizedUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Initial(title)
        }
        if (normalizedUrl != null) {
            val context = LocalContext.current
            val request = remember(context, normalizedUrl) {
                ImageRequest.Builder(context)
                    .data(normalizedUrl)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true },
                onError = { error ->
                    loaded = false
                    CompanionLog.warn("Cover", "Failed to load cover for '$title'", error.result.throwable)
                },
            )
        }
    }
}

@Composable
private fun Initial(title: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = title.trim().take(1).uppercase(),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        )
    }
}
