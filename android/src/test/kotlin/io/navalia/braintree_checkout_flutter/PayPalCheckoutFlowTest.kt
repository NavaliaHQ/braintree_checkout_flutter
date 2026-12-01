package io.navalia.braintree_checkout_flutter

import com.braintreepayments.api.paypal.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PayPalCheckoutFlowTest {
    private class Gateway : PayPalCheckoutGateway {
        lateinit var authorization: (PayPalPaymentAuthRequest) -> Unit
        lateinit var tokenization: (PayPalResult) -> Unit
        var starts = 0
        var tokenizations = 0
        override fun authorize(callback: (PayPalPaymentAuthRequest) -> Unit) { starts++; authorization = callback }
        override fun tokenize(result: PayPalPaymentAuthResult.Success, callback: (PayPalResult) -> Unit) {
            tokenizations++; tokenization = callback
        }
    }

    private fun launch(flow: PayPalCheckoutFlow, gateway: Gateway) {
        flow.start(gateway)
        gateway.authorization(mock(PayPalPaymentAuthRequest.ReadyToLaunch::class.java))
        assertNotNull(flow.takeReadyRequest())
        assertNull(flow.takeReadyRequest())
        flow.launched(PayPalPendingRequest.Started("pending"))
    }

    @Test fun `first resume does not cancel and return is consumed once`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        launch(flow, gateway)
        assertNull(flow.takePendingOnResume())
        flow.leftActivity()
        assertNotNull(flow.takePendingOnResume())
        assertNull(flow.takePendingOnResume())
        flow.returned(mock(PayPalPaymentAuthResult.Success::class.java))
        flow.returned(mock(PayPalPaymentAuthResult.Success::class.java))
        assertEquals(1, gateway.tokenizations)
    }

    @Test fun `cancel finishes once and never starts a fallback or vault`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        launch(flow, gateway)
        flow.takePendingReturn()
        flow.returned(PayPalPaymentAuthResult.NoResult)
        assertEquals("canceled", flow.outcome!!.errorCode)
        gateway.authorization(mock(PayPalPaymentAuthRequest.Failure::class.java))
        flow.start(gateway)
        assertEquals("canceled", flow.outcome!!.errorCode)
        assertEquals(1, gateway.starts)
        assertEquals(0, gateway.tokenizations)
    }

    @Test fun `tokenization completion rejects blank nonce and ignores duplicate callbacks`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        launch(flow, gateway)
        flow.takePendingReturn()
        flow.returned(mock(PayPalPaymentAuthResult.Success::class.java))
        val nonce = mock(PayPalAccountNonce::class.java)
        `when`(nonce.string).thenReturn(" ")
        val success = mock(PayPalResult.Success::class.java)
        `when`(success.nonce).thenReturn(nonce)
        gateway.tokenization(success)
        assertEquals("error", flow.outcome!!.errorCode)
        gateway.tokenization(PayPalResult.Cancel)
        assertEquals("error", flow.outcome!!.errorCode)
    }

    @Test fun `success returns nonce and nullable account details`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        launch(flow, gateway)
        flow.takePendingReturn()
        flow.returned(mock(PayPalPaymentAuthResult.Success::class.java))
        val nonce = mock(PayPalAccountNonce::class.java)
        `when`(nonce.string).thenReturn("test-nonce")
        val success = mock(PayPalResult.Success::class.java)
        `when`(success.nonce).thenReturn(nonce)
        gateway.tokenization(success)
        val json = org.json.JSONObject(flow.outcome!!.nonceJson!!)
        assertEquals("test-nonce", json.getString("nonce"))
        assertFalse(json.getBoolean("isDefault"))
        assertTrue(json.isNull("payerId"))
        assertTrue(json.isNull("billingAddress"))
    }

    @Test fun `SDK failures expose only generic error and do not retry`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        flow.start(gateway)
        gateway.authorization(mock(PayPalPaymentAuthRequest.Failure::class.java))
        assertEquals("error", flow.outcome!!.errorCode)
        assertEquals(1, gateway.starts)
    }

    @Test fun `restored pending request resumes without creating another authorization`() {
        val flow = PayPalCheckoutFlow()
        val gateway = Gateway()
        flow.restore(gateway, "persisted")
        assertEquals("persisted", flow.takePendingOnResume()!!.pendingRequestString)
        assertEquals(0, gateway.starts)
        flow.returned(PayPalPaymentAuthResult.NoResult)
        assertEquals("canceled", flow.outcome!!.errorCode)
    }
}
