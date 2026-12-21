package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Runs the authenticated release-metadata/checksum/package-identity update
 * flow on WorkManager's background thread, only when network is connected.
 */
class UpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        return try {
            UpdateChecker.checkAndUpdateNow(applicationContext)
            Result.success()
        } catch (error: Exception) {
            Log.e("SignalDPC.UpdateWorker", "Automatic update check failed", error)
            Result.retry()
        }
    }
}
