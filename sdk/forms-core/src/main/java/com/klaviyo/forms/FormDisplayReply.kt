package com.klaviyo.forms

import com.klaviyo.core.utils.AdvancedAPI

/** A single display decision for an SDK bridge request. */
@AdvancedAPI
interface FormDisplayReply {
    /** Complete the decision. Subsequent calls are ignored. */
    fun resolve(allowed: Boolean)

    /** Run on the main thread after the decision completes, including after a timeout. */
    fun onFinished(handler: () -> Unit)
}
