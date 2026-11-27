package io.navalia.braintree_checkout_flutter

import androidx.lifecycle.ViewModel
import com.braintreepayments.api.paypal.*
import org.json.JSONObject

internal interface PayPalCheckoutGateway {
    fun authorize(callback: (PayPalPaymentAuthRequest) -> Unit)
    fun tokenize(result: PayPalPaymentAuthResult.Success, callback: (PayPalResult) -> Unit)
}

/** Retained across Activity recreation; consumes each launch/return/completion once. */
internal class PayPalCheckoutFlow : ViewModel() {
    data class Outcome(val nonceJson: String? = null, val errorCode: String? = null)
    private enum class Phase { INITIAL, AUTHORIZING, READY, LAUNCHING, PENDING, RETURNING, TOKENIZING, FINISHED }
    private var phase = Phase.INITIAL
    private lateinit var gateway: PayPalCheckoutGateway
    private var ready: PayPalPaymentAuthRequest.ReadyToLaunch? = null
    private var hasLeftActivity = false
    var pending: PayPalPendingRequest.Started? = null
        private set
    var outcome: Outcome? = null
        private set
    var onChanged: (() -> Unit)? = null
    val started: Boolean get() = phase != Phase.INITIAL

    fun start(gateway: PayPalCheckoutGateway) {
        if (started) return
        this.gateway = gateway
        phase = Phase.AUTHORIZING
        try {
            gateway.authorize { result ->
                if (phase != Phase.AUTHORIZING) return@authorize
                when (result) {
                    is PayPalPaymentAuthRequest.Failure -> fail()
                    is PayPalPaymentAuthRequest.ReadyToLaunch -> {
                        ready = result
                        phase = Phase.READY
                        onChanged?.invoke()
                    }
                }
            }
        } catch (_: Exception) { fail() }
    }

    fun restore(gateway: PayPalCheckoutGateway, pendingRequest: String) {
        if (started) return
        this.gateway = gateway
        pending = PayPalPendingRequest.Started(pendingRequest)
        hasLeftActivity = true
        phase = Phase.PENDING
    }

    fun takeReadyRequest(): PayPalPaymentAuthRequest.ReadyToLaunch? {
        if (phase != Phase.READY) return null
        phase = Phase.LAUNCHING
        return ready.also { ready = null }
    }

    fun launched(result: PayPalPendingRequest) {
        if (phase != Phase.LAUNCHING) return
        when (result) {
            is PayPalPendingRequest.Started -> {
                pending = result
                hasLeftActivity = false
                phase = Phase.PENDING
            }
            is PayPalPendingRequest.Failure -> fail()
        }
    }

    fun leftActivity() { if (phase == Phase.PENDING) hasLeftActivity = true }

    fun takePendingOnResume(): PayPalPendingRequest.Started? =
        if (hasLeftActivity) takePendingReturn() else null

    fun takePendingReturn(): PayPalPendingRequest.Started? {
        if (phase != Phase.PENDING) return null
        phase = Phase.RETURNING
        return pending.also { pending = null }
    }

    fun returned(result: PayPalPaymentAuthResult) {
        if (phase != Phase.RETURNING) return
        when (result) {
            is PayPalPaymentAuthResult.Failure -> fail()
            is PayPalPaymentAuthResult.NoResult -> finish(Outcome(errorCode = Constants.CANCELED_KEY))
            is PayPalPaymentAuthResult.Success -> {
                phase = Phase.TOKENIZING
                try {
                    gateway.tokenize(result) { tokenized ->
                        if (phase != Phase.TOKENIZING) return@tokenize
                        when (tokenized) {
                            is PayPalResult.Failure -> fail()
                            is PayPalResult.Cancel -> finish(Outcome(errorCode = Constants.CANCELED_KEY))
                            is PayPalResult.Success -> {
                                if (tokenized.nonce.string.isBlank()) fail()
                                else finish(Outcome(nonceJson = serialize(tokenized.nonce)))
                            }
                        }
                    }
                } catch (_: Exception) { fail() }
            }
        }
    }

    fun fail(code: String = Constants.ERROR_KEY) = finish(Outcome(errorCode = code))

    private fun finish(result: Outcome) {
        if (phase == Phase.FINISHED) return
        phase = Phase.FINISHED
        pending = null
        ready = null
        outcome = result
        onChanged?.invoke()
    }

    override fun onCleared() {
        onChanged = null
        phase = Phase.FINISHED
    }

    private fun serialize(nonce: PayPalAccountNonce): String = JSONObject().apply {
        put("nonce", nonce.string)
        put("isDefault", nonce.isDefault)
        put("billingAddress", nonce.billingAddress?.let(IntentUtils::postalAddressToJson) ?: JSONObject.NULL)
        put("clientMetadataId", nonce.clientMetadataId ?: JSONObject.NULL)
        put("firstName", nonce.firstName ?: JSONObject.NULL)
        put("lastName", nonce.lastName ?: JSONObject.NULL)
        put("phone", nonce.phone ?: JSONObject.NULL)
        put("email", nonce.email ?: JSONObject.NULL)
        put("payerId", nonce.payerId ?: JSONObject.NULL)
    }.toString()
}
