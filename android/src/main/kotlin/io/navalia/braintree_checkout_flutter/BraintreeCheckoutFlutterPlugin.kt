package io.navalia.braintree_checkout_flutter

import android.app.Activity
import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import com.braintreepayments.api.card.Card
import com.braintreepayments.api.card.CardClient
import com.braintreepayments.api.card.CardResult
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import com.braintreepayments.api.datacollector.DataCollector
import com.braintreepayments.api.datacollector.DataCollectorRequest
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.DeviceInspector
import com.braintreepayments.api.paypal.PayPalResult
import org.json.JSONObject

class BraintreeCheckoutFlutterPlugin : FlutterPlugin, MethodCallHandler, ActivityAware {
    private lateinit var channel: MethodChannel
    private var activity: Activity? = null
    private var pendingResult: Result? = null
    private var checkoutResult: Result? = null
    private var vaultInProgress = false
    private var activityBinding: ActivityPluginBinding? = null
    private val activityResultListener = io.flutter.plugin.common.PluginRegistry.ActivityResultListener { requestCode, resultCode, data ->
        onActivityResult(requestCode, resultCode, data)
        requestCode in listOf(Constants.VENMO_REQUEST_CODE, Constants.PAYPAL_REQUEST_CODE,
            Constants.THREE_D_SECURE_REQUEST_CODE, Constants.PAYPAL_CHECKOUT_REQUEST_CODE)
    }
    private lateinit var context: Context

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        context = binding.applicationContext
        channel = MethodChannel(binding.binaryMessenger, "braintree_checkout_flutter")
        channel.setMethodCallHandler(this)
    }

    override fun onMethodCall(call: MethodCall, result: Result) {
        when (call.method) {
            Constants.VENMO_PAYMENT_METHOD_KEY -> {
                val arguments = call.arguments as? Map<String, Any> ?: emptyMap()
                startActivity(
                    VenmoActivity::class.java,
                    Constants.VENMO_REQUEST_CODE,
                    arguments, result,
                )
            }

            Constants.PAYPAL_CHECKOUT_METHOD_KEY -> startPayPalCheckout(call.arguments, result)

            Constants.PAYPAL_PAYMENT_METHOD_KEY -> {
                if (checkoutResult != null || vaultInProgress) {
                    result.error("payment_in_progress", "A PayPal payment is already in progress.", null)
                    return
                }
                val arguments = call.arguments as? Map<String, Any> ?: emptyMap()
                startActivity(
                    PayPalActivity::class.java,
                    Constants.PAYPAL_REQUEST_CODE,
                    arguments, result,
                )
            }

            Constants.GET_DATA -> {
                val arguments = call.arguments as? Map<String, Any> ?: emptyMap()
                collectDeviceData(arguments, result)
            }

            Constants.IS_VENMO_APP_INSTALLED -> {
                val isVenmoAppInstalled = DeviceInspector().isVenmoAppSwitchAvailable(context)
                result.success(isVenmoAppInstalled)
            }

            Constants.TOKENIZE_CARD_METHOD_KEY -> {
                val arguments = call.arguments as? Map<String, Any> ?: emptyMap()
                tokenizeCard(arguments, result)
            }

            Constants.THREE_D_SECURE_METHOD_KEY -> {
                val arguments = call.arguments as? Map<String, Any> ?: emptyMap()
                startActivity(
                    ThreeDSecureActivity::class.java,
                    Constants.THREE_D_SECURE_REQUEST_CODE,
                    arguments, result,
                )
            }

            else -> result.notImplemented()
        }
    }

    private fun startActivity(
        activityClass: Class<out Activity>,
        activityRequestCode: Int,
        arguments: Map<String, Any>, result: Result
    ) {
        if (activity == null) {
            result.error(Constants.ERROR_KEY, "Activity is not available", null)
            return
        } 
        if (arguments.isEmpty()) {
            result.error(Constants.ERROR_KEY, "Arguments is not available", null)
            return
        }
        val intent = Intent(activity, activityClass)
        IntentUtils.putArguments(intent, arguments)
        pendingResult = result
        if (activityRequestCode == Constants.PAYPAL_REQUEST_CODE) vaultInProgress = true
        try {
            activity!!.startActivityForResult(intent, activityRequestCode)
        } catch (_: Exception) {
            pendingResult = null
            if (activityRequestCode == Constants.PAYPAL_REQUEST_CODE) vaultInProgress = false
            result.error(Constants.ERROR_KEY, "Unable to open payment activity.", null)
        }
    }

    private fun startPayPalCheckout(arguments: Any?, result: Result) {
        if (checkoutResult != null || vaultInProgress) {
            result.error("payment_in_progress", "A PayPal payment is already in progress.", null)
            return
        }
        if (PayPalCheckoutOptions.from(arguments) == null) {
            result.error("invalid_arguments", "Invalid PayPal Checkout request.", null)
            return
        }
        val host = activity
        if (host == null) {
            result.error(Constants.ERROR_KEY, "Activity is not available", null)
            return
        }
        val intent = Intent(host, PayPalCheckoutActivity::class.java)
        @Suppress("UNCHECKED_CAST")
        IntentUtils.putArguments(intent, arguments as Map<String, Any>)
        checkoutResult = result
        try {
            host.startActivityForResult(intent, Constants.PAYPAL_CHECKOUT_REQUEST_CODE)
        } catch (_: Exception) {
            checkoutResult = null
            result.error(Constants.ERROR_KEY, "PayPal Checkout failed.", null)
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, intent: Intent?) {
        if (requestCode == Constants.PAYPAL_CHECKOUT_REQUEST_CODE) {
            val result = checkoutResult ?: return
            checkoutResult = null
            val nonce = intent?.getStringExtra(Constants.NONCE_KEY)
            if (resultCode == RESULT_OK && !nonce.isNullOrBlank()) {
                result.success(nonce)
            } else {
                val code = intent?.getStringExtra(Constants.PAYPAL_CHECKOUT_ERROR_CODE)
                    ?: if (resultCode == Activity.RESULT_CANCELED && intent == null) Constants.CANCELED_KEY else Constants.ERROR_KEY
                val message = when (code) {
                    Constants.CANCELED_KEY -> "Payment was canceled."
                    "invalid_arguments" -> "Invalid PayPal Checkout request."
                    else -> "PayPal Checkout failed."
                }
                result.error(code, message, null)
            }
            return
        }
        if (requestCode == Constants.PAYPAL_REQUEST_CODE) {
            vaultInProgress = false
            val result = pendingResult
            pendingResult = null
            when {
                resultCode == RESULT_OK && intent != null -> result?.success(intent.getStringExtra(Constants.NONCE_KEY))
                intent?.getStringExtra(Constants.ERROR_KEY) != null ->
                    result?.error(Constants.ERROR_KEY, intent.getStringExtra(Constants.ERROR_KEY), null)
                else -> result?.success(null)
            }
            return
        }
        if (requestCode == Constants.VENMO_REQUEST_CODE
            || requestCode == Constants.THREE_D_SECURE_REQUEST_CODE
        ) {
            when {
                resultCode == Activity.RESULT_OK && intent != null -> {
                    val nonce = intent.getStringExtra(Constants.NONCE_KEY)
                    pendingResult?.success(nonce)
                }
                resultCode == Activity.RESULT_CANCELED && intent != null -> {
                    val error = intent.getStringExtra(Constants.ERROR_KEY)
                    if (error != null) {
                        pendingResult?.error(Constants.ERROR_KEY, error, null)
                        return
                    }
                    val canceled = intent.getStringExtra(Constants.CANCELED_KEY)
                    if (canceled != null) {
                        pendingResult?.success(null)
                        return
                    }
                }
                else -> {
                    pendingResult?.success(null)
                }
            }
            pendingResult = null
        }
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        channel.setMethodCallHandler(null)
    }

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activity = binding.activity
        activityBinding = binding
        binding.addActivityResultListener(activityResultListener)
    }

    override fun onDetachedFromActivity() {
        activityBinding?.removeActivityResultListener(activityResultListener)
        activityBinding = null
        activity = null
    }

    override fun onDetachedFromActivityForConfigChanges() = onDetachedFromActivity()

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        onAttachedToActivity(binding)
    }

    private fun collectDeviceData(arguments: Map<String, Any>, result: Result) {
        if (activity == null) {
            result.error(Constants.ERROR_KEY, "Activity is not available", null)
            return
        }
        try {
            val token = arguments[Constants.TOKEN_KEY] as? String
            if (token == null) {
                result.error(Constants.ERROR_KEY, "Token is required for data collection", null)
                return
            }
            val braintreeClient = BraintreeClient(activity!!, token)
            val dataCollector = DataCollector(braintreeClient)
            val dataCollectorRequest = DataCollectorRequest(hasUserLocationConsent = true)
            dataCollector.collectDeviceData(activity!!, dataCollectorRequest) { dataCollectorResult ->
                when (dataCollectorResult) {
                    is com.braintreepayments.api.datacollector.DataCollectorResult.Success -> {
                        result.success(dataCollectorResult.deviceData)
                    }
                    is com.braintreepayments.api.datacollector.DataCollectorResult.Failure -> {
                        result.error(Constants.ERROR_KEY, "Device data collection failed", dataCollectorResult.error.localizedMessage)
                    }
                }
            }
        } catch (e: Exception) {
            result.error(Constants.ERROR_KEY, "Error during device data collection", e.localizedMessage)
        }
    }

    private fun tokenizeCard(arguments: Map<String, Any>, result: Result) {
        if (activity == null) {
            result.error(Constants.ERROR_KEY, "Activity is not available", null)
            return
        }
        try {
            val token = arguments[Constants.TOKEN_KEY] as? String
            val cardholderName = arguments[Constants.CARDHOLDER_NAME_KEY] as? String
            val cardNumber = arguments[Constants.CARD_NUMBER_KEY] as? String
            val expirationMonth = arguments[Constants.EXPIRATION_MONTH_KEY] as? String
            val expirationYear = arguments[Constants.EXPIRATION_YEAR_KEY] as? String
            val cvv = arguments[Constants.CVV_KEY] as? String
            if (token == null || cardNumber == null || expirationMonth == null || expirationYear == null || cvv == null) {
                result.error(Constants.ERROR_KEY, "Token, card number, expiration month, expiration year and cvv are required for tokenization", null)
                return
            }
            val card = Card(
                cardholderName = cardholderName,
                number = cardNumber,
                expirationMonth = expirationMonth,
                expirationYear = expirationYear,
                cvv = cvv
            )
            val cardClient = CardClient(
                activity!!, token
            )
            cardClient.tokenize(card) { cardResult ->
                when (cardResult) {
                    is CardResult.Success -> {
                        result.success(parseSuccessResult(cardResult))
                    }

                    is CardResult.Failure -> {
                        result.error(Constants.ERROR_KEY, "Tokenize card failed", cardResult.error.localizedMessage)
                    }
                }
            }
        } catch (e: Exception) {
            result.error(Constants.ERROR_KEY, "Error during device data collection", e.localizedMessage)
        }
    }

     private fun parseSuccessResult(result: CardResult.Success) : String {
        val nonce = result.nonce
        val nonceJson = JSONObject().apply {
            put("nonce", nonce.string)
            put("isDefault", nonce.isDefault)
            put("cardType", nonce.cardType)
            put("lastTwo", nonce.lastTwo)
            put("lastFour", nonce.lastFour)
            put("expirationMonth", nonce.expirationMonth)
            put("expirationYear", nonce.expirationYear)
            put("cardholderName", nonce.cardholderName)
        }
        return nonceJson.toString()
    }
}
