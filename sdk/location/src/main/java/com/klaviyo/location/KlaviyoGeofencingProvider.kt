package com.klaviyo.location

import com.klaviyo.analytics.state.SdkInitialization
import com.klaviyo.core.Registry
import com.klaviyo.core.safeApply
import java.util.concurrent.atomic.AtomicBoolean

internal class KlaviyoGeofencingProvider : GeofencingProvider {
    private enum class Registration {
        IDLE,
        PENDING,
        ACTIVE
    }

    private val registrationRequested = AtomicBoolean(false)
    private var registration = Registration.IDLE

    override fun register() {
        registrationRequested.set(true)
        Registry.threadHelper.runOnUiThread {
            if (registrationRequested.get() && registration != Registration.ACTIVE) {
                registration = Registration.PENDING
                startPendingRegistration()
            }
        }
    }

    fun startPendingRegistration() {
        if (registration != Registration.PENDING || !registrationRequested.get()) return
        if (!SdkInitialization.shared.isInitialized) return
        registration = Registration.IDLE
        safeApply {
            Registry.apply {
                registerOnce<PermissionMonitor> { KlaviyoPermissionMonitor() }
                registerOnce<LocationManager> { KlaviyoLocationManager() }
            }
            Registry.get<LocationManager>().startGeofenceMonitoring()
            registration = Registration.ACTIVE
        }
    }

    override fun unregister() {
        val wasRequested = registrationRequested.getAndSet(false)
        Registry.threadHelper.runOnUiThread {
            if (registrationRequested.get()) return@runOnUiThread
            val wasPending = registration == Registration.PENDING ||
                (registration == Registration.IDLE && wasRequested)
            registration = Registration.IDLE
            if (!wasPending) {
                safeApply {
                    Registry.getOrNull<LocationManager>()?.stopGeofenceMonitoring() ?: Registry.log.warning(
                        "Cannot unregister geofencing, must be registered first."
                    )
                }
            }
        }
    }
}
