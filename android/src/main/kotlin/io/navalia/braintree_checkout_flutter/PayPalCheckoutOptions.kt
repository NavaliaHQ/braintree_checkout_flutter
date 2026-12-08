package io.navalia.braintree_checkout_flutter

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.braintreepayments.api.paypal.PayPalCheckoutRequest
import com.braintreepayments.api.paypal.PayPalPaymentIntent
import com.braintreepayments.api.paypal.PayPalPaymentUserAction
import java.net.URI

/** The same wire contract and validation as the iOS one-time Checkout handler. */
internal class PayPalCheckoutOptions private constructor(
    val token: String,
    val appLink: String?,
    private val arguments: Map<*, *>
) {
    /** The SDK checks the package only; the return must reach this flow's Activity. */
    fun resolveAppLink(context: Context): Uri? {
        val link = appLink ?: return null
        // Match iOS: disabling App Switch also disables the supplied Universal Link.
        if (arguments["enablePayPalAppSwitch"] == false) return null
        val urls = listOf(link, "$link://onetouch/v1/success", "$link://onetouch/v1/cancel")
        val returnsToCheckout = urls.all { url ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val info = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            info != null && info.exported && info.packageName == context.packageName &&
                (info.targetActivity ?: info.name) == PayPalCheckoutActivity::class.java.name
        }
        return Uri.parse(link).takeIf { returnsToCheckout }
    }

    fun makeRequest(appLinkAvailable: Boolean = appLink != null) = PayPalCheckoutRequest(
        amount = arguments["amount"] as String,
        hasUserLocationConsent = arguments["hasUserLocationConsent"] as? Boolean ?: false,
        currencyCode = arguments["currencyCode"] as String,
        intent = when (arguments["paymentIntent"]) {
            "sale" -> PayPalPaymentIntent.SALE
            "order" -> PayPalPaymentIntent.ORDER
            else -> PayPalPaymentIntent.AUTHORIZE
        },
        userAction = if (arguments["userAction"] == "payNow")
            PayPalPaymentUserAction.USER_ACTION_COMMIT else PayPalPaymentUserAction.USER_ACTION_DEFAULT,
        enablePayPalAppSwitch = appLinkAvailable && appLink != null && arguments["enablePayPalAppSwitch"] != false,
        userAuthenticationEmail = arguments["userAuthenticationEmail"] as? String,
        displayName = arguments["displayName"] as? String,
        merchantAccountId = arguments["merchantAccountId"] as? String,
        shouldRequestBillingAgreement = false,
        shouldOfferPayLater = false,
        isShippingAddressRequired = false
    )

    companion object {
        fun from(value: Any?): PayPalCheckoutOptions? {
            val args = value as? Map<*, *> ?: return null
            val token = args["token"] as? String ?: return null
            if (token.isBlank()) return null
            val amount = args["amount"] as? String ?: return null
            val currency = args["currencyCode"] as? String ?: return null
            if (!Regex("[0-9]{1,7}(\\.[0-9]{2})?").matches(amount) ||
                !Regex("[A-Z]{3}").matches(currency)) return null
            if (args["paymentIntent"] !in listOf("authorize", "sale", "order") ||
                args["userAction"] !in listOf("none", "payNow")) return null
            if (args.containsKey("enablePayPalAppSwitch") && args["enablePayPalAppSwitch"] !is Boolean) return null
            if (args.containsKey("hasUserLocationConsent") && args["hasUserLocationConsent"] !is Boolean) return null
            for (key in listOf("userAuthenticationEmail", "displayName", "merchantAccountId")) {
                if (args.containsKey(key) && (args[key] !is String || (args[key] as String).isBlank())) return null
            }
            val link = (args["universalLink"] as? String)?.takeIf { validLink(it) }
            return PayPalCheckoutOptions(token, link, args.toMap())
        }

        private fun validLink(value: String): Boolean = try {
            val uri = URI(value)
            value.none { it.isWhitespace() } && uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrEmpty() && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
        } catch (_: Exception) { false }
    }
}
