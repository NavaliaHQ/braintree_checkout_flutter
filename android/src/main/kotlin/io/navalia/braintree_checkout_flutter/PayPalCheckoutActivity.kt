package io.navalia.braintree_checkout_flutter

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.braintreepayments.api.paypal.*

/** One-time Checkout only. The legacy Vault Activity remains independent. */
class PayPalCheckoutActivity : ComponentActivity() {
    private lateinit var flow: PayPalCheckoutFlow
    private lateinit var options: PayPalCheckoutOptions
    private val launcher = PayPalLauncher()
    private var requestArguments: Bundle? = null
    private var delivered = false
    private var resumed = false
    private var skipCancellationOnResume = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        flow = ViewModelProvider(this)[PayPalCheckoutFlow::class.java]
        // A retained operation identifies configuration recreation, not process restoration.
        skipCancellationOnResume = savedInstanceState != null && flow.started
        requestArguments = savedInstanceState?.getBundle(ARGUMENTS) ?: intent.extras
        val arguments = requestArguments?.let { bundle -> bundle.keySet().associateWith { bundle.get(it) } }
        val parsed = PayPalCheckoutOptions.from(arguments)
        if (parsed == null) {
            flow.fail("invalid_arguments")
            render()
            return
        }
        options = parsed
        if (!flow.started) {
            try {
                val returnLink = options.resolveAppLink(applicationContext)
                val client = PayPalClient(
                    applicationContext, options.token,
                    returnLink ?: Uri.EMPTY,
                    fallbackScheme
                )
                val appContext = applicationContext
                val request = options.makeRequest(appLinkAvailable = returnLink != null)
                val gateway = object : PayPalCheckoutGateway {
                    private val mainHandler = Handler(Looper.getMainLooper())
                    override fun authorize(callback: (PayPalPaymentAuthRequest) -> Unit) {
                        client.createPaymentAuthRequest(appContext, request) { result ->
                            mainHandler.post { callback(result) }
                        }
                    }
                    override fun tokenize(result: PayPalPaymentAuthResult.Success, callback: (PayPalResult) -> Unit) {
                        client.tokenize(result) { tokenized -> mainHandler.post { callback(tokenized) } }
                    }
                }
                val pending = savedInstanceState?.getString(PENDING)
                when {
                    pending != null -> flow.restore(gateway, pending)
                    savedInstanceState != null -> flow.fail() // Never replay an interrupted authorization/tokenization.
                    else -> flow.start(gateway)
                }
            } catch (_: Exception) { flow.fail() }
        }
        flow.onChanged = { render() }
        render()
    }

    private val fallbackScheme get() = "$packageName.paypal.checkout"

    private fun render() {
        if (delivered || isFinishing) return
        flow.outcome?.let { outcome ->
            delivered = true
            val result = Intent()
            if (outcome.nonceJson != null) {
                result.putExtra(Constants.NONCE_KEY, outcome.nonceJson)
                setResult(RESULT_OK, result)
            } else {
                result.putExtra(Constants.PAYPAL_CHECKOUT_ERROR_CODE, outcome.errorCode)
                setResult(RESULT_CANCELED, result)
            }
            finish()
            return
        }
        if (!resumed) return
        flow.takeReadyRequest()?.let { request ->
            try { flow.launched(launcher.launch(this, request)) }
            catch (_: Exception) { flow.fail() }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::options.isInitialized) {
            // The first resume only presents Checkout. A later resume without a URL is cancellation.
            val returnUri = intent.data
            when {
                returnUri == null && !skipCancellationOnResume ->
                    flow.takePendingOnResume()?.let { completeReturn(it, intent) }
                returnUri != null && acceptsReturn(returnUri) ->
                    flow.takePendingOnResume()?.let { completeReturn(it, intent) }
            }
        }
        skipCancellationOnResume = false
        render()
    }

    override fun onPause() {
        resumed = false
        flow.leftActivity()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!::options.isInitialized) return
        val returnUri = intent.data ?: return
        if (acceptsReturn(returnUri)) flow.takePendingReturn()?.let { completeReturn(it, intent) }
    }

    private fun acceptsReturn(uri: Uri): Boolean {
        // Match the SDK's return routing; it checks the stored request during completion.
        if (uri.fragment != null || uri.userInfo != null) return false
        if (uri.scheme.equals(fallbackScheme, true)) return true
        val link = options.appLink ?: return false
        val appLink = Uri.parse(link)
        return uri.scheme.equals(appLink.scheme, true) && uri.host.equals(appLink.host, true)
    }

    private fun completeReturn(pending: PayPalPendingRequest.Started, returnIntent: Intent) {
        try { flow.returned(launcher.handleReturnToApp(pending, returnIntent)) }
        catch (_: Exception) { flow.fail() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBundle(ARGUMENTS, requestArguments)
        flow.pending?.let { outState.putString(PENDING, it.pendingRequestString) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        flow.onChanged = null
        super.onDestroy()
    }

    private companion object {
        const val ARGUMENTS = "paypalCheckoutArguments"
        const val PENDING = "paypalCheckoutPending"
    }
}
