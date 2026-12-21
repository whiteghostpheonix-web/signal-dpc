package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.content.Intent
import android.util.Log
import org.json.JSONArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ScheduleEnforcer {
    private const val TAG = "SignalDPC.Enforcer"
    private const val PREFS = "signal_dpc"
    private const val KEY_SCHEDULE = "cached_schedule"
    private val FINANCE_ZONE: ZoneId = ZoneId.of("Africa/Kampala")

    /**
     * Store the authenticated server schedule in Android Keystore-encrypted storage.
     * The old SharedPreferences copy is retained only for one-time v0.3.7 migration.
     */
    fun cacheSchedule(
        context: Context,
        scheduleJson: String,
        deviceStatus: String,
        unlockAuthorized: Boolean = false,
        serverTimeMillis: Long
    ) {
        OfflinePolicyStore.save(context, scheduleJson, deviceStatus, unlockAuthorized, serverTimeMillis)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SCHEDULE, scheduleJson)
            .putString("cached_device_status", deviceStatus)
            .putBoolean("unlock_authorized", unlockAuthorized)
            .apply()
    }

    /**
     * Runs locally on app start, after boot, and periodically without network.
     * Trusted time is server time advanced by Android's monotonic clock. A backwards
     * wall-clock change or corrupted encrypted policy causes fail-closed locking.
     */
    fun enforceFromCache(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val policy = OfflinePolicyStore.load(context)
        val legacySchedule = prefs.getString(KEY_SCHEDULE, null)
        val corruptPolicy = OfflinePolicyStore.hasStoredPolicy(context) && policy == null
        val scheduleJson = policy?.schedule ?: legacySchedule ?: if (corruptPolicy) "[]" else null

        if (scheduleJson.isNullOrEmpty()) {
            Log.i(TAG, "No cached schedule — no schedule-based action")
            return
        }

        try {
            val schedule = JSONArray(scheduleJson)
            val trusted = policy?.let { OfflinePolicyStore.trustedNow(context, it) }
            val now = trusted?.millis ?: System.currentTimeMillis()
            val today = Instant.ofEpochMilli(now).atZone(FINANCE_ZONE).toLocalDate()
            val tampered = trusted?.tampered == true ||
                corruptPolicy ||
                prefs.getBoolean("time_tamper_detected", false)
            val fmt = DateTimeFormatter.ISO_LOCAL_DATE

            var anyOverdue = tampered
            var firstOverdueInfo = if (tampered) "Device clock rollback detected; online verification required" else ""

            for (i in 0 until schedule.length()) {
                val item = schedule.getJSONObject(i)
                val status = item.optString("status", "pending").lowercase()
                if (status == "paid" || status == "superseded") continue

                val dueDateStr = item.optString("due_date", "")
                if (dueDateStr.isEmpty()) continue

                val dueDate = LocalDate.parse(dueDateStr, fmt)
                val graceDays = item.optInt("grace_days", 3).coerceIn(0, 60)
                val lockDate = dueDate.plusDays(graceDays.toLong())

                if (!today.isBefore(lockDate)) {
                    anyOverdue = true
                    val installNum = item.optInt("installment_number", 0)
                    firstOverdueInfo = "Installment #$installNum passed its grace period"
                    break
                }
            }

            val currentlyLocked = prefs.getString("last_lock_state", "unknown") == "locked" ||
                prefs.getBoolean("was_locked", false)
            // Existing locks from earlier DPC releases must also wait for a fresh
            // authenticated policy before they can be cleared.
            if (currentlyLocked && !prefs.contains("lock_requires_sync")) {
                prefs.edit().putBoolean("lock_requires_sync", true).apply()
            }
            val serverStatus = policy?.deviceStatus
                ?: (prefs.getString("cached_device_status", "unknown") ?: "unknown")
            val unlockAuthorized = policy?.unlockAuthorized
                ?: prefs.getBoolean("unlock_authorized", false)
            val isDeviceOwner = KioskController.isDeviceOwner(context)

            Log.i(TAG, "offline enforce: overdue=$anyOverdue locked=$currentlyLocked status=$serverStatus unlockAuthorized=$unlockAuthorized deviceOwner=$isDeviceOwner tampered=$tampered")

            when {
                anyOverdue && !currentlyLocked -> {
                    if (isDeviceOwner) {
                        KioskController.enterFullKiosk(context)
                        DeviceController.lockDevice(context)
                    }
                    prefs.edit()
                        .putString("last_lock_state", "locked")
                        .putBoolean("was_locked", true)
                        .putBoolean("lock_requires_sync", true)
                        .putString("last_lock_reason", if (tampered) "clock_tamper" else "schedule_overdue_local")
                        .apply()

                    val intent = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                        putExtra("locked", true)
                        putExtra("reason", if (tampered) "clock_tamper" else "schedule_overdue_local")
                        putExtra("overdue_info", firstOverdueInfo)
                    }
                    context.startActivity(intent)
                    Log.w(TAG, "Locally enforced lock: $firstOverdueInfo")
                }

                !anyOverdue && currentlyLocked && serverStatus == "active" && unlockAuthorized && !tampered &&
                    !prefs.getBoolean("lock_requires_sync", false) -> {
                    if (isDeviceOwner) KioskController.exitFullKiosk(context)
                    prefs.edit()
                        .putString("last_lock_state", "active")
                        .putBoolean("was_locked", false)
                        .remove("last_lock_reason")
                        .apply()

                    val intent = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra("locked", false)
                        putExtra("reason", "schedule_cleared_local")
                    }
                    context.startActivity(intent)
                    Log.i(TAG, "Unlocked only after authenticated policy authorisation")
                }
            }

            prefs.edit().putLong("last_enforce_check", now).apply()
        } catch (e: Exception) {
            Log.e(TAG, "enforceFromCache failed; preserving existing lock state", e)
        }
    }
}
