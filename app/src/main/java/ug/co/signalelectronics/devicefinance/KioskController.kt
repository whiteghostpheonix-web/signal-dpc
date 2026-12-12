package ug.co.signalelectronics.devicefinance

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log

object KioskController {
    private const val TAG = "SignalDPC.Kiosk"

    // Apps allowed to run inside kiosk mode
    private val WHITELIST = listOf(
        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",
        // Settings (many variants across OEMs)
        "com.android.settings",
        "com.huawei.android.settings",
        "com.samsung.android.settings",
        // Dialer (many variants)
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.phone",
        "com.huawei.contacts",
        // Contacts (usually needed for dialer)
        "com.android.contacts",
        "com.android.providers.contacts"
    )

    private fun dpm(ctx: Context) =
        ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    private fun admin(ctx: Context) =
        ComponentName(ctx, SignalDeviceAdminReceiver::class.java)

    fun isDeviceOwner(ctx: Context): Boolean =
        dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    fun displayWhitelist(): List<String> = listOf("Signal Electronics", "WhatsApp", "WhatsApp Business", "Phone", "Contacts", "Settings")

    private val MANDATORY_SYSTEM_PACKAGES = listOf(
        "com.android.settings",
        "com.huawei.android.settings",
        "com.samsung.android.settings",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.phone",
        "com.huawei.contacts",
        "com.android.contacts"
    )
    private const val APPROVED_APPS_PREF = "approved_app_packages"

    /** Effective approved apps shared by kiosk enforcement and the customer launcher. */
    fun approvedPackages(ctx: Context): List<String> {
        val prefs = ctx.getSharedPreferences("signal_dpc", Context.MODE_PRIVATE)
        val selected = if (prefs.contains(APPROVED_APPS_PREF)) {
            prefs.getStringSet(APPROVED_APPS_PREF, mutableSetOf())?.toList().orEmpty()
        } else {
            WHITELIST
        }
        return (selected + MANDATORY_SYSTEM_PACKAGES).distinct()
    }

    /** Save the server-authoritative allowlist and apply it immediately on managed devices. */
    fun updateApprovedPackages(ctx: Context, packages: List<String>) {
        val safePackages = packages.asSequence()
            .map { it.trim() }
            .filter { it.matches(Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")) }
            .distinct()
            .take(30)
            .toSet()
        val prefs = ctx.getSharedPreferences("signal_dpc", Context.MODE_PRIVATE)
        val previous = prefs.getStringSet(APPROVED_APPS_PREF, emptySet())?.toSet().orEmpty()
        if (prefs.contains(APPROVED_APPS_PREF) && previous == safePackages) return
        prefs.edit().putStringSet(APPROVED_APPS_PREF, safePackages).apply()
        if (isDeviceOwner(ctx)) {
            try {
                dpm(ctx).setLockTaskPackages(admin(ctx), kioskPackages(ctx))
                Log.i(TAG, "Applied " + safePackages.size + " server-approved app packages")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to apply server-approved app packages", e)
            }
        }
    }

    fun kioskPackages(ctx: Context): Array<String> {
        // Keep Signal and essential system functions available; optional apps follow the admin allowlist.
        return (listOf(ctx.packageName) + approvedPackages(ctx).filter { isInstalled(ctx, it) })
            .distinct()
            .toTypedArray()
    }

    @Suppress("DEPRECATION")
    private fun isInstalled(ctx: Context, packageName: String): Boolean =
        try {
            ctx.packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: Exception) {
            false
        }

    private val RESTRICTIONS = listOf(
        UserManager.DISALLOW_FACTORY_RESET,
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_DEBUGGING_FEATURES,
        UserManager.DISALLOW_INSTALL_APPS,
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
        UserManager.DISALLOW_UNINSTALL_APPS,
        UserManager.DISALLOW_APPS_CONTROL,
        UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_MODIFY_ACCOUNTS,
        UserManager.DISALLOW_NETWORK_RESET,
        UserManager.DISALLOW_CONFIG_TETHERING,
        UserManager.DISALLOW_DATA_ROAMING,
        UserManager.DISALLOW_CONFIG_DATE_TIME,
        UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
        UserManager.DISALLOW_CREATE_WINDOWS,
        UserManager.DISALLOW_ADJUST_VOLUME
    )

    fun enterFullKiosk(ctx: Context) {
        if (!isDeviceOwner(ctx)) {
            Log.w(TAG, "Not device owner — kiosk calls no-op")
            return
        }

        try {
            val d = dpm(ctx)
            val a = admin(ctx)

            // Whitelist mode: our app + WhatsApp + Settings + Dialer
            d.setLockTaskPackages(a, kioskPackages(ctx))

            // Kiosk features: allow home (to switch between whitelisted apps),
            // allow notifications (so WhatsApp notifs show), keep it usable
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                d.setLockTaskFeatures(
                    a,
                    DevicePolicyManager.LOCK_TASK_FEATURE_HOME
                        or DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS
                        or DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW
                )
            }

            // Status bar stays (customer needs WiFi signal indicator)
            d.setStatusBarDisabled(a, false)

            // Keyguard stays enabled so phone is protected when screen off
            // (don't disable keyguard for whitelist mode)

            // Apply restrictions
            for (r in RESTRICTIONS) {
                try { d.addUserRestriction(a, r) } catch (e: Exception) {
                    Log.w(TAG, "Failed restriction $r: ${e.message}")
                }
            }

            Log.i(TAG, "Whitelist kiosk enforced")
        } catch (e: Exception) {
            Log.e(TAG, "enterFullKiosk failed", e)
        }
    }

    fun exitFullKiosk(ctx: Context) {
        if (!isDeviceOwner(ctx)) return
        try {
            val d = dpm(ctx)
            val a = admin(ctx)

            d.setLockTaskPackages(a, emptyArray())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
            }
            d.setStatusBarDisabled(a, false)

            for (r in RESTRICTIONS) {
                try { d.clearUserRestriction(a, r) } catch (_: Exception) {}
            }

            Log.i(TAG, "Kiosk exited")
        } catch (e: Exception) {
            Log.e(TAG, "exitFullKiosk failed", e)
        }
    }

    fun startLockTask(activity: Activity) {
        try { activity.startLockTask() } catch (e: Exception) {
            Log.e(TAG, "startLockTask failed", e)
        }
    }

    fun stopLockTask(activity: Activity) {
        try { activity.stopLockTask() } catch (e: Exception) {
            Log.e(TAG, "stopLockTask failed", e)
        }
    }

    fun activeRestrictions(ctx: Context): List<String> {
        if (!isDeviceOwner(ctx)) return emptyList()
        val d = dpm(ctx)
        val a = admin(ctx)
        return RESTRICTIONS.filter { r ->
            try { d.getUserRestrictions(a).getBoolean(r, false) } catch (_: Exception) { false }
        }
    }
}
