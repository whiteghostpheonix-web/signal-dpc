package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Refreshes last_seen_at and the cached payment/device state while the customer
 * is not actively opening the kiosk. WorkManager supplies the network constraint.
 */
class HeartbeatWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("signal_dpc", Context.MODE_PRIVATE)
        val imei = prefs.getString("imei", null)?.trim().orEmpty()

        if (imei.isBlank() || DpcCredentialStore.load(applicationContext) == null) {
            Log.i("SignalDPC.Heartbeat", "Skipped heartbeat: device is not enrolled yet")
            return Result.success()
        }

        return if (ApiClient.heartbeat(applicationContext, imei)) {
            Result.success()
        } else {
            Log.w("SignalDPC.Heartbeat", "Heartbeat failed; WorkManager will retry")
            Result.retry()
        }
    }
}
