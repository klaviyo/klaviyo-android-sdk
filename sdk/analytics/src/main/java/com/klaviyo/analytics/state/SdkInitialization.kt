package com.klaviyo.analytics.state

import androidx.annotation.RestrictTo
import androidx.annotation.UiThread
import com.klaviyo.core.Registry

/** Readiness state and main-thread module callbacks for successful SDK initialization. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
class SdkInitialization private constructor() {
    private val listeners = mutableSetOf<() -> Unit>()

    @Volatile
    var isInitialized = false
        private set

    /** Registers a callback for each subsequent successful initialization. */
    @UiThread
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    @UiThread
    internal fun complete() {
        isInitialized = true
        listeners.toList().forEach { listener ->
            try {
                listener()
            } catch (e: Exception) {
                Registry.log.error("SDK initialization listener failed", e)
            }
        }
    }

    companion object {
        val shared: SdkInitialization
            get() = Registry.getOrNull<SdkInitialization>() ?: SdkInitialization().also {
                Registry.register<SdkInitialization>(it)
            }
    }
}
