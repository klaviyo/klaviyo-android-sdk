package com.klaviyo.sample

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SETUP NOTE: Draws the message's `thumbnailUrl` in a list row. The SDK only vets the URL (http or https,
 * and an image type), so downloading and caching it is the app's job. A real app would use an image
 * library for that. This sample fetches the bytes itself to stay free of one. A box stays in place while
 * the image loads or when it cannot be fetched.
 */
@Composable
internal fun RowThumbnail(url: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, url) {
        value = withContext(Dispatchers.IO) { download(url) }
    }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .size(THUMBNAIL_SIZE)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { testTag = InboxTestTags.ROW_THUMBNAIL }
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(THUMBNAIL_SIZE)
            )
        }
    }
}

private val THUMBNAIL_SIZE = 56.dp
private const val TIMEOUT_MILLIS = 5_000
private const val MAX_BYTES = 2_000_000
private const val MAX_SIDE_PIXELS = 512

/**
 * The image at [url], decoded with no side longer than [MAX_SIDE_PIXELS], or null when it cannot
 * be fetched or read
 */
private fun download(url: String): Bitmap? = try {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MILLIS
        readTimeout = TIMEOUT_MILLIS
    }
    try {
        val bytes = connection.inputStream.use { it.readNBytesCapped(MAX_BYTES) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            // Halve until the longer side fits, so a panoramic image cannot decode to a huge bitmap
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE_PIXELS) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }
    } finally {
        connection.disconnect()
    }
} catch (_: IOException) {
    null
}

private fun InputStream.readNBytesCapped(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val read = read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
