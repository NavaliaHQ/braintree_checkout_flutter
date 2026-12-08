/// The intent approved by the buyer. The server still creates the transaction.
enum PayPalCheckoutIntent { authorize, sale, order }

/// The call to action displayed in the PayPal approval session.
enum PayPalCheckoutUserAction { none, payNow }

/// Options for a PayPal one-time checkout on iOS and Android, without a billing agreement.
class PayPalCheckoutRequest {
  const PayPalCheckoutRequest({
    required this.token,
    required this.amount,
    required this.currencyCode,
    this.hasUserLocationConsent = false,
    this.enablePayPalAppSwitch = true,
    this.universalLink,
    this.userAuthenticationEmail,
    this.displayName,
    this.merchantAccountId,
    this.intent = PayPalCheckoutIntent.authorize,
    this.userAction = PayPalCheckoutUserAction.none,
  });

  final String token;

  /// Whether the Android app has obtained consent to collect location data.
  /// Defaults to false; only pass true after the app obtains consent.
  /// The iOS SDK manages location permission separately.
  final bool hasUserLocationConsent;

  /// Attempts PayPal App Switch when configured and available.
  /// Otherwise uses the existing web authentication session.
  final bool enablePayPalAppSwitch;

  /// HTTPS return link configured with Associated Domains (iOS) or App Links
  /// (Android), and Braintree. Android uses this exact URL without a suffix.
  /// Missing or unusable links fall back to web authentication.
  final String? universalLink;

  /// Buyer email forwarded to Braintree for authentication.
  /// Optional for App Switch on iOS and Android; supply it when available.
  /// If supplied, it must not be blank. Omitting it does not guarantee
  /// App Switch eligibility.
  final String? userAuthenticationEmail;

  /// Decimal amount, with up to seven integer digits and zero or two decimals.
  final String amount;
  final String currencyCode;
  final String? displayName;
  final String? merchantAccountId;
  final PayPalCheckoutIntent intent;
  final PayPalCheckoutUserAction userAction;

  /// Checks syntax only; merchant and currency eligibility are checked remotely.
  /// Throws [ArgumentError] without including payment data in the message.
  void validate() {
    if (token.trim().isEmpty) {
      throw ArgumentError('token must not be blank');
    }
    if (!_matchesEntire(RegExp(r'[0-9]{1,7}(\.[0-9]{2})?'), amount)) {
      throw ArgumentError(
        'amount must contain up to seven digits and zero or two decimal places',
      );
    }
    if (!_matchesEntire(RegExp(r'[A-Z]{3}'), currencyCode)) {
      throw ArgumentError('currencyCode must contain three uppercase letters');
    }
    if (userAuthenticationEmail != null &&
        userAuthenticationEmail!.trim().isEmpty) {
      throw ArgumentError('userAuthenticationEmail must not be blank');
    }
    if (displayName != null && displayName!.trim().isEmpty) {
      throw ArgumentError('displayName must not be blank');
    }
    if (merchantAccountId != null && merchantAccountId!.trim().isEmpty) {
      throw ArgumentError('merchantAccountId must not be blank');
    }
  }

  static bool _matchesEntire(RegExp pattern, String value) {
    final match = pattern.matchAsPrefix(value);
    return match != null && match.end == value.length;
  }

  Map<String, dynamic> toJson() => {
    'token': token,
    'hasUserLocationConsent': hasUserLocationConsent,
    'enablePayPalAppSwitch': enablePayPalAppSwitch,
    if (universalLink != null) 'universalLink': universalLink,
    if (userAuthenticationEmail != null)
      'userAuthenticationEmail': userAuthenticationEmail,
    'amount': amount,
    'currencyCode': currencyCode,
    if (displayName != null) 'displayName': displayName,
    if (merchantAccountId != null) 'merchantAccountId': merchantAccountId,
    'paymentIntent': switch (intent) {
      PayPalCheckoutIntent.authorize => 'authorize',
      PayPalCheckoutIntent.sale => 'sale',
      PayPalCheckoutIntent.order => 'order',
    },
    'userAction': switch (userAction) {
      PayPalCheckoutUserAction.none => 'none',
      PayPalCheckoutUserAction.payNow => 'payNow',
    },
  };
}
