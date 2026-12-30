package com.klaviyo.forms

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import com.klaviyo.analytics.state.SdkInitialization
import com.klaviyo.core.Registry
import com.klaviyo.core.forms.FormsPreviewTokenSink

internal class FormsInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        if (!Registry.isRegistered<FormsProvider>()) {
            val provider = KlaviyoFormsProvider()
            Registry.register<FormsProvider>(provider)
            SdkInitialization.shared.addListener(provider::registerPending)
        }
        Registry.registerOnce<FormsPreviewTokenSink> {
            FormsPreviewTokenSink { token -> Registry.get<FormsProvider>().startPreview(token) }
        }
        return true
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0
}
