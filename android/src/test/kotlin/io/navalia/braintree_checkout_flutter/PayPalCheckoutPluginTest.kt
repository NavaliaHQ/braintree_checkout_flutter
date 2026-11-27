package io.navalia.braintree_checkout_flutter

import android.app.Activity
import android.content.Intent
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel.Result
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PayPalCheckoutPluginTest {
    @Test fun `failed vault launch releases PayPal for the next checkout`() {
        doThrow(android.content.ActivityNotFoundException()).`when`(activity)
            .startActivityForResult(any(Intent::class.java), eq(1002))
        val vault = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalPayment", args), vault)
        verify(vault).error(eq("error"), anyString(), isNull())
        val checkout = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args), checkout)
        plugin.onActivityResult(1004, Activity.RESULT_OK, Intent().putExtra("nonce", "checkout-json"))
        verify(checkout).success("checkout-json")
        verifyNoMoreInteractions(vault)
    }
    private val args = mapOf("token" to "token", "amount" to "1.00", "currencyCode" to "USD",
        "paymentIntent" to "authorize", "userAction" to "none")
    private val activity = mock(Activity::class.java).apply {
        `when`(packageName).thenReturn("test.merchant")
    }
    private val plugin = BraintreeCheckoutFlutterPlugin().apply {
        val binding = mock(ActivityPluginBinding::class.java)
        `when`(binding.activity).thenReturn(activity)
        onAttachedToActivity(binding)
    }

    @Test fun `checkout routes to dedicated activity and rejects overlapping vault`() {
        val first = mock(Result::class.java)
        val second = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args), first)
        verify(activity).startActivityForResult(any(Intent::class.java), eq(1004))
        plugin.onMethodCall(MethodCall("paypalPayment", args), second)
        verify(second).error(eq("payment_in_progress"), anyString(), isNull())
        verifyNoInteractions(first)
        plugin.onActivityResult(1004, Activity.RESULT_CANCELED, null)
        verify(first).error(eq("canceled"), anyString(), isNull())
        plugin.onActivityResult(1004, Activity.RESULT_CANCELED, null)
        verifyNoMoreInteractions(first)
        plugin.onMethodCall(MethodCall("paypalPayment", args), mock(Result::class.java))
        verify(activity).startActivityForResult(any(Intent::class.java), eq(1002))
    }

    @Test fun `vault in progress rejects checkout and retains its own result`() {
        val vault = mock(Result::class.java)
        val checkout = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalPayment", args), vault)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args), checkout)
        verify(checkout).error(eq("payment_in_progress"), anyString(), isNull())
        plugin.onActivityResult(1002, Activity.RESULT_CANCELED, Intent().putExtra("canceled", "cancel"))
        verify(vault).success(null)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args), mock(Result::class.java))
        verify(activity).startActivityForResult(any(Intent::class.java), eq(1004))
    }

    @Test fun `malformed native checkout never opens an activity`() {
        val result = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args + ("amount" to "NaN")), result)
        verify(result).error(eq("invalid_arguments"), anyString(), isNull())
        verifyNoInteractions(activity)
    }

    @Test fun `checkout result survives unrelated results and does not complete twice`() {
        val result = mock(Result::class.java)
        plugin.onMethodCall(MethodCall("paypalCheckoutPayment", args), result)
        plugin.onActivityResult(1001, Activity.RESULT_OK, Intent().putExtra("nonce", "unrelated"))
        verifyNoInteractions(result)
        plugin.onActivityResult(1004, Activity.RESULT_OK, Intent().putExtra("nonce", "checkout-json"))
        verify(result).success("checkout-json")
        plugin.onActivityResult(1004, Activity.RESULT_OK, Intent().putExtra("nonce", "duplicate"))
        verifyNoMoreInteractions(result)
    }
}
