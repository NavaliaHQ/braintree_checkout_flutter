## 3.0.0

- Add PayPal One-Time Checkout on iOS and Android through `paypalCheckoutPayment`,
  with a typed `PayPalCheckoutRequest`, intent and user-action enums.
- Add PayPal App Switch with web fallback on both platforms, including return-link
  configuration, optional buyer email and explicit location consent on Android.
- Add `paypalVaultPayment` as an explicit alias for the existing Vault API and
  deprecate `paypalPayment`; preserve existing Vault behavior.
- Validate checkout requests and handle cancellation, nullable payer details and
  concurrent PayPal operations without falling back to Vault.
- Add Swift Package Manager support for iOS and regression tests for Dart, iOS
  and Android checkout flows.

## 2.0.0

Migrate to support UISceneDelegate protocol

## 1.1.0

Add support for 3D secure and cart tokenization

## 1.0.4

Update launch mode on Android Manifest for PayPal

## 1.0.3

Adjust onResume for PayPal and Venmo activities

## 1.0.2

Adjust launch mode to singleTask and add more guards

## 1.0.1

Fix error where arguments are not set in activity

## 1.0.0

Initial release with vault suport for PayPal and Venmo
