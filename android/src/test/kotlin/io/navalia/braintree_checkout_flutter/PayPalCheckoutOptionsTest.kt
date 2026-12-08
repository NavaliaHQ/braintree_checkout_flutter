package io.navalia.braintree_checkout_flutter

import com.braintreepayments.api.paypal.PayPalPaymentIntent
import com.braintreepayments.api.paypal.PayPalPaymentUserAction
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PayPalCheckoutOptionsTest {
    private val arguments = mapOf<String, Any>(
        "token" to "sandbox_token", "amount" to "12.34", "currencyCode" to "USD",
        "paymentIntent" to "sale", "userAction" to "payNow"
    )

    @Test fun `checkout does not claim location consent when absent`() {
        val request = PayPalCheckoutOptions.from(arguments)!!.makeRequest()

        assertFalse(request.hasUserLocationConsent)
    }

    @Test fun `checkout forwards explicit location consent`() {
        for (consent in listOf(true, false)) {
            val request = PayPalCheckoutOptions.from(
                arguments + ("hasUserLocationConsent" to consent)
            )!!.makeRequest()

            assertEquals(consent, request.hasUserLocationConsent)
        }
    }

    @Test fun `checkout rejects invalid location consent`() {
        assertNull(PayPalCheckoutOptions.from(arguments + ("hasUserLocationConsent" to "true")))
    }

    @Test fun `checkout maps approval options without enabling vault shipping or pay later`() {
        val options = PayPalCheckoutOptions.from(arguments + mapOf(
            "universalLink" to "https://merchant.example/paypal",
            "userAuthenticationEmail" to "buyer@example.com",
            "displayName" to "Store", "merchantAccountId" to "usd"
        ))!!
        val request = options.makeRequest()
        assertEquals("12.34", request.amount)
        assertEquals("USD", request.currencyCode)
        assertEquals(PayPalPaymentIntent.SALE, request.intent)
        assertEquals(PayPalPaymentUserAction.USER_ACTION_COMMIT, request.userAction)
        assertEquals("buyer@example.com", request.userAuthenticationEmail)
        assertEquals("Store", request.displayName)
        assertEquals("usd", request.merchantAccountId)
        assertTrue(request.enablePayPalAppSwitch)
        assertFalse(request.shouldRequestBillingAgreement)
        assertFalse(request.shouldOfferPayLater)
        assertFalse(request.isShippingAddressRequired)
    }

    @Test fun `invalid native arguments never create a checkout`() {
        for ((key, value) in listOf(
            "token" to " ", "amount" to "-1", "amount" to "12.3", "amount" to "12345678",
            "amount" to "12.34\n", "currencyCode" to "usd", "currencyCode" to "USD\n",
            "paymentIntent" to "capture", "userAction" to "commit", "displayName" to 42,
            "merchantAccountId" to " ", "userAuthenticationEmail" to " ", "enablePayPalAppSwitch" to 1
        )) assertNull("$key=$value", PayPalCheckoutOptions.from(arguments + (key to value)))
        for (key in arguments.keys) assertNull(PayPalCheckoutOptions.from(arguments - key))
    }

    @Test fun `missing or unusable links disable app switch while checkout remains valid`() {
        for (link in listOf(null, "", "http://merchant.example", "https://u:p@merchant.example",
            "https://merchant.example?x=1", "https://merchant.example#fragment", "https://bad host", 42)) {
            val options = PayPalCheckoutOptions.from(arguments + mapOf("universalLink" to link))!!
            assertNull(options.appLink)
            assertFalse(options.makeRequest().enablePayPalAppSwitch)
        }
        val disabled = PayPalCheckoutOptions.from(arguments + mapOf(
            "universalLink" to "https://merchant.example/paypal", "enablePayPalAppSwitch" to false
        ))!!
        assertFalse(disabled.makeRequest().enablePayPalAppSwitch)
    }

    @Test fun `all supported intents and actions map to SDK values`() {
        for ((value, expected) in mapOf("authorize" to PayPalPaymentIntent.AUTHORIZE,
            "sale" to PayPalPaymentIntent.SALE, "order" to PayPalPaymentIntent.ORDER)) {
            val request = PayPalCheckoutOptions.from(arguments + mapOf("paymentIntent" to value, "userAction" to "none"))!!.makeRequest()
            assertEquals(expected, request.intent)
            assertEquals(PayPalPaymentUserAction.USER_ACTION_DEFAULT, request.userAction)
        }
    }
}
