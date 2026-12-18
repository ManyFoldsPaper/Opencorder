package com.opencorder.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.opencorder.app.recordings.RecordingEntry
import com.opencorder.app.recordings.RecordingsRepository
import com.opencorder.app.recordings.ThumbnailLoader

/**
 * Lazily decoded video thumbnail. Decoding is requested only when the composable enters
 * composition (i.e. for visible list items) and is served from a bounded LRU cache.
 */
@Composable
fun VideoThumbnail(
    entry: RecordingEntry,
    modifier: Modifier = Modifier,
    targetWidthPx: Int = 320,
    iconSize: Dp = 28.dp
) {
    val context = LocalContext.current
    val uri = remember(entry.id, entry.uri) { RecordingsRepository.shareableUri(context, entry) }
    var bitmap by remember(entry.id, entry.uri) { mutableStateOf(ThumbnailLoader.peek(uri)) }
    LaunchedEffect(uri) {
        if (bitmap == null) {
            ThumbnailLoader.load(context, uri, targetWidthPx) { loaded -> bitmap = loaded }
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "Thumbnail of ${entry.name}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
