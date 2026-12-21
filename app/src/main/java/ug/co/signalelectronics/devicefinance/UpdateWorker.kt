package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Checks and installs a verified DPC release on WorkManager's background thread. */
class UpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        return if (UpdateChecker.checkAndUpdateNow(applicationContext)) {
            Result.success()
        } else {
            Log.w("SignalDPC.UpdateWorker", "Update check failed; WorkManager will retry")
            Result.retry()
        }
    }
}
