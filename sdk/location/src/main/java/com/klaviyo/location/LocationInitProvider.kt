package com.klaviyo.location

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import com.klaviyo.analytics.state.SdkInitialization
import com.klaviyo.core.Registry

internal class LocationInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        if (!Registry.isRegistered<GeofencingProvider>()) {
            val provider = KlaviyoGeofencingProvider()
            Registry.register<GeofencingProvider>(provider)
            SdkInitialization.shared.addListener(provider::startPendingRegistration)
        }
        return true
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0
}
