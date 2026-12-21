package ug.co.signalelectronics.devicefinance

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class SignalApp : Application() {
    companion object {
        const val TAG = "SignalDPC"
        const val NOTIF_CHANNEL_ID = "device_status"
        const val API_BASE = "https://device-finance-api.whiteghostpheonix.workers.dev"
        const val WORK_ENFORCE = "signal_enforce_work"
        const val WORK_HEARTBEAT = "signal_device_heartbeat_work"
        const val WORK_UPDATE = "signal_dpc_update_work"
        const val WORK_UPDATE_ON_START = "signal_dpc_update_check_on_start"
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "SignalApp started")
        createNotificationChannel()
        scheduleEnforcement()
        scheduleHeartbeat()
        scheduleAutomaticUpdates()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.channel_desc) }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun scheduleHeartbeat() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        val workManager = WorkManager.getInstance(this)
        workManager.enqueueUniquePeriodicWork(
            WORK_HEARTBEAT, ExistingPeriodicWorkPolicy.KEEP, request
        )
        val startup = OneTimeWorkRequestBuilder<HeartbeatWorker>()
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniqueWork(
            "signal_heartbeat_on_start", ExistingWorkPolicy.KEEP, startup
        )
        Log.i(TAG, "Authenticated policy refresh scheduled at startup and every 15 minutes when online")
    }

    /**
     * Check for signed DPC releases at startup and every six hours.
     * Both jobs wait for connectivity; WorkManager persists them across reboots.
     */
    private fun scheduleAutomaticUpdates() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val workManager = WorkManager.getInstance(this)

        val startupCheck = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniqueWork(
            WORK_UPDATE_ON_START, ExistingWorkPolicy.KEEP, startupCheck
        )

        val periodicCheck = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_UPDATE, ExistingPeriodicWorkPolicy.UPDATE, periodicCheck
        )
        Log.i(TAG, "Automatic DPC update checks scheduled at startup and every 6 hours when online")
    }

    private fun scheduleEnforcement() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        val workManager = WorkManager.getInstance(this)
        val startup = OneTimeWorkRequestBuilder<EnforceWorker>()
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniqueWork(
            "signal_enforce_on_start", ExistingWorkPolicy.KEEP, startup
        )
        val request = PeriodicWorkRequestBuilder<EnforceWorker>(
            15, TimeUnit.MINUTES
        ).setConstraints(constraints).build()
        workManager.enqueueUniquePeriodicWork(
            WORK_ENFORCE, ExistingPeriodicWorkPolicy.UPDATE, request
        )
        // Enforce cached policy immediately; this path does not need connectivity.
        ScheduleEnforcer.enforceFromCache(this)
        Log.i(TAG, "Offline enforcement scheduled at startup and every 15 minutes")
    }
}
