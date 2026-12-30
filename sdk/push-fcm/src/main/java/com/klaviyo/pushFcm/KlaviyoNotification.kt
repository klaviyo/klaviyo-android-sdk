package com.klaviyo.pushFcm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.WorkerThread
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import com.google.firebase.messaging.RemoteMessage
import com.klaviyo.analytics.linking.DeepLinking
import com.klaviyo.core.Constants
import com.klaviyo.core.Registry
import com.klaviyo.core.config.getManifestBoolean
import com.klaviyo.core.utils.activityResolved
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.ActionButton
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCardAction
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.actionButtons
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.appendActionButtonExtras
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.appendCarouselCardExtras
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.appendKlaviyoExtras
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.body
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselBody
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselCards
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselTitle
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.channel_description
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.channel_id
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.channel_importance
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.channel_name
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.deepLink
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.getColor
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.getSmallIcon
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.imageUrl
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoNotification
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.notificationCount
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.notificationPriority
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.notificationTag
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.sound
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.title
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.webUrl
import com.klaviyo.pushFcm.carousel.CarouselConstants
import com.klaviyo.pushFcm.carousel.CarouselImageLoader
import com.klaviyo.pushFcm.carousel.CarouselNotificationBuilder
import com.klaviyo.pushFcm.carousel.CarouselStateStore
import java.net.URL
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class KlaviyoNotification(private val message: RemoteMessage) {
    /**
     * Constants and extension properties
     *
     * NOTE: We always send data-only messages, so all the payload keys are of our choosing.
     *  For consistency, I've chosen to mostly shadow the FCM notification object keys though.
     *
     * See [KlaviyoRemoteMessage] where accessors are defined as extension properties [RemoteMessage]
     */
    companion object {
        internal const val CHANNEL_ID_KEY = "channel_id"
        internal const val CHANNEL_NAME_KEY = "channel_name"
        internal const val CHANNEL_DESCRIPTION_KEY = "channel_description"
        internal const val CHANNEL_IMPORTANCE_KEY = "channel_importance"
        internal const val SMALL_ICON_KEY = "small_icon"
        internal const val TITLE_KEY = "title"
        internal const val BODY_KEY = "body"
        internal const val URL_KEY = Constants.URL_PARAMETER
        internal const val IMAGE_KEY = "image_url"
        internal const val SOUND_KEY = "sound"
        internal const val COLOR_KEY = "color"
        internal const val NOTIFICATION_COUNT_KEY = "notification_count"
        internal const val NOTIFICATION_PRIORITY = "notification_priority"
        internal const val NOTIFICATION_TAG = "notification_tag"
        internal const val KEY_VALUE_PAIRS_KEY = Constants.KEY_VALUE_PAIRS
        internal const val ACTION_BUTTONS_KEY = Constants.ACTION_BUTTONS_PARAMETER
        internal const val WEB_URL_KEY = Constants.WEB_URL_PARAMETER

        /**
         * How long to wait for a rich-push image download before displaying without it.
         * Carousel cards use their own shared budget, `CarouselConstants.CAROUSEL_DOWNLOAD_BUDGET_MS`.
         */
        internal const val DOWNLOAD_TIMEOUT_MS = 5_000
        private const val ACTION_REQUEST_CODE_OFFSET = 1

        /**
         * @see Constants.NOTIFICATION_ID
         */
        private const val NOTIFICATION_ID = Constants.NOTIFICATION_ID

        /**
         * Get an integer ID to associate with a notification or its pending intent
         * The notification system service will de-dupe on this if we get a null
         * notification tag from the payload
         *
         * NOTE: The FCM SDK also uses a timestamp to construct its integer IDs
         */
        private fun generateId() = Registry.clock.currentTimeMillis().toInt()
    }

    /**
     * Check if the app has notification permission
     *
     * NOTE: Extracted to a separate function to facilitate testing
     *
     * @param context
     * @return Whether notification permission is granted
     */
    @SuppressLint("InlinedApi")
    internal fun hasNotificationPermission(context: Context): Boolean = ActivityCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED

    /**
     * Formats and displays a notification based on the remote message data payload
     *
     * NOTE: This verifies the origin of the message and the permission state for notifications
     *  so it will return false if notification permission is not enabled or the remote message
     *  is not a notification payload that originated from Klaviyo
     *
     * @param context
     * @return Whether a message was displayed
     */
    @WorkerThread
    @Suppress("MissingPermission")
    fun displayNotification(context: Context): Boolean {
        if (!message.isKlaviyoNotification || !hasNotificationPermission(context)) {
            return false
        }

        createNotificationChannel(context)

        val notificationTag = message.notificationTag ?: generateId().toString()
        val cards = message.carouselCards

        if (cards == null) {
            val notification = buildNotification(context, notificationTag)
            message.imageUrl?.applyToNotification(builder = notification)
            post(context, notificationTag, notification)
            return true
        }

        // A body tap auto-cancels the notification without firing its delete intent, so drop
        // state left by carousels that are no longer showing before adding this one.
        CarouselStateStore.pruneInactive(context)
        // The UID names this carousel's generation: its images are cached under it, and a re-send
        // that reuses the tag gets a new one. The carousel being replaced keeps its own index and
        // images until this one is posted, so its arrows still work during the download.
        val notificationUid = UUID.randomUUID().toString()
        val loaded = CarouselImageLoader.loadAll(notificationUid, cards)
        if (loaded.size < CarouselConstants.MIN_CAROUSEL_CARDS) {
            // Too few images to page through: show the standard title, body and buttons instead,
            // like an older SDK would.
            Registry.log.warning(
                "Only ${loaded.size} of ${cards.size} carousel card images loaded; " +
                    "showing a standard notification"
            )
            CarouselImageLoader.evict(notificationUid)
            val fallback = buildNotification(context, notificationTag, standardOnly = true)
            // Post through the store anyway, so the tag now belongs to this push's UID. An arrow
            // tap from a carousel this replaces, still downloading its image, then finds itself
            // replaced and drops its re-post instead of covering the fallback.
            CarouselStateStore.replace(context, notificationTag, notificationUid) {
                post(context, notificationTag, fallback)
            }?.let(CarouselImageLoader::evict)
            return true
        }
        val notification = buildNotification(
            context,
            notificationTag,
            notificationUid = notificationUid
        )
        CarouselStateStore.replace(context, notificationTag, notificationUid) {
            post(context, notificationTag, notification)
        }?.let(CarouselImageLoader::evict)

        return true
    }

    @Suppress("MissingPermission") // Checked by hasNotificationPermission() in displayNotification.
    private fun post(context: Context, tag: String, notification: NotificationCompat.Builder) =
        NotificationManagerCompat
            .from(context)
            .notify(tag, NOTIFICATION_ID, notification.build())

    /**
     * Creates notification channel if one doesn't exist yet
     *
     * NOTE: Uses Compat library for backward compatibility since channels were only added in Oreo
     */
    private fun createNotificationChannel(context: Context) {
        NotificationManagerCompat
            .from(context)
            .createNotificationChannel(
                NotificationChannelCompat.Builder(message.channel_id, message.channel_importance)
                    .setName(message.channel_name)
                    .setDescription(message.channel_description)
                    .build()
            )
    }

    /**
     * Build a [Notification] instance based on the [RemoteMessage] payload
     *
     * @param context
     * @param notificationTag The tag this notification is posted under.
     * @param requestCodeBase Base for the notification's PendingIntent request codes. A re-post
     *  passes the original so `FLAG_UPDATE_CURRENT` replaces its tokens instead of adding new ones.
     *  Null (the default) generates a fresh base.
     * @param notificationUid The per-notification dedup uid. A re-post passes the original so the
     *  opened-push dedupe key survives arrow taps. Null (the default) mints a new uid.
     * @param carouselIndex The 0-based card to display for a carousel push; ignored otherwise.
     * @param carouselSender The FCM sender to stamp on the carousel's arrow intents. A re-post
     *  passes the sender it received, because the `RemoteMessage` it rebuilds cannot carry `from`
     *  (the `Builder(String)` argument is the `to` field). Defaults to [RemoteMessage.getFrom] for
     *  the first post.
     * @param carouselPostedAt The carousel's first-post time. A re-post passes the time it received
     *  so the notification keeps its timestamp and shade position. Null (the default) uses now.
     * @param isCarouselRepost True only when the carousel receiver re-posts after an arrow tap.
     *  A re-post updates the notification silently; a first post, including a re-send that reuses
     *  `notification_tag`, alerts like any other push.
     * @param standardOnly True to build the standard notification even for a carousel push, used
     *  when too few card images loaded to show a carousel.
     * @return [Notification.Builder] to display
     */
    internal fun buildNotification(
        context: Context,
        notificationTag: String,
        requestCodeBase: Int? = null,
        notificationUid: String? = null,
        carouselIndex: Int = 0,
        carouselSender: String? = null,
        carouselPostedAt: Long? = null,
        isCarouselRepost: Boolean = false,
        standardOnly: Boolean = false
    ): NotificationCompat.Builder {
        // null means "generate"; resolved here rather than in a default expression so a mocked
        // Registry.clock is never touched while a caller (or test) records the call.
        val resolvedRequestCodeBase = requestCodeBase ?: generateId()
        val resolvedNotificationUid = notificationUid ?: UUID.randomUUID().toString()
        // Only the first post reads the message; a re-post's rebuilt message has no `from`, so it
        // supplies the sender it received to keep the extra stable across hops.
        val resolvedCarouselSender = carouselSender ?: message.from
        // When the host opts into automatic push tracking, taps route through
        // KlaviyoTrampolineActivity so it can call handlePush itself.
        // Read the flag from the build-time context, not Registry.config, since FCM can build a
        // notification before Klaviyo.initialize runs (e.g. init in an Activity, not Application).
        val autoTracking = context.getManifestBoolean(
            KlaviyoPushService.METADATA_AUTOMATIC_PUSH_OPEN_TRACKING,
            false
        )
        val cards = message.carouselCards.takeUnless { standardOnly }
        val builder = NotificationCompat.Builder(context, message.channel_id)
            .setSmallIcon(message.getSmallIcon(context))
            .also { message.getColor(context)?.let { color -> it.setColor(color) } }
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setSound(message.sound)
            .setNumber(message.notificationCount)
            .setPriority(message.notificationPriority)
            .setAutoCancel(true)

        if (cards == null) {
            // Standard push, unchanged: content intent from the payload, BigTextStyle, actions.
            builder
                .setContentIntent(
                    makePendingIntent(
                        context,
                        resolvedRequestCodeBase,
                        autoTracking,
                        resolvedNotificationUid
                    )
                )
                .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
                .addActionButtons(
                    context,
                    resolvedRequestCodeBase,
                    notificationTag,
                    autoTracking,
                    resolvedNotificationUid
                )
            return builder
        }

        // Carousel push: the body tap opens the current card's own destination and stamps the
        // card's position, title, action and link for `$opened_push`. A card deep link also rides
        // as [Constants.CAROUSEL_CARD_LINK_EXTRA], so
        // `Klaviyo.getKlaviyoDeepLink` still finds it when no activity resolves the link and the
        // host is launched without intent data. Arrows are RemoteViews click targets, not actions.
        val card = cards.getOrNull(carouselIndex.coerceIn(0, cards.lastIndex))
        val contentIntent = makePendingIntent(
            context,
            resolvedRequestCodeBase,
            autoTracking,
            resolvedNotificationUid,
            destination = card?.action,
            extras = {
                if (card != null) {
                    appendCarouselCardExtras(card)
                    val link = card.action as? CarouselCardAction.DeepLink
                    if (link != null) {
                        putExtra(Constants.CAROUSEL_CARD_LINK_EXTRA, link.uri.toString())
                    } else {
                        // Any card without a deep link (Open App, or a web URL opened in the
                        // browser). The payload's own url is still copied onto this intent for
                        // analytics, but it is not where this card leads, so say so explicitly.
                        putExtra(Constants.CAROUSEL_CARD_NO_LINK_EXTRA, "true")
                    }
                }
            },
            // A carousel re-post reuses the same request code and a filterEquals intent (extras
            // are not compared), so without UPDATE_CURRENT getActivity would hand back the stale
            // token still carrying the previously shown card's destination and position.
            flags = PendingIntent.FLAG_IMMUTABLE or
                PendingIntent.FLAG_ONE_SHOT or
                PendingIntent.FLAG_UPDATE_CURRENT
        )
        // The standard title and body may be fallback text; a rendering carousel shows its own,
        // which also covers the header, lock screen and heads-up text the custom views don't draw.
        builder
            .setContentTitle(message.carouselTitle)
            .setContentText(message.carouselBody)
        // An arrow tap re-posts silently. A first post doesn't set this, so a re-send that reuses
        // `notification_tag` still alerts like a standard push.
        builder.setOnlyAlertOnce(isCarouselRepost)
        return builder
            .addActionButtons(
                context,
                resolvedRequestCodeBase,
                notificationTag,
                autoTracking,
                resolvedNotificationUid
            )
            .also {
                CarouselNotificationBuilder.apply(
                    builder = it,
                    context = context,
                    message = message,
                    cards = cards,
                    index = carouselIndex,
                    tag = notificationTag,
                    notificationUid = resolvedNotificationUid,
                    requestCodeBase = resolvedRequestCodeBase,
                    sender = resolvedCarouselSender,
                    postedAt = carouselPostedAt ?: Registry.clock.currentTimeMillis(),
                    contentIntent = contentIntent
                )
            }
    }

    private fun URL.applyToNotification(builder: NotificationCompat.Builder) {
        val executor = Executors.newCachedThreadPool()
        var task: Future<Bitmap>? = null
        try {
            task = executor.submit<Bitmap> {
                // Start the download
                val bytes: ByteArray = openStream().use { connectionInputStream ->
                    connectionInputStream.readBytes()
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            // Await the image download with a timeout
            val bitmap = task.get(DOWNLOAD_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)

            // If completed, add the bitmap as the largeIcon (collapsed) and bigPicture (expanded)
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(bitmap)
                    .bigLargeIcon(null as Bitmap?)
            )
        } catch (e: ExecutionException) {
            Registry.log.warning("Image download failed: ${e.cause}", e)
        } catch (e: InterruptedException) {
            Registry.log.warning("Image download interrupted: ${e.cause}", e)
            Thread.currentThread().interrupt()
        } catch (e: TimeoutException) {
            // Note: we could continue the download but allow the notification to display
            // This would require also cancelling the download if the user taps on the notification
            // The behavior in this method is the same as FCM notification messages.
            Registry.log.warning("Image download timed out at ${DOWNLOAD_TIMEOUT_MS}ms", e)
        } finally {
            task?.cancel(true)
            executor.shutdown()
        }
    }

    /**
     * Create "pending" intent for the notification: essentially a token that
     * grants another service the ability to invoke a specific intent against our app
     * This configuration is effectively the same as how FCM notification builder does it.
     * https://developer.android.com/reference/android/app/PendingIntent
     *
     * It contains the action intent that will be invoked when the notification is clicked
     * This builder logic mimics the behavior from the FCM SDK notification handler
     *
     * @param destination Optional explicit tap destination. Null (the default) keeps the
     *  payload's own `url`/`web_url` precedence; a carousel card supplies its own action here.
     * @param extras Optional block applied to the tap intent, e.g. to stamp a card position.
     * @param flags The `PendingIntent` flags. Defaults to today's one-shot token; a carousel
     *  re-post adds `FLAG_UPDATE_CURRENT` so the existing token's extras are replaced with the
     *  newly displayed card's.
     * @return [PendingIntent]
     */
    private fun makePendingIntent(
        context: Context,
        requestCode: Int,
        autoTracking: Boolean,
        notificationUid: String,
        destination: CarouselCardAction? = null,
        extras: Intent.() -> Unit = {},
        flags: Int = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
    ) =
        PendingIntent.getActivity(
            context,
            requestCode,
            makeOpenedIntent(context, autoTracking, notificationUid, destination, extras),
            flags
        )

    /**
     * Create the appropriate intent to send when the notification is tapped.
     * Routes a deep link within the host app if `url` is present, otherwise opens the
     * default browser with `web_url`, otherwise falls back to launching the app.
     *
     * When both `url` (deep link) and `web_url` are present, the deep link wins so the
     * user stays in the host app. The composer UI enforces a single action type at
     * creation, so this is only reachable via direct API calls or test tooling — we
     * warn so the misconfiguration is debuggable.
     *
     * @param destination Optional explicit tap destination that overrides the payload's own
     *  `url`/`web_url`. Null (the default) preserves the standard-push behaviour above; a carousel
     *  card passes its own action so a tap opens that card's link. [CarouselCardAction.OpenApp]
     *  forces the plain-launch branch.
     * @param extras Optional block applied to the returned intent, after the standard Klaviyo
     *  extras, so a carousel card can stamp its position.
     */
    private fun makeOpenedIntent(
        context: Context,
        autoTracking: Boolean,
        notificationUid: String,
        destination: CarouselCardAction? = null,
        extras: Intent.() -> Unit = {}
    ): Intent? {
        var deepLink: Uri? = null
        var webUrl: String? = null
        when (destination) {
            null -> {
                deepLink = message.deepLink
                webUrl = message.webUrl

                if (deepLink != null && webUrl != null) {
                    Registry.log.warning(
                        "Both url and web_url are present; url (deep link) takes precedence and web_url is ignored."
                    )
                }
            }
            is CarouselCardAction.DeepLink -> deepLink = destination.uri
            is CarouselCardAction.OpenUrl -> webUrl = destination.uri.toString()
            CarouselCardAction.OpenApp -> Unit // Plain launch: both destinations stay null.
        }

        if (deepLink != null) {
            // With automatic tracking on, route through the trampoline carrying the deep link as
            // intent data so it calls handlePush; otherwise target the host directly as before.
            // The trampoline resolves the link itself when the tap happens, rather than here at
            // build time.
            val intent = if (autoTracking) {
                KlaviyoTrampolineActivity.forDestination(context, deepLink)
            } else {
                makeResolvedDeepLinkIntent(
                    context,
                    deepLink,
                    "Push message contained unsupported deep link (scheme: ${deepLink.scheme})"
                )
            }
            return intent?.apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(Constants.NOTIFICATION_UID_EXTRA, notificationUid)
                appendKlaviyoExtras(message)
                extras()
            }
        }

        if (webUrl != null) {
            // Route through the trampoline so handlePush tracks $opened_push
            // and dismisses the notification — the browser would otherwise swallow the intent.
            return KlaviyoTrampolineActivity.forBrowserUrl(context, webUrl).apply {
                putExtra(Constants.NOTIFICATION_UID_EXTRA, notificationUid)
                appendKlaviyoExtras(message)
                extras()
            }
        }

        // Plain open: route through the trampoline when auto-tracking, else launch the host directly.
        val intent = if (autoTracking) {
            KlaviyoTrampolineActivity.forDestination(context)
        } else {
            DeepLinking.makeLaunchIntent(context)
        }
        return intent?.apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(Constants.NOTIFICATION_UID_EXTRA, notificationUid)
            appendKlaviyoExtras(message)
            extras()
        }
    }

    /**
     * Parse action buttons from message data and add them to the notification
     *
     * Expected format (iOS-aligned):
     * [{"id":"...", "label":"...", "action":"deep_link|open_app|open_url", "url":"..."}]
     *
     * Supported action types:
     * - "deep_link": Opens app with deep link or URL
     * - "open_app": Opens app
     * - "open_url": Opens URL in default browser
     *
     * Note: Icons are not supported on Android (iOS only).
     */
    private fun NotificationCompat.Builder.addActionButtons(
        context: Context,
        requestCodeBase: Int,
        notificationTag: String,
        autoTracking: Boolean,
        notificationUid: String
    ): NotificationCompat.Builder {
        val actionButtons = message.actionButtons ?: return this

        // Parser has already validated and limited buttons to MAX_ACTION_BUTTONS
        actionButtons.forEachIndexed { index, button ->
            // request codes need to be unique, add index + offset to generate unique code
            // offset required due to zero index, so body and first button have unique codes
            val requestCode = requestCodeBase + index + ACTION_REQUEST_CODE_OFFSET
            val action = createButtonAction(
                context,
                index,
                requestCode,
                button,
                notificationTag,
                autoTracking,
                notificationUid
            )
                ?: return@forEachIndexed
            addAction(action)

            val (actionType, destination) = when (button) {
                is ActionButton.DeepLink -> ActionButton.DISPLAY_NAME_DEEP_LINK to " (scheme: ${button.url.toUri().scheme})"
                is ActionButton.OpenUrl -> ActionButton.DISPLAY_NAME_OPEN_URL to " (scheme: ${button.url.toUri().scheme})"
                is ActionButton.OpenApp -> ActionButton.DISPLAY_NAME_OPEN_APP to ""
            }
            Registry.log.verbose(
                "Added action button $index: '${button.label}' ($actionType)$destination"
            )
        }
        return this
    }

    /**
     * Create a notification action that either opens the app or navigates to a deep link
     */
    private fun createButtonAction(
        context: Context,
        index: Int,
        requestCode: Int,
        button: ActionButton,
        notificationTag: String,
        autoTracking: Boolean,
        notificationUid: String
    ): NotificationCompat.Action? {
        val intent = when (button) {
            is ActionButton.DeepLink -> {
                val uri = button.url.toUri()
                // With auto-tracking on, route through the trampoline carrying the deep link as
                // intent data so it calls handlePush; otherwise target the host directly as before.
                if (autoTracking) {
                    KlaviyoTrampolineActivity.forDestination(context, uri)
                } else {
                    makeResolvedDeepLinkIntent(
                        context,
                        uri,
                        "Action button $index contained unsupported deep link (scheme: ${uri.scheme})"
                    )
                }
            }
            is ActionButton.OpenUrl -> {
                // Route through the trampoline so handlePush tracks $opened_push
                // and dismisses the notification — the browser would otherwise swallow the intent.
                KlaviyoTrampolineActivity.forBrowserUrl(context, button.url)
            }
            is ActionButton.OpenApp -> {
                if (autoTracking) {
                    KlaviyoTrampolineActivity.forDestination(context)
                } else {
                    DeepLinking.makeLaunchIntent(context)
                }
            }
        }?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Constants.NOTIFICATION_TAG_EXTRA, notificationTag)
            putExtra(Constants.NOTIFICATION_UID_EXTRA, notificationUid)
        }?.appendKlaviyoExtras(message)
            ?.appendActionButtonExtras(button)

        if (intent == null) {
            Registry.log.warning(
                "Action button $index could not be created: no launch intent found for host app"
            )
            return null
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Action(
            0, // No icon (icons not supported on Android)
            button.label,
            pendingIntent
        )
    }

    private fun makeResolvedDeepLinkIntent(
        context: Context,
        deepLink: Uri,
        errorMessage: String
    ): Intent? = DeepLinking.makeDeepLinkIntent(deepLink, context)
        .takeIf { it.activityResolved(context) }
        ?: DeepLinking.makeLaunchIntent(context).also {
            Registry.log.error(errorMessage)
        }
}
