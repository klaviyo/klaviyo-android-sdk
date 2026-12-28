package com.klaviyo.forms

/** A synchronous display decision, called on the main thread. */
fun interface FormWillDisplayHandler {
    /** Return `true` to allow the form or `false` to prevent it from appearing. */
    fun shouldDisplay(form: FormWillDisplay): Boolean
}
