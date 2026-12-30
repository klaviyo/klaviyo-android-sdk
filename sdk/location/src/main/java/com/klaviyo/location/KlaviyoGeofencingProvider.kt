package com.klaviyo.location

import com.klaviyo.analytics.state.SdkInitialization
import com.klaviyo.core.Registry
import com.klaviyo.core.safeApply

internal class KlaviyoGeofencingProvider : GeofencingProvider {
    private enum class Registration {
        IDLE,
        PENDING,
        ACTIVE
    }

    private var registration = Registration.IDLE

    override fun register() = Registry.threadHelper.runOnUiThread {
        if (registration != Registration.ACTIVE) {
            registration = Registration.PENDING
            startPendingRegistration()
        }
    }

    fun startPendingRegistration() {
        if (registration != Registration.PENDING || !SdkInitialization.shared.isInitialized) return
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

    override fun unregister() = Registry.threadHelper.runOnUiThread {
        val wasPending = registration == Registration.PENDING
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
