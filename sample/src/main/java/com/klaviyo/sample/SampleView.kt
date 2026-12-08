package com.klaviyo.sample

import android.Manifest.permission
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.model.LatLng
import com.klaviyo.location.KlaviyoGeofence
import com.klaviyo.sample.ui.theme.KlaviyoAndroidSdkTheme

private object UiConstants {
    // Toast Messages
    const val PROFILE_SET = "Profile set successfully"
    const val PROFILE_RESET = "Profile reset successfully"
    const val TEST_EVENT_CREATED = "Test event created"
    const val VIEWED_PRODUCT_CREATED = "Viewed product event created"
    const val FORMS_REGISTERED = "Registered for in-app forms"
    const val FORMS_UNREGISTERED = "Unregistered from in-app forms"

    // Section Headers
    const val PROFILE_SECTION = "Set Profile Information"
    const val EVENTS_SECTION = "Create Events"
    const val FORMS_SECTION = "In-App Forms"
    const val PUSH_SECTION = "Push Notifications"
    const val LOCATION_SECTION = "Location & Geofencing"
    const val INBOX_SECTION = "Mobile Inbox"
    const val OPEN_INBOX = "Open Inbox validation"

    // Labels
    const val EXTERNAL_ID_LABEL = "External ID"
    const val EMAIL_LABEL = "Email"
    const val PHONE_LABEL = "Phone Number"
    const val PUSH_TOKEN_LABEL = "Push Token"
    const val SUBSCRIBE_TO_MARKETING = "Subscribe to email marketing"

    // Button Text
    const val SET_PROFILE = "Set Profile"
    const val RESET_PROFILE = "Reset Profile"
    const val CREATE_TEST_EVENT = "Create Test Event"
    const val VIEWED_PRODUCT = "Viewed Product"
    const val REGISTER = "Register"
    const val UNREGISTER = "Unregister"
    const val REQUEST_PERMISSION = "Request Notification Permission"
    const val PERMISSION_GRANTED = "Notification Permission Granted"
}

@Composable
fun SampleView(
    viewModel: SampleViewModel,
    onRequestNotificationPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestBackgroundLocationPermission: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    fun executeWithToast(
        action: () -> Unit,
        message: String
    ): () -> Unit = {
        action()
        onShowToast(message)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Update notification permission state
                NotificationManagerCompat.from(context).apply {
                    viewModel.updateNotificationPermission(areNotificationsEnabled())
                }

                // Refresh the push token from the SDK. The `automatic` flavor registers the token
                // automatically (no updatePushToken call), so re-read it here to reflect it in the UI.
                viewModel.refreshPushToken()

                // Update location permission state
                ContextCompat.checkSelfPermission(
                    context,
                    permission.ACCESS_FINE_LOCATION
                ).also { permission ->
                    viewModel.updateLocationPermission(permission == PERMISSION_GRANTED)
                }

                // Update background location permission state (Android 10+)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContextCompat.checkSelfPermission(
                        context,
                        permission.ACCESS_BACKGROUND_LOCATION
                    ).also { permission ->
                        viewModel.updateBackgroundLocationPermission(
                            permission == PERMISSION_GRANTED
                        )
                    }
                } else {
                    // Background location is automatically granted with foreground on older versions
                    viewModel.updateBackgroundLocationPermission(viewModel.hasLocationPermission)
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Fetch user location when permission is granted
    LaunchedEffect(viewModel.hasLocationPermission) {
        if (viewModel.hasLocationPermission && viewModel.userLocation == null) {
            viewModel.fetchUserLocation(context)
        }
    }

    KlaviyoAndroidSdkTheme {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
            color = MaterialTheme.colorScheme.background
        ) {
            SampleViewContent(
                externalId = viewModel.externalId,
                email = viewModel.email,
                phoneNumber = viewModel.phoneNumber,
                pushToken = viewModel.pushToken,
                hasNotificationPermission = viewModel.hasNotificationPermission,
                isFormsRegistered = viewModel.isFormsRegistered,
                pastedJwt = viewModel.pastedJwt,
                isAuthTokenProviderRegistered = viewModel.isAuthTokenProviderRegistered,
                onPastedJwtChange = viewModel::updatePastedJwt,
                applyPastedJwt = executeWithToast(
                    viewModel::applyPastedJwt,
                    "JWT set for the next token fetch"
                ),
                onAuthTokenProviderRegisteredChange = viewModel::updateAuthTokenProviderRegistration,
                formsPreviewToken = viewModel.formsPreviewToken,
                isFormsPreviewEnabled = viewModel.isFormsPreviewEnabled,
                onFormsPreviewTokenChange = viewModel::updateFormsPreviewToken,
                applyFormsPreviewToken = {
                    viewModel.applyFormsPreviewToken()
                    onShowToast(
                        when {
                            viewModel.formsPreviewToken.isBlank() -> "Forms preview ended"
                            viewModel.isFormsPreviewTokenValid() -> "Forms preview started"
                            else -> "Malformed forms preview token"
                        }
                    )
                },
                onFormsPreviewEnabledChange = viewModel::updateFormsPreviewEnabled,
                hasLocationPermission = viewModel.hasLocationPermission,
                hasBackgroundLocationPermission = viewModel.hasBackgroundLocationPermission,
                isGeofencingRegistered = viewModel.isGeofencingRegistered,
                monitoredGeofences = viewModel.monitoredGeofences,
                userLocation = viewModel.userLocation,
                onExternalIdChange = viewModel::updateExternalId,
                onEmailChange = viewModel::updateEmail,
                onPhoneNumberChange = viewModel::updatePhoneNumber,
                setExternalId = executeWithToast(
                    viewModel::setExternalId,
                    "External ID set"
                ),
                setEmail = executeWithToast(
                    viewModel::setEmail,
                    "Email set"
                ),
                setPhoneNumber = executeWithToast(
                    viewModel::setPhoneNumber,
                    "Phone number set"
                ),
                setProfile = executeWithToast(
                    viewModel::setProfile,
                    UiConstants.PROFILE_SET
                ),
                resetProfile = executeWithToast(
                    viewModel::resetProfile,
                    UiConstants.PROFILE_RESET
                ),
                isSubscriptionDemoEnabled = viewModel.isSubscriptionDemoEnabled,
                subscribeToMarketing = viewModel.subscribeToMarketing,
                onSubscribeToMarketingChange = viewModel::updateSubscribeToMarketing,
                createTestEvent = executeWithToast(
                    viewModel::createTestEvent,
                    UiConstants.TEST_EVENT_CREATED
                ),
                createViewedProductEvent = executeWithToast(
                    viewModel::createViewedProductEvent,
                    UiConstants.VIEWED_PRODUCT_CREATED
                ),
                registerForInAppForms = executeWithToast(
                    viewModel::registerForInAppForms,
                    UiConstants.FORMS_REGISTERED
                ),
                manualFormId = viewModel.manualFormId,
                onManualFormIdChange = viewModel::updateManualFormId,
                openForm = executeWithToast(viewModel::openForm, "Form requested"),
                unregisterFromInAppForms = executeWithToast(
                    viewModel::unregisterFromInAppForms,
                    UiConstants.FORMS_UNREGISTERED
                ),
                requestPermission = onRequestNotificationPermission,
                requestLocationPermission = onRequestLocationPermission,
                requestBackgroundLocationPermission = onRequestBackgroundLocationPermission,
                registerForGeofencing = executeWithToast(
                    viewModel::registerForGeofencing,
                    "Registered for geofencing"
                ),
                unregisterFromGeofencing = executeWithToast(
                    viewModel::unregisterFromGeofencing,
                    "Unregistered from geofencing"
                ),
                refreshGeofences = viewModel::refreshCurrentGeofences
            )
        }
    }
}

@Composable
private fun SampleViewContent(
    externalId: String,
    email: String,
    phoneNumber: String,
    pushToken: String,
    hasNotificationPermission: Boolean,
    isFormsRegistered: Boolean,
    hasLocationPermission: Boolean,
    hasBackgroundLocationPermission: Boolean,
    isGeofencingRegistered: Boolean,
    monitoredGeofences: List<KlaviyoGeofence>,
    userLocation: LatLng?,
    onExternalIdChange: (String) -> Unit = {},
    onEmailChange: (String) -> Unit = {},
    onPhoneNumberChange: (String) -> Unit = {},
    setExternalId: () -> Unit = {},
    setEmail: () -> Unit = {},
    setPhoneNumber: () -> Unit = {},
    setProfile: () -> Unit = {},
    resetProfile: () -> Unit = {},
    isSubscriptionDemoEnabled: Boolean = false,
    subscribeToMarketing: Boolean = false,
    onSubscribeToMarketingChange: (Boolean) -> Unit = {},
    createTestEvent: () -> Unit = {},
    createViewedProductEvent: () -> Unit = {},
    registerForInAppForms: () -> Unit = {},
    manualFormId: String = "",
    onManualFormIdChange: (String) -> Unit = {},
    openForm: () -> Unit = {},
    unregisterFromInAppForms: () -> Unit = {},
    pastedJwt: String = "",
    isAuthTokenProviderRegistered: Boolean = false,
    onPastedJwtChange: (String) -> Unit = {},
    applyPastedJwt: () -> Unit = {},
    onAuthTokenProviderRegisteredChange: (Boolean) -> Unit = {},
    formsPreviewToken: String = "",
    isFormsPreviewEnabled: Boolean = false,
    onFormsPreviewTokenChange: (String) -> Unit = {},
    applyFormsPreviewToken: () -> Unit = {},
    onFormsPreviewEnabledChange: (Boolean) -> Unit = {},
    requestPermission: () -> Unit = {},
    requestLocationPermission: () -> Unit = {},
    requestBackgroundLocationPermission: () -> Unit = {},
    registerForGeofencing: () -> Unit = {},
    unregisterFromGeofencing: () -> Unit = {},
    refreshGeofences: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        val focusManager = LocalFocusManager.current
        val keyboardActions = KeyboardActions(
            onNext = {
                // Select next input with "next" action
                focusManager.moveFocus(FocusDirection.Down)
            },
            onSend = {
                setProfile()
                focusManager.clearFocus()
            }
        )

        SectionHeader(UiConstants.PROFILE_SECTION)
        ProfileTextField(
            label = UiConstants.EXTERNAL_ID_LABEL,
            value = externalId,
            onValueChange = onExternalIdChange,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Next,
            keyboardActions = keyboardActions,
            testTag = SampleTestTags.FIELD_EXTERNAL_ID,
            trailingIcon = {
                EntryTrailingButton(
                    onClick = setExternalId,
                    modifier = Modifier.semantics { testTag = SampleTestTags.BTN_SET_EXTERNAL_ID }
                )
            }
        )
        ProfileTextField(
            label = UiConstants.EMAIL_LABEL,
            value = email,
            onValueChange = onEmailChange,
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            keyboardActions = keyboardActions,
            testTag = SampleTestTags.FIELD_EMAIL,
            trailingIcon = {
                EntryTrailingButton(
                    onClick = setEmail,
                    modifier = Modifier.semantics { testTag = SampleTestTags.BTN_SET_EMAIL }
                )
            }
        )
        ProfileTextField(
            label = UiConstants.PHONE_LABEL,
            value = phoneNumber,
            onValueChange = onPhoneNumberChange,
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Send,
            keyboardActions = keyboardActions,
            testTag = SampleTestTags.FIELD_PHONE,
            trailingIcon = {
                EntryTrailingButton(
                    onClick = setPhoneNumber,
                    modifier = Modifier.semantics { testTag = SampleTestTags.BTN_SET_PHONE }
                )
            }
        )
        // Collect marketing consent at "sign up" (Set Profile), shown only when a list ID is configured
        if (isSubscriptionDemoEnabled) {
            ViewRow(horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = UiConstants.SUBSCRIBE_TO_MARKETING)
                Switch(
                    checked = subscribeToMarketing,
                    onCheckedChange = onSubscribeToMarketingChange,
                    modifier = Modifier.semantics {
                        testTag = SampleTestTags.TOGGLE_SUBSCRIBE_MARKETING
                        contentDescription = UiConstants.SUBSCRIBE_TO_MARKETING
                    }
                )
            }
        }
        ViewRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = UiConstants.SET_PROFILE,
                onClick = setProfile,
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_SET_PROFILE }
            )

            ActionButton(
                text = UiConstants.RESET_PROFILE,
                onClick = resetProfile,
                enabled = externalId.isNotEmpty() || email.isNotEmpty() || phoneNumber.isNotEmpty(),
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_RESET_PROFILE }
            )
        }

        ViewRow { HorizontalDivider(Modifier, DividerDefaults.Thickness, DividerDefaults.color) }

        SectionHeader(UiConstants.EVENTS_SECTION)
        ViewRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = UiConstants.CREATE_TEST_EVENT,
                onClick = createTestEvent,
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_CREATE_TEST_EVENT },
                icon = {
                    Icon(
                        imageVector = Icons.Default.Science,
                        tint = MaterialTheme.colorScheme.primary,
                        contentDescription = "Test Event"
                    )
                }
            )
            ActionButton(
                text = UiConstants.VIEWED_PRODUCT,
                onClick = createViewedProductEvent,
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_VIEWED_PRODUCT },
                icon = {
                    Icon(
                        imageVector = Icons.Default.ShoppingCart,
                        tint = MaterialTheme.colorScheme.primary,
                        contentDescription = "Viewed Product"
                    )
                }
            )
        }

        ViewRow { HorizontalDivider(Modifier, DividerDefaults.Thickness, DividerDefaults.color) }

        SectionHeader(UiConstants.FORMS_SECTION)
        ViewRow(horizontalArrangement = Arrangement.SpaceBetween) {
            Text("JWT provider registered")
            Switch(
                checked = isAuthTokenProviderRegistered,
                onCheckedChange = onAuthTokenProviderRegisteredChange,
                modifier = Modifier.semantics { contentDescription = "JWT provider registered" }
            )
        }
        if (isAuthTokenProviderRegistered) {
            ProfileTextField(
                label = "Personalization JWT",
                value = pastedJwt,
                onValueChange = onPastedJwtChange,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { applyPastedJwt() }),
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                trailingIcon = { EntryTrailingButton(onClick = applyPastedJwt) }
            )
        }
        ViewRow(horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Forms preview")
            Switch(
                checked = isFormsPreviewEnabled,
                onCheckedChange = onFormsPreviewEnabledChange,
                modifier = Modifier.semantics {
                    contentDescription = "Forms preview"
                    testTag = SampleTestTags.TOGGLE_FORMS_PREVIEW
                }
            )
        }
        if (isFormsPreviewEnabled) {
            ProfileTextField(
                label = "Forms preview token",
                value = formsPreviewToken,
                onValueChange = onFormsPreviewTokenChange,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { applyFormsPreviewToken() }),
                singleLine = true,
                testTag = SampleTestTags.FIELD_FORMS_PREVIEW_TOKEN,
                trailingIcon = {
                    EntryTrailingButton(
                        onClick = applyFormsPreviewToken,
                        modifier = Modifier.semantics { testTag = SampleTestTags.BTN_SET_FORMS_PREVIEW_TOKEN }
                    )
                }
            )
        }
        ViewRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                text = UiConstants.REGISTER,
                onClick = registerForInAppForms,
                enabled = !isFormsRegistered,
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_REGISTER_FORMS }
            )
            ActionButton(
                text = UiConstants.UNREGISTER,
                onClick = unregisterFromInAppForms,
                enabled = isFormsRegistered,
                modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_UNREGISTER_FORMS }
            )
        }
        ProfileTextField(
            label = "Form ID",
            value = manualFormId,
            onValueChange = onManualFormIdChange,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { openForm() }),
            trailingIcon = { EntryTrailingButton(onClick = openForm) }
        )
        ViewRow {
            ActionButton(
                text = "Open form",
                onClick = openForm,
                enabled = isFormsRegistered && manualFormId.isNotBlank()
            )
        }

        ViewRow { HorizontalDivider(Modifier, DividerDefaults.Thickness, DividerDefaults.color) }

        SectionHeader(UiConstants.PUSH_SECTION)
        ViewRow {
            if (hasNotificationPermission) {
                Text(
                    text = UiConstants.PERMISSION_GRANTED,
                    modifier = Modifier.semantics { testTag = SampleTestTags.TEXT_NOTIFICATION_PERMISSION_GRANTED }
                )
            } else {
                ActionButton(
                    text = UiConstants.REQUEST_PERMISSION,
                    onClick = requestPermission,
                    modifier = Modifier.weight(1f).semantics { testTag = SampleTestTags.BTN_REQUEST_NOTIFICATION_PERMISSION }
                )
            }
        }
        ViewRow(horizontalArrangement = Arrangement.Start) {
            Text(text = UiConstants.PUSH_TOKEN_LABEL, style = MaterialTheme.typography.labelMedium)
        }
        ViewRow {
            Text(
                text = pushToken,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { testTag = SampleTestTags.TEXT_PUSH_TOKEN }
            )
        }

        ViewRow { HorizontalDivider(Modifier, DividerDefaults.Thickness, DividerDefaults.color) }

        SectionHeader(UiConstants.LOCATION_SECTION)
        ViewRow {
            LocationView(
                hasLocationPermission = hasLocationPermission,
                hasBackgroundLocationPermission = hasBackgroundLocationPermission,
                isGeofencingRegistered = isGeofencingRegistered,
                monitoredGeofences = monitoredGeofences,
                userLocation = userLocation,
                onRequestLocationPermission = requestLocationPermission,
                onRequestBackgroundLocationPermission = requestBackgroundLocationPermission,
                onRegisterForGeofencing = registerForGeofencing,
                onUnregisterFromGeofencing = unregisterFromGeofencing,
                onRefreshGeofences = refreshGeofences
            )
        }

        ViewRow { HorizontalDivider(Modifier, DividerDefaults.Thickness, DividerDefaults.color) }

        // SETUP NOTE: Mobile Inbox has no registration. The `inbox` module is on the classpath, so pushes
        // are captured already. This only opens a screen that reads them back.
        SectionHeader(UiConstants.INBOX_SECTION)
        val inboxContext = LocalContext.current
        ViewRow {
            OutlinedButton(
                onClick = { inboxContext.startActivity(InboxActivity.intent(inboxContext)) },
                modifier = Modifier.semantics { testTag = InboxTestTags.BTN_OPEN }
            ) { Text(UiConstants.OPEN_INBOX) }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    ViewRow(horizontalArrangement = Arrangement.Start) {
        Text(text = text, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ViewRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Center,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(8.dp)
            .then(modifier),
        content = content
    )
}

@Composable
private fun ProfileTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    keyboardActions: KeyboardActions,
    testTag: String = "",
    visualTransformation: VisualTransformation = VisualTransformation.None,
    singleLine: Boolean = false,
    trailingIcon: @Composable (() -> Unit)? = null
) {
    ViewRow {
        OutlinedTextField(
            label = { Text(label) },
            value = value,
            onValueChange = onValueChange,
            keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = keyboardType),
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            singleLine = singleLine,
            trailingIcon = trailingIcon,
            modifier = Modifier
                .weight(1f, fill = true)
                .then(
                    if (testTag.isNotEmpty()) Modifier.semantics { this.testTag = testTag } else Modifier
                )
        )
    }
}

@Composable
private fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: @Composable (() -> Unit)? = null
) {
    OutlinedButton(
        shape = CircleShape,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
    ) {
        icon?.invoke()
        Text(text = text)
    }
}

@Composable
private fun EntryTrailingButton(
    text: String = "Set",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = CircleShape,
        modifier = Modifier.padding(end = 16.dp).then(modifier)
    ) {
        Text(text = text)
    }
}

@Preview(showBackground = true)
@Composable
fun SamplePreviewEmpty() {
    KlaviyoAndroidSdkTheme {
        SampleViewContent(
            externalId = "",
            email = "",
            phoneNumber = "",
            pushToken = "",
            hasNotificationPermission = false,
            isFormsRegistered = false,
            hasLocationPermission = false,
            hasBackgroundLocationPermission = false,
            isGeofencingRegistered = false,
            monitoredGeofences = emptyList(),
            userLocation = null
        )
    }
}

@Preview(showBackground = true)
@Composable
fun SamplePreviewFilled() {
    KlaviyoAndroidSdkTheme {
        SampleViewContent(
            externalId = "ABC123",
            email = "profile@test.com",
            phoneNumber = "+1234567890",
            pushToken = "abcdefghijklmnopqrstuvwxyz1234567890",
            hasNotificationPermission = false,
            isFormsRegistered = false,
            hasLocationPermission = true,
            hasBackgroundLocationPermission = false,
            isGeofencingRegistered = false,
            monitoredGeofences = emptyList(),
            userLocation = null
        )
    }
}
