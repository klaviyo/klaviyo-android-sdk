package com.klaviyo.forms

import com.klaviyo.core.utils.AdvancedAPI

@AdvancedAPI
sealed interface FormDisplayGate {
    class Synchronous(val handler: FormWillDisplayHandler) : FormDisplayGate
    class Bridge(val handler: (FormWillDisplay, FormDisplayReply) -> Unit) : FormDisplayGate
}
