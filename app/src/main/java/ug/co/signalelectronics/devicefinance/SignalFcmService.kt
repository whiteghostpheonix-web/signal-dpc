package ug.co.signalelectronics.devicefinance

import android.content.Intent
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class SignalFcmService : FirebaseMessagingService() {
    companion object {
        private const val TAG = "SignalDPC.FCM"
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val action = data["action"] ?: return
        val reason = data["reason"] ?: "unknown"
        val commandId = data["command_id"]?.toIntOrNull()

        Log.i(TAG, "FCM received: action=$action reason=$reason id=$commandId")

        when (action) {
            "LOCK" -> {
                Notifier.push(this, "LOCK command received", "reason=$reason")
                handleLock(reason, commandId)
            }
            "UNLOCK" -> {
                Notifier.push(this, "UNLOCK command received", "reason=$reason")
                handleUnlock(reason, commandId)
            }
            "TEST" -> {
                Notifier.push(this, "TEST push received", "reason=$reason")
            }
            "REFRESH_POLICY" -> {
                val imei = getSharedPreferences("signal_dpc", MODE_PRIVATE).getString("imei", "").orEmpty()
                if (imei.isNotBlank()) {
                    Thread {
                        val refreshed = ApiClient.heartbeat(this@SignalFcmService, imei)
                        if (refreshed && commandId != null) {
                            ApiClient.acknowledgeCommand(this@SignalFcmService, imei, commandId)
                        }
                        if (refreshed) {
                            sendBroadcast(Intent(MainActivity.ACTION_REFRESH_APPROVED_APPS).setPackage(packageName))
                        }
                    }.start()
                }
            }
            else -> {
                Notifier.push(this, "FCM: unknown action", "action=$action")
            }
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("signal_dpc", MODE_PRIVATE)
            .edit().putString("fcm_token", token).apply()
        val imei = getSharedPreferences("signal_dpc", MODE_PRIVATE).getString("imei", null)
        if (!imei.isNullOrEmpty()) {
            Thread { ApiClient.updateFcmToken(this@SignalFcmService, imei, token) }.start()
        }
    }

    private fun handleLock(reason: String, commandId: Int?) {
        // Persist lock state so BootReceiver can re-apply after reboot
        getSharedPreferences("signal_dpc", MODE_PRIVATE)
            .edit()
            .putBoolean("was_locked", true)
            .putBoolean("lock_requires_sync", true)
            .putString("last_lock_state", "locked")
            .putString("last_lock_reason", reason)
            .apply()

        KeepAliveService.stop(this)

        // Apply full kiosk restrictions
        KioskController.enterFullKiosk(this)

        // Lock the screen
        DeviceController.lockDevice(this)

        // Bring our lock screen activity to the foreground
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                    or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            putExtra("locked", true)
            putExtra("reason", reason)
        }
        startActivity(intent)

        commandId?.let { Thread { ApiClient.acknowledgeCommand(this@SignalFcmService, getSharedPreferences("signal_dpc", MODE_PRIVATE).getString("imei", "") ?: "", it) }.start() }
    }

    private fun handleUnlock(reason: String, commandId: Int?) {
        // A push payload alone must never unlock a financed device. Refresh the
        // authenticated finance policy and let ScheduleEnforcer decide.
        val imei = getSharedPreferences("signal_dpc", MODE_PRIVATE)
            .getString("imei", "").orEmpty()
        if (imei.isBlank()) {
            Log.w(TAG, "UNLOCK ignored: enrolled device identity is unavailable")
            return
        }
        Thread {
            val refreshed = ApiClient.heartbeat(this@SignalFcmService, imei)
            if (refreshed) {
                ScheduleEnforcer.enforceFromCache(this@SignalFcmService)
                val stillLocked = getSharedPreferences("signal_dpc", MODE_PRIVATE)
                    .getBoolean("was_locked", false)
                if (!stillLocked) KeepAliveService.start(this@SignalFcmService)
                commandId?.let { ApiClient.acknowledgeCommand(this@SignalFcmService, imei, it) }
            } else {
                Log.w(TAG, "UNLOCK held: authenticated policy refresh failed")
            }
        }.start()
    }
}
