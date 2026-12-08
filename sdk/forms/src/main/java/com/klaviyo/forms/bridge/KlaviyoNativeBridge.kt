package com.klaviyo.forms.bridge

import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.core.net.toUri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.analytics.linking.DeepLinking
import com.klaviyo.analytics.networking.ApiClient
import com.klaviyo.core.Registry
import com.klaviyo.core.auth.AuthTokenManager
import com.klaviyo.core.config.Clock
import com.klaviyo.core.utils.AdvancedAPI
import com.klaviyo.core.utils.hasAllowedOpenUrlScheme
import com.klaviyo.core.utils.startActivityIfResolved
import com.klaviyo.forms.FormDisplayGate
import com.klaviyo.forms.FormDisplayReply
import com.klaviyo.forms.FormLifecycleEvent
import com.klaviyo.forms.FormLifecycleHandler
import com.klaviyo.forms.FormWillDisplay
import com.klaviyo.forms.bridge.NativeBridgeMessage.Abort
import com.klaviyo.forms.bridge.NativeBridgeMessage.FormDisappeared
import com.klaviyo.forms.bridge.NativeBridgeMessage.FormWillAppear
import com.klaviyo.forms.bridge.NativeBridgeMessage.FormWillOpenQuery
import com.klaviyo.forms.bridge.NativeBridgeMessage.FormsDataLoaded
import com.klaviyo.forms.bridge.NativeBridgeMessage.FormsPreviewEnded
import com.klaviyo.forms.bridge.NativeBridgeMessage.HandShook
import com.klaviyo.forms.bridge.NativeBridgeMessage.JsReady
import com.klaviyo.forms.bridge.NativeBridgeMessage.OpenDeepLink
import com.klaviyo.forms.bridge.NativeBridgeMessage.RefreshJwt
import com.klaviyo.forms.bridge.NativeBridgeMessage.TrackAggregateEvent
import com.klaviyo.forms.bridge.NativeBridgeMessage.TrackProfileEvent
import com.klaviyo.forms.presentation.PresentationManager
import com.klaviyo.forms.preview.FormsPreviewTokenStore
import com.klaviyo.forms.webview.WebViewClient

/**
 * An instance of this class is injected into a [com.klaviyo.forms.webview.KlaviyoWebView] as a global property
 * on the window. It receives and interprets messages from klaviyo.js over the native bridge
 */
internal class KlaviyoNativeBridge : NativeBridge {

    /**
     * This is the name that will be used to access the bridge from JS, i.e. window.KlaviyoNativeBridge
     */
    override val name = "KlaviyoNativeBridge"

    /**
     * The allowed origin for the webview content and bridge
     */
    override val allowedOrigin: Set<String> get() = setOf(Registry.config.baseUrl)

    /**
     * Handshake data indicating the message types/versions that the SDK supports receiving over the NativeBridge
     */
    override val handshake: List<HandshakeSpec> = NativeBridgeMessage.handShakeData

    /**
     * When [WEB_MESSAGE_LISTENER] is supported, messages sent over the Native Bridge from JS are received here
     */
    override fun onPostMessage(
        view: WebView,
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
        replyProxy: JavaScriptReplyProxy
    ) = message.data?.let { postMessage(it) } ?: run {
        Registry.log.warning("Received null message from webview")
    }

    /**
     * When [WEB_MESSAGE_LISTENER] is NOT supported, messages sent over the Native Bridge from JS are received here
     */
    @JavascriptInterface
    override fun postMessage(message: String) {
        try {
            val bridgeMessage = NativeBridgeMessage.decodeWebviewMessage(message)
            Registry.log.debug("JS interface postMessage ${bridgeMessage::class.simpleName}")
            when (bridgeMessage) {
                JsReady -> jsReady()
                HandShook -> handShook()
                FormsDataLoaded -> Registry.get<WebViewClient>().onFormsDataLoaded()
                is FormWillAppear -> show(bridgeMessage)
                is TrackAggregateEvent -> createAggregateEvent(bridgeMessage)
                is TrackProfileEvent -> createProfileEvent(bridgeMessage)
                is OpenDeepLink -> openCtaUrl(bridgeMessage)
                is FormDisappeared -> close(bridgeMessage)
                is FormWillOpenQuery -> queryFormDisplay(bridgeMessage)
                is Abort -> abort(bridgeMessage.reason)
                RefreshJwt -> refreshJwt()
                is FormsPreviewEnded -> formsPreviewEnded(bridgeMessage)
            }
        } catch (e: Exception) {
            Registry.log.error("Failed to relay webview message")
        }
    }

    /**
     * Notify the client that the local JS scripts are loaded
     */
    private fun jsReady() = Registry.get<WebViewClient>().onLocalJsReady()

    /**
     * Notify the client that the handshake has completed
     */
    private fun handShook() = Registry.get<WebViewClient>().onJsHandshakeCompleted()

    /**
     * Notify the client that the webview should be shown
     */
    private fun show(bridgeMessage: FormWillAppear) {
        Registry.get<PresentationManager>().present(bridgeMessage.formId, bridgeMessage.layout)

        if (bridgeMessage.formId.isEmpty() || bridgeMessage.formName.isEmpty()) {
            Registry.log.warning(
                "FormWillAppear missing required fields, skipping lifecycle callback"
            )
            return
        }

        invokeFormLifecycleHandler(
            FormLifecycleEvent.FormShown(bridgeMessage.formId, bridgeMessage.formName)
        )
    }

    /**
     * Handle a [TrackAggregateEvent] message by creating an API call
     */
    private fun createAggregateEvent(message: TrackAggregateEvent) =
        Registry.get<ApiClient>().enqueueAggregateEvent(message.payload)

    /**
     * Handle a [TrackProfileEvent] message by creating an API call
     */
    private fun createProfileEvent(message: TrackProfileEvent) =
        Klaviyo.createEvent(message.event)

    /**
     * Handle an [OpenDeepLink] message by opening its URL. Both in-app deep links and external
     * web/system URLs arrive here; [OpenDeepLink.openExternally] — not the scheme — decides how to
     * open, preserving the marketer's chosen CTA action.
     *
     * When [OpenDeepLink.openExternally] is false, the URL is routed as an in-app deep link (like a
     * notification deep link). There is a brief window between our overlay activity pausing and the
     * next activity resuming; [DeepLinking.handleDeepLink] alleviates that race by postponing until
     * the next activity resumes if the current activity is null.
     *
     * When true, the URL is routed to its external handler via a non-package-scoped intent —
     * a browser for `http`/`https`, or the mail, dialer, or SMS app for
     * `mailto:`/`tel:`/`sms:`/`smsto:` — bypassing any registered deep link handler and mirroring
     * [com.klaviyo.forms.webview.KlaviyoWebViewClient.shouldOverrideUrlLoading]. The `NEW_TASK` intent
     * launches independently of the overlay activity, so no grace period is needed. The scheme is
     * checked via [com.klaviyo.core.utils.hasAllowedOpenUrlScheme] first — the same allowlist gate
     * applied to push's `open_url`/`web_url` fields (see [com.klaviyo.pushFcm.KlaviyoRemoteMessage],
     * PUSH-834) — to avoid routing dangerous or unintended URIs (e.g. `intent:`, `javascript:`,
     * `file:`). The intent is built by [DeepLinking.makeExternalIntent], shared with the push
     * `open_url` path.
     *
     * Fires [FormLifecycleEvent.FormCtaClicked] after dispatch, with the URL carried in
     * [FormLifecycleEvent.FormCtaClicked.deepLinkUrl].
     */
    private fun openCtaUrl(message: OpenDeepLink) {
        val uri = message.route?.toUri()

        if (uri == null) {
            Registry.log.warning("Form CTA with no Android route configured: ${message.formId}")
            return
        }

        if (message.openExternally) {
            if (!uri.hasAllowedOpenUrlScheme()) {
                Registry.log.warning(
                    "Form CTA external url has a scheme not in the allowed list " +
                        "('${uri.scheme}'); ignoring."
                )
                return
            }

            DeepLinking.makeExternalIntent(uri).startActivityIfResolved(
                Registry.config.applicationContext
            )
        } else {
            DeepLinking.handleDeepLink(uri)
        }

        if (message.formId.isEmpty() || message.formName.isEmpty()) {
            Registry.log.warning(
                "OpenDeepLink missing required fields, skipping lifecycle callback"
            )
            return
        }

        invokeFormLifecycleHandler(
            FormLifecycleEvent.FormCtaClicked(
                formId = message.formId,
                formName = message.formName,
                buttonLabel = message.buttonLabel,
                deepLinkUrl = uri
            )
        )
    }

    /**
     * Instruct presentation manager to dismiss the form overlay activity.
     */
    private fun close(bridgeMessage: FormDisappeared) {
        Registry.get<PresentationManager>().dismiss()

        if (bridgeMessage.formId.isEmpty() || bridgeMessage.formName.isEmpty()) {
            Registry.log.warning(
                "FormDisappeared missing required fields, skipping lifecycle callback"
            )
            return
        }

        invokeFormLifecycleHandler(
            FormLifecycleEvent.FormDismissed(bridgeMessage.formId, bridgeMessage.formName)
        )
    }

    @OptIn(AdvancedAPI::class)
    private fun queryFormDisplay(message: FormWillOpenQuery) {
        val formId = message.formId
        val originatingWebView = Registry.getOrNull<WebViewClient>()?.getWebView() ?: return

        if (formId.isEmpty()) {
            Registry.log.warning("formWillOpenQuery received with empty formId")
        }

        fun sendContinuation(allowed: Boolean) {
            if (Registry.getOrNull<WebViewClient>()?.getWebView() === originatingWebView) {
                Registry.get<JsBridge>().formWillOpenContinuation(formId, allowed)
            }
        }

        Registry.threadHelper.runOnUiThread {
            if (Registry.getOrNull<WebViewClient>()?.getWebView() !== originatingWebView) return@runOnUiThread

            val form = FormWillDisplay(formId, message.formName, message.formType)
            when (val gate = Registry.getOrNull<FormDisplayGate>()) {
                null -> sendContinuation(true)
                is FormDisplayGate.Synchronous -> {
                    val allowed = try {
                        gate.handler.shouldDisplay(form)
                    } catch (e: Exception) {
                        Registry.log.error("Form display handler threw an exception", e)
                        true
                    }
                    sendContinuation(allowed)
                }
                is FormDisplayGate.Bridge -> {
                    val reply = BridgeDisplayReply(formId, ::sendContinuation)
                    try {
                        gate.handler(form, reply)
                    } catch (e: Exception) {
                        Registry.log.error("Form display bridge handler threw an exception", e)
                        reply.resolve(true)
                    }
                }
            }
        }
    }

    @OptIn(AdvancedAPI::class)
    private class BridgeDisplayReply(
        private val formId: String,
        private val onDecision: (Boolean) -> Unit
    ) : FormDisplayReply {
        private var finished = false
        private val finishHandlers = mutableListOf<() -> Unit>()
        private val timeout: Clock.Cancellable = Registry.clock.schedule(FORM_GATING_TIMEOUT_MS) {
            finish(allowed = true, timedOut = true)
        }

        override fun resolve(allowed: Boolean) = finish(allowed, timedOut = false)

        override fun onFinished(handler: () -> Unit) = Registry.threadHelper.runOnUiThread {
            if (finished) handler() else finishHandlers.add(handler)
        }

        private fun finish(allowed: Boolean, timedOut: Boolean) = Registry.threadHelper.runOnUiThread {
            if (finished) return@runOnUiThread
            finished = true
            timeout.cancel()
            if (timedOut) {
                Registry.log.warning(
                    "Form gating timeout expired for formId=$formId; allowing form (fail-open)"
                )
            }
            try {
                onDecision(allowed)
            } finally {
                val handlers = finishHandlers.toList()
                finishHandlers.clear()
                handlers.forEach { it() }
            }
        }
    }

    companion object {
        /**
         * Timeout in milliseconds for a hybrid bridge to answer a display query.
         * After this duration, the form is allowed to display (fail-open).
         * Onsite's four-second fallback includes time for bridge delivery.
         */
        internal const val FORM_GATING_TIMEOUT_MS = 3_000L
    }

    /**
     * Forward a decoded [Abort] message to the current WebView client.
     */
    private fun abort(reason: String) {
        Registry.log.error("IAF aborted, reason: $reason")
        Registry.get<WebViewClient>().onJsAbort(reason)
    }

    /**
     * Handle a [RefreshJwt] message by discarding the rejected token and fetching one replacement.
     * [JwtObserver] injects the replacement when it arrives. No reply is sent to the webview, even
     * when no provider is registered or the fetch fails.
     */
    private fun refreshJwt() = Registry.get<AuthTokenManager>().refreshRejectedToken()

    /**
     * Handle a [FormsPreviewEnded] message by clearing the stored preview token. The current
     * webview is left in place, inert, and the next rebuild (app relaunch, session timeout or
     * company change) loads published forms.
     *
     * When the message carries the token its webview loaded, the stored token is only cleared if
     * it matches, so a message from an older webview cannot clear a newer preview session. A
     * message without a token (older onsite) clears the stored token unconditionally. Token values
     * are never logged.
     */
    private fun formsPreviewEnded(message: FormsPreviewEnded) {
        val store = Registry.getOrNull<FormsPreviewTokenStore>()
        val messageToken = message.token

        if (messageToken != null && store != null && messageToken != store.token) {
            Registry.log.debug("Ignoring forms preview end from an older session")
            return
        }

        Registry.log.warning(
            "Forms preview ended, reason: ${message.reason}. Published forms resume on the next app launch or session timeout."
        )
        store?.clear()
    }

    /**
     * Invoke the registered form lifecycle callback on the main thread, if one is registered.
     * Dispatches to main thread for consistency across bridge paths:
     * Modern WebView versions, using [WEB_MESSAGE_LISTENER] are already on main thread,
     * but [JavascriptInterface] sends its messages on a background thread.
     */
    private fun invokeFormLifecycleHandler(event: FormLifecycleEvent) {
        Registry.getOrNull<FormLifecycleHandler>()?.let { callback ->
            Registry.threadHelper.runOnUiThread {
                try {
                    callback.onFormLifecycleEvent(event)
                } catch (e: Exception) {
                    Registry.log.error("Form lifecycle callback threw an exception", e)
                }
            }
        }
    }
}
