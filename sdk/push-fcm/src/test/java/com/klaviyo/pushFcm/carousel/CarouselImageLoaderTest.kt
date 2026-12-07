package com.klaviyo.pushFcm.carousel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import com.klaviyo.fixtures.BaseTest
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCard
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCardAction
import com.klaviyo.pushFcm.carousel.CarouselConstants.CAROUSEL_DOWNLOAD_BUDGET_MS
import com.klaviyo.pushFcm.carousel.CarouselConstants.MAX_CAROUSEL_CARDS
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.CropBox
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.MAX_BITMAP_BYTES
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.MAX_FULL_DECODE_PIXELS
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.REMOTE_VIEWS_WARN_BYTES
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.TARGET_HEIGHT_PX
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.TARGET_WIDTH_PX
import com.klaviyo.pushFcm.carousel.CarouselImageLoader.THUMBNAIL_PX
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.TreeMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [CarouselImageLoader].
 *
 * The loader holds a single static [LruCache], and `android.util.LruCache` is a JVM stub that
 * throws "not mocked" on its first touch, so the cache field is replaced with a mock backed by a
 * plain map. The mock reproduces real cache semantics: entries are keyed by the loader's
 * `CardKey(tag, position)` data class, so equality and eviction behave as they would on device.
 *
 * Network is never used: [URL.openConnection] is stubbed to return an in-memory body or to throw.
 */
internal class CarouselImageLoaderTest : BaseTest() {
    private companion object {
        const val TAG = "carousel-tag"

        /** Mirrors the loader's [CarouselImageLoader.MAX_DOWNLOAD_BYTES] body cap (5 MiB). */
        const val MAX_DOWNLOAD_BYTES = 5 * 1024 * 1024

        /** Mirrors the loader's per-socket timeout, half of the shared download budget. */
        const val SOCKET_TIMEOUT_MS = CAROUSEL_DOWNLOAD_BUDGET_MS / 2
    }

    /**
     * Invoke the loader's private `capToBudget`, which is where the per-card byte ceiling is enforced.
     * It returns the decoded bitmap unchanged when in budget, so it cannot be exercised through
     * the public surface alone.
     */
    @Suppress("UNCHECKED_CAST")
    private fun capToBudget(bitmap: Bitmap, position: Int): Bitmap {
        val method = CarouselImageLoader::class.java.declaredMethods
            .first { it.name == "capToBudget" }
        method.isAccessible = true
        return method.invoke(CarouselImageLoader, bitmap, position) as Bitmap
    }

    /** Stands in for the cache's backing store; keys are real `CardKey` instances. */
    private val entries = mutableMapOf<Any?, Bitmap>()

    /** Number of [BitmapFactory.decodeByteArray] calls made through [stubDecode]. */
    private var decodeCount = 0

    @Before
    override fun setup() {
        super.setup()
        installFakeCache()
        mockkStatic(BitmapFactory::class)
        // By default no format has a region decoder (newInstance throws, as it does on a device
        // for GIF), so decode takes the whole-image path the older tests stub through
        // BitmapFactory. The region tests stub a decoder explicitly.
        mockkStatic(BitmapRegionDecoder::class)
        every {
            BitmapRegionDecoder.newInstance(any<ByteArray>(), any(), any())
        } throws IOException("unsupported format")
        mockkConstructor(Rect::class)
    }

    @After
    override fun cleanup() {
        unmockkConstructor(Rect::class)
        unmockkStatic(BitmapRegionDecoder::class)
        unmockkStatic(BitmapFactory::class)
        super.cleanup()
    }

    /**
     * Stub a region decoder for every image: the bounds pass reports [sourceWidth]×[sourceHeight]
     * and [BitmapRegionDecoder.decodeRegion] returns [decoded]. Each region asked for is recorded
     * as `[left, top, right, bottom]` with its sample size.
     */
    private fun stubRegionDecode(
        sourceWidth: Int,
        sourceHeight: Int,
        decoded: Bitmap?,
        regions: MutableList<Pair<List<Int>, Int>>
    ): BitmapRegionDecoder {
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            (invocation.args[3] as BitmapFactory.Options).apply {
                if (inJustDecodeBounds) {
                    outWidth = sourceWidth
                    outHeight = sourceHeight
                }
            }
            null
        }
        val bounds = mutableListOf<Int>()
        every { anyConstructed<Rect>().set(any<Int>(), any(), any(), any()) } answers {
            bounds.clear()
            bounds.addAll(invocation.args.map { it as Int })
        }
        val decoder = mockk<BitmapRegionDecoder>(relaxed = true)
        every { decoder.decodeRegion(any(), any()) } answers {
            regions.add(bounds.toList() to (secondArg<BitmapFactory.Options>().inSampleSize))
            decoded
        }
        every { BitmapRegionDecoder.newInstance(any<ByteArray>(), any(), any()) } returns decoder
        return decoder
    }

    /**
     * Swap the loader's private static cache for a mock backed by [entries]. The real [LruCache]
     * cannot be constructed in the JVM test environment.
     */
    @Suppress("UNCHECKED_CAST")
    private fun installFakeCache() {
        val cacheField = CarouselImageLoader::class.java.getDeclaredField("cache")
        cacheField.isAccessible = true
        val raw = mockkClass(cacheField.type.kotlin as kotlin.reflect.KClass<Any>)
            as LruCache<Any?, Any?>
        every { raw.get(any()) } answers { entries[firstArg()] }
        every { raw.put(any(), any()) } answers {
            entries.put(invocation.args[0], invocation.args[1] as Bitmap)
        }
        every { raw.remove(any()) } answers { entries.remove(firstArg()) }
        every { raw.snapshot() } answers {
            val snapshot = TreeMap<Any?, Any?>(compareBy { it.toString() })
            entries.forEach { (key, value) -> snapshot[key] = value }
            snapshot
        }
        setFinalStatic(cacheField, raw)
    }

    private fun card(position: Int, url: URL = mockUrl()) = CarouselCard(
        position = position,
        imageUrl = url,
        title = "Title $position",
        description = "Description $position",
        action = CarouselCardAction.OpenApp
    )

    private fun mockUrl() = mockk<URL>(relaxed = true)

    /** The connection a mocked URL hands back; captured so the timeout/read assertions can use it. */
    private fun connectionFor(bytes: ByteArray): URLConnection = mockk<URLConnection>(
        relaxed = true
    ).apply {
        every { getInputStream() } returns ByteArrayInputStream(bytes)
    }

    /** A URL whose download returns [bytes], so decode is the only remaining step. */
    private fun downloadableUrl(bytes: ByteArray = byteArrayOf(1)) =
        mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns connectionFor(bytes)
        }

    /** A URL whose connection cannot be opened. */
    private fun failingUrl() = mockk<URL>(relaxed = true).apply {
        every { protocol } returns "https"
        every { openConnection() } throws IOException("boom")
    }

    /** A bitmap mock reporting [width]×[height], so the crop math sees real dimensions. */
    private fun bitmapOf(width: Int = TARGET_WIDTH_PX, height: Int = TARGET_HEIGHT_PX) =
        mockk<Bitmap>(relaxed = true).apply {
            every { this@apply.width } returns width
            every { this@apply.height } returns height
        }

    /**
     * Stub [BitmapFactory.decodeByteArray] so the bounds pass reports [width]×[height] and the
     * sampled pass returns a bitmap already at the card size, so cropping leaves it as is.
     */
    private fun stubDecode(width: Int = 1024, height: Int = 512): Bitmap {
        val bitmap = bitmapOf()
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            decodeCount++
            val options = invocation.args[3] as BitmapFactory.Options
            if (options.inJustDecodeBounds) {
                options.outWidth = width
                options.outHeight = height
            }
            bitmap
        }
        return bitmap
    }

    @Test
    fun `calculateInSampleSize returns 1 for a region at or below the target`() {
        assertEquals(1, CarouselImageLoader.calculateInSampleSize(420, 210, 420, 210))
        assertEquals(1, CarouselImageLoader.calculateInSampleSize(300, 150, 420, 210))
        assertEquals(1, CarouselImageLoader.calculateInSampleSize(839, 419, 420, 210))
    }

    @Test
    fun `calculateInSampleSize picks the largest power of two that still covers the target`() {
        assertEquals(2, CarouselImageLoader.calculateInSampleSize(840, 420, 420, 210))
        assertEquals(2, CarouselImageLoader.calculateInSampleSize(1000, 500, 420, 210))
        assertEquals(8, CarouselImageLoader.calculateInSampleSize(4000, 2000, 420, 210))
    }

    @Test
    fun `calculateInSampleSize is limited by the shorter side relative to the target`() {
        // Width alone would allow 8, but the height must stay at least 210.
        assertEquals(2, CarouselImageLoader.calculateInSampleSize(4000, 500, 420, 210))
    }

    @Test
    fun `calculateInSampleSize treats a non-positive target as no sampling`() {
        assertEquals(1, CarouselImageLoader.calculateInSampleSize(4096, 4096, 0, 0))
    }

    @Test
    fun `centerCropBox keeps the full height of a wide image`() {
        assertEquals(
            CropBox(1000, 0, 2000, 1000),
            CarouselImageLoader.centerCropBox(4000, 1000, 2, 1)
        )
    }

    @Test
    fun `centerCropBox keeps the full width of a square or portrait image`() {
        assertEquals(
            CropBox(0, 250, 1000, 500),
            CarouselImageLoader.centerCropBox(1000, 1000, 2, 1)
        )
        assertEquals(
            CropBox(0, 750, 1000, 500),
            CarouselImageLoader.centerCropBox(1000, 2000, 2, 1)
        )
    }

    @Test
    fun `centerCropBox keeps an image already at the ratio whole`() {
        assertEquals(CropBox(0, 0, 840, 420), CarouselImageLoader.centerCropBox(840, 420, 2, 1))
    }

    @Test
    fun `centerCropBox never returns an empty box`() {
        val box = CarouselImageLoader.centerCropBox(1, 1, 2, 1)
        assertTrue(box.width >= 1 && box.height >= 1)
    }

    @Test
    fun `get returns null on a cache miss`() {
        assertNull(CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `get returns a bitmap that loadOne cached`() {
        val bitmap = stubDecode()

        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(bitmap, CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `get is keyed by tag and position`() {
        val byPosition = mutableListOf<Any?>()
        val cache = cacheMock()
        every { cache.get(any()) } answers {
            byPosition.add(firstArg())
            null
        }

        CarouselImageLoader.get(TAG, 1)
        CarouselImageLoader.get(TAG, 1)
        CarouselImageLoader.get(TAG, 2)
        CarouselImageLoader.get("other-tag", 1)

        // Same tag+position maps to an equal key; a different position or tag does not.
        assertEquals(byPosition[0], byPosition[1])
        assertNotEquals(byPosition[0], byPosition[2])
        assertNotEquals(byPosition[0], byPosition[3])
    }

    @Test
    fun `thumbnail is null when the card's image is not cached`() {
        assertNull(CarouselImageLoader.thumbnail(TAG, 1))
    }

    @Test
    fun `thumbnail center-crops the cached image to a square, caches it and keeps the source`() {
        stubDecode()
        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))
        val cachedSource = CarouselImageLoader.get(TAG, 1)

        val square = mockk<Bitmap>(relaxed = true)
        val scaled = mockk<Bitmap>(relaxed = true)
        var cropX = -1
        var cropSide = -1
        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any()) } answers {
                cropX = secondArg()
                cropSide = arg(3)
                square
            }
            every { Bitmap.createScaledBitmap(square, 192, 192, any()) } returns scaled

            val first = CarouselImageLoader.thumbnail(TAG, 1)
            val second = CarouselImageLoader.thumbnail(TAG, 1)

            assertTrue(first === scaled)
            assertTrue("the thumbnail is cached", second === scaled)
            assertEquals("crops the middle 210 of 420", 105, cropX)
            assertEquals(210, cropSide)
            io.mockk.verify(exactly = 1) {
                Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any())
            }
            io.mockk.verify { square.recycle() }
            io.mockk.verify(exactly = 0) { cachedSource?.recycle() }
            assertTrue(
                "the full image stays cached",
                CarouselImageLoader.get(TAG, 1) === cachedSource
            )
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `evict drops a tag's thumbnails too`() {
        stubDecode()
        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))
        mockkStatic(Bitmap::class)
        try {
            every {
                Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any())
            } returns mockk(relaxed = true)
            every {
                Bitmap.createScaledBitmap(any(), any(), any(), any())
            } returns mockk(relaxed = true)
            CarouselImageLoader.thumbnail(TAG, 1)

            CarouselImageLoader.evict(TAG)

            assertTrue(entries.isEmpty())
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `loadAll returns cached bitmaps without downloading`() {
        val bitmap = stubDecode()
        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))
        CarouselImageLoader.loadOne(TAG, card(2, downloadableUrl()))

        val result = CarouselImageLoader.loadAll(TAG, listOf(card(1), card(2)))

        assertEquals(mapOf(1 to bitmap, 2 to bitmap), result)
    }

    @Test
    fun `loadAll downloads and caches a missing card`() {
        val bitmap = stubDecode()

        val result = CarouselImageLoader.loadAll(TAG, listOf(card(1, downloadableUrl())))

        assertEquals(mapOf(1 to bitmap), result)
        assertEquals(bitmap, CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `loadAll omits a card whose download fails`() {
        val result = CarouselImageLoader.loadAll(TAG, listOf(card(1, failingUrl())))

        assertTrue("failed card should be absent", result.isEmpty())
        assertNull(CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `loadAll omits a card whose image cannot be decoded`() {
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            (invocation.args[3] as BitmapFactory.Options).apply {
                outWidth = -1
                outHeight = -1
            }
            null
        }

        val result = CarouselImageLoader.loadAll(TAG, listOf(card(1, downloadableUrl())))

        assertTrue(result.isEmpty())
        assertNull(CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `loadAll gives up on a download that exceeds the timeout`() {
        // The body read blocks well past CAROUSEL_DOWNLOAD_BUDGET_MS, so the wait times out and the card
        // is omitted rather than the notification being held up indefinitely.
        val readStarted = CountDownLatch(1)
        val slowUrl = blockingUrl(readStarted)

        val startedAt = System.currentTimeMillis()
        val result = CarouselImageLoader.loadAll(TAG, listOf(card(1, slowUrl)))

        val elapsed = System.currentTimeMillis() - startedAt
        assertEquals("the download must reach the body read", 0, readStarted.count)
        assertTrue(
            "the wait must run to the deadline, took ${elapsed}ms",
            elapsed >= CAROUSEL_DOWNLOAD_BUDGET_MS - 100
        )
        assertTrue("timed-out card should be absent", result.isEmpty())
        assertNull(CarouselImageLoader.get(TAG, 1))
        assertTrue(
            "loadAll should bound the wait near CAROUSEL_DOWNLOAD_BUDGET_MS, took ${elapsed}ms",
            elapsed < CAROUSEL_DOWNLOAD_BUDGET_MS * 2
        )
    }

    @Test
    fun `loadAll keeps a card that finished while a slower card used up the wait`() {
        val bitmap = stubDecode()

        val result = CarouselImageLoader.loadAll(
            TAG,
            // The slow card is awaited first, so the fast one is only checked past the deadline.
            listOf(card(1, blockingUrl(CountDownLatch(1))), card(2, downloadableUrl()))
        )

        assertEquals(mapOf(2 to bitmap), result)
    }

    @Test
    fun `loadAll downloads every card at the same time`() {
        // Each download waits until all five have started. Run one at a time, the first would
        // block forever and every card would time out.
        stubDecode()
        val allStarted = CountDownLatch(MAX_CAROUSEL_CARDS)
        val cards = (1..MAX_CAROUSEL_CARDS).map { position ->
            card(position, rendezvousUrl(allStarted))
        }

        val result = CarouselImageLoader.loadAll(TAG, cards)

        assertEquals((1..MAX_CAROUSEL_CARDS).toSet(), result.keys)
    }

    @Test
    fun `loadAll holds every card to one shared budget, not one budget each`() {
        // Five slow cards awaited one after another must still finish near one budget, not five.
        val cards = (1..MAX_CAROUSEL_CARDS).map { card(it, blockingUrl(CountDownLatch(1))) }

        val startedAt = System.currentTimeMillis()
        val result = CarouselImageLoader.loadAll(TAG, cards)
        val elapsed = System.currentTimeMillis() - startedAt

        assertTrue(result.isEmpty())
        assertTrue(
            "five slow cards must share one ${CAROUSEL_DOWNLOAD_BUDGET_MS}ms budget, took ${elapsed}ms",
            elapsed < CAROUSEL_DOWNLOAD_BUDGET_MS * 2
        )
    }

    @Test
    fun `the shared budget leaves room inside the FCM window`() {
        // onMessageReceived has about 10 seconds; the rest goes to building and posting.
        assertTrue(CAROUSEL_DOWNLOAD_BUDGET_MS <= 6_000)
    }

    @Test
    fun `loadAll keeps the cards that loaded when others fail or time out`() {
        val bitmap = stubDecode()

        val result = CarouselImageLoader.loadAll(
            TAG,
            listOf(
                card(1, downloadableUrl()),
                card(2, failingUrl()),
                card(3, blockingUrl(CountDownLatch(1))),
                card(4, downloadableUrl())
            )
        )

        assertEquals(mapOf(1 to bitmap, 4 to bitmap), result)
        assertNull(CarouselImageLoader.get(TAG, 2))
        assertNull(CarouselImageLoader.get(TAG, 3))
    }

    /** A URL whose download counts down [allStarted], then waits for every other card to start. */
    private fun rendezvousUrl(allStarted: CountDownLatch) = mockk<URL>(relaxed = true).apply {
        every { protocol } returns "https"
        every { openConnection() } answers {
            allStarted.countDown()
            allStarted.await(CAROUSEL_DOWNLOAD_BUDGET_MS.toLong(), TimeUnit.MILLISECONDS)
            connectionFor(byteArrayOf(1))
        }
    }

    /** A URL whose body read blocks past [CAROUSEL_DOWNLOAD_BUDGET_MS], counting down [readStarted]. */
    private fun blockingUrl(readStarted: CountDownLatch) = mockk<URL>(relaxed = true).apply {
        val stream = mockk<InputStream>(relaxed = true).apply {
            every { read(any()) } answers {
                readStarted.countDown()
                Thread.sleep(CAROUSEL_DOWNLOAD_BUDGET_MS * 2L)
                -1
            }
        }
        every { protocol } returns "https"
        every { openConnection() } returns mockk<URLConnection>(relaxed = true).apply {
            every { getInputStream() } returns stream
        }
    }

    @Test
    fun `loadAll only downloads the cards that are not cached`() {
        val bitmap = stubDecode()
        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))
        val decodesBefore = decodeCount

        val result = CarouselImageLoader.loadAll(
            TAG,
            listOf(card(1), card(2, downloadableUrl()))
        )

        assertEquals(mapOf(1 to bitmap, 2 to bitmap), result)
        // Card 1 was cached, so only card 2's two decode passes (bounds + sample) ran.
        assertEquals(2, decodeCount - decodesBefore)
    }

    @Test
    fun `loadOne returns a cached bitmap without downloading`() {
        val bitmap = stubDecode()
        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        val result = CarouselImageLoader.loadOne(TAG, card(1, failingUrl()))

        assertEquals(bitmap, result)
    }

    @Test
    fun `loadOne returns null when the download fails`() {
        assertNull(CarouselImageLoader.loadOne(TAG, card(1, failingUrl())))
        assertNull(CarouselImageLoader.get(TAG, 1))
    }

    @Test
    fun `evict drops the tag's cached cards but keeps another tag's`() {
        stubDecode()
        CarouselImageLoader.loadAll(
            TAG,
            listOf(card(1, downloadableUrl()), card(2, downloadableUrl()))
        )
        CarouselImageLoader.loadOne("other-tag", card(1, downloadableUrl()))

        CarouselImageLoader.evict(TAG)

        assertNull(CarouselImageLoader.get(TAG, 1))
        assertNull(CarouselImageLoader.get(TAG, 2))
        assertTrue("another tag must survive", CarouselImageLoader.get("other-tag", 1) != null)
    }

    @Test
    fun `evict on an empty cache is a no-op`() {
        CarouselImageLoader.evict(TAG)

        assertTrue(entries.isEmpty())
    }

    // ---------------------------------------------------------------------------------------
    // Bitmap budget (reviewer hardening, c4cae3436c)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `the cap uses the decoded bitmap's own bytes per pixel`() {
        // An RGBA_F16 decode is 8 bytes per pixel; sizing it as ARGB_8888 would double the budget.
        val source = mockk<Bitmap>(relaxed = true)
        every { source.width } returns 500
        every { source.height } returns 500
        every { source.byteCount } returns 500 * 500 * 8
        var requestedPixels = 0
        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createScaledBitmap(any(), any(), any(), any()) } answers {
                requestedPixels = secondArg<Int>() * thirdArg<Int>()
                mockk(relaxed = true)
            }

            capToBudget(source, position = 1)

            assertTrue(
                "8 bytes per pixel must fit the budget, got ${requestedPixels * 8}",
                requestedPixels * 8 <= MAX_BITMAP_BYTES
            )
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `five cards and the thumbnail stay under the notification bitmap limit`() {
        val thumbnailBytes = THUMBNAIL_PX * THUMBNAIL_PX * 4
        val total = MAX_CAROUSEL_CARDS * MAX_BITMAP_BYTES + thumbnailBytes

        assertTrue(
            "$total bytes must stay under $REMOTE_VIEWS_WARN_BYTES",
            total < REMOTE_VIEWS_WARN_BYTES
        )
        assertEquals("the card size is 2:1", TARGET_WIDTH_PX, TARGET_HEIGHT_PX * 2)
    }

    /**
     * Stub decode so the bounds pass reports [sourceWidth]×[sourceHeight] and the sampled pass
     * returns [decoded], recording the sample size it was asked for.
     */
    private fun stubSampledDecode(
        sourceWidth: Int,
        sourceHeight: Int,
        decoded: Bitmap,
        sampleSizes: MutableList<Int>
    ) {
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            val options = invocation.args[3] as BitmapFactory.Options
            if (options.inJustDecodeBounds) {
                options.outWidth = sourceWidth
                options.outHeight = sourceHeight
                null
            } else {
                sampleSizes.add(options.inSampleSize)
                decoded
            }
        }
    }

    @Test
    fun `a large image is downsampled while decoding, then cropped and scaled to the card`() {
        // 4000×3000 crops to 4000×2000; sampling by 8 gives 500×375, whose crop is 500×250.
        val sampleSizes = mutableListOf<Int>()
        val decoded = bitmapOf(500, 375)
        stubSampledDecode(4000, 3000, decoded, sampleSizes)
        val cropped = bitmapOf(500, 250)
        val scaled = bitmapOf().apply { every { byteCount } returns MAX_BITMAP_BYTES }
        val crops = mutableListOf<List<Int>>()
        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createBitmap(decoded, any(), any(), any(), any()) } answers {
                crops.add(invocation.args.drop(1).map { it as Int })
                cropped
            }
            every {
                Bitmap.createScaledBitmap(cropped, TARGET_WIDTH_PX, TARGET_HEIGHT_PX, any())
            } returns scaled

            val result = CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

            assertEquals(listOf(8), sampleSizes)
            assertEquals(
                "centered 2:1 crop of the sampled image",
                listOf(listOf(0, 62, 500, 250)),
                crops
            )
            assertTrue(result === scaled)
            io.mockk.verify { decoded.recycle() }
            io.mockk.verify { cropped.recycle() }
            io.mockk.verify(exactly = 0) { scaled.recycle() }
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `a portrait image is cropped to the middle of its height`() {
        val sampleSizes = mutableListOf<Int>()
        val decoded = bitmapOf(600, 1200)
        stubSampledDecode(600, 1200, decoded, sampleSizes)
        val cropped = bitmapOf(600, 300)
        val crops = mutableListOf<List<Int>>()
        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createBitmap(decoded, any(), any(), any(), any()) } answers {
                crops.add(invocation.args.drop(1).map { it as Int })
                cropped
            }
            every {
                Bitmap.createScaledBitmap(any(), any(), any(), any())
            } returns bitmapOf()

            CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

            // The 600×300 crop is under twice the target, so no sampling.
            assertEquals(listOf(1), sampleSizes)
            assertEquals(listOf(listOf(0, 450, 600, 300)), crops)
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `a small image at the card ratio is neither cropped nor scaled up`() {
        val sampleSizes = mutableListOf<Int>()
        val decoded = bitmapOf(200, 100)
        stubSampledDecode(200, 100, decoded, sampleSizes)
        mockkStatic(Bitmap::class)
        try {
            val result = CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

            assertTrue(result === decoded)
            io.mockk.verify(exactly = 0) {
                Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any())
            }
            io.mockk.verify(exactly = 0) { Bitmap.createScaledBitmap(any(), any(), any(), any()) }
            io.mockk.verify(exactly = 0) { decoded.recycle() }
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `an extreme aspect ratio decodes only the crop region, never the whole image`() {
        // 600×30000 crops to a centered 600×300; a whole decode would be 18M pixels (~72 MB).
        val regions = mutableListOf<Pair<List<Int>, Int>>()
        val decoder = stubRegionDecode(600, 30000, bitmapOf(), regions)

        val result = CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(listOf(listOf(0, 14850, 600, 15150) to 1), regions)
        assertTrue(result != null)
        io.mockk.verify(exactly = 0) {
            BitmapFactory.decodeByteArray(
                any(),
                any(),
                any(),
                match { !it.inJustDecodeBounds }
            )
        }
        io.mockk.verify { decoder.recycle() }
    }

    @Test
    fun `below Android 12 the region decoder opens through the non-shareable overload`() {
        // Below S, the three-argument newInstance does not exist; the deprecated four-argument
        // overload is used, with isShareable false since the bytes are not kept.
        setFinalStatic(Build.VERSION::class.java.getField("SDK_INT"), Build.VERSION_CODES.R)
        val regions = mutableListOf<Pair<List<Int>, Int>>()
        val decoder = stubRegionDecode(600, 30000, bitmapOf(), regions)
        @Suppress("DEPRECATION")
        every {
            BitmapRegionDecoder.newInstance(any<ByteArray>(), any(), any(), any())
        } returns decoder

        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(listOf(listOf(0, 14850, 600, 15150) to 1), regions)
        @Suppress("DEPRECATION")
        io.mockk.verify { BitmapRegionDecoder.newInstance(any<ByteArray>(), 0, any(), false) }
        io.mockk.verify(exactly = 0) {
            BitmapRegionDecoder.newInstance(any<ByteArray>(), any(), any())
        }
    }

    @Test
    fun `a large image decodes its crop region at the crop's sample size`() {
        // 4000×3000 crops to 4000×2000 at y=500; 4000×2000 samples by 8 to 500×250.
        val regions = mutableListOf<Pair<List<Int>, Int>>()
        stubRegionDecode(4000, 3000, bitmapOf(), regions)

        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(listOf(listOf(0, 500, 4000, 2500) to 8), regions)
    }

    @Test
    fun `without a region decoder the whole-image decode is held to the pixel budget`() {
        // No region decoder (the default stub): 600×30000 is 18M pixels, so the sample size is
        // raised from the crop's 1 to 4, giving 150×7500 = 1.1M pixels.
        val sampleSizes = mutableListOf<Int>()
        stubSampledDecode(600, 30000, bitmapOf(), sampleSizes)

        CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(listOf(4), sampleSizes)
    }

    @Test
    fun `a region that cannot be decoded falls back to the whole image`() {
        val regions = mutableListOf<Pair<List<Int>, Int>>()
        val decoder = stubRegionDecode(1024, 512, null, regions)
        every { decoder.decodeRegion(any(), any()) } throws IllegalArgumentException("bad region")
        val sampleSizes = mutableListOf<Int>()
        val whole = bitmapOf()
        stubSampledDecode(1024, 512, whole, sampleSizes)

        val result = CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl()))

        assertEquals(listOf(2), sampleSizes)
        assertTrue(result === whole)
        io.mockk.verify { decoder.recycle() }
    }

    @Test
    fun `sampleSizeForPixelBudget picks the smallest power of two within the budget`() {
        fun budget(width: Int, height: Int) =
            CarouselImageLoader.sampleSizeForPixelBudget(width, height, MAX_FULL_DECODE_PIXELS)

        assertEquals("exactly at the budget", 1, budget(2048, 1024))
        assertEquals("one column over", 2, budget(2049, 1024))
        assertEquals(4, budget(600, 30000))
        assertEquals(4, budget(4000, 4000))
    }

    @Test
    fun `a cropped card is cached so a card change reuses it`() {
        val sampleSizes = mutableListOf<Int>()
        val decoded = bitmapOf(1000, 1000)
        stubSampledDecode(1000, 1000, decoded, sampleSizes)
        val scaled = bitmapOf()
        mockkStatic(Bitmap::class)
        try {
            every {
                Bitmap.createBitmap(any<Bitmap>(), any(), any(), any(), any())
            } returns bitmapOf(1000, 500)
            every { Bitmap.createScaledBitmap(any(), any(), any(), any()) } returns scaled

            CarouselImageLoader.loadAll(TAG, listOf(card(1, downloadableUrl())))
            val again = CarouselImageLoader.loadAll(TAG, listOf(card(1, failingUrl())))

            assertTrue(
                "the cropped card is what gets cached",
                CarouselImageLoader.get(TAG, 1) === scaled
            )
            assertEquals(mapOf(1 to scaled), again)
            assertEquals("the second load never decodes", 1, sampleSizes.size)
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `capToBudget leaves a bitmap already under budget untouched`() {
        val source = mockk<Bitmap>(relaxed = true)
        every { source.byteCount } returns MAX_BITMAP_BYTES

        val capped = capToBudget(source, position = 1)

        assertTrue("an in-budget bitmap must be returned as-is", capped === source)
        io.mockk.verify(exactly = 0) { source.recycle() }
    }

    @Test
    fun `capToBudget scales and recycles an oversized bitmap`() {
        val source = mockk<Bitmap>(relaxed = true)
        every { source.width } returns 500
        every { source.height } returns 500
        every { source.byteCount } returns 1_000_000
        val scaled = mockk<Bitmap>(relaxed = true)
        every { scaled.width } returns 296
        every { scaled.height } returns 296
        every { scaled.byteCount } returns 296 * 296 * 4

        var requestedWidth = 0
        var requestedHeight = 0
        mockkStatic(Bitmap::class)
        try {
            every {
                Bitmap.createScaledBitmap(any(), any(), any(), any())
            } answers {
                requestedWidth = secondArg()
                requestedHeight = thirdArg()
                scaled
            }

            val capped = capToBudget(source, position = 1)

            assertTrue(capped === scaled)
            assertEquals("a 500×500 source shrinks to 296 wide", 296, requestedWidth)
            assertEquals("a 500×500 source shrinks to 296 tall", 296, requestedHeight)
            io.mockk.verify { source.recycle() }
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `capToBudget never asks for a zero-sized bitmap`() {
        // A very wide, very short source could round a scaled dimension to 0; the helper clamps
        // both dimensions to at least 1 so Bitmap.scale cannot throw.
        val source = mockk<Bitmap>(relaxed = true)
        every { source.width } returns 100_000
        every { source.height } returns 2
        // Above the budget, so the scale path runs.
        every { source.byteCount } returns 100_000 * 2 * 4
        val scaled = mockk<Bitmap>(relaxed = true)
        every { scaled.byteCount } returns 1024

        var requestedWidth = 0
        var requestedHeight = 0
        mockkStatic(Bitmap::class)
        try {
            every {
                Bitmap.createScaledBitmap(any(), any(), any(), any())
            } answers {
                requestedWidth = secondArg()
                requestedHeight = thirdArg()
                scaled
            }

            capToBudget(source, position = 1)

            assertTrue("width must be positive, got $requestedWidth", requestedWidth >= 1)
            assertTrue("height must be positive, got $requestedHeight", requestedHeight >= 1)
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Download limits (reviewer hardening, c4cae3436c)
    // ---------------------------------------------------------------------------------------

    /** A URL whose HTTP connection answers [status] with [bytes]. */
    private fun httpUrl(status: Int, bytes: ByteArray = byteArrayOf(1)): Pair<URL, HttpURLConnection> {
        val connection = mockk<HttpURLConnection>(relaxed = true).apply {
            every { responseCode } returns status
            every { getInputStream() } returns ByteArrayInputStream(bytes)
        }
        val url = mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns connection
        }
        return url to connection
    }

    @Test
    fun `a non-2xx response is skipped without reading the body`() {
        stubDecode()
        val (url, connection) = httpUrl(status = 404)

        assertNull(CarouselImageLoader.loadOne(TAG, card(1, url)))
        io.mockk.verify(exactly = 0) { connection.inputStream }
        io.mockk.verify { connection.disconnect() }
    }

    @Test
    fun `a redirect the connection did not follow is skipped`() {
        stubDecode()
        val (url, _) = httpUrl(status = 301)

        assertNull(CarouselImageLoader.loadOne(TAG, card(1, url)))
    }

    @Test
    fun `a 200 response is decoded and the connection is closed`() {
        val bitmap = stubDecode()
        val (url, connection) = httpUrl(status = 200)

        assertEquals(bitmap, CarouselImageLoader.loadOne(TAG, card(1, url)))
        io.mockk.verify { connection.disconnect() }
    }

    @Test
    fun `download sets connect and read timeouts on the connection`() {
        val connectTimeout = slot<Int>()
        val readTimeout = slot<Int>()
        val connection = mockk<URLConnection>(relaxed = true).apply {
            every { getInputStream() } returns ByteArrayInputStream(byteArrayOf(1))
            every { setConnectTimeout(capture(connectTimeout)) } returns Unit
            every { setReadTimeout(capture(readTimeout)) } returns Unit
        }
        val url = mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns connection
        }

        CarouselImageLoader.loadOne(TAG, card(1, url))

        assertEquals(SOCKET_TIMEOUT_MS, connectTimeout.captured)
        assertEquals(SOCKET_TIMEOUT_MS, readTimeout.captured)
    }

    @Test
    fun `a body over 5 MiB is rejected`() {
        // One byte past the cap; readBytes must abandon before decoding it. The decoder works, so
        // only the size check can make this return null.
        stubDecode()
        val tooBig = ByteArray(MAX_DOWNLOAD_BYTES + 1)

        val result = CarouselImageLoader.loadOne(TAG, card(1, downloadableUrl(tooBig)))

        assertNull("an oversized body must not produce a bitmap", result)
        assertNull(CarouselImageLoader.get(TAG, 1))
        assertEquals("an oversized body must never reach the decoder", 0, decodeCount)
    }

    @Test
    fun `a body exactly at 5 MiB is accepted`() {
        // Boundary: the cap is "greater than", not "greater than or equal".
        val bitmap = stubDecode()

        val result = CarouselImageLoader.loadOne(
            TAG,
            card(1, downloadableUrl(ByteArray(MAX_DOWNLOAD_BYTES)))
        )

        assertEquals(bitmap, result)
    }

    @Test
    fun `a zero-length read ends the body instead of spinning`() {
        // A broken stream that keeps reporting 0 (rather than -1) must terminate the loop. If it
        // spun, this call would never return and the test would time out.
        val zeroThenEof = mockk<InputStream>()
        var reads = 0
        every { zeroThenEof.read(any()) } answers {
            reads++
            if (reads <= 3) 0 else -1
        }
        val streamUrl = mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns mockk<URLConnection>(relaxed = true).apply {
                every { getInputStream() } returns zeroThenEof
            }
        }

        val result = CarouselImageLoader.loadOne(TAG, card(1, streamUrl))

        // The first non-positive read ends the body, so the stream is read exactly once.
        assertEquals("a 0-byte read must break the loop immediately", 1, reads)
        assertNull("no bytes means nothing to decode", result)
    }

    // ---------------------------------------------------------------------------------------
    // Per-card isolation and log hygiene (reviewer hardening, c4cae3436c)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `loadAll keeps the other cards when one download fails`() {
        val bitmap = stubDecode()

        val result = CarouselImageLoader.loadAll(
            TAG,
            listOf(card(1, downloadableUrl()), card(2, failingUrl()), card(3, downloadableUrl()))
        )

        assertEquals("cards 1 and 3 must survive card 2's failure", setOf(1, 3), result.keys)
        assertEquals(bitmap, result[1])
        assertEquals(bitmap, result[3])
    }

    @Test
    fun `loadAll keeps the other cards when one image cannot be decoded`() {
        // Card 1 decodes; card 2's bounds pass reports an unusable size. Position is keyed off the
        // sampled options, so a single stub serves both cards without any call ordering.
        val bitmap = bitmapOf()
        val undecodable = mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns mockk<URLConnection>(relaxed = true).apply {
                // A body whose first byte identifies the undecodable card.
                every { getInputStream() } returns ByteArrayInputStream(byteArrayOf(2))
            }
        }
        val decodable = mockk<URL>(relaxed = true).apply {
            every { protocol } returns "https"
            every { openConnection() } returns mockk<URLConnection>(relaxed = true).apply {
                every { getInputStream() } returns ByteArrayInputStream(byteArrayOf(1))
            }
        }
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            val bytes = firstArg<ByteArray>()
            val options = invocation.args[3] as BitmapFactory.Options
            if (options.inJustDecodeBounds) {
                options.outWidth = if (bytes.first() == 2.toByte()) -1 else 1024
                options.outHeight = if (bytes.first() == 2.toByte()) -1 else 512
                null
            } else {
                bitmap
            }
        }

        val result = CarouselImageLoader.loadAll(
            TAG,
            listOf(card(1, decodable), card(2, undecodable))
        )

        assertEquals("only the decodable card should survive", setOf(1), result.keys)
    }

    @Test
    fun `a failed download logs the scheme but never the URL`() {
        val secretHost = "cdn.secret-host.example.com"
        val url = mockk<URL>(relaxed = true)
        every { url.protocol } returns "https"
        every { url.host } returns secretHost
        every { url.toString() } returns "https://$secretHost/card.png"
        every { url.toExternalForm() } returns "https://$secretHost/card.png"
        every { url.openConnection() } throws IOException(
            "failed reading https://$secretHost/card.png"
        )

        val messages = mutableListOf<String>()
        val throwables = mutableListOf<Throwable?>()
        every { spyLog.warning(any(), any()) } answers {
            messages.add(firstArg())
            throwables.add(secondArg())
        }

        CarouselImageLoader.loadOne(TAG, card(1, url))

        // The warning names the position and scheme, and passes no throwable (whose message could
        // embed the URL).
        assertTrue("expected a warning, got $messages", messages.isNotEmpty())
        val warning = messages.first()
        assertTrue(
            "should name the card position: $warning",
            warning.contains("card 1", ignoreCase = true)
        )
        assertTrue("should name the scheme: $warning", warning.contains("scheme: https"))
        assertTrue("must not log the host: $warning", !warning.contains(secretHost))
        assertTrue("must not pass a throwable", throwables.all { it == null })
    }

    /**
     * The installed fake cache mock, so a test can override one method. Actions on it mutate the
     * same [entries] map as the other stubs.
     */
    @Suppress("UNCHECKED_CAST")
    private fun cacheMock(): LruCache<Any?, Any?> =
        CarouselImageLoader::class.java.getDeclaredField("cache").let { field ->
            field.isAccessible = true
            field.get(null) as LruCache<Any?, Any?>
        }
}
