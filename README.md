
# braintree_checkout_flutter

A Flutter plugin that enables seamless **PayPal**, **Venmo** and **Card** payments using **Braintree**, with support for native mobile experiences and device data collection for fraud prevention.

**PayPal supports Vault on iOS/Android and One-Time Checkout (OTC) on iOS/Android.** Both return a nonce: your server must create the transaction. Checkout approval does not automatically capture funds.

## Features

- Native **PayPal** payment flow 
- Native **Venmo** payment flow 
- Native **Card** payment flow 
- **Device data** collection
- Venmo App availability check

## Platform Support

| Feature              | Android | iOS |
|----------------------|:-------:|:---:|
| PayPal Vault         |   ✅    | ✅  |
| PayPal OTC           |   ✅    | ✅  |
| Venmo Vault          |   ✅    | ✅  |
| Card Vault           |   ✅    | ✅  |
| 3D Secure            |   ✅    | ✅  |
| Device Data Collect  |   ✅    | ✅  |

## Installation

Add the dependency in your `pubspec.yaml`:

```yaml
dependencies:
  braintree_checkout_flutter: ^<latest_version>
````

Then run:

```bash
flutter pub get
```

## iOS Setup

1. Add required URL schemes to your `ios/Runner/Info.plist`:

```xml
<key>LSApplicationQueriesSchemes</key>
<array>
  <string>venmo</string>
  <string>com.venmo.touch.v2</string>
  <string>paypal</string>
</array>
```

2. Enable app switch handling in `AppDelegate.swift`:

```swift
import Braintree

func application(
  _ application: UIApplication,
  open url: URL,
  options: [UIApplication.OpenURLOptionsKey : Any] = [:]
) -> Bool {
  return BTAppSwitch.handleOpen(url, options: options)
}
```

## Android Setup

Make sure you have the necessary intent filters and SDK dependencies in your native Android project.

Refer to [Braintree's official Android guide](https://developer.paypal.com/braintree/docs/guides/client-sdk/setup/android/v4) for more details.

## Usage

### Create the plugin instance

```dart
import 'package:braintree_checkout_flutter/braintree_checkout_flutter.dart';

final checkout = BraintreeCheckoutFlutter();
```

### Choose the PayPal flow

The consumer explicitly selects the method. No flow is chosen from the amount,
platform or token, and Checkout never falls back to Vault after an error.
If your app uses a rollout flag, call Checkout only when the flag is enabled and
the platform is iOS or Android; otherwise explicitly select Vault. Keep that decision in
your app. Do not retry a canceled or failed Checkout as Vault automatically.

### PayPal One-Time Checkout (iOS and Android)

```dart
import 'package:flutter/services.dart';

try {
  final nonce = await checkout.paypalCheckoutPayment(
    const PayPalCheckoutRequest(
      token: 'client-token-from-your-server',
      amount: '29.90',
      currencyCode: 'USD',
      displayName: 'Your Store',
      intent: PayPalCheckoutIntent.sale,
      userAction: PayPalCheckoutUserAction.payNow,
    ),
  );
  if (nonce != null) {
    // Send nonce.nonce to your backend; do not log payment or personal data.
  }
} on PlatformException catch (error) {
  if (error.code == 'canceled') {
    // Buyer canceled approval. Leave the order unpaid.
  } else {
    // Show an appropriate error; do not switch to Vault automatically.
  }
}
```

`token`, `amount` and `currencyCode` are required. Amount is a string with up to
seven integer digits and either no decimal places or exactly two, separated by
`.` (for example `0`, `10`, `10.00`). No conversion or rounding is performed.
Currency must be three uppercase letters; Braintree validates supported
currencies and merchant eligibility. Optional `displayName` and
`merchantAccountId` must not be blank when provided.

Defaults are `PayPalCheckoutIntent.authorize` and
`PayPalCheckoutUserAction.none` (Continue). `sale`, `order` and `payNow` can be
selected explicitly. Align intent and currency with server processing and the
merchant account; even `sale`/`payNow` still requires your backend transaction.

This version uses Braintree 6.30.0 on iOS 14+, through CocoaPods or SPM.
Shipping collection, Pay Later and Checkout with Vault are not enabled.
A billing agreement is never requested. Android uses Braintree PayPal 5.10.0.

#### PayPal App Switch (iOS Checkout)

`PayPalCheckoutRequest.enablePayPalAppSwitch` defaults to `true`. To enable
App Switch, pass your configured HTTPS `universalLink` and complete the native
setup below. For example, add these options to the request above:

```dart
enablePayPalAppSwitch: true,
universalLink: 'https://your-domain.example/paypal-return',
userAuthenticationEmail: 'buyer@example.com',
```

Supply the buyer's real `userAuthenticationEmail` for the App Switch integration
documented by SDK 6.30.0. The field remains optional for compatibility with existing
checkout calls and is omitted from the payload when absent; omission does not
guarantee App Switch eligibility. If supplied, it must not be blank. The value is
forwarded unchanged, including on the web fallback; email syntax and account
eligibility are left to Braintree.

The SDK determines whether the PayPal app is installed and the buyer/merchant
is eligible. If unavailable, the existing `ASWebAuthenticationSession` web
experience is used. A missing or unusable `universalLink` also uses web checkout.
Set `enablePayPalAppSwitch: false` to go directly to web checkout, even if a
return link is supplied. Failure to open the PayPal app triggers one web attempt;
cancellation and other payment errors are returned without retrying.

Configure the **consumer iOS app**:

1. Add `paypal-app-switch-checkout` to `LSApplicationQueriesSchemes` in
   `Info.plist` (the scheme used by SDK 6.30.0). Preserve existing schemes.
2. Enable Associated Domains with `applinks:your-domain.example` and host an
   `apple-app-site-association` file for your app's Team ID and bundle ID.
   Include `/paypal-return/braintreeAppSwitchPayPal/*` in the allowed paths.
   Braintree appends `braintreeAppSwitchPayPal` to the supplied base link.
3. Allow-list the return URL with Braintree as required for your merchant.
   Use a dedicated HTTPS base URL without query, fragment or credentials.
4. The plugin forwards return Universal Links through the registered Flutter
   application and scene delegates. Custom delegates must preserve forwarding
   to Flutter (`super`) so the plugin receives `continue userActivity` events.

App Switch availability depends on PayPal eligibility and SDK support; enabling
this flag does not guarantee an app launch. Use an eligible `payNow` checkout;
the existing `none` (Continue) default is unchanged. Validate on a physical
device with the PayPal app and a configured merchant return domain. See the
[Braintree iOS v6 App Switch guide](https://developer.paypal.com/braintree/docs/guides/paypal/app-switch/ios/v6).
These options affect only `paypalCheckoutPayment`; Vault and Venmo are unchanged.

#### PayPal App Switch (Android Checkout)

Android uses the same `PayPalCheckoutRequest` fields, defaults, validation and
result/error contract as iOS. `sale` maps to `SALE`, `authorize` to `AUTHORIZE`,
`order` to `ORDER`, and `payNow` to `USER_ACTION_COMMIT`. It does not request a
billing agreement, shipping collection or Pay Later.

On Android, `hasUserLocationConsent` defaults to `false`. Set it to `true` in
`PayPalCheckoutRequest` only after your app has obtained the buyer's consent
to collect location data. This option is used only by Android Checkout; iOS
manages location permission through the operating system.

Pass your Android HTTPS App Link in `universalLink` (the existing cross-platform
field). Supply `userAuthenticationEmail` when available. The link is passed to
Braintree exactly as supplied, without the legacy Vault `.paypal` suffix. Use a dedicated path,
for example `https://your-domain.example/paypal-checkout`. If each platform uses
a different domain/path, select the appropriate URL in the consumer app.

Configure the **consumer Android app**:

1. Host `https://your-domain.example/.well-known/assetlinks.json` with your app's
   application ID and signing certificate SHA-256 fingerprint. Include the
   certificate used by the installed build (including Play App Signing).
2. Merge this App Link filter into the plugin's Checkout Activity in your app's
   `AndroidManifest.xml`, replacing the example domain and path:

```xml
<activity android:name="io.navalia.braintree_checkout_flutter.PayPalCheckoutActivity">
    <intent-filter android:autoVerify="true">
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="https"
              android:host="your-domain.example"
              android:pathPrefix="/paypal-checkout" />
    </intent-filter>
</activity>
```

3. Register the return App Link in the Braintree Control Panel. Allow the base
   path and its SDK return suffixes; do not register this path on another Activity.
4. Verify Android's **Open supported links** setting and domain association on
   the device. The plugin already declares PayPal package visibility and the
   `${applicationId}.paypal.checkout` custom scheme for browser fallback. No
   custom scheme field is required for OTC; existing Vault return settings are
   independent.

Missing/invalid `universalLink`, `enablePayPalAppSwitch: false`, app
unavailability or ineligibility use the SDK's browser experience. Android
PayPal SDK 5.10.0 allows App Switch without a buyer email. The SDK controls
switching/fallback; payment failures and cancellation are returned without
restarting Checkout or attempting Vault.

Android only uses the HTTPS link when the base URL and the SDK success/cancel
URLs resolve to `PayPalCheckoutActivity`. A link handled by the Flutter
`MainActivity` (for example a generic `/order` route) is not a valid Checkout
return route: bringing a `singleTask` host to the foreground can destroy the
Checkout Activity before it returns the nonce. Such links use the dedicated
browser fallback instead. With `enablePayPalAppSwitch: false`, the supplied
Universal Link is ignored, matching iOS. To use App Switch, enable it and
configure a dedicated verified Checkout App Link as described above.

The flow survives Activity recreation and consumes each callback once. Pending
browser return state is saved; an interrupted authorization/tokenization after
process death is reported as an error instead of replaying the payment. Flutter
callers cannot resume a Future across process death.

Validate on a physical device with an eligible merchant and buyer: approval in
PayPal, browser fallback, explicit cancel, Back, disabled supported links,
rotation/recreation and repeated taps. Native unit tests do not validate domain
ownership or real PayPal eligibility. See the
[Braintree Android v5 App Switch guide](https://developer.paypal.com/braintree/docs/guides/paypal/features/app-switch/android/v5/).

| OTC error code | Meaning |
| --- | --- |
| `canceled` | Buyer canceled approval |
| `invalid_arguments` | Invalid request or authorization format |
| `unsupported_platform` | OTC is not implemented on this platform |
| `payment_in_progress` | Another PayPal flow is active |
| `error` | SDK/network failure or invalid native response |

The native handler completes each request once, retains its client until the
callback and serializes PayPal presentation. Vault and OTC cannot overlap.
Checkout success returns `PayPalAccountNonce`; cancellation throws instead of
returning null. The nullable signature is retained for API consistency, but a
null native Checkout response is an error. Optional account details, including
`payerId` and `billingAddress`, may be absent.

On the server, validate the order total and currency against your own cart,
select a matching merchant account, and create the transaction with the nonce.
Prevent duplicate processing per order. For pure OTC, do not request Vault
storage server-side. Never embed private gateway credentials in the app or mark
an order paid solely because tokenization succeeded. See
[Braintree server-side integration](https://developer.paypal.com/braintree/docs/guides/paypal/server-side/node).

### PayPal Vault Transaction

```dart
final result = await checkout.paypalVaultPayment(
  PayPalRequest(
    token: 'your-client-token-or-tokenization-key',
    amount: '10.00',
    currencyCode: 'USD',
    displayName: 'Your Store',
    androidAppLinkReturnUrl: 'https://your-company.com/payments',
    androidDeepLinkFallbackUrlScheme: 'your.app.payments',
  ),
);

if (result != null) {
  // Send result.nonce to your backend without logging it.
}
```

`paypalPayment(PayPalRequest)` remains supported with its existing Vault behavior.
`paypalVaultPayment` is an explicit alias; it keeps the legacy request (including
its required Android URL) and legacy error semantics. Existing platform subclasses
using `extends` inherit defaults for the new methods; implementations using
`implements` must add the new members.

### Venmo Vault Transaction

```dart
final result = await checkout.venmoPayment(
  VenmoRequest(
    token: 'your-client-token-or-tokenization-key',
  ),
);

if (result != null) {
  print('Venmo nonce: ${result.nonce}');
}
```

### Card Vault Transaction

```dart
final result = await checkout.tokenizeCard(
  CardRequest(
    token: 'your-client-token-or-tokenization-key',
    cardholderName: 'cardholder-name',
    cardNumber: 'card-number',
    expirationMonth: 'expiration-month',
    exoprationYear: 'expiration-year',
    cvv: 'cvv',
  ),
);

if (result != null) {
  print('Card nonce: ${result.nonce}');
}
```

### 3D Secure Transaction

```dart
final result = await braintree.threeDSecurePayment(
  ThreeDSecureRequest(
    token: 'your-client-token-or-tokenization-key',
    amount: 'amount',
    nonce: 'card-nonce',
    email: 'optional-user-email',
  ),
);

if (result != null) {
  print('3D Secure nonce: ${result.nonce}');
}
```

### Device Data Collection

```dart
final deviceData = await checkout.collectDeviceData('your-client-token-or-tokenization-key');
print('Collected device data: $deviceData');
```

### Check if Venmo App is Installed

```dart
final isInstalled = await checkout.isVenmoAppInstalled();
print('Is Venmo installed: $isInstalled');
```

## Exports

The plugin exports these models:

* `PayPalRequest`, `PayPalAccountNonce`
* `PayPalCheckoutRequest`, `PayPalCheckoutIntent`, `PayPalCheckoutUserAction`
* `VenmoRequest`, `VenmoAccountNonce`
* `CardRequest`, `CardAccountNonce`
* `PostalAddress` (for PayPal shipping address)

## Contributing

Contributions are welcome! Feel free to open issues or pull requests on the [GitHub repository](https://github.com/your-org/braintree_checkout_flutter).
