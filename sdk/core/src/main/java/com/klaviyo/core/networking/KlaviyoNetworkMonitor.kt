package com.klaviyo.core.networking

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.klaviyo.core.Registry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/**
 * Service for monitoring the application lifecycle and network connectivity
 *
 * Maintains a list of subscribed observers and notified them all
 * whenever any internet connectivity change is detected
 */
internal object KlaviyoNetworkMonitor : NetworkMonitor {

    /**
     * Snapshot of connectivity state that observers care about
     */
    private data class NetworkState(
        val isConnected: Boolean,
        val networkType: NetworkMonitor.NetworkType
    )

    /**
     * Guards registration with the system, so concurrent first observers register only once
     */
    private val registrationLock = Any()

    /**
     * True while [networkCallback] is registered with the system. Guarded by [registrationLock].
     * Remains false after a failed attempt so that registration can be retried.
     */
    private var isCallbackRegistered = false

    /**
     * Last state broadcast to observers, used to suppress duplicate broadcasts.
     * Cleared when the callback is released, so a later registration broadcasts afresh.
     */
    private val lastBroadcastState = AtomicReference<NetworkState?>(null)

    private val connectivityManager: ConnectivityManager
        get() = Registry.config.applicationContext.getSystemService(ConnectivityManager::class.java)

    /**
     * List of registered network change observers
     */
    private val networkChangeObservers = CopyOnWriteArrayList<NetworkObserver>()

    /**
     * Callback object to register with system
     */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {

        override fun onAvailable(network: Network) = broadcastNetworkChange()

        override fun onLost(network: Network) = broadcastNetworkChange()

        override fun onUnavailable() = broadcastNetworkChange()

        override fun onLinkPropertiesChanged(
            network: Network,
            linkProperties: LinkProperties
        ) = broadcastNetworkChange()

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) = broadcastNetworkChange()
    }

    /**
     * Register an observer to be notified when network connectivity has changed
     *
     * @param observer
     */
    override fun onNetworkChange(observer: NetworkObserver) {
        networkChangeObservers += observer
        initializeNetworkListener()
    }

    /**
     * De-register an observer previously added via [onNetworkChange]
     *
     * @param observer
     */
    override fun offNetworkChange(observer: NetworkObserver) {
        networkChangeObservers -= observer

        if (networkChangeObservers.isEmpty()) {
            teardownNetworkListener()
        }
    }

    /**
     * Invoke all registered observers with current state of network connectivity,
     * unless it is unchanged since the last broadcast
     */
    private fun broadcastNetworkChange() {
        // Read the active network once, so connectivity and type cannot disagree if the
        // system's active network changes between two reads
        val capabilities = activeNetworkCapabilities()
        val isConnected = isConnected(capabilities)
        val state = NetworkState(isConnected, networkTypeOf(capabilities))

        if (lastBroadcastState.getAndSet(state) == state) return

        Registry.log.verbose("Network ${if (isConnected) "available" else "unavailable"}")

        networkChangeObservers.forEach { it(isConnected) }
    }

    /**
     * Capabilities of the network currently servicing the device, if any
     */
    private fun activeNetworkCapabilities(): NetworkCapabilities? = connectivityManager
        .getNetworkCapabilities(connectivityManager.activeNetwork)

    private fun isConnected(capabilities: NetworkCapabilities?): Boolean =
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false

    /**
     * Instant check of network connectivity
     *
     * @return
     */
    override fun isNetworkConnected(): Boolean = isConnected(activeNetworkCapabilities())

    /**
     * Check what type of network connection is currently servicing the device
     *
     * Classification is based on whether the network is metered, not only its transport:
     * - No network, or one lacking [NetworkCapabilities.NET_CAPABILITY_INTERNET], maps to
     *   [NetworkMonitor.NetworkType.Offline], regardless of transport or metering
     * - Cellular transport, or any network lacking [NetworkCapabilities.NET_CAPABILITY_NOT_METERED]
     *   (e.g. a Wi-Fi hotspot or a user-flagged metered Wi-Fi) maps to [NetworkMonitor.NetworkType.Cell]
     * - Any other unmetered network (Wi-Fi, ethernet, VPN over an unmetered network) maps to
     *   [NetworkMonitor.NetworkType.Wifi], i.e. the unmetered cadence
     *
     * @return The current network type
     */
    override fun getNetworkType(): NetworkMonitor.NetworkType =
        networkTypeOf(activeNetworkCapabilities())

    private fun networkTypeOf(net: NetworkCapabilities?): NetworkMonitor.NetworkType {
        return when {
            net == null || !net.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ->
                NetworkMonitor.NetworkType.Offline
            net.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                !net.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ->
                NetworkMonitor.NetworkType.Cell
            else -> NetworkMonitor.NetworkType.Wifi
        }
    }

    /**
     * Setup to observe network changes with connectivityManager. No-op if already registered.
     * If registration fails, it will be attempted again the next time an observer is added.
     *
     * We passively observe the system's default network, rather than actively requesting one,
     * so we do not hold a network request open or count toward the app's request limit.
     * - API 24+: [ConnectivityManager.registerDefaultNetworkCallback] tracks the same network
     *   that [ConnectivityManager.getActiveNetwork] reports, which is what we query for state.
     * - API 23: that method is unavailable, so fall back to [ConnectivityManager.registerNetworkCallback]
     */
    private fun initializeNetworkListener() = synchronized(registrationLock) {
        if (isCallbackRegistered) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
            } else {
                connectivityManager.registerNetworkCallback(
                    NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(),
                    networkCallback
                )
            }
            isCallbackRegistered = true
            Registry.log.verbose("Attached network monitor")
        } catch (e: RuntimeException) {
            Registry.log.warning(
                "Failed to attach network monitor, degraded performance around requests may occur",
                e
            )
        }
    }

    /**
     * Release the system callback once nobody is observing, so that it is not leaked
     * and registration can be retried by the next observer.
     */
    private fun teardownNetworkListener() = synchronized(registrationLock) {
        if (!isCallbackRegistered || networkChangeObservers.isNotEmpty()) return

        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
            Registry.log.verbose("Detached network monitor")
        } catch (e: IllegalArgumentException) {
            // Thrown if the callback was not registered, which is the state we want anyway
            Registry.log.warning("Network monitor was not registered", e)
        } finally {
            isCallbackRegistered = false
            lastBroadcastState.set(null)
        }
    }
}
