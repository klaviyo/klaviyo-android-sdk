package com.klaviyo.forms

/** Metadata for a form that the SDK is about to display. */
data class FormWillDisplay(
    val formId: String,
    val formName: String,
    val formType: String
)
