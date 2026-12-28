# klaviyo-android-sdk

[![GitHub](https://img.shields.io/github/license/klaviyo/klaviyo-android-sdk)](https://github.com/klaviyo/klaviyo-android-sdk/blob/master/LICENSE.md)
[![Latest](https://jitpack.io/v/klaviyo/klaviyo-android-sdk.svg)](https://jitpack.io/#klaviyo/klaviyo-android-sdk)
[![GitHub release (latest SemVer)](https://img.shields.io/github/v/release/klaviyo/klaviyo-android-sdk)](https://github.com/klaviyo/klaviyo-android-sdk/releases)
[![GitHub Workflow Status](https://img.shields.io/github/actions/workflow/status/klaviyo/klaviyo-android-sdk/ci.yml?branch=master)](https://github.com/klaviyo/klaviyo-android-sdk/actions/workflows/ci.yml?query=branch%3Amaster)

The Klaviyo Android SDK allows developers to incorporate Klaviyo analytics and push notification functionality
in their native Android applications. The SDK assists in identifying users and tracking user events via the 
latest [Klaviyo Client APIs](https://developers.klaviyo.com/en/reference/api_overview).
To reduce performance overhead, API requests are queued and sent in batches. 
The queue is persisted to local storage so that data is not lost if the device is offline or the app is terminated.

Once integrated, your marketing team will be able to better understand your app users' needs and
send them timely push notifications via [FCM (Firebase Cloud Messaging)](https://firebase.google.com/docs/cloud-messaging).

## Contents

- [Sample App](#sample-app)
- [Requirements](#requirements)
- [Installation](#installation)
- [Initialization](#initialization)
- [Profile Identification](#profile-identification)
- [Event Tracking](#event-tracking)
- [Subscriptions](#subscriptions)
- [Push Notifications](#push-notifications)
  - [Prerequisites](#prerequisites)
  - [Setup](#setup)
  - [Option A — Automatic integration](#option-a--automatic-integration)
  - [Option B — Manual integration](#option-b--manual-integration)
    - [Collecting Push Tokens](#collecting-push-tokens)
    - [Receiving Push Notifications](#receiving-push-notifications)
      - [Rich Push](#rich-push)
      - [Push Action Buttons](#push-action-buttons)
      - [Tracking Open Events](#tracking-open-events)
      - [Silent Push Notifications](#silent-push-notifications)
      - [Custom Data](#custom-data)
  - [Advanced Setup](#advanced-setup)
- [In-App Forms](#in-app-forms)
  - [Prerequisites](#prerequisites-1)
  - [Setup](#setup-1)
  - [In-App Forms Session Configuration](#in-app-forms-session-configuration)
  - [Unregistering from In-App Forms](#unregistering-from-in-app-forms)
  - [Personalized Forms Authentication](#personalized-forms-authentication)
  - [Previewing Draft Forms on a Device](#previewing-draft-forms-on-a-device)
  - [Monitoring Form Lifecycle Events](#monitoring-form-lifecycle-events)
- [Geofencing](#geofencing)
  - [Setup](#setup-2)
  - [Requesting Permissions](#requesting-permissions)
  - [Unregistering from Geofencing](#unregistering-from-geofencing)
- [Mobile Inbox](#mobile-inbox)
  - [Setup](#setup-3)
  - [Fetching Messages](#fetching-messages)
  - [Updating Message State](#updating-message-state)
  - [Observing Changes](#observing-changes)
  - [Tracking Clicks](#tracking-clicks)
- [Deep Linking](#deep-linking)
- [Troubleshooting](#troubleshooting)
- [Contributing](#contributing)
- [License](#license)
- [Code Documentation](#code-documentation)

## Sample App

Looking for a working example? Check out our [sample application](./sample/README.md) which
demonstrates all the key features of the Klaviyo Android SDK, including:

- SDK initialization and configuration
- Profile identification and event tracking
- Push notification setup and handling
- In-App Forms integration
- Geofencing integration
- Mobile Inbox
- Deep linking (custom URI schemes and universal tracking links)
- UI for testing SDK functionality

The sample app serves as both a reference implementation and a testing tool for the SDK.

## Requirements

- Kotlin **1.8.0** or later
- Android API level **23** or later

## Installation

1. Include the [JitPack](https://jitpack.io/#klaviyo/klaviyo-android-sdk) repository in your project's build file
   <details>
      <summary>Kotlin DSL</summary>

      ```kotlin
      // settings.gradle.kts
      dependencyResolutionManagement {
          repositories {
              maven(url = "https://jitpack.io")
          }
      }
      ```
   </details>

   <details open>
      <summary>Groovy</summary>

      ```groovy
      // settings.gradle
      dependencyResolutionManagement {
          repositories {
              maven { url "https://jitpack.io" }
          }
      }
      ```
   </details>

2. Add the dependencies to your app's build file
   <details>
      <summary>Kotlin DSL</summary>

      ```kotlin
      // build.gradle.kts
      dependencies {
          implementation("com.github.klaviyo.klaviyo-android-sdk:analytics:4.8.0")
          implementation("com.github.klaviyo.klaviyo-android-sdk:push-fcm:4.8.0")
          implementation("com.github.klaviyo.klaviyo-android-sdk:forms:4.8.0")
          implementation("com.github.klaviyo.klaviyo-android-sdk:location:4.8.0")
          implementation("com.github.klaviyo.klaviyo-android-sdk:inbox:4.8.0") // optional, see Mobile Inbox
      }
      ```
   </details>

   <details open>
      <summary>Groovy</summary>

      ```groovy
       // build.gradle
       dependencies {
           implementation "com.github.klaviyo.klaviyo-android-sdk:analytics:4.8.0"
           implementation "com.github.klaviyo.klaviyo-android-sdk:push-fcm:4.8.0"
           implementation "com.github.klaviyo.klaviyo-android-sdk:forms:4.8.0"
           implementation "com.github.klaviyo.klaviyo-android-sdk:location:4.8.0"
           implementation "com.github.klaviyo.klaviyo-android-sdk:inbox:4.8.0" // optional, see Mobile Inbox
       }
      ```
   </details>

## Initialization
The SDK must be initialized with the short alphanumeric
[public API key](https://help.klaviyo.com/hc/en-us/articles/115005062267#difference-between-public-and-private-api-keys1)
for your Klaviyo account, also known as your Site ID. We require access to the `applicationContext` so the
SDK can be responsive to changes in application state and network conditions, and access `SharedPreferences` to
persist data. Upon initialize, the SDK registers listeners for your application's activity lifecycle callbacks,
to gracefully manage background processes.

`Klaviyo.initialize()` **must** be called before any other SDK methods can be invoked. We recommend initializing from
the earliest point in your application code, the `Application.onCreate()` method.

**Note:** If you are unable to call `initialize` in `Application.onCreate()` (e.g. if your API key is dynamic and not yet available) you
**must** call `Klaviyo.registerForLifecycleCallbacks(applicationContext)` and provide your API key via `initialize`
as early as it is available.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   // Application subclass
   import android.app.Application
   import com.klaviyo.analytics.Klaviyo

   class YourApplication : Application() {
       override fun onCreate() {
           super.onCreate()

           /* ... */

           // Initialize is required before invoking any other Klaviyo SDK functionality
           Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", applicationContext)

           // OR, If unable to call initialize, you must at least register lifecycle listeners
           Klaviyo.registerForLifecycleCallbacks(applicationContext)
       }
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   // Application subclass
   import android.app.Application;
   import com.klaviyo.analytics.Klaviyo;

   public class YourApplication extends Application {
       @Override
       public void onCreate() {
           super.onCreate();

           /* ... */

           // Initialize is required before invoking any other Klaviyo SDK functionality
           Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", getApplicationContext());

           // OR, If unable to call initialize, you must at least register lifecycle listeners
           Klaviyo.registerForLifecycleCallbacks(getApplicationContext());
       }
   }
   ```
</details>

## Profile Identification
The SDK provides methods to identify profiles via the
[Create Client Profile API](https://developers.klaviyo.com/en/reference/create_client_profile).
A profile can be identified by any combination of the following:

- External ID: A unique identifier used by customers to associate Klaviyo profiles with profiles in an external system,
  such as a point-of-sale system. Format varies based on the external system.
- Individual's email address
- Individual's phone number in [E.164 format](https://help.klaviyo.com/hc/en-us/articles/360046055671#h_01HE5ZYJEAHZKY6WZW7BAD36BG)

Identifiers are persisted to local storage so that the SDK can keep track of the current profile.

Profile identifiers and other attributes can be set all at once using the `Profile` data class:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.analytics.model.Profile
   import com.klaviyo.analytics.model.ProfileKey

   val profile = Profile(
       externalId = "USER_IDENTIFIER",
       email = "kermit@klaviyo-demo.com",
       phoneNumber = "+12223334444",
       properties = mapOf(
           ProfileKey.FIRST_NAME to "Kermit",
           ProfileKey.CUSTOM("instrument") to "banjo"
       )
   )

   Klaviyo.setProfile(profile)
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.analytics.model.Profile;
   import com.klaviyo.analytics.model.ProfileKey;
   import java.io.Serializable;
   import java.util.HashMap;
   import java.util.Map;

   Map<ProfileKey, Serializable> properties = new HashMap<>();
   properties.put(ProfileKey.FIRST_NAME.INSTANCE, "Kermit");
   properties.put(new ProfileKey.CUSTOM("instrument"), "banjo");

   Profile profile = new Profile(
       "USER_IDENTIFIER",
       "kermit@klaviyo-demo.com",
       "+12223334444",
       properties
   );

   Klaviyo.setProfile(profile);
   ```
</details>

Or individually with additive fluent setters:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.analytics.model.ProfileKey

   Klaviyo.setExternalId("USER_IDENTIFIER")
       .setEmail("kermit@klaviyo-demo.com")
       .setPhoneNumber("+12223334444")
       .setProfileAttribute(ProfileKey.FIRST_NAME, "Kermit")
       .setProfileAttribute(ProfileKey.CUSTOM("instrument"), "banjo")
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.analytics.model.ProfileKey;

   Klaviyo.setExternalId("USER_IDENTIFIER")
       .setEmail("kermit@klaviyo-demo.com")
       .setPhoneNumber("+12223334444")
       .setProfileAttribute(ProfileKey.FIRST_NAME.INSTANCE, "Kermit")
       .setProfileAttribute(new ProfileKey.CUSTOM("instrument"), "banjo");
   ```
</details>

Either way, the SDK will group and batch API calls to improve performance.

### Reset Profile
Call `Klaviyo.resetProfile()` when a user logs out or before switching users on a shared
device. It clears the tracked profile identifiers and, when Mobile Inbox is installed,
clears on-device Inbox messages for every company.

`Klaviyo.setProfile(profile)` updates or replaces the tracked identifiers. It does not sign
the user out or clear the Inbox. After resetting, use it with the incoming user's identifiers
when they log in.

If your app provides JWTs for personalized In-App Forms, resetting or replacing the profile invalidates the cached JWT. The SDK requests a fresh token when needed for an identified profile.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.analytics.model.ProfileKey

   // Start a profile for Kermit
   Klaviyo.setEmail("kermit@klaviyo-demo.com")
       .setPhoneNumber("+12223334444")
       .setProfileAttribute(ProfileKey.FIRST_NAME, "Kermit")

   // Stop tracking Kermit
   Klaviyo.resetProfile()

   // Start a new profile for Robin
   Klaviyo.setEmail("robin@klaviyo-demo.com")
       .setPhoneNumber("+5556667777")
       .setProfileAttribute(ProfileKey.FIRST_NAME, "Robin")
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.analytics.model.ProfileKey;

   // Start a profile for Kermit
   Klaviyo.setEmail("kermit@klaviyo-demo.com")
       .setPhoneNumber("+12223334444")
       .setProfileAttribute(ProfileKey.FIRST_NAME.INSTANCE, "Kermit");

   // Stop tracking Kermit
   Klaviyo.resetProfile();

   // Start a new profile for Robin
   Klaviyo.setEmail("robin@klaviyo-demo.com")
       .setPhoneNumber("+5556667777")
       .setProfileAttribute(ProfileKey.FIRST_NAME.INSTANCE, "Robin");
   ```
</details>

**Note:** We trim leading and trailing whitespace off of identifier values. 
Empty strings will be ignored with a logged warning. If you are trying to remove an identifier's value,
use `setProfile` or `resetProfile`.

### Anonymous Tracking
Klaviyo will track unidentified users with an autogenerated ID whenever a push token is set or an event is created.
That way, you can collect push tokens and track events prior to collecting profile identifiers such as email or
phone number. When an identifier is provided, Klaviyo will merge the anonymous user with an identified user.

> **Push tokens create profiles:** Registering a push token creates a profile, and that can happen
> before any call to `setProfile`, `setEmail`, or `setPhoneNumber` — in which case Klaviyo creates an
> anonymous profile and merges it once you provide identifying information. This is expected behavior.
> By default the SDK registers the token whenever FCM issues a new one. To take full control of when
> tokens are registered, set `automatic_push_token_forwarding="false"` and call
> `Klaviyo.setPushToken(...)` yourself — see
> [Option B — Manual integration](#option-b--manual-integration) below.

#### Avoiding anonymous profiles

If your app should never create a profile in Klaviyo until the user is known (email, phone number, or external ID), initialize the SDK as usual and hold back the calls below until after you call `setEmail`, `setPhoneNumber`, or `setExternalId`. This guidance was verified against SDK version 4.5.0.

1. **Turn off automatic push token forwarding explicitly.** Leaving the key unset is not enough: depending on SDK version, the SDK still registers tokens automatically when it is absent. Set it to `false`:

   ```xml
   <meta-data
       android:name="com.klaviyo.push.automatic_push_token_forwarding"
       android:value="false" />
   ```

2. **Before identifying the user, do not call:**
   - `Klaviyo.setPushToken(...)`
   - `Klaviyo.createEvent(...)`
   - `Klaviyo.setProfileAttribute(...)` or `Klaviyo.setProfile(...)` with no email, phone number, or external ID
   - `Klaviyo.registerForInAppForms()`
   - `Klaviyo.registerGeofencing()`
   - `Klaviyo.handleUniversalTrackingLink(...)`
3. **After identifying the user,** call `Klaviyo.setPushToken(...)` and register for forms and geofencing as normal. With forwarding off, your app is responsible for calling `setPushToken` again whenever FCM issues a new token.

`Klaviyo.handlePush(...)` and `automatic_push_open_tracking` are safe to use at any time: Klaviyo attributes push opens to the profile the notification was sent to, without creating a new one.

Things to keep in mind:

- **Requests are tagged with identity when they are queued.** Calling `setEmail` later does not change requests that were already queued, and queued requests persist across app launches.
- **Logout and switching users.** `resetProfile()` keeps the push token, and the next profile update after a reset registers it to a new anonymous profile, so don't call it on logout. Instead:
  - On logout, stop making the calls listed above, and call `Klaviyo.unregisterFromInAppForms()` and `Klaviyo.unregisterGeofencing()`.
  - On the next login, call `Klaviyo.setProfile(...)` with all of the new user's identifiers. When the identifiers differ, the SDK starts a fresh profile and sends the stored push token with the new identifiers in a single request. Calling `setEmail` on its own keeps the previous user's other identifiers.
  - Until someone logs in again, the previous user's profile keeps this device's push token and can still receive pushes on it.
- **Existing installs.** If an earlier version of your app already created anonymous profiles, those profiles stay in Klaviyo. A user who later logs in on the same device is merged into their identified profile; users who never log in remain anonymous and must be cleaned up in Klaviyo. Requests queued by the earlier version still send after the update, and users who do not update keep the old behavior.

## Event Tracking
The SDK provides tools for tracking analytics events via the
[Create Client Event API](https://developers.klaviyo.com/en/reference/create_client_event).
A list of common Klaviyo-defined event metrics is provided in `EventMetric`, or
you can use `EventMetric.CUSTOM("name")` for custom event metric names.
Additional event properties can be specified as part of the `Event` object:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.analytics.model.Event
   import com.klaviyo.analytics.model.EventKey
   import com.klaviyo.analytics.model.EventMetric

   val event = Event(EventMetric.VIEWED_PRODUCT)
       .setProperty(EventKey.CUSTOM("Product"), "Coffee Mug")
       .setValue(10.0)
   Klaviyo.createEvent(event)
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.analytics.model.Event;
   import com.klaviyo.analytics.model.EventKey;
   import com.klaviyo.analytics.model.EventMetric;

   Event event = new Event(EventMetric.VIEWED_PRODUCT.INSTANCE)
       .setProperty(new EventKey.CUSTOM("Product"), "Coffee Mug")
       .setValue(10.0);
   Klaviyo.createEvent(event);
   ```
</details>

## Subscriptions

The SDK can subscribe the currently identified profile to a Klaviyo list and record marketing or
transactional consent via the
[Create Client Subscription API](https://developers.klaviyo.com/en/reference/create_client_subscription).
WhatsApp BSUID support is coming soon.

Identify the profile before subscribing (see [Profile Identification](#profile-identification)): the
email address keys the email channel, and the phone number keys the SMS and WhatsApp channels. If a
requested channel is missing its identifier, the request is dropped and a warning is logged.

Subscriptions to push notifications are not created through this API — use the existing
[`Klaviyo.setPushToken`](#collecting-push-tokens) registration path instead.

Request consent for specific channels and sub-types. Email supports `MARKETING` and `OPEN_TRACKING`;
SMS and WhatsApp support `MARKETING` and `TRANSACTIONAL`:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.analytics.model.Subscription

   Klaviyo.setEmail("kermit@example.com").setPhoneNumber("+15005550006")

   val subscription = Subscription(
       listId = "YOUR_LIST_ID",
       channels = Subscription.Channels(
           email = setOf(Subscription.Channels.Email.MARKETING),
           sms = setOf(Subscription.Channels.Messaging.MARKETING)
       )
   )
   Klaviyo.createSubscription(subscription)
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.analytics.model.Subscription;
   import java.util.EnumSet;

   Klaviyo.setEmail("kermit@example.com").setPhoneNumber("+15005550006");

   Subscription.Channels channels = new Subscription.Channels(
       EnumSet.of(Subscription.Channels.Email.MARKETING),
       EnumSet.of(Subscription.Channels.Messaging.MARKETING),
       null
   );
   Klaviyo.createSubscription(new Subscription("YOUR_LIST_ID", channels));
   ```
</details>

Alternatively, grant marketing consent on every channel the profile has an identifier for and let
Klaviyo apply its default channels:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   Klaviyo.createSubscription(Subscription.allAvailableMarketing(listId = "YOUR_LIST_ID"))
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   Klaviyo.createSubscription(Subscription.allAvailableMarketing("YOUR_LIST_ID"));
   ```
</details>

Both entry points accept an optional `customSource` label describing where the signup originated.

## Push Notifications

### Prerequisites
- A [Firebase account](https://firebase.google.com/docs/android/setup) for your Android app
- Familiarity with [Firebase](https://firebase.google.com/docs/cloud-messaging/android/client) documentation
- Configure [Android push](https://help.klaviyo.com/hc/en-us/articles/14750928993307) in your Klaviyo account settings
- Klaviyo `analytics` and `push-fcm` packages
- If you expect to use deep links in your push notifications, see the [deep linking](#deep-linking) section below.

> **Which option should I use?**
>
> Choose **Option A — Automatic integration** for a minimal-boilerplate setup. With two
> manifest flags, the SDK tracks push opens automatically and registers the push token for you —
> no `Klaviyo.handlePush()` calls and no manual token wiring.
>
> Choose **Option B — Manual integration** if you need direct control over token collection or
> intent handling — for example, a custom `FirebaseMessagingService`, a bespoke deep-link/intent
> flow, or an app that manages its own push-token pipeline.

### Setup

To specify an icon and/or color for Klaviyo notifications, add the following optional metadata elements to the
application component of `AndroidManifest.xml`. Absent these keys, the firebase keys
`com.google.firebase.messaging.default_notification_icon` and `com.google.firebase.messaging.default_notification_color` 
will be used if present, else we fall back on the application's launcher icon, and omit setting a color.   

```xml
<!-- AndroidManifest.xml -->
<manifest>
    <!-- ... -->
    <application>
        <!-- ... -->
        <meta-data android:name="com.klaviyo.push.default_notification_icon"
            android:resource="{YOUR_ICON_RESOURCE}" />
        <meta-data android:name="com.klaviyo.push.default_notification_color"
            android:resource="{YOUR_COLOR}" />
    </application>
</manifest>
```

### Option A — Automatic integration

Automatic integration is controlled by two independent manifest flags, covering the two pieces of
push integration that otherwise require code in your app:

- **Push open tracking** (`automatic_push_open_tracking`) — **opt-in** (off by default). Set it to
  `true` and the SDK detects when a user taps a Klaviyo notification and records the `Opened Push`
  event for you, so you do **not** need to call `Klaviyo.handlePush(intent)` anywhere. Notification
  taps deliver the deep link to your app as an `Intent` rather than to a registered handler — see
  [Deep Linking](#deep-linking).
- **Push token registration** (`automatic_push_token_forwarding`) — set it to `true` and the SDK
  fetches the current FCM token and registers it with Klaviyo, so you do **not** need to call
  `Klaviyo.setPushToken(...)` yourself.

Set both to `true` for the zero-boilerplate setup.

`automatic_push_token_forwarding` has three states, because leaving it unset is not the same as
setting it to `false`:

| Value       | Behavior                                                                                                                                                                                                                                |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **not set** | The SDK attempts to register the token when FCM issues a new one, dependent upon `initialize`ing, and updates status on app resume *if* a token is registered. Preserves backwards compatibility with 4.4.1 and earlier.                |
| **`true`**  | The SDK proactively registers the push token on `Klaviyo.initialize`, and on app resume. You don't need to call `Klaviyo.setPushToken` at all.                                                                                          |
| **`false`** | The SDK **never** registers the token automatically. You must call `Klaviyo.setPushToken` to set the token. The SDK will still update permission state on app resume once a token is set. See [Option B](#option-b--manual-integration) |

Set it to `true` if you want the SDK to own the token completely. That also covers a token that
already existed before you integrated the SDK, which the unset behavior does not: FCM calls
`onNewToken` only when it generates or rotates a token.

#### Step 1 — Enable automatic push integration in `AndroidManifest.xml`

Add the following meta-data to the `<application>` element. Note the `com.klaviyo.push.`
namespace — it matches the existing Klaviyo notification meta-data keys. **The exact keys are
required**; a bare `com.klaviyo.automatic_push_open_tracking` (without the `push.` segment) is
silently ignored.

```xml
<!-- AndroidManifest.xml -->
<manifest>
    <!-- ... -->
    <application>
        <!-- ... -->
        <meta-data
            android:name="com.klaviyo.push.automatic_push_open_tracking"
            android:value="true" />
        <meta-data
            android:name="com.klaviyo.push.automatic_push_token_forwarding"
            android:value="true" />
    </application>
</manifest>
```

#### Step 2 — Initialize the SDK

```kotlin
import com.klaviyo.analytics.Klaviyo

Klaviyo.initialize("YOUR_PUBLIC_API_KEY", applicationContext)
```

That's it. With both flags set, `initialize()` covers both concerns above:

- **Open tracking** records an `Opened Push` event for every Klaviyo notification tap.
- **Token registration** happens at `initialize()` **and** again on every app foreground, so
  token rotations are picked up on those events.

#### Displaying notifications

The automatic flags remove the manual **token wiring** and **`handlePush()`** calls — they do
**not** remove the requirement to *receive and display* notifications. `KlaviyoPushService` is
still what displays Klaviyo notifications, and it is registered automatically by the SDK unless
your app provides its own `FirebaseMessagingService` (see [Advanced Setup](#advanced-setup)).

If you run multiple push providers and don't register `KlaviyoPushService`, set
`automatic_push_token_forwarding="true"` — the fetch at initialize and on each foreground works
without the service, so the SDK still gets the token. Klaviyo message **display** does require the
service.

#### The two flags are independent

`automatic_push_open_tracking` and `automatic_push_token_forwarding` are independent, and either can
be set without the other. Both are opt-in — leave them unset and nothing changes.

To own your own push-token pipeline (for example, forwarding a single token to multiple providers),
set `automatic_push_token_forwarding="false"` and register the token yourself via
`Klaviyo.setPushToken(...)` as in Option B. That single flag is a complete opt-out: it disables
**both** the fetch at initialize/foreground **and** `KlaviyoPushService.onNewToken` forwarding — no
custom `FirebaseMessagingService` required. Your explicit `Klaviyo.setPushToken(...)` calls always
work, regardless of the flag.

For a runnable reference, see the sample app's **`automatic`** product flavor
([`sample/src/automatic/`](sample/src/automatic/)) and the
[sample README](sample/README.md#integration-styles-product-flavors).

### Option B — Manual integration

#### Collecting Push Tokens
In order to send push notifications to your users, you must collect their push tokens and register them with Klaviyo.
This is done via the `Klaviyo.setPushToken` method, which registers the push token and current authorization state
via the [Create Client Push Token API](https://developers.klaviyo.com/en/reference/create_client_push_token).

If you set `automatic_push_token_forwarding="true"` (see Option A), the SDK handles this for you and you can skip
this section. The steps below apply when you set it to `"false"`, or when your app supplies its own
`FirebaseMessagingService`.

Forward tokens yourself: call `Klaviyo.setPushToken()` from your own `onNewToken()` (see
[Advanced Setup](#advanced-setup)), and also fetch the current token on startup — `onNewToken` only fires when FCM
*generates or rotates* a token, so it does **not** fire for a token that already existed before the SDK was
integrated, nor when FCM auto-init is disabled.
Add the following to your application or main activity's `.onCreate()` method:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.google.firebase.messaging.FirebaseMessaging
   import com.klaviyo.analytics.Klaviyo

   // Fetches the current push token and registers with Push SDK
   FirebaseMessaging.getInstance().token.addOnSuccessListener { pushToken ->
       Klaviyo.setPushToken(pushToken)
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.google.firebase.messaging.FirebaseMessaging;
   import com.klaviyo.analytics.Klaviyo;

   // Fetches the current push token and registers with Push SDK
   FirebaseMessaging.getInstance().getToken().addOnSuccessListener(pushToken -> {
       Klaviyo.setPushToken(pushToken);
   });
   ```
</details>

After setting a push token, the Klaviyo SDK will automatically track changes to
the user's notification permission whenever the application is opened or resumed from the background.

**Reminder**: `Klaviyo.initialize` is required before using any other Klaviyo SDK functionality, even 
if you are only using the SDK for push notifications and not analytics.

> Android 13 introduced a new [runtime permission](https://developer.android.com/develop/ui/views/notifications/notification-permission)
 for displaying notifications. The Klaviyo SDK automatically adds the
 [`POST_NOTIFICATIONS`](https://developer.android.com/reference/android/Manifest.permission#POST_NOTIFICATIONS)
 permission to the manifest, but you will need to request user permission according to 
 [Android best practices](https://source.android.com/docs/core/display/notification-perm)
 and the best user experience in the context of your application. The linked resources
 provide code examples for requesting permission and handling the user's response.

##### Push tokens and multiple profiles
Push tokens are automatically associated with new profiles when you call `setProfile` or `resetProfile`.
No additional action is required. 

#### Receiving Push Notifications
When `KlaviyoPushService` is registered, it handles displaying Klaviyo notifications via the `onMessageReceived` method regardless of
whether the app is in the foreground or background. You can send test notifications to a specific token using
the [push notification preview](https://help.klaviyo.com/hc/en-us/articles/18011985278875) feature in order
to test your integration. If you wish to customize how notifications are displayed, see [Advanced Setup](#advanced-setup).

##### Rich Push
[Rich Push](https://help.klaviyo.com/hc/en-us/articles/16917302437275) is the ability to add images to
push notification messages. No additional setup is needed to support rich push. Downloading the image and
attaching it to the notification is handled within `KlaviyoPushService`. If an image fails to download
(e.g. if the device has a poor network connection) the notification will be displayed without an image
after the download times out.

##### Push Action Buttons
[Push Action Buttons](https://help.klaviyo.com/hc/en-us/article/46285872166683) provide the ability to add clickable buttons to
push notification messages. These buttons can show custom text, and, when clicked, deep link or open your app.
A notification can include up to 3 buttons. No additional SDK setup is required.

##### Tracking Open Events
To track push notification opens, you must call `Klaviyo.handlePush(intent)` when your app is launched from an intent.
This method will check if the app was opened from a notification originating from Klaviyo and if so, create an 
`Opened Push` event with required message tracking parameters. For example:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import android.content.Intent
   import android.os.Bundle
   import com.klaviyo.analytics.Klaviyo

   // Main Activity

   override fun onCreate(savedInstanceState: Bundle?) {
       /* ... */

       onNewIntent(intent)
   }

   override fun onNewIntent(intent: Intent?) {
       /* ... */

       // Tracks when a system tray notification is opened
       Klaviyo.handlePush(intent)
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import android.content.Intent;
   import android.os.Bundle;
   import com.klaviyo.analytics.Klaviyo;

   // Main Activity

   @Override
   protected void onCreate(Bundle savedInstanceState) {
       /* ... */

       onNewIntent(getIntent());
   }

   @Override
   protected void onNewIntent(Intent intent) {
       /* ... */

       // Tracks when a system tray notification is opened
       Klaviyo.handlePush(intent);
   }
   ```
</details>

**Note:** Intent handling may differ depending on your app's architecture. By default, the Klaviyo SDK will use your
app's launch intent for a tapped notification. Adjust this example to your use-case, ensuring that 
`Klaviyo.handlePush(intent)` is called whenever your app is opened from a notification.

##### Silent Push Notifications
Silent push notifications (also known as background pushes) allow your app to receive payloads from Klaviyo without 
displaying a visible alert to the user. These are typically used to trigger background behavior, such as displaying 
content, personalizing the app interface, or downloading new information from a server. Silent push notifications 
are handled by utilizing the `RemoteMessage.isKlaviyoMessage` and `RemoteMessage.isKlaviyoNotification` 
extension properties, where a Klaviyo message is a silent push if `RemoteMessage.isKlaviyoMessage` is `true` and
`RemoteMessage.isKlaviyoNotification` is `false`. See `Custom Data` and `Advanced Setup` sections below for 
additional information and setup examples.

##### Custom Data
Klaviyo messages can also include key-value pairs (custom data) for both standard and silent push notifications.
You can access these key-value pairs using the extension property `RemoteMessage.keyValuePairs` and check for their
presence with the boolean extension property `RemoteMessage.hasKlaviyoKeyValuePairs`. This enables you to extract
additional information from the push payload and handle it appropriately - for instance, by triggering background
processing, logging analytics events, or dynamically updating app content.

### Advanced Setup
If you'd prefer to have your own implementation of `FirebaseMessagingService`, e.g. to handle push messages from
multiple sources, follow the FCM setup docs including referencing your own service class in the manifest. 
We include the default Klaviyo Push Service in our SDK Manifest (which will be merged into the final APK),
but if you'd like to override this you can.

```xml
<!-- AndroidManifest.xml -->
<manifest>
    <!-- ... -->
    <application>
        <!-- ... -->
        <service android:name="your.package.name.YourPushService" android:exported="false">
            <intent-filter>
                <action android:name="com.google.firebase.MESSAGING_EVENT" />
            </intent-filter>
        </service>
    </application>
</manifest>
```

The `Application` code snippets above for handling push tokens and intents are still required.

You may either subclass `KlaviyoPushService` or invoke the necessary Klaviyo SDK methods in your service.
`KlaviyoPushService` is automatically added to your manifest by our SDK, if you prefer to use
your own implementation it will take precedence over our implementation.

1. Subclass `KlaviyoPushService`:
    ```kotlin
    import com.google.firebase.messaging.RemoteMessage
    import com.klaviyo.pushFcm.KlaviyoPushService
    import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoNotification

    class YourPushService : KlaviyoPushService() {
        override fun onNewToken(newToken: String) {
            // Invoking the super method will ensure Klaviyo SDK gets the new token
            super.onNewToken(newToken)
        }

        override fun onMessageReceived(message: RemoteMessage) {
            // Invoking the super method allows Klaviyo SDK to handle Klaviyo messages
            super.onMessageReceived(message)
        
            // This extension method allows you to distinguish Klaviyo from other sources
            if (!message.isKlaviyoMessage) {
                TODO("Handle non-Klaviyo messages")
            }
        }
   
        override fun onKlaviyoNotificationMessageReceived(message: RemoteMessage) {
            TODO("Customize standard notification handling here")
        }

        override fun onKlaviyoCustomDataMessageReceived(customData: Map<String, String>, message: RemoteMessage) {
            TODO("Customize handling of custom key-value data here")
        }
    }
    ```

2. Subclass `FirebaseMessagingService` and invoke Klaviyo SDK methods directly
    ```kotlin
    import com.google.firebase.messaging.FirebaseMessagingService
    import com.google.firebase.messaging.RemoteMessage
    import com.klaviyo.analytics.Klaviyo
    import com.klaviyo.pushFcm.KlaviyoNotification
    import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoNotification

    class YourPushService : FirebaseMessagingService() {

        override fun onNewToken(newToken: String) {
            super.onNewToken(newToken)
            Klaviyo.setPushToken(newToken)
        }

        override fun onMessageReceived(message: RemoteMessage) {
            super.onMessageReceived(message)

            // This extension method allows you to distinguish Klaviyo from other sources
            if (message.isKlaviyoMessage) {
                 if (message.isKlaviyoNotification) {
                    // Handle displaying a notification from Klaviyo
                    KlaviyoNotification(message).displayNotification(this)
                 }
                 if (message.hasKlaviyoKeyValuePairs) {
                    TODO("Handle custom data in Klaviyo messages")
                 }
            } else {
                 TODO("Handle non-Klaviyo messages")
            }
        }
    }
    ```

**Note:** Klaviyo uses [data messages](https://firebase.google.com/docs/cloud-messaging/android/receive)
to provide consistent notification formatting. As a result, all Klaviyo notifications are
handled via `onMessageReceived` regardless of the app being in the background or foreground.
If you are working with multiple remote sources, you can check whether a message originated
from Klaviyo with the extension method `RemoteMessage.isKlaviyoMessage`.

#### Custom Notification Handling
In addition to the standard notification processing, the Klaviyo Android SDK provides two open methods for
advanced push handling:
- `onKlaviyoNotificationMessageReceived(RemoteMessage message)`: Invoked when a standard Klaviyo push notification is
  received. Override this method to customize how notifications are displayed or processed.
- `onKlaviyoCustomDataMessageReceived(Map<String, String> customData, RemoteMessage message)`: Invoked when a Klaviyo
  message contains custom key-value pairs. Override this method to handle additional custom data (e.g., triggering
  background tasks or logging analytics) that may accompany your push notifications.

#### Custom Notification Display
If you wish to fully customize the display of notifications, we provide a set of `RemoteMessage` 
extensions such as `import com.klaviyo.pushFcm.KlaviyoRemoteMessage.body` to access all the properties sent from Klaviyo.
We also provide an `Intent.appendKlaviyoExtras(RemoteMessage)` extension method, which attaches the data to your
notification intent that the Klaviyo SDK requires in order to track opens when you call `Klaviyo.handlePush(intent)`.

## In-App Forms

[In-App Forms](https://help.klaviyo.com/hc/en-us/articles/34567685177883) are messages displayed to mobile app 
users while they are actively using your app. You can create new In-App Forms in a drag-and-drop editor in the 
Sign-Up Forms tab in Klaviyo. Follow the instructions in this section to integrate forms with your app. The SDK will
display forms according to their targeting and behavior settings and collect delivery and engagement analytics automatically.

In-App Forms supports advanced targeting and segmentation. In your Klaviyo account, you can configure forms to target or 
exclude specific segments of profiles and configure event-based triggers and delays.
See the table below to understand available features by SDK version.

### Prerequisites
- Klaviyo `analytics` and `forms` packages
- If you expect to use deep links in forms, see the [deep linking](#deep-linking) section below.
- We strongly recommend using the latest version of the SDK to ensure compatibility with the latest In-App Forms features.
  The minimum SDK version supporting In-App Forms is `3.2.0`, and a feature matrix is provided below. Forms that leverage
  unsupported features will not appear in your app until you update to a version that supports those features.
- Please read the [Migration Guide](MIGRATION_GUIDE.md) whenever you upgrade, to understand changes to In-App Forms behavior.

| Feature              | Minimum SDK Version |
|----------------------|---------------------|
| Basic In-App Forms   | 3.2.0               |
| Time Delay           | 4.0.0               |
| Audience Targeting   | 4.0.0               |
| Event Triggers       | 4.1.0               |
| Form Lifecycle Hooks | 4.4.0               |
| External URL CTAs    | 4.5.1               |

### Setup
To begin, call `Klaviyo.registerForInAppForms()` after initializing the SDK with your public API key.
Once registered, the SDK may launch an overlay Activity at any time to present a form according to its targeting and 
behavior settings configured in your Klaviyo account. For the best user experience, we recommend registering after any
splash screen or loading animations have completed. Depending on your app's architecture, this might be in your
`Application.onCreate()` method, or in the `onCreate()` method of your main activity.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.forms.registerForInAppForms
   import com.klaviyo.forms.unregisterFromInAppForms

   // You can register as soon as you've initialized
   Klaviyo
       .initialize("KLAVIYO_PUBLIC_API_KEY", applicationContext)
       .registerForInAppForms()

   // ... or any time thereafter
   Klaviyo.registerForInAppForms()

   // ... Unregister later, if appropriate (e.g. on logout)
   Klaviyo.unregisterFromInAppForms()
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.forms.KlaviyoForms;

   // You can register as soon as you've initialized
   Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", getApplicationContext());
   KlaviyoForms.registerForInAppForms();

   // ... or any time thereafter
   KlaviyoForms.registerForInAppForms();

   // ... Unregister later, if appropriate (e.g. on logout)
   KlaviyoForms.unregisterFromInAppForms();
   ```
</details>

#### In-App Forms Session Configuration

A "session" is considered to be a logical unit of user engagement with the app, defined as a series of foreground 
interactions that occur within a continuous or near-continuous time window. This is an important concept for In-App Forms,
as we want to ensure that a user will not see the same forms multiple times within a single session.

A session will time out after a specified period of inactivity. When a user launches the app, if the time between
the previous interaction with the app and the current one exceeds the specified timeout, we will consider this a new session.

This timeout has a default value of 3600 seconds (1 hour), but it can be customized. To do so, pass an `InAppFormsConfig`
object to the `registerForInAppForms()` method. For example, to set a session timeout of 30 minutes:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.forms.InAppFormsConfig
   import kotlin.time.Duration.Companion.minutes

   // e.g. to configure a session timeout of 30 minutes
   val config = InAppFormsConfig(
       sessionTimeoutDuration = 30.minutes,
   )

   Klaviyo.registerForInAppForms(config)
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.forms.KlaviyoForms;
   import com.klaviyo.forms.InAppFormsConfig;

   // e.g. to configure a session timeout of 30 minutes (1800 seconds)
   InAppFormsConfig config = new InAppFormsConfig(1800);

   KlaviyoForms.registerForInAppForms(config);
   ```
</details>

**Note:** After unregistering, the next call to `registerForInAppForms()` will be considered a new session by the SDK.

#### Open a form by ID

After registering for In-App Forms, request a form from the main thread:

```kotlin
import com.klaviyo.forms.openForm

Klaviyo.openForm("FORM_ID")
```

```java
KlaviyoForms.openForm("FORM_ID");
```

Manual opening overrides automatic targeting and timing rules. The form must be available to
the current account and runtime. A request does not guarantee display; use the existing form
lifecycle handler to observe when a form is actually shown. Each request is forwarded when
forms data is ready, including when another form is visible; Forms controls presentation.

While forms data loads, the SDK retains only the latest request, for less than `eventReplayWindow`
(10 seconds by default, capped at 30 seconds). Setting it to zero skips waiting and still allows
ready requests. The window is captured when the session starts. A JS handshake alone does not
indicate that forms data is ready. Blank IDs are ignored; other IDs are passed through unchanged.
Requests expire or are discarded on unregister, load failure, account change, reset, or an
incompatible profile change. Compatible profile enrichment preserves a pending request.
Calling `openForm` before registration or after a failed load logs and drops the request;
it does not register or retry the session.

#### Form Loading and Event Replay

`InAppFormsConfig` also accepts a loading timeout and a recent-event replay window:

```kotlin
import kotlin.time.Duration.Companion.seconds

Klaviyo.registerForInAppForms(
    InAppFormsConfig(loadTimeout = 30.seconds, eventReplayWindow = 20.seconds)
)
```

Java callers can specify session, loading, and replay timeouts in seconds:

```java
KlaviyoForms.registerForInAppForms(new InAppFormsConfig(3600, 30, 20));
```

The loading timeout starts after the initial JWT wait and covers loading through the JavaScript
handshake. It is captured when initialization starts. Omit `loadTimeout` to use the SDK's network
timeout; zero, negative, infinite, or unrepresentable values also use that fallback and log a warning.
This setting does not change the JWT wait or the inactivity timeout.

Replay defaults to 10 seconds and is capped at 30 seconds. Negative values become zero; values above
30 seconds, including positive infinity, become 30 seconds. Zero disables historical replay while
live events continue. The SDK retains at most 10 events for 30 seconds from their original arrival,
even before Forms registration. Events exactly at the requested age limit are excluded. Replay
preserves event IDs and timestamps. Changing API keys, resetting the profile, or replacing an
identified user clears outgoing history; identifying an anonymous user or enriching the same profile
preserves recent events such as the original app launch.

#### Initialization Failure and Host Retry

Set `onFailure` to receive a no-argument callback once per terminal failure before the JavaScript
handshake: a loading timeout, missing required HTML, fatal main-frame load error, renderer failure,
or a JavaScript initialization Abort.
The callback runs on the main thread after the old WebView is destroyed, its reference is cleared,
and its timers, pending load and bridge observers are stopped. You can register again directly from
the handler. The SDK does not retry automatically.

```kotlin
var retriesRemaining = 1

fun registerForms() {
    Klaviyo.registerForInAppForms(
        InAppFormsConfig(
            onFailure = {
                // Optional host policy: retry at most once per launch.
                if (retriesRemaining > 0) {
                    retriesRemaining--
                    registerForms()
                }
            }
        )
    )
}

registerForms()
```

Java callers can pass an `InAppFormsFailureHandler` lambda, with or without custom timeouts:

```java
KlaviyoForms.registerForInAppForms(new InAppFormsConfig(
    3600, 30, 20, () -> Log.w("Forms", "Initialization failed")
));
```

This callback reports initialization failure; it does not report service health or whether a form
is eligible to display. Success, ordinary subresource errors, missing optional JWTs, explicit
unregister, replacement and failures after the handshake do not invoke it. Each load attempt captures
its handler when it starts. Registering again during an active attempt updates configuration for
future attempts without restarting that load or replacing its handler. Automatic rebuilds retain the
active registration's handler; explicit unregister releases the SDK's reference to it.

### Personalized Forms Authentication

>  ℹ️ Personalization is available in SDK version `4.6.0` and higher.

Personalized In-App Forms show content from the signed-in user's Klaviyo profile. Your app proves who the user is with a JSON Web Token (JWT).

To set up personalization, see [Set up authentication for dynamic content in forms](https://developers.klaviyo.com/en/docs/set_up_authentication_for_dynamic_content_in_forms) for the OAuth and token endpoint setup, and [How to add dynamic content to a form](https://help.klaviyo.com/hc/en-us/articles/60520185362971) for building the form.

Set up an authenticated endpoint on your backend that gets a fresh client token for the signed-in user from Klaviyo through OAuth token exchange. Keep your OAuth client secret and server token on your server. The client token carries the `iat` and `exp` claims the SDK uses to schedule refreshes, and is tied to the email your backend sends in the exchange. Use the same email you identify the profile with in the SDK. Keep the SDK's profile identifiers in sync with the signed-in user (see [Profile Identification](#profile-identification)).

After initializing the SDK, register a provider that fetches a token from your backend:

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo

   Klaviyo.registerAuthTokenProvider { callback ->
       // Replace with your own call. Apply a timeout to the request.
       authService.fetchKlaviyoJwt(
           onSuccess = { jwt -> callback.onSuccess(jwt) },
           onError = { error -> callback.onFailure(error) }
       )
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;

   Klaviyo.registerAuthTokenProvider(callback ->
       // Replace with your own call. Apply a timeout to the request.
       authService.fetchKlaviyoJwt(
           jwt -> callback.onSuccess(jwt),
           error -> callback.onFailure(error)
       )
   );
   ```
</details>

Register the provider once and keep it registered across profile changes.

On logout, clear the SDK profile:

```kotlin
Klaviyo.resetProfile()
```

A form that is already open keeps its token until it expires, whether you call `resetProfile()` or `unregisterAuthTokenProvider()`. `unregisterAuthTokenProvider()` turns personalization off. It is not a logout.

#### Provider requirements

The SDK does not time out your provider, so your code must:

- **Call back exactly once.** Call `onSuccess(jwt)` or `onFailure(error)` for each call to `fetchToken`.
  The SDK calls `fetchToken` whenever it needs a fresh token, on a background thread, and you may
  call back from any thread.
- **Report errors through `onFailure`.** The SDK tries to catch exceptions, but the safest path is to
  handle your own errors and respond through `onFailure`.
- **Bound your own work.** Apply a timeout to every network call. A provider that never calls back blocks later token fetches until you register, unregister or reset the profile.
- **Fail fast.** If you cannot produce a token, for example when no user is signed in, call `onFailure` instead of waiting or retrying.
- **Pass on the original network error.** The SDK retries after reconnect when it finds an `UnknownHostException` or a `SocketException` in the cause chain, so pass the original exception to `onFailure` or wrap it as the `cause`.

### Previewing Draft Forms on a Device

>  ℹ️ Previewing draft forms, by push or by preview link, is available in SDK version `4.7.0` and higher.

You can preview a draft form on a device in two ways: send a push from the form editor, which is the
preferred way, or scan the QR code and open the preview link.

To send a push, open the form editor and choose **Preview on device** > **Send push**, then pick a
saved test device. The device gets a notification, and tapping it opens the draft form in your app.
This needs no code beyond the standard push setup (see [Push Notifications](#push-notifications)):
`KlaviyoPushService` displays the notification, and `Klaviyo.handlePush(intent)` or automatic push
open tracking (`automatic_push_open_tracking`) starts the preview when the notification is tapped.

To use the QR code, open **Preview on device** in the form editor; it shows a QR code and a preview
link for the draft form. The link is a deep link into your app with a
`klaviyo-forms-preview` query parameter holding a short-lived preview token. Pass deep links to
`handleFormsPreviewLink` before your own routing: it starts a preview session and returns `true` for
a preview link, and returns `false`, changing nothing, for every other link. It works with custom
schemes and App Links. If forms are registered, they restart in preview mode; if not, the preview
starts when you call `registerForInAppForms`.

Call `handleFormsPreviewLink` wherever you already route deep links (see
[Deep Linking](#deep-linking)), before your own routing:

```kotlin
override fun onNewIntent(intent: Intent?) {
    super.onNewIntent(intent)
    if (Klaviyo.handleFormsPreviewLink(intent?.data)) return
    // Your own deep link handling
}
```

On a cold launch the link arrives via the intent in `onCreate`, so call it there too.

You can also start a preview with a token directly using `Klaviyo.startFormsPreview(token)`, and end
it with `Klaviyo.endFormsPreview()`. From Java, use `KlaviyoForms.handleFormsPreviewLink(uri)`,
`KlaviyoForms.startFormsPreview(token)` and `KlaviyoForms.endFormsPreview()`.
Preview tokens only read a saved draft and expire after 30 minutes. The SDK keeps them in memory
only and never logs them.

### Monitoring Form Lifecycle Events

> Form lifecycle events are available in SDK version 4.4.0 and higher. External URL CTA
> routing and `event.deepLinkUrl` support for external URLs require SDK version 4.5.1 and higher.

You can register a handler to receive callbacks whenever a form is shown, dismissed, or a CTA button is tapped.
This is useful for forwarding engagement data to a third-party analytics platform such as Amplitude, Segment, or Mixpanel.

The handler is invoked on the **main thread**, so avoid performing long-running or blocking work inside it.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.forms.FormLifecycleEvent.FormCtaClicked
   import com.klaviyo.forms.FormLifecycleEvent.FormDismissed
   import com.klaviyo.forms.FormLifecycleEvent.FormShown
   import com.klaviyo.forms.registerFormLifecycleHandler
   import com.klaviyo.forms.unregisterFormLifecycleHandler

   Klaviyo.registerFormLifecycleHandler { event ->
       when (event) {
           is FormShown -> {
               // e.g. myAnalytics.track("Form Shown", mapOf("formId" to event.formId, "formName" to event.formName))
           }
           is FormDismissed -> {
               // e.g. myAnalytics.track("Form Dismissed", mapOf("formId" to event.formId, "formName" to event.formName))
           }
           is FormCtaClicked -> {
               // Fires for both in-app deep-link CTAs and CTAs that open an external URL
               // (SDK 4.5.1+); event.deepLinkUrl carries whichever URL the CTA navigates to.
               // e.g. myAnalytics.track("Form CTA Clicked", mapOf(
               //     "formId" to event.formId,
               //     "formName" to event.formName,
               //     "buttonLabel" to event.buttonLabel,
               //     "deepLinkUrl" to event.deepLinkUrl.toString()
               // ))
           }
       }
   }

   // To stop receiving events, unregister the handler
   Klaviyo.unregisterFormLifecycleHandler()
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.forms.FormLifecycleEvent;
   import com.klaviyo.forms.KlaviyoForms;

   KlaviyoForms.registerFormLifecycleHandler(event -> {
       if (event instanceof FormLifecycleEvent.FormShown shown) {
           // e.g. myAnalytics.track("Form Shown", ...)
       } else if (event instanceof FormLifecycleEvent.FormDismissed dismissed) {
           // e.g. myAnalytics.track("Form Dismissed", ...)
       } else if (event instanceof FormLifecycleEvent.FormCtaClicked ctaClicked) {
           // Fires for both deep-link and external-URL CTAs (SDK 4.5.1+);
           // ctaClicked.getDeepLinkUrl() carries whichever URL the CTA navigates to.
           // e.g. myAnalytics.track("Form CTA Clicked", ...)
       }
   });

   // To stop receiving events, unregister the handler
   KlaviyoForms.unregisterFormLifecycleHandler();
   ```
</details>

Registering a lifecycle handler is optional and does not affect normal form behavior — forms are displayed and dismissed
regardless of whether a handler is registered. Only one handler can be registered at a time; calling
`registerFormLifecycleHandler` again replaces the previous registration.

### Decide whether a form can appear

Install an optional synchronous display handler before calling `registerForInAppForms()`.
Return `true` to allow the form or `false` to prevent it from appearing. The handler runs on
the main thread. With no display handler, or if the handler throws, the SDK allows the form.

```kotlin
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.forms.registerFormWillDisplayHandler

Klaviyo.registerFormWillDisplayHandler { form -> form.formId != "FORM_ID_TO_BLOCK" }
```

Java apps can call `KlaviyoForms.registerFormWillDisplayHandler(form -> !form.getFormId().equals("FORM_ID_TO_BLOCK"))`.
Registering again replaces the current display handler. Call `unregisterFormWillDisplayHandler()` to remove it.

## Geofencing

[Geofencing](https://help.klaviyo.com/hc/en-us/articles/45194892526747) allows you to trigger events when users enter or exit geographic regions defined in your Klaviyo account.
The SDK monitors permission, syncs geofence data from Klaviyo, registers them with device location services, 
and creates events when transitions occur. These events can be used to trigger flows, segment profiles, 
and drive location-based marketing.

### Setup
To begin, call `Klaviyo.registerGeofencing()` after initializing the SDK with your public API key.
We recommend calling this as early as possible in your application lifecycle, ideally at app launch.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.location.registerGeofencing
   import com.klaviyo.location.unregisterGeofencing

   // You can register as soon as you've initialized
   Klaviyo
       .initialize("KLAVIYO_PUBLIC_API_KEY", applicationContext)
       .registerGeofencing()

   // ... or any time thereafter
   Klaviyo.registerGeofencing()

   // ... Unregister later, if appropriate
   Klaviyo.unregisterGeofencing()
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.analytics.Klaviyo;
   import com.klaviyo.location.KlaviyoLocation;

   // You can register as soon as you've initialized
   Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", getApplicationContext());
   KlaviyoLocation.registerGeofencing();

   // ... or any time thereafter
   KlaviyoLocation.registerGeofencing();

   // ... Unregister later, if appropriate
   KlaviyoLocation.unregisterGeofencing();
   ```
</details>

### Requesting Permissions

The SDK automatically adds the following manifest permissions:
- `ACCESS_FINE_LOCATION` - Required for precise geofence detection
- `ACCESS_COARSE_LOCATION` - Required by Android, but the user must grant "Precise" location for geofencing to work.
- `ACCESS_BACKGROUND_LOCATION` - Required on Android 10+ for geofences to work when the app is in the background
- `RECEIVE_BOOT_COMPLETED` - Allows the SDK to restore geofences after device reboot

You are responsible for requesting runtime permission from users according to
[Android best practices](https://developer.android.com/develop/sensors-and-location/location/permissions).

> ⚠️ **Important**: Geofencing requires "Allow all the time" and "Precise" location authorization.
> If the user only grants "Allow only while using the app" or "coarse" permissions, geofencing will not be active.
> 
> Background location permission requires a separate permission request on Android 10+.
> See [Android documentation](https://developer.android.com/develop/sensors-and-location/location/permissions#background)
> for guidance on requesting background location permission.

**Note:** Unregistering removes all geofences from Android's location services and stops monitoring for permission changes.

## Mobile Inbox

> Mobile Inbox is available in SDK version `4.7.0` and higher.

Mobile Inbox keeps the Klaviyo push notifications delivered to a device in an on-device inbox, so your app can
show them in its own UI after the notification has left the system tray. The SDK captures each push, stores it
locally (up to 100 messages per company, newest kept), and gives you the messages along with read and archived
state. If the push carries an `expires_at` time, the SDK removes the message once that time has passed and never
returns it from a read or a count; a message without one stays until the newest-100 limit removes it. The SDK does not
provide inbox UI, and it does not open a message's destination for you.

### Setup
Add the `inbox` module to your dependencies (see [Installation](#installation)). There is no register call and no
manifest change. The module starts capturing delivered Klaviyo pushes at app launch, and capture does not wait for
`Klaviyo.initialize`. A push is captured only when its payload sets `send_to_inbox` to `true` or `1`.

Capture runs when the SDK receives a Klaviyo push, before the notification is displayed, so it works with the
default `KlaviyoPushService` and with a host-owned service (see [Advanced Setup](#advanced-setup)) that subclasses
`KlaviyoPushService` and calls `super.onMessageReceived`, or calls `KlaviyoNotification(message).displayNotification(context)`.
If you display Klaviyo notifications entirely yourself without either call, nothing reaches the SDK and the push is
not captured.

For a runnable reference, see the sample app's [Mobile Inbox screen](sample/src/main/java/com/klaviyo/sample/InboxActivity.kt)
and its [view model](sample/src/main/java/com/klaviyo/sample/InboxViewModel.kt).

> ⚠️ **Important**: Capture is best-effort. A push is not captured when:
> - The payload does not set `send_to_inbox` to `true` or `1` (a missing, `false` or `0` value opts the push out of the inbox).
> - Notifications are disabled for your app (Android 13+ `POST_NOTIFICATIONS` denied, or turned off in settings).
>   The push can still arrive as a data message, but it is not added to the inbox, so the inbox can be missing
>   messages the user never saw.
> - The store write takes longer than one second. The notification is still displayed, and the write finishes in
>   the background.

The module ships its own consumer ProGuard/R8 rules, so no additional rules are needed.

Reads and state changes cover the company the SDK was initialized with, so they return empty results until
`Klaviyo.initialize` has run.

### The Message Model
Each message is an envelope plus typed content. The envelope holds what every message has: its title and body,
destination, send time and read and archived state. The content holds what is specific to its type: a push carries
its media, actions, custom data and badge, and `InboxContent.Unknown` stands in for a type this SDK version has no
case for, so show its envelope title and body in a generic row. The `InboxMessage` and `InboxContent` reference
documentation lists every field.

### Fetching Messages
`Klaviyo.mobileInbox.fetchPage` returns one page of messages, newest first. By default a page holds unarchived
messages, read or unread. Use `InboxQuery` to set the page size (1-100, default 20) or filter by read and
archived state, and pass `nextCursor` from one page into the next query to keep paging. Keep the same `read`, `archive`
and `types` filters on every page of a walk: a cursor used with different filters throws `InboxException.InvalidCursor`.
Kotlin calls are `suspend` functions that are safe to call from the main thread, and failures throw
`InboxException`. `fetchUnreadCount` returns the count of unread, unarchived messages, which is what an inbox badge might show.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.analytics.Klaviyo
   import com.klaviyo.inbox.InboxQuery
   import com.klaviyo.inbox.mobileInbox

   val inbox = Klaviyo.mobileInbox

   // First page of active messages, then the next one
   val page = inbox.fetchPage(InboxQuery(pageSize = 20))
   val nextPage = page.nextCursor?.let { inbox.fetchPage(InboxQuery(cursor = it)) }

   val unread = inbox.fetchUnreadCount()
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.inbox.InboxPage;
   import com.klaviyo.inbox.InboxQuery;
   import com.klaviyo.inbox.InboxResult;
   import com.klaviyo.inbox.KlaviyoInbox;

   // Callbacks run on the main thread
   KlaviyoInbox.fetchPage(new InboxQuery(), result -> {
       if (result instanceof InboxResult.Success) {
           InboxPage page = ((InboxResult.Success<InboxPage>) result).getValue();
       }
   });
   ```
</details>

#### Choosing Message Types
Calls that read or change many messages take a `types` set: `InboxQuery(types = ...)`, `InboxFilter.where(read, archive, types)`,
`fetchUnreadCount(types)` and `clearAll(types)`. The default, `null`, covers every type, including
`InboxMessageType.UNKNOWN`, which holds messages of a type this SDK version has no case for. If your app only shows
some types, pass `types`, for example `setOf(InboxMessageType.PUSH)`, so the page, the badge count and bulk changes
describe the same messages.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.inbox.InboxArchiveFilter
   import com.klaviyo.inbox.InboxFilter
   import com.klaviyo.inbox.InboxMessageType
   import com.klaviyo.inbox.InboxQuery
   import com.klaviyo.inbox.InboxReadFilter
   import com.klaviyo.inbox.InboxStateChange

   // Only the types this app can show
   val push = setOf(InboxMessageType.PUSH)
   val pushPage = inbox.fetchPage(InboxQuery(types = push))
   val nextPushPage = pushPage.nextCursor?.let { inbox.fetchPage(InboxQuery(cursor = it, types = push)) }
   val pushUnread = inbox.fetchUnreadCount(push)
   inbox.updateMessageState(
       InboxStateChange.MARK_READ,
       InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ACTIVE, push)
   )
   inbox.clearAll(push)
   // inbox.clearAll() would act on every message type, including UNKNOWN
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.inbox.InboxMessageType;
   import com.klaviyo.inbox.KlaviyoInbox;
   import java.util.Collections;

   KlaviyoInbox.fetchUnreadCount(
       Collections.singleton(InboxMessageType.PUSH),
       result -> { /* InboxResult<Integer>: the unread count of push messages */ }
   );
   ```
</details>

- `null` and a set naming every type match the same messages. An empty set matches nothing.
- A cursor only continues the query it came from, `types` included. Under any other `types` it throws
  `InboxException.InvalidCursor`, so start again from the first page.
- A push whose stored content cannot be read is still `InboxMessageType.PUSH`.
- Updating state by message ID works on any type.

### Updating Message State
Read and archived state are independent, and are stored on the device only. Use `InboxStateChange`
(`MARK_READ`, `MARK_UNREAD`, `ARCHIVE`, `UNARCHIVE`) with a single message ID, a list of IDs, or an
`InboxFilter`. Bulk calls return how many messages actually changed, and repeating a call returns 0.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import com.klaviyo.inbox.InboxArchiveFilter
   import com.klaviyo.inbox.InboxFilter
   import com.klaviyo.inbox.InboxReadFilter
   import com.klaviyo.inbox.InboxStateChange

   // One message
   inbox.updateMessageState(message.id, InboxStateChange.MARK_READ)

   // Archive every active message
   inbox.updateMessageState(
       InboxStateChange.ARCHIVE,
       InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE)
   )

   // Mark every unread message as read
   inbox.updateMessageState(
       InboxStateChange.MARK_READ,
       InboxFilter.where(InboxReadFilter.UNREAD, InboxArchiveFilter.ALL)
   )
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import com.klaviyo.inbox.*;

   // Archive every active message
   KlaviyoInbox.updateMessageState(
       InboxStateChange.ARCHIVE,
       InboxFilter.where(InboxReadFilter.ALL, InboxArchiveFilter.ACTIVE),
       result -> { /* InboxResult<Integer>: how many changed */ }
   );
   ```
</details>

`Klaviyo.resetProfile()` clears the inbox (see [Reset Profile](#reset-profile)). `clearAll()` removes the current
company's messages of the given `types` (every type by default) without resetting the profile.

### Observing Changes
`Klaviyo.mobileInbox.changes` is a `Flow<Unit>` that emits when a push is captured, a message's state changes,
or messages are cleared. It carries no data: collect it, then fetch again. Start collecting before your first
fetch so a change in between is not missed. From Java, use `KlaviyoInbox.addChangeListener` and
`removeChangeListener`.

### Tracking Clicks
When the user taps a message, or one of the buttons your UI shows for it (built from the push content's `actions`), call
`trackMessageClick(message, action)`. It records a **Clicked Inbox Message** event, and does not mark the message
read or open its destination. Navigating to `message.defaultDestination` or `action.destination` stays with your
app. The SDK does not mark messages read automatically, so also update message state where it fits your UI.

## Deep Linking
Klaviyo [Deep Links](https://help.klaviyo.com/hc/en-us/articles/14750403974043) allow you to navigate to a
particular page within your app in response to the user opening a push notification, tapping on a link in an In-App Form,
or by tapping on a Universal Link (aka Verified App Link on Android) from outside of the app. The Klaviyo Android SDK
supports deep linking via custom URI schemes or Universal Links.

### Adding link-handling logic
We recommend that you create a helper method to contain the link handling logic. This may include parsing a URL into its components,
using those components to navigate to the appropriate screen in the app. By encapsulating this logic within a helper method,
you can centralize your logic and reduce duplication of code as you complete the rest of your deep linking setup.

**Optional**: register a deep link handler callback with `Klaviyo.registerDeepLinkHandler()`.
You should register this from your `Application` or main `Activity`'s `.onCreate()` method, so that it is available early enough in
the application lifecycle to handle any link that launches the app from a terminated state. This handler will be invoked for
deep links from In-App Forms, universal tracking links, and any push notification you pass to `Klaviyo.handlePush(intent)` yourself.

> ⚠️ **With `automatic_push_open_tracking` enabled, notification taps deliver an `Intent` rather than invoking this handler.**
> See [Option A — Automatic Integration](#option-a--automatic-integration). Your intent-handling code needs to work regardless,
> since a link can always arrive that way, so route from the intent and treat this callback as an addition rather than a replacement.

Read a tapped notification's destination from the `Intent` with `Klaviyo.getKlaviyoDeepLink(intent)`
(`Intent.klaviyoDeepLink` in Kotlin), rather than reading `intent.data` directly. The SDK only sets
`data` when one of your activities declares a matching `intent-filter`; otherwise the tap arrives as
a launcher intent carrying the URL in its extras, and this accessor reads it either way. It returns
`null` for intents that did not originate from a Klaviyo notification, so it is safe to call
unconditionally. Handle both `onCreate` and `onNewIntent`: when the process has been killed but its
task is still in recents, Android restores the original intent into `onCreate` and delivers the new
one to `onNewIntent`.

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   override fun onNewIntent(intent: Intent?) {
       super.onNewIntent(intent)
       Klaviyo.getKlaviyoDeepLink(intent)?.let { handleDeepLink(it) }
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   @Override
   protected void onNewIntent(Intent intent) {
       super.onNewIntent(intent);
       Uri deepLink = Klaviyo.getKlaviyoDeepLink(intent);
       if (deepLink != null) {
           handleDeepLink(deepLink);
       }
   }
   ```
</details>

<details open>
   <summary>Kotlin</summary>

   ```kotlin
   import android.app.Application
   import android.net.Uri
   import com.klaviyo.analytics.Klaviyo

   // Application subclass
   class YourApplication : Application() {
       override fun onCreate() {
           super.onCreate()

           Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", applicationContext)
               .registerDeepLinkHandler(::handleDeepLink)
       }

       private fun handleDeepLink(uri: Uri) {
           // Parse the URI and navigate to the appropriate screen in your app
           // The SDK will call this for any deep link from push, forms, or universal tracking links
           // Example: parse path and query parameters to determine navigation
           when (uri.path) {
               "/product" -> navigateToProduct(uri.getQueryParameter("id"))
               "/profile" -> navigateToProfile()
               else -> navigateToHome()
           }
       }
   }
   ```
</details>

<details>
   <summary>Java</summary>

   ```java
   import android.app.Application;
   import android.net.Uri;
   import com.klaviyo.analytics.Klaviyo;

   // Application subclass
   public class YourApplication extends Application {
       @Override
       public void onCreate() {
           super.onCreate();

           Klaviyo.initialize("KLAVIYO_PUBLIC_API_KEY", getApplicationContext())
               .registerDeepLinkHandler(this::handleDeepLink);
       }

       private void handleDeepLink(Uri uri) {
           // Parse the URI and navigate to the appropriate screen in your app
           // The SDK will call this for any deep link from push, forms, or universal tracking links
           String path = uri.getPath();
           if ("/product".equals(path)) {
               navigateToProduct(uri.getQueryParameter("id"));
           } else if ("/profile".equals(path)) {
               navigateToProfile();
           } else {
               navigateToHome();
           }
       }
   }
   ```
</details>

### Handling Universal Links
>  ℹ️ Full trackable universal links support is available in Klaviyo Android SDK version 4.1.0 and higher.

Klaviyo supports embedding universal links with click tracking in email messages. To ensure these links are properly tracked as 
profile events *and* your app opens and processes the links correctly, you need to configure your app to handle them. At a high level, the process works like this:

1. A marketer includes a universal link in a Klaviyo email. Klaviyo automatically wraps it in a unique, trackable URL, which we call a **universal tracking link**.
2. When a user clicks the link on a device with your app installed, Android delivers the wrapped link to your application.
3. Your app passes this universal tracking link to the Klaviyo SDK by calling the `handleUniversalTrackingLink()` method.
4. The SDK records a click event on the user's profile, and resolves the universal tracking link to its *original* universal link.
5. The SDK then processes the original link in one of two ways:
    * It's passed to a custom deep link handler you register with the SDK. This gives you full control over the navigation logic.
    * If no custom handler is registered, the SDK will send an explicit intent to your application containing the original link, which you can handle in your activity as described above.

#### Setup
Follow these steps to configure your app to handle Klaviyo universal tracking links.

1. Configure Universal Links in your Klaviyo account. Follow our guide on
   [setting up universal links](https://help.klaviyo.com/hc/en-us/articles/41701832186523) in your Klaviyo account dashboard.
2. Add an intent filter for your click tracking domain. Klaviyo's Universal Tracking Links are formatted `https://<trk.your.domain.com>/u/linkId`
   so your intent filter should only accept paths prefixed with `/u/*`, see example below.
3. In your main activity, you will need to pass the `Intent` from a Universal Tracking Link to the Klaviyo SDK by calling
   our `handleUniversalTrackingLink()` method. This method returns `true` synchronously if the Intent is from opening a
   valid Klaviyo universal tracking link. If it returns `false`, you should handle the non-Klaviyo Intent as appropriate.
   See code example in the next section.
4. Klaviyo will resolve the destination URL and pass it back to your app either by calling your registered deep link callback
   or by dispatching an explicit `ACTION_VIEW` intent to your app with the destination URI in its `data` property. 

### Intent Filters
To handle deep links of any kind, you must add intent filters to your app's manifest file declaring the schemes/domains that your app supports.
Refer to Android developer documentation for additional resources on [Deep Links](https://developer.android.com/training/app-links/deep-linking)
and [Verified App Links](https://developer.android.com/training/app-links).

1. Add an intent filter to the activity element of your `AndroidManifest.xml` file
   to declare the URI schemes or domains that your app supports.
    ```xml
    <!-- AndroidManifest.xml -->
    <manifest>
        <application>
            <!-- Your Main Activity: -->
            <activity>
                <!-- Custom URI scheme: -->
                <intent-filter android:label="Your App Name">
                    <action android:name="android.intent.action.VIEW" />
                    <category android:name="android.intent.category.DEFAULT" />
                    <category android:name="android.intent.category.BROWSABLE" />
                    <!-- Accepts URIs formatted "example://host.com” -->
                    <data android:scheme="example" android:host="host.com"/>
                </intent-filter>
   
                <!-- Verified App Link: -->
                <intent-filter android:label="Your App Name" android:autoVerify="true">
                    <action android:name="android.intent.action.VIEW" />
                    <category android:name="android.intent.category.DEFAULT" />
                    <category android:name="android.intent.category.BROWSABLE" />
                    <data android:scheme="http" />
                    <data android:scheme="https" />
                    <data android:host="your.domain.com" />
                </intent-filter>
   
                <!-- Klaviyo Universal Click Tracking: -->
                <intent-filter android:label="Your App Name" android:autoVerify="true">
                    <action android:name="android.intent.action.VIEW" />
                    <category android:name="android.intent.category.DEFAULT" />
                    <category android:name="android.intent.category.BROWSABLE" />
                    <data android:scheme="https" />
                    <data android:host="trk.your.domain.com" />
                    <data android:pathPrefix="/u/" />
                </intent-filter>
            </activity>
        </application>
    </manifest>
    ```

2. Read data from incoming intents:

   When a user opens a link, your app will receive an `ACTION_VIEW` intent containing that `Uri` in the `data` property.
   You can parse the URI from the intent's data property and use it to navigate to the appropriate part of your app.

   <details open>
      <summary>Kotlin</summary>

      ```kotlin
      import android.content.Intent
      import android.net.Uri
      import android.os.Bundle
      import com.klaviyo.analytics.Klaviyo
      import com.klaviyo.analytics.isKlaviyoNotificationIntent

      // Main Activity
      override fun onCreate(savedInstanceState: Bundle?) {
          /* ... */

          onNewIntent(intent)
      }

      override fun onNewIntent(intent: Intent?) {
          super.onNewIntent(intent)

          if (Klaviyo.handleUniversalTrackingLink(intent)) {
            // Klaviyo SDK will handle the tracking link asynchronously and invoke your deep link handler if registered, else send a new intent to your app with the destination URI
            return
          }

          if (intent.isKlaviyoNotificationIntent) {
              // Klaviyo SDK will track an Opened Push event. If it contains a link, this will also invoke your deep link handler if registered (you may need to return early to avoid duplicate navigation)
              Klaviyo.handlePush(intent)
          }

          val deepLink: Uri? = intent?.data?.let { uri ->
              // Read deep link data from intent and navigate to the appropriate part of your app
              handleDeepLink(uri)
          }
      }
      ```
   </details>

   <details>
      <summary>Java</summary>

      ```java
      import android.content.Intent;
      import android.net.Uri;
      import android.os.Bundle;
      import com.klaviyo.analytics.Klaviyo;

      // Main Activity
      @Override
      protected void onCreate(Bundle savedInstanceState) {
          /* ... */

          onNewIntent(getIntent());
      }

      @Override
      protected void onNewIntent(Intent intent) {
          super.onNewIntent(intent);

          if (Klaviyo.handleUniversalTrackingLink(intent)) {
              // Klaviyo SDK will handle the tracking link asynchronously and invoke your deep link handler if registered, else send a new intent to your app with the destination URI
              return;
          }

          if (Klaviyo.isKlaviyoNotificationIntent(intent)) {
              // Klaviyo SDK will track an Opened Push event. If it contains a link, this will also invoke your deep link handler if registered (you may need to return early to avoid duplicate navigation)
              Klaviyo.handlePush(intent);
          }

          if (intent != null && intent.getData() != null) {
              Uri uri = intent.getData();
              // Read deep link data from intent and navigate to the appropriate part of your app
              handleDeepLink(uri);
          }
      }
      ```
   </details>

3. Test your deep links

   We strongly recommend testing your intent filters with the Android Studio "App Link Assistant" tool.
   Alternatively, with [android debug bridge (adb)](https://developer.android.com/studio/command-line/adb),
   run the following command to launch your app via an intent containing a deep link:
    ```shell
    adb shell am start
        -W -a android.intent.action.VIEW
        -d <URI> <PACKAGE>
    ```

   To perform integration testing:
* **Push**: Send a [preview push notification](https://help.klaviyo.com/hc/en-us/articles/18011985278875)
   containing a deep link from the Klaviyo push editor.
* **Forms**: Create an In-App Form that contains a "Go to app screen" action, use Audience Targeting with a test
   segment or list to target only your testing profiles.
* **Universal Tracking Links**: Send yourself a test email containing a universal tracking link. If necessary,
  copy the tracking link URL (which should look like `<your.tracking.domain>/u/linkId`) to open it on a device.

## Troubleshooting
The SDK contains logging at different levels from `verbose` to `assert`. By default, the SDK logs at the `error` level
in a production environment and at the `warning` level in a debug environment. You can change the log level by adding 
the following metadata tag to your manifest file. 
* `0` = disable logging entirely
* `1` = `Verbose` and above
* `2` = `Debug` and above
* `3` = `Info` and above
* `4` = `Warning` and above
* `5` = `Error` and above
* `6` = `Assert` only

```xml
<!-- AndroidManifest.xml -->    
<manifest>
    <!-- ... -->
    <application>
        <!-- Enable SDK debug logging -->
        <meta-data
            android:name="com.klaviyo.core.log_level"
            android:value="2" />
    </application>
</manifest>
```

#### WebViews Compatibility
Klaviyo's In-App Forms are powered by [WebViews](https://developer.android.com/reference/android/webkit/WebView).
At this time, we require a version of WebView compatible with JavaScript standard ES2015. Older versions will fail
gracefully without displaying a form to the user.

WebView is a system app that updates independently of the OS (as of API level 21). Therefore, understanding backwards
compatibility is more complicated than looking at Android version / API level. But in general, physical devices on 
API level 23+ will be compatible. However, the WebView version installed emulators can be outdated, and so forms 
may not work in an emulator running older versions of Android.

#### Proguard / R8 Issues

If you notice issues in the release build of your apps, try using more conservative configuration 
in your `proguard-rules.pro` to prevent obfuscation. Note that each of our packages already contain
`consumer-rules.pro` that should cover necessary functionality. 
```
-keep class com.klaviyo.analytics.** { *; }
-keep class com.klaviyo.core.** { *; }
-keep class com.klaviyo.forms.** { *; }
-keep class com.klaviyo.location.** { *; }
-keep class com.klaviyo.pushFcm.** { *; }
```


## Contributing
See the [contributing guide](.github/CONTRIBUTING.md) to learn how to contribute to the Klaviyo Android SDK.
We welcome your feedback in the [issues](https://github.com/klaviyo/klaviyo-android-sdk/issues) section of our public GitHub repository.

## License
The Klaviyo Android SDK is available under the MIT license. See [LICENSE](./LICENSE.md) for more info.

## Code Documentation
Browse complete code documentation autogenerated with Dokka [here](https://klaviyo.github.io/klaviyo-android-sdk/).
