package com.klaviyo.pushFcm.carousel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.scale
import com.klaviyo.core.Registry
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCard
import com.klaviyo.pushFcm.carousel.CarouselConstants.CAROUSEL_DOWNLOAD_BUDGET_MS
import com.klaviyo.pushFcm.carousel.CarouselConstants.MAX_CAROUSEL_CARDS
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.sqrt

/**
 * Downloads and caches carousel card images.
 *
 * All cards of one carousel are downloaded in parallel at receipt, under one shared
 * [CAROUSEL_DOWNLOAD_BUDGET_MS] deadline, and each is downsampled while decoding, then
 * center-cropped and scaled to the fixed [TARGET_WIDTH_PX]×[TARGET_HEIGHT_PX] card size
 * (PUSH-1934, option C). Cached cards let the notification re-render a card on an arrow tap without
 * another network round trip. The cache is keyed by notification UID and the card's original
 * [CarouselCard.position], and holds at most [MAX_CACHED_CAROUSELS] carousels' worth of bitmaps.
 * Keying by UID rather than tag means a re-send that reuses `notification_tag` never shares, or is
 * overwritten by, the images of the carousel it replaces.
 *
 * Every decoded card is hard-capped at [MAX_BITMAP_BYTES] (420×210 ARGB_8888, about 345 KiB). Five
 * cards plus the collapsed thumbnail total about 1.9 MB, under the 2,000,000-byte size at which
 * Android starts warning about a notification's `RemoteViews` (it strips them at 5,000,000). One
 * posted notification carries only the current card and the thumbnail, about 490 KiB, so it also
 * stays well under the 1 MiB binder transaction limit.
 *
 * Only [Registry.log] is used here — no [Registry.config] or [Registry.dataStore] access, since
 * both throw before `Klaviyo.initialize` and this runs from FCM receipt and arrow taps alike. Card
 * URLs are never logged: failures report the card position and the URL scheme only.
 */
internal object CarouselImageLoader {
    /**
     * Card size in pixels, at the 2:1 card ratio (PUSH-1934). Every card is center-cropped to this
     * ratio and scaled down to at most this size, so all cards display alike. 420×210 keeps
     * [MAX_CAROUSEL_CARDS] cards and a thumbnail under [REMOTE_VIEWS_WARN_BYTES] with some
     * headroom; the layout's `centerCrop` fills the image frame with it.
     */
    internal const val TARGET_WIDTH_PX = 420
    internal const val TARGET_HEIGHT_PX = 210

    /**
     * Bytes per pixel for the ARGB_8888 bitmaps `BitmapFactory` produces by default.
     */
    private const val BYTES_PER_PIXEL = 4

    /**
     * Hard ceiling on one decoded card's `byteCount`: the target size at ARGB_8888. A wider
     * pixel format (RGBA_F16 is 8 bytes per pixel) is scaled down after decode to fit.
     */
    internal const val MAX_BITMAP_BYTES = TARGET_WIDTH_PX * TARGET_HEIGHT_PX * BYTES_PER_PIXEL

    /**
     * Most pixels a whole-image decode may hold, used only when an image's format has no region
     * decoder: 2048×1024, 8 MiB at ARGB_8888, so five cards decoding in parallel stay near 40 MiB.
     */
    internal const val MAX_FULL_DECODE_PIXELS = 2048L * 1024

    /**
     * `config_notificationWarnRemoteViewSizeBytes` in the Android framework: the `RemoteViews` size
     * at which a notification is logged as oversized. [MAX_CAROUSEL_CARDS] cards at
     * [MAX_BITMAP_BYTES] plus one thumbnail stay under it.
     */
    internal const val REMOTE_VIEWS_WARN_BYTES = 2_000_000

    /**
     * Number of carousels kept in the cache at once. Two covers the just-shown carousel and one
     * still on screen while the next arrives.
     */
    private const val MAX_CACHED_CAROUSELS = 2

    /**
     * Edge of the collapsed view's square thumbnail in pixels: 48dp at xxxhdpi is 192px, so this
     * stays sharp on every density while costing at most 144 KiB.
     */
    internal const val THUMBNAIL_PX = 192

    /**
     * Cache budget in bytes: [MAX_CACHED_CAROUSELS] carousels of [MAX_CAROUSEL_CARDS] cards, each
     * at the [MAX_BITMAP_BYTES] ceiling, plus each carousel's [THUMBNAIL_PX] thumbnail (about
     * 6.1 MiB). Counting the thumbnails keeps a thumbnail put from evicting a card image.
     */
    private const val CACHE_SIZE_BYTES = MAX_CACHED_CAROUSELS *
        (MAX_CAROUSEL_CARDS * MAX_BITMAP_BYTES + THUMBNAIL_PX * THUMBNAIL_PX * BYTES_PER_PIXEL)

    /**
     * Socket connect and read timeouts, split from the shared download budget so one card's
     * worst case (connect then read) still fits inside [CAROUSEL_DOWNLOAD_BUDGET_MS].
     */
    private const val CONNECT_TIMEOUT_MS = CAROUSEL_DOWNLOAD_BUDGET_MS / 2
    private const val READ_TIMEOUT_MS = CAROUSEL_DOWNLOAD_BUDGET_MS / 2

    /**
     * Largest image body accepted, read one chunk at a time so a hostile or broken response cannot
     * exhaust memory before [MAX_BITMAP_BYTES] scaling ever runs.
     */
    private const val MAX_DOWNLOAD_BYTES = 5 * 1024 * 1024

    /**
     * HTTP status codes accepted as an image response.
     */
    private val HTTP_SUCCESS = 200..299

    /**
     * Cache key: the notification UID plus the card's original position, and whether the entry is
     * the card's collapsed-view thumbnail rather than its full image. A data class gives exact
     * [equals]/[hashCode] so [evict] can match one UID without the prefix hazards of a joined string.
     */
    private data class CardKey(
        val uid: String,
        val position: Int,
        val thumbnail: Boolean = false
    )

    /**
     * A crop rectangle in pixels. Kept as plain values rather than `android.graphics.Rect`, so the
     * crop math runs in JVM unit tests.
     */
    internal data class CropBox(val x: Int, val y: Int, val width: Int, val height: Int)

    private val cache = object : LruCache<CardKey, Bitmap>(CACHE_SIZE_BYTES) {
        override fun sizeOf(key: CardKey, value: Bitmap): Int = value.byteCount
    }

    /**
     * Download every card in [cards] that is not already cached, in parallel, waiting at most
     * [CAROUSEL_DOWNLOAD_BUDGET_MS] in total. One card failing never discards another.
     *
     * @param uid The notification UID identifying the carousel, used as the cache key.
     * @param cards The parsed cards of the carousel.
     * @return Bitmaps that were available (cached or downloaded in time), keyed by card position.
     *  Cards that failed or timed out are simply absent.
     */
    fun loadAll(uid: String, cards: List<CarouselCard>): Map<Int, Bitmap> {
        val results = mutableMapOf<Int, Bitmap>()
        cards.forEach { card -> get(uid, card.position)?.let { results[card.position] = it } }

        val missing = cards.filterNot { results.containsKey(it.position) }
        if (missing.isEmpty()) {
            return results
        }

        val executor = Executors.newFixedThreadPool(missing.size)
        val deadline = System.currentTimeMillis() + CAROUSEL_DOWNLOAD_BUDGET_MS
        val futures = missing.map { card ->
            card.position to executor.submit<Bitmap?> { download(card) }
        }

        try {
            futures.forEach { (position, future) ->
                // Guard each card independently so one failure or timeout keeps the others.
                try {
                    // Never negative: once the deadline passes, get(0) still returns a card that
                    // finished while an earlier one used up the wait, and times out the rest.
                    val remainingMs = (deadline - System.currentTimeMillis()).coerceAtLeast(0)
                    future.get(remainingMs, TimeUnit.MILLISECONDS)?.let { bitmap ->
                        put(uid, position, bitmap)
                        results[position] = bitmap
                    }
                } catch (_: TimeoutException) {
                    Registry.log.warning(
                        "Carousel card $position image download timed out at " +
                            "${CAROUSEL_DOWNLOAD_BUDGET_MS}ms; showing available cards"
                    )
                } catch (e: ExecutionException) {
                    // No throwable and no cause message: both can embed the card URL.
                    Registry.log.warning(
                        "Carousel card $position image task failed " +
                            "(${e.cause?.javaClass?.simpleName ?: "unknown"}); skipping image"
                    )
                } catch (e: InterruptedException) {
                    Registry.log.warning(
                        "Carousel card $position image download interrupted; skipping image"
                    )
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        } finally {
            futures.forEach { (_, future) -> future.cancel(true) }
            executor.shutdown()
        }

        return results
    }

    /**
     * Read a cached card image.
     *
     * @param uid The notification UID identifying the carousel.
     * @param position The card's original [CarouselCard.position].
     * @return The cached bitmap, or null when it was never downloaded or has been evicted.
     */
    fun get(uid: String, position: Int): Bitmap? = cache.get(CardKey(uid, position))

    /**
     * The collapsed view's square thumbnail of a card: its cached image, center-cropped to a
     * square and scaled to [THUMBNAIL_PX]. Built once from the full image, then cached under the
     * same UID so [evict] drops it too.
     *
     * @param uid The notification UID identifying the carousel.
     * @param position The card's original [CarouselCard.position].
     * @return The thumbnail, or null when the card's full image is not cached.
     */
    fun thumbnail(uid: String, position: Int): Bitmap? {
        val key = CardKey(uid, position, thumbnail = true)
        cache.get(key)?.let { return it }
        val source = get(uid, position) ?: return null
        return centerCropSquare(source, THUMBNAIL_PX).also { cache.put(key, it) }
    }

    /**
     * Center-crop [source] to a square and scale it to [size]×[size]. The source is never
     * recycled: it is still the card's cached full image.
     */
    internal fun centerCropSquare(source: Bitmap, size: Int): Bitmap {
        val side = minOf(source.width, source.height).coerceAtLeast(1)
        val x = ((source.width - side) / 2).coerceAtLeast(0)
        val y = ((source.height - side) / 2).coerceAtLeast(0)
        val square = Bitmap.createBitmap(source, x, y, side, side)
        val scaled = square.scale(size, size)
        if (scaled !== square && square !== source) {
            square.recycle()
        }
        return scaled
    }

    /**
     * Download a single card and cache it, under the same deadline as [loadAll].
     *
     * @param uid The notification UID identifying the carousel.
     * @param card The card to download.
     * @return The bitmap, or null if the download or decode failed or timed out.
     */
    fun loadOne(uid: String, card: CarouselCard): Bitmap? = loadAll(uid, listOf(card))[card.position]

    /**
     * Drop every cached bitmap for [uid].
     *
     * @param uid The notification UID identifying the carousel.
     */
    fun evict(uid: String) {
        cache.snapshot().keys
            .filter { it.uid == uid }
            .forEach { cache.remove(it) }
    }

    /**
     * Compute the largest power-of-two [BitmapFactory.Options.inSampleSize] that keeps a
     * [width]×[height] region at least [reqWidth]×[reqHeight] after sampling, so the decode never
     * holds more pixels than the crop needs and never drops below the target size.
     *
     * @return 1 for regions already at or below the target, otherwise the largest power of two
     *  that still covers it.
     */
    internal fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        if (reqWidth <= 0 || reqHeight <= 0) {
            return 1
        }
        var sampleSize = 1
        while (width / (sampleSize * 2) >= reqWidth && height / (sampleSize * 2) >= reqHeight) {
            sampleSize *= 2
        }
        return sampleSize
    }

    /**
     * The largest centered rectangle of a [width]×[height] image at the
     * [ratioWidth]:[ratioHeight] ratio: the full height of a wider image, or the full width of a
     * taller one. Never smaller than 1×1.
     */
    internal fun centerCropBox(width: Int, height: Int, ratioWidth: Int, ratioHeight: Int): CropBox {
        // Compare width/height with ratioWidth/ratioHeight without division.
        val wider = width.toLong() * ratioHeight > height.toLong() * ratioWidth
        val cropWidth = if (wider) (height.toLong() * ratioWidth / ratioHeight).toInt() else width
        val cropHeight = if (wider) height else (width.toLong() * ratioHeight / ratioWidth).toInt()
        val boxWidth = cropWidth.coerceIn(1, width.coerceAtLeast(1))
        val boxHeight = cropHeight.coerceIn(1, height.coerceAtLeast(1))
        return CropBox(
            x = ((width - boxWidth) / 2).coerceAtLeast(0),
            y = ((height - boxHeight) / 2).coerceAtLeast(0),
            width = boxWidth,
            height = boxHeight
        )
    }

    /**
     * Center-crop [source] to the card ratio and scale it down to at most
     * [TARGET_WIDTH_PX]×[TARGET_HEIGHT_PX]. A crop already within the target is kept at its own
     * size rather than scaled up; the layout's `centerCrop` fills the frame either way. Recycles
     * [source] and the intermediate crop once they are no longer the result.
     */
    internal fun cropToCard(source: Bitmap): Bitmap {
        val box = centerCropBox(source.width, source.height, TARGET_WIDTH_PX, TARGET_HEIGHT_PX)
        val cropped = if (box.width == source.width && box.height == source.height) {
            source
        } else {
            Bitmap.createBitmap(source, box.x, box.y, box.width, box.height)
        }
        val result = if (cropped.width > TARGET_WIDTH_PX || cropped.height > TARGET_HEIGHT_PX) {
            cropped.scale(TARGET_WIDTH_PX, TARGET_HEIGHT_PX)
        } else {
            cropped
        }
        if (cropped !== result && cropped !== source) {
            cropped.recycle()
        }
        if (source !== result) {
            source.recycle()
        }
        return result
    }

    /**
     * Download and decode one card image, logging only the card position and scheme so a full URL
     * (or a throwable message that embeds one) never reaches logs.
     */
    private fun download(card: CarouselCard): Bitmap? {
        val bytes = try {
            readBytes(card)
        } catch (e: Exception) {
            Registry.log.warning(
                "Carousel card ${card.position} image download failed " +
                    "(${e.javaClass.simpleName}, scheme: ${card.imageUrl.protocol}); skipping image"
            )
            return null
        } ?: return null

        return try {
            decode(bytes, card.position)
        } catch (e: Exception) {
            Registry.log.warning(
                "Carousel card ${card.position} image decode failed " +
                    "(${e.javaClass.simpleName}); skipping image"
            )
            null
        }
    }

    /**
     * Read the card's image body under connect/read timeouts, an overall download deadline and the
     * [MAX_DOWNLOAD_BYTES] cap.
     *
     * The per-read socket timeout alone does not bound a trickled response, so the loop also stops
     * once [CAROUSEL_DOWNLOAD_BUDGET_MS] has elapsed since it started. Together with the
     * connect timeout this keeps the receiver's cache-miss path inside the broadcast budget.
     *
     * @return The bytes, or null when the response is not a 2xx or the body exceeds the cap or the
     *  deadline (already logged).
     */
    private fun readBytes(card: CarouselCard): ByteArray? {
        val connection = card.imageUrl.openConnection().apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
        }
        val deadline = System.currentTimeMillis() + CAROUSEL_DOWNLOAD_BUDGET_MS

        try {
            // An error page (4xx/5xx) or an unfollowed redirect (http -> https) is not an image.
            if (connection is HttpURLConnection && connection.responseCode !in HTTP_SUCCESS) {
                Registry.log.warning(
                    "Carousel card ${card.position} image request returned HTTP " +
                        "${connection.responseCode} (scheme: ${card.imageUrl.protocol}); " +
                        "skipping image"
                )
                return null
            }
            return readBody(card, connection.getInputStream(), deadline)
        } finally {
            (connection as? HttpURLConnection)?.disconnect()
        }
    }

    /**
     * Read [stream] to the end under [deadline] and the [MAX_DOWNLOAD_BYTES] cap, closing it.
     */
    private fun readBody(card: CarouselCard, stream: InputStream, deadline: Long): ByteArray? {
        stream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val output = ByteArrayOutputStream()
            while (true) {
                val read = input.read(buffer)
                // A non-positive read is end-of-stream (-1) or a zero-length read, which must not
                // spin the loop; either way the body is complete.
                if (read <= 0) {
                    break
                }
                if (output.size() + read > MAX_DOWNLOAD_BYTES) {
                    Registry.log.warning(
                        "Carousel card ${card.position} image exceeds " +
                            "${MAX_DOWNLOAD_BYTES / (1024 * 1024)}MB " +
                            "(scheme: ${card.imageUrl.protocol}); skipping image"
                    )
                    return null
                }
                if (System.currentTimeMillis() > deadline) {
                    Registry.log.warning(
                        "Carousel card ${card.position} image download exceeded " +
                            "${CAROUSEL_DOWNLOAD_BUDGET_MS}ms " +
                            "(scheme: ${card.imageUrl.protocol}); skipping image"
                    )
                    return null
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    /**
     * Decode a card's center crop at the largest power-of-two sample size that still covers the
     * card size, then scale to the card size and cap at [MAX_BITMAP_BYTES].
     *
     * Only the crop region is decoded ([decodeRegion]), so an extreme aspect ratio (say 600×30000)
     * never allocates the pixels the crop throws away. A format without region support falls back
     * to [decodeWhole], which also bounds the full decode's pixel count.
     */
    private fun decode(bytes: ByteArray, position: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Registry.log.warning("Carousel card $position image could not be decoded")
            return null
        }
        val crop = centerCropBox(
            bounds.outWidth,
            bounds.outHeight,
            TARGET_WIDTH_PX,
            TARGET_HEIGHT_PX
        )
        val sampleSize = calculateInSampleSize(
            crop.width,
            crop.height,
            TARGET_WIDTH_PX,
            TARGET_HEIGHT_PX
        )
        val decoded = decodeRegion(bytes, crop, sampleSize, position)
            ?: decodeWhole(bytes, bounds.outWidth, bounds.outHeight, sampleSize)
            ?: return null

        return capToBudget(cropToCard(decoded), position)
    }

    /**
     * Decode only [crop] of the image at [sampleSize].
     *
     * @return The decoded region, or null when the format has no region decoder (GIF, for one) or
     *  the region could not be decoded, so the caller falls back to [decodeWhole].
     */
    private fun decodeRegion(
        bytes: ByteArray,
        crop: CropBox,
        sampleSize: Int,
        position: Int
    ): Bitmap? {
        val decoder = try {
            newRegionDecoder(bytes)
        } catch (_: IOException) {
            // Thrown for a format the region decoder cannot read.
            null
        } ?: run {
            Registry.log.verbose(
                "Carousel card $position image has no region decoder; decoding the whole image"
            )
            return null
        }
        return try {
            decoder.decodeRegion(
                Rect().apply { set(crop.x, crop.y, crop.x + crop.width, crop.y + crop.height) },
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            )
        } catch (_: IllegalArgumentException) {
            null
        } finally {
            decoder.recycle()
        }
    }

    /**
     * Open a [BitmapRegionDecoder] over [bytes]. The four-argument overload is deprecated from
     * API 31, where the three-argument one replaces it. Older platforms could return null from
     * it, so the result stays nullable.
     *
     * @throws IOException when the image format has no region decoder.
     */
    @Suppress("DEPRECATION")
    private fun newRegionDecoder(bytes: ByteArray): BitmapRegionDecoder? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        } else {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }

    /**
     * Decode the whole [width]×[height] image, for a format without region support. The sample
     * size is at least [cropSampleSize], raised further if needed so the decode holds at most
     * [MAX_FULL_DECODE_PIXELS] pixels; [cropToCard] then crops it.
     */
    private fun decodeWhole(
        bytes: ByteArray,
        width: Int,
        height: Int,
        cropSampleSize: Int
    ): Bitmap? {
        val sampleSize = maxOf(
            cropSampleSize,
            sampleSizeForPixelBudget(width, height, MAX_FULL_DECODE_PIXELS)
        )
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        )
    }

    /**
     * The smallest power-of-two sample size at which a [width]×[height] image holds at most
     * [maxPixels] pixels.
     */
    internal fun sampleSizeForPixelBudget(width: Int, height: Int, maxPixels: Long): Int {
        var sampleSize = 1
        while ((width.toLong() / sampleSize) * (height.toLong() / sampleSize) > maxPixels) {
            sampleSize *= 2
        }
        return sampleSize
    }

    /**
     * Scale [bitmap] down proportionally until its `byteCount` fits [MAX_BITMAP_BYTES].
     *
     * [cropToCard] already bounds the pixel count, so this only scales a decode whose pixel format
     * is wider than ARGB_8888. Scaling is a no-op for the common case, which is already under
     * budget.
     */
    private fun capToBudget(bitmap: Bitmap, position: Int): Bitmap {
        if (bitmap.byteCount <= MAX_BITMAP_BYTES) {
            return bitmap
        }
        // Read the bytes per pixel off the bitmap: RGBA_F16 is 8, so assuming ARGB_8888's 4 would
        // leave it at twice the budget.
        val pixels = (bitmap.width * bitmap.height).coerceAtLeast(1)
        val bytesPerPixel = (bitmap.byteCount / pixels).coerceAtLeast(1)
        val maxPixels = MAX_BITMAP_BYTES / bytesPerPixel
        val scale = sqrt(
            maxPixels.toDouble() / (bitmap.width.toDouble() * bitmap.height)
        )
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = bitmap.scale(width, height)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        Registry.log.verbose(
            "Scaled carousel card $position image to ${scaled.width}×${scaled.height} " +
                "(${scaled.byteCount} bytes)"
        )
        return scaled
    }

    /**
     * Insert into the cache; the LruCache evicts least-recently-used entries past the budget.
     */
    private fun put(uid: String, position: Int, bitmap: Bitmap) {
        cache.put(CardKey(uid, position), bitmap)
    }
}
