package io.navalia.braintree_checkout_flutter

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.braintreepayments.api.paypal.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.withSettings
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PayPalCheckoutActivityTest {
    @Test fun `configuration recreation does not consume pending checkout on its first resume`() {
        val controller = restore("https://merchant.example/paypal")
        // An unrelated Intent keeps the restored operation pending during the initial resume.
        controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://unrelated.example")))
        controller.resume()
        controller.get().intent = Intent()
        controller.recreate()
        val flow = ViewModelProvider(controller.get())[PayPalCheckoutFlow::class.java]
        assertNotNull(flow.pending)
        assertNull(flow.outcome)
        assertFalse(controller.get().isFinishing)
        // A subsequent genuine departure and return still reports cancellation.
        controller.pause().stop().start().resume()
        assertTrue(controller.get().isFinishing)
        controller.pause().stop().destroy()
    }
    private fun restore(link: String): ActivityController<PayPalCheckoutActivity> {
        // Isolate SDK initialization (WorkManager/network); retain the real Activity and flow.
        mockConstruction(PayPalClient::class.java).use {
            return Robolectric.buildActivity(PayPalCheckoutActivity::class.java)
                .create(Bundle().apply {
                    putBundle("paypalCheckoutArguments", Bundle().apply {
                        putString("token", "sandbox_public_merchant")
                        putString("amount", "12.34")
                        putString("currencyCode", "USD")
                        putString("paymentIntent", "sale")
                        putString("userAction", "payNow")
                        putString("universalLink", link)
                    })
                    putString("paypalCheckoutPending", "persisted-sdk-request")
                }).start()
        }
    }

    @Test fun `unrelated callback followed by resume does not cancel pending checkout`() {
        val controller = restore("https://merchant.example/paypal")
        val flow = ViewModelProvider(controller.get())[PayPalCheckoutFlow::class.java]
        assertNotNull("Restored request must be pending before receiving a callback", flow.pending)
        controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://attacker.example/paypal")))
        controller.resume()
        assertNotNull(flow.pending)
        assertNull(flow.outcome)
        controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://merchant.example/paypal://onetouch/v1/success?token=123")))
        assertNull(flow.pending)
        // The URL is routed, but the intentionally invalid persisted SDK request cannot be tokenized.
        assertEquals("error", flow.outcome!!.errorCode)
        controller.pause().stop().destroy()
    }

    @Test fun `host only app link return is handed to the SDK`() {
        for (status in listOf("success", "cancel")) {
            val controller = restore("https://merchant.example")
            val flow = ViewModelProvider(controller.get())[PayPalCheckoutFlow::class.java]
            assertNotNull("Restored request must be pending before receiving a callback", flow.pending)
            controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://merchant.example://onetouch/v1/$status")))
            assertNull(flow.pending)
            assertEquals("error", flow.outcome!!.errorCode)
            controller.stop().destroy()
        }
    }

    @Test fun `app link return without onetouch suffix is handed to the SDK`() {
        val controller = restore("https://merchant.example/paypal")
        val flow = ViewModelProvider(controller.get())[PayPalCheckoutFlow::class.java]

        controller.newIntent(Intent(Intent.ACTION_VIEW,
            Uri.parse("https://merchant.example/paypal/return?token=123")))

        assertNull(flow.pending)
        // The dummy persisted request is invalid, but the return must not leave the Activity pending.
        assertEquals("error", flow.outcome?.errorCode)
        assertTrue(controller.get().isFinishing)
        controller.stop().destroy()
    }
    private val checkoutLink = "https://merchant.example/order"

    private fun registerReturnRoute(url: String, activityName: String, packageName: String? = null) {
        val application = RuntimeEnvironment.getApplication()
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                name = activityName
                exported = true
                this.packageName = packageName ?: application.packageName
            }
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        shadowOf(application.packageManager).addResolveInfoForIntent(intent, info)
    }

    private fun assertCheckoutConfiguration(expectedLink: Uri, expectedAppSwitch: Boolean, enableAppSwitch: Boolean = true) {
        var clientLink: Uri? = null
        var fallbackScheme: String? = null
        var sdkRequest: PayPalCheckoutRequest? = null
        mockConstruction(PayPalClient::class.java, withSettings().defaultAnswer { invocation ->
            if (invocation.method.name == "createPaymentAuthRequest") {
                sdkRequest = invocation.getArgument<PayPalRequest>(1) as PayPalCheckoutRequest
            }
            null
        }) { _, construction ->
            clientLink = construction.arguments()[2] as Uri
            fallbackScheme = construction.arguments()[3] as String
        }.use {
            val arguments = Intent().apply {
                putExtra("token", "sandbox_public_merchant")
                putExtra("amount", "12.34")
                putExtra("currencyCode", "USD")
                putExtra("paymentIntent", "sale")
                putExtra("userAction", "payNow")
                putExtra("universalLink", checkoutLink)
                putExtra("enablePayPalAppSwitch", enableAppSwitch)
                putExtra("userAuthenticationEmail", "buyer@example.com")
            }
            val controller = Robolectric.buildActivity(PayPalCheckoutActivity::class.java, arguments).create()
            assertEquals(expectedLink, clientLink)
            assertEquals("${controller.get().packageName}.paypal.checkout", fallbackScheme)
            assertNotNull(sdkRequest)
            assertEquals(expectedAppSwitch, sdkRequest!!.enablePayPalAppSwitch)
            assertEquals("12.34", sdkRequest!!.amount)
            assertEquals("buyer@example.com", sdkRequest!!.userAuthenticationEmail)
            assertFalse(sdkRequest!!.shouldRequestBillingAgreement)
            controller.destroy()
        }
    }

    @Test fun `app link owned by the Flutter host falls back before approval can destroy checkout`() {
        for (url in listOf(checkoutLink, "$checkoutLink://onetouch/v1/success", "$checkoutLink://onetouch/v1/cancel")) {
            registerReturnRoute(url, "merchant.MainActivity")
        }
        assertCheckoutConfiguration(Uri.EMPTY, false)
    }

    @Test fun `unresolved app link uses the dedicated browser fallback`() {
        assertCheckoutConfiguration(Uri.EMPTY, false)
    }

    @Test fun `app link opening a browser uses the dedicated browser fallback`() {
        registerReturnRoute(checkoutLink, "browser.MainActivity", "external.browser")
        assertCheckoutConfiguration(Uri.EMPTY, false)
    }

    @Test fun `dedicated checkout app link preserves app switch`() {
        for (url in listOf(checkoutLink, "$checkoutLink://onetouch/v1/success", "$checkoutLink://onetouch/v1/cancel")) {
            registerReturnRoute(url, PayPalCheckoutActivity::class.java.name)
        }
        assertCheckoutConfiguration(Uri.parse(checkoutLink), true)
    }

    @Test fun `base link alone is insufficient when approval returns to the host`() {
        registerReturnRoute(checkoutLink, PayPalCheckoutActivity::class.java.name)
        registerReturnRoute("$checkoutLink://onetouch/v1/success", "merchant.MainActivity")
        registerReturnRoute("$checkoutLink://onetouch/v1/cancel", "merchant.MainActivity")
        assertCheckoutConfiguration(Uri.EMPTY, false)
    }

    @Test fun `disabled app switch ignores the universal link just like iOS`() {
        for (url in listOf(checkoutLink, "$checkoutLink://onetouch/v1/success", "$checkoutLink://onetouch/v1/cancel")) {
            registerReturnRoute(url, PayPalCheckoutActivity::class.java.name)
        }
        assertCheckoutConfiguration(Uri.EMPTY, false, enableAppSwitch = false)
    }

    private fun completeCheckout(appSwitch: Boolean, canceled: Boolean = false) {
        val owner = if (appSwitch) PayPalCheckoutActivity::class.java.name else "merchant.MainActivity"
        for (url in listOf(checkoutLink, "$checkoutLink://onetouch/v1/success", "$checkoutLink://onetouch/v1/cancel")) {
            registerReturnRoute(url, owner)
        }
        val nonce = mock(PayPalAccountNonce::class.java)
        `when`(nonce.string).thenReturn("approved-nonce")
        val success = mock(PayPalResult.Success::class.java)
        `when`(success.nonce).thenReturn(nonce)
        var tokenizations = 0
        mockConstruction(PayPalClient::class.java, withSettings().defaultAnswer { invocation ->
            when (invocation.method.name) {
                "createPaymentAuthRequest" -> invocation.getArgument<PayPalPaymentAuthCallback>(2)
                    .onPayPalPaymentAuthRequest(mock(PayPalPaymentAuthRequest.ReadyToLaunch::class.java))
                "tokenize" -> {
                    tokenizations++
                    invocation.getArgument<PayPalTokenizeCallback>(1)
                        .onPayPalResult(if (canceled) PayPalResult.Cancel else success)
                }
            }
            null
        }).use {
            mockConstruction(PayPalLauncher::class.java, withSettings().defaultAnswer { invocation ->
                when (invocation.method.name) {
                    "launch" -> PayPalPendingRequest.Started("sdk-pending")
                    "handleReturnToApp" -> mock(PayPalPaymentAuthResult.Success::class.java)
                    else -> null
                }
            }).use {
                val arguments = Intent().apply {
                    putExtra("token", "sandbox_public_merchant")
                    putExtra("amount", "12.34")
                    putExtra("currencyCode", "USD")
                    putExtra("paymentIntent", "order")
                    putExtra("userAction", "payNow")
                    putExtra("universalLink", checkoutLink)
                    putExtra("enablePayPalAppSwitch", appSwitch)
                }
                val controller = Robolectric.buildActivity(PayPalCheckoutActivity::class.java, arguments)
                    .create().start().resume()
                val activity = controller.get()
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(activity.isFinishing)
                val status = if (canceled) "cancel" else "success"
                val base = if (appSwitch) checkoutLink else "${activity.packageName}.paypal.checkout"
                val callback = Intent(Intent.ACTION_VIEW, Uri.parse("$base://onetouch/v1/$status?token=test"))
                controller.pause().newIntent(callback)
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(activity.isFinishing)
                val result = shadowOf(activity)
                if (canceled) {
                    assertEquals(Activity.RESULT_CANCELED, result.resultCode)
                    assertEquals("canceled", result.resultIntent.getStringExtra(Constants.PAYPAL_CHECKOUT_ERROR_CODE))
                } else {
                    assertEquals(Activity.RESULT_OK, result.resultCode)
                    val account = org.json.JSONObject(result.resultIntent.getStringExtra("nonce")!!)
                    assertEquals("approved-nonce", account.getString("nonce"))
                }
                controller.newIntent(callback)
                assertEquals(1, tokenizations)
                controller.stop().destroy()
            }
        }
    }

    @Test fun `web approval returns the nonce even when the supplied link belongs to MainActivity`() {
        completeCheckout(appSwitch = false)
    }

    @Test fun `configured app switch approval returns the nonce once`() {
        completeCheckout(appSwitch = true)
    }

    @Test fun `explicit buyer cancellation keeps the iOS error contract`() {
        completeCheckout(appSwitch = false, canceled = true)
    }

}
