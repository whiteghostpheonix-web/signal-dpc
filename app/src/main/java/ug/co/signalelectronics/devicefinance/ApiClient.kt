package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val TAG = "SignalDPC.ApiClient"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private fun deviceRequest(context: Context, url: String, imei: String, body: JSONObject): Request? {
        val token = DpcCredentialStore.load(context) ?: return null
        return Request.Builder().url(url)
            .header("Authorization", "Bearer $token")
            .header("X-Signal-Device", imei)
            .post(body.toString().toRequestBody(JSON)).build()
    }

    /** Exchanges the one-time provisioning credential for a device-specific bearer token. */
    fun enrollDevice(context: Context, imei: String, enrollmentToken: String): Boolean {
        return try {
            val body = JSONObject().apply {
                put("imei", imei)
                put("enrollment_token", enrollmentToken)
                put("dpc_version", BuildConfig.VERSION_NAME)
            }
            val request = Request.Builder().url("${SignalApp.API_BASE}/dpc/enroll")
                .post(body.toString().toRequestBody(JSON)).build()
            client.newCall(request).execute().use { response ->
                val payload = JSONObject(response.body?.string().orEmpty())
                val token = payload.optString("device_token")
                if (!response.isSuccessful || token.isBlank()) {
                    Log.e(TAG, "enrollDevice failed: HTTP ${response.code}")
                    return false
                }
                DpcCredentialStore.save(context, token)
                Log.i(TAG, "Device enrollment completed")
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "enrollDevice failed", e)
            false
        }
    }

    fun registerDevice(context: Context, imei: String, fcmToken: String?): Boolean {
        return try {
            val body = JSONObject().apply {
                put("imei", imei)
                if (!fcmToken.isNullOrBlank()) put("fcm_token", fcmToken)
                put("manufacturer", Build.MANUFACTURER)
                put("model", Build.MODEL)
                put("sdk", Build.VERSION.SDK_INT)
                put("dpc_version", BuildConfig.VERSION_NAME)
            }
            val request = deviceRequest(context, "${SignalApp.API_BASE}/dpc/register", imei, body)
                ?: return false
            client.newCall(request).execute().use { response ->
                Log.i(TAG, "registerDevice -> ${response.code}")
                response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "registerDevice failed", e)
            false
        }
    }

    fun updateFcmToken(context: Context, imei: String, fcmToken: String): Boolean =
        registerDevice(context, imei, fcmToken)

    fun acknowledgeCommand(context: Context, imei: String, commandId: Int): Boolean {
        return try {
            val body = JSONObject().apply { put("imei", imei); put("command_id", commandId) }
            val request = deviceRequest(context, "${SignalApp.API_BASE}/dpc/ack", imei, body)
                ?: return false
            client.newCall(request).execute().use { response ->
                Log.i(TAG, "acknowledgeCommand($commandId) -> ${response.code}")
                response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "acknowledgeCommand failed", e)
            false
        }
    }

    fun createPaymentSession(context: Context, imei: String, callback: (String?) -> Unit) {
        Thread {
            val result = try {
                val body = JSONObject().apply { put("imei", imei) }
                val request = deviceRequest(context, "${SignalApp.API_BASE}/dpc/payment-session", imei, body)
                    ?: return@Thread callback(null)
                client.newCall(request).execute().use { response ->
                    val payload = JSONObject(response.body?.string().orEmpty())
                    if (response.isSuccessful) {
                        val candidate = payload.optString("payment_url")
                        val uri = Uri.parse(candidate)
                        candidate.takeIf {
                            uri.scheme == "https" && uri.host == "device-finance-api.whiteghostpheonix.workers.dev" && uri.path == "/pay"
                        }
                    } else null
                }
            } catch (e: Exception) {
                Log.e(TAG, "createPaymentSession failed", e)
                null
            }
            callback(result)
        }.start()
    }

    private fun authenticatedRequest(context: Context, url: String, imei: String, method: String, body: JSONObject? = null): Request? {
        val token = DpcCredentialStore.load(context) ?: return null
        val builder = Request.Builder().url(url)
            .header("Authorization", "Bearer $token")
            .header("X-Signal-Device", imei)
        if (method == "GET") builder.get()
        else builder.method(method, (body ?: JSONObject()).toString().toRequestBody(JSON))
        return builder.build()
    }

    fun fetchRepaymentHistory(context: Context, imei: String, callback: (JSONObject?) -> Unit) {
        Thread {
            val result = try {
                val request = authenticatedRequest(context, "${SignalApp.API_BASE}/api/device/schedule-history", imei, "GET")
                    ?: return@Thread callback(null)
                client.newCall(request).execute().use { response ->
                    val payload = JSONObject(response.body?.string().orEmpty())
                    if (response.isSuccessful) payload else {
                        Log.w(TAG, "fetchRepaymentHistory -> HTTP ${response.code}")
                        null
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "fetchRepaymentHistory failed", e)
                null
            }
            callback(result)
        }.start()
    }

    fun submitRepaymentChange(
        context: Context,
        imei: String,
        frequency: String,
        installmentCount: Int,
        firstDueDate: String,
        reason: String,
        callback: (Boolean, String) -> Unit
    ) {
        Thread {
            var success = false
            var message = "Could not submit your request. Check your connection and try again."
            try {
                val body = JSONObject().apply {
                    put("frequency", frequency)
                    put("installment_count", installmentCount)
                    put("first_due_date", firstDueDate)
                    put("reason", reason)
                }
                val request = authenticatedRequest(context, "${SignalApp.API_BASE}/api/device/repayment-change-requests", imei, "POST", body)
                    ?: return@Thread callback(false, "Device authentication is not ready. Reopen the app while connected.")
                client.newCall(request).execute().use { response ->
                    val payload = JSONObject(response.body?.string().orEmpty())
                    success = response.isSuccessful && payload.optBoolean("ok", false)
                    message = if (success) {
                        "Your request has been sent to the administrator for review."
                    } else {
                        payload.optString("error").ifBlank { message }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "submitRepaymentChange failed", e)
            }
            callback(success, message)
        }.start()
    }

    fun heartbeat(context: Context, imei: String): Boolean {
        return try {
            val body = JSONObject().apply {
                put("imei", imei)
                put("model", Build.MODEL)
                put("manufacturer", Build.MANUFACTURER)
                put("sdk", Build.VERSION.SDK_INT)
                put("dpc_version", BuildConfig.VERSION_NAME)
            }
            val request = deviceRequest(context, "${SignalApp.API_BASE}/dpc/heartbeat", imei, body)
                ?: return false
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val payload = JSONObject(response.body?.string().orEmpty())
                val schedule = payload.optJSONArray("schedule")
                val deviceStatus = payload.optString("device_status", "unknown")
                // Persist the server's authorization on every successful authenticated heartbeat,
                // even when the response has no schedule array. A missing field must fail closed.
                val unlockAuthorized = payload.optBoolean("unlock_authorized", false)
                val prefs = context.getSharedPreferences("signal_dpc", Context.MODE_PRIVATE)
                val editor = prefs.edit()
                    .putString("cached_device_status", deviceStatus)
                    .putBoolean("unlock_authorized", unlockAuthorized)
                // Do not turn a missing finance field into a false zero balance.
                if (payload.has("outstanding_balance_ugx") && !payload.isNull("outstanding_balance_ugx")) {
                    editor.putLong("outstanding_balance_ugx", payload.optLong("outstanding_balance_ugx", -1L))
                }
                if (payload.has("next_due_date") && !payload.isNull("next_due_date")) {
                    editor.putString("next_due_date", payload.optString("next_due_date", ""))
                }
                if (payload.has("next_due_amount_ugx") && !payload.isNull("next_due_amount_ugx")) {
                    editor.putLong("next_due_amount_ugx", payload.optLong("next_due_amount_ugx", 0L))
                }
                editor.apply()
                val trustedServerTime = payload.optLong("ts", 0L)
                if (schedule != null && trustedServerTime > 0L) {
                    ScheduleEnforcer.cacheSchedule(
                        context, schedule.toString(), deviceStatus, unlockAuthorized, trustedServerTime
                    )
                    // A fresh authenticated server response is the only way to clear
                    // a locally detected clock rollback warning.
                    val syncEditor = prefs.edit().remove("time_tamper_detected")
                    if (unlockAuthorized) syncEditor.putBoolean("lock_requires_sync", false)
                    syncEditor.apply()
                    ScheduleEnforcer.enforceFromCache(context)
                }
                val allowedApps = payload.optJSONArray("allowed_apps")
                if (allowedApps != null) {
                    val packages = ArrayList<String>()
                    for (index in 0 until allowedApps.length()) {
                        val packageName = allowedApps.optString(index).trim()
                        if (packageName.isNotBlank()) packages.add(packageName)
                    }
                    KioskController.updateApprovedPackages(context, packages)
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "heartbeat failed", e)
            false
        }
    }
}
