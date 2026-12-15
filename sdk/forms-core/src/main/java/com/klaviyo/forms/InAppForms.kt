package com.klaviyo.forms

import android.net.Uri
import androidx.annotation.UiThread
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.core.MissingKlaviyoModule
import com.klaviyo.core.Registry
import com.klaviyo.core.safeApply
import com.klaviyo.core.safeCall
import com.klaviyo.core.utils.AdvancedAPI
import kotlinx.coroutines.flow.StateFlow

/**
 * Start an In-App Forms session.
 *
 * This will load forms data and establish ongoing listeners to present a form to the user
 * whenever a form is triggered by an event or condition according to the targeting and behavior
 * settings configured for forms in your Klaviyo account.
 *
 * Note: a public API key is required, so [Klaviyo.initialize] must be called first.
 * If the API key changes, the session will be re-initialized automatically with the new key.
 *
 * @param config see [InAppFormsConfig] for configuration options.
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
@UiThread
fun Klaviyo.registerForInAppForms(
    config: InAppFormsConfig = InAppFormsConfig()
): Klaviyo = Registry.getOrNull<FormsProvider>()?.let { provider ->
    safeApply { provider.register(config) }
} ?: throw MissingKlaviyoModule("forms")

/**
 * Halt the In-App Forms services and observers,
 * hiding any currently displayed forms and preventing any further forms from being presented.
 *
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
@UiThread
fun Klaviyo.unregisterFromInAppForms(): Klaviyo =
    Registry.getOrNull<FormsProvider>()?.let { provider ->
        safeApply { provider.unregister() }
    } ?: throw MissingKlaviyoModule("forms")

/**
 * Request a form by its exact [formId] after registering for In-App Forms.
 * Blank IDs are ignored. While forms data loads, only the latest request is retained, for less
 * than the configured [InAppFormsConfig.getEventReplayWindow]. Zero disables waiting.
 *
 * Manual opening overrides automatic targeting and timing rules. The form must be available to
 * this account and runtime; a request does not guarantee display. Existing lifecycle handlers
 * report actual presentation. Calling this does not register or retry a failed forms session.
 *
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
@UiThread
fun Klaviyo.openForm(formId: String): Klaviyo =
    Registry.getOrNull<FormsProvider>()?.let { provider ->
        safeApply { provider.openForm(formId) }
    } ?: throw MissingKlaviyoModule("forms")

/**
 * Start a draft in-app forms preview session with a preview token from the Klaviyo form editor.
 *
 * Starting a preview is like unregistering and registering again: if forms are registered, the
 * current session is torn down, dismissing any form on screen, and a new session starts that loads
 * draft forms for [token]. If [registerForInAppForms] hasn't been called yet, the token is held and
 * the preview starts when forms register; no forms are shown before then.
 *
 * A preview token is a short-lived credential for on-device testing of draft forms. The token is
 * held in memory only and is never persisted or logged. A malformed token is ignored with a warning
 * and changes nothing. When the preview expires, the token is cleared and published forms return in
 * the next session, such as after the next app launch. [unregisterFromInAppForms] also clears it.
 *
 * @param token The preview token.
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
fun Klaviyo.startFormsPreview(token: String): Klaviyo =
    Registry.getOrNull<FormsProvider>()?.let { provider ->
        safeApply { provider.startPreview(token) }
    } ?: throw MissingKlaviyoModule("forms")

/**
 * End the draft in-app forms preview session started by [startFormsPreview]. If forms are
 * registered, the current session is torn down, dismissing any form on screen, and a new session
 * starts that loads published forms.
 *
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
fun Klaviyo.endFormsPreview(): Klaviyo =
    Registry.getOrNull<FormsProvider>()?.let { provider ->
        safeApply { provider.endPreview() }
    } ?: throw MissingKlaviyoModule("forms")

/**
 * Start a forms preview from a deep link, such as the link or QR code from the Klaviyo form
 * editor's **Preview on device** button.
 *
 * If [uri] has a `klaviyo-forms-preview` query parameter holding a well-formed preview token,
 * a preview starts as if the token were passed to [startFormsPreview] and this returns true.
 * Otherwise this returns false and changes nothing, so call it first from your deep link handling
 * and fall through when it returns false. Any scheme, host and path are accepted. A malformed token logs a
 * warning without the token and returns false.
 *
 * May be called before or after [registerForInAppForms]; before, the preview starts when forms
 * register.
 *
 * @param uri The deep link that opened the app.
 * @return True if the link started a forms preview.
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
fun Klaviyo.handleFormsPreviewLink(uri: Uri?): Boolean =
    Registry.getOrNull<FormsProvider>()?.let { provider ->
        safeCall { provider.handlePreviewLink(uri?.toString()) } ?: false
    } ?: throw MissingKlaviyoModule("forms")

/**
 * Observe whether In-App Forms are registered and able to present forms.
 *
 * For internal use only. This should not be used in production applications.
 * It may be changed or removed in any release without notice.
 *
 * The flow's value is `true` from [registerForInAppForms] until the SDK stops presenting forms,
 * whether that's from [unregisterFromInAppForms] or because the SDK tore forms down on its own,
 * for example when klaviyo.js fails to load in time or sends an abort.
 * A new collector receives the current value first.
 *
 * @throws MissingKlaviyoModule if the `com.klaviyo:forms` module is not on the classpath.
 */
@AdvancedAPI
fun Klaviyo.inAppFormsRegistrationState(): StateFlow<Boolean> =
    Registry.getOrNull<FormsProvider>()?.registrationState
        ?: throw MissingKlaviyoModule("forms")

/**
 * Register a handler to receive [FormLifecycleEvent] events.
 *
 * The handler is invoked whenever a form is shown, dismissed,
 * or a CTA button is clicked. Only one handler can be registered at a time;
 * calling this again replaces the previous registration.
 *
 * **Threading:** The handler is always invoked on the main thread.
 *
 * @param handler The [FormLifecycleHandler] to invoke on lifecycle events.
 */
fun Klaviyo.registerFormLifecycleHandler(handler: FormLifecycleHandler): Klaviyo =
    safeApply { Registry.register<FormLifecycleHandler>(handler) }

/**
 * Remove the previously registered form lifecycle handler.
 * After calling this, no further lifecycle events will be delivered.
 */
fun Klaviyo.unregisterFormLifecycleHandler(): Klaviyo =
    safeApply { Registry.unregister<FormLifecycleHandler>() }

/**
 * Register a synchronous handler to decide whether a form can appear.
 *
 * The handler runs on the main thread. Registering again replaces the previous display handler.
 * If no display handler is installed, or if it throws, the SDK allows the form.
 */
@OptIn(AdvancedAPI::class)
fun Klaviyo.registerFormWillDisplayHandler(handler: FormWillDisplayHandler): Klaviyo =
    safeApply { Registry.register<FormDisplayGate>(FormDisplayGate.Synchronous(handler)) }

/** Remove the current display handler. */
@OptIn(AdvancedAPI::class)
fun Klaviyo.unregisterFormWillDisplayHandler(): Klaviyo =
    safeApply { Registry.unregister<FormDisplayGate>() }

/**
 * Register a display handler for a hybrid SDK to answer through its bridge.
 *
 * The handler runs on the main thread. If the bridge does not resolve the decision
 * before the SDK's timeout, the form is allowed.
 */
@AdvancedAPI
fun Klaviyo.registerFormDisplayBridgeHandler(
    handler: (FormWillDisplay, FormDisplayReply) -> Unit
): Klaviyo =
    safeApply { Registry.register<FormDisplayGate>(FormDisplayGate.Bridge(handler)) }

/**
 * Java-friendly static methods for In-App Forms.
 * Kotlin users should use the extension functions on [Klaviyo] instead.
 */
object KlaviyoForms {
    /** Java-friendly static method. See [Klaviyo.openForm]. */
    @JvmStatic
    @UiThread
    fun openForm(formId: String) {
        Klaviyo.openForm(formId)
    }

    /**
     * Start an In-App Forms session.
     * Java-friendly static method.
     *
     * @param config see [InAppFormsConfig] for configuration options.
     * @see Klaviyo.registerForInAppForms
     */
    @JvmStatic
    @JvmOverloads
    @UiThread
    fun registerForInAppForms(config: InAppFormsConfig = InAppFormsConfig()) {
        Klaviyo.registerForInAppForms(config)
    }

    /**
     * Halt the In-App Forms services and observers.
     * Java-friendly static method.
     *
     * @see Klaviyo.unregisterFromInAppForms
     */
    @JvmStatic
    @UiThread
    fun unregisterFromInAppForms() {
        Klaviyo.unregisterFromInAppForms()
    }

    /**
     * Start a draft in-app forms preview session.
     * Java-friendly static method.
     *
     * @param token The preview token.
     * @see Klaviyo.startFormsPreview
     */
    @JvmStatic
    fun startFormsPreview(token: String) {
        Klaviyo.startFormsPreview(token)
    }

    /**
     * End the draft in-app forms preview session.
     * Java-friendly static method.
     *
     * @see Klaviyo.endFormsPreview
     */
    @JvmStatic
    fun endFormsPreview() {
        Klaviyo.endFormsPreview()
    }

    /**
     * Start a forms preview from a deep link.
     * Java-friendly static method.
     *
     * @param uri The deep link that opened the app.
     * @return True if the link started a forms preview.
     * @see Klaviyo.handleFormsPreviewLink
     */
    @JvmStatic
    fun handleFormsPreviewLink(uri: Uri?): Boolean = Klaviyo.handleFormsPreviewLink(uri)

    /**
     * Register a handler to receive form lifecycle events.
     * Java-friendly static method.
     *
     * @param handler The [FormLifecycleHandler] to invoke on lifecycle events.
     * @see Klaviyo.registerFormLifecycleHandler
     */
    @JvmStatic
    fun registerFormLifecycleHandler(handler: FormLifecycleHandler) {
        Klaviyo.registerFormLifecycleHandler(handler)
    }

    /**
     * Remove the previously registered form lifecycle handler.
     * Java-friendly static method.
     *
     * @see Klaviyo.unregisterFormLifecycleHandler
     */
    @JvmStatic
    fun unregisterFormLifecycleHandler() {
        Klaviyo.unregisterFormLifecycleHandler()
    }

    /** Register a synchronous handler to decide whether a form can appear. */
    @JvmStatic
    fun registerFormWillDisplayHandler(handler: FormWillDisplayHandler) {
        Klaviyo.registerFormWillDisplayHandler(handler)
    }

    /** Remove the current display handler. */
    @JvmStatic
    fun unregisterFormWillDisplayHandler() {
        Klaviyo.unregisterFormWillDisplayHandler()
    }
}
