package ug.co.signalelectronics.devicefinance

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging

class MainActivity : AppCompatActivity() {
    companion object {
        private const val TAG = "SignalDPC.Main"
        private const val SUPPORT_NUMBER = "+256706352822"
        const val ACTION_REFRESH_APPROVED_APPS = "ug.co.signalelectronics.devicefinance.REFRESH_APPROVED_APPS"
    }

    private val approvedAppsRefreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshApprovedApps()
        }
    }

    private fun refreshApprovedApps() {
        try { ApprovedAppLauncher.populate(this, findViewById(R.id.approvedAppsGrid)) }
        catch (e: Exception) { Log.w(TAG, "Approved app launcher refresh failed", e) }
    }

    private var isLocked = false
    private var currentImei = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appearancePrefs = getSharedPreferences("signal_dpc", MODE_PRIVATE)
        val savedDarkMode = appearancePrefs.getBoolean("dark_mode", true)
        AppCompatDelegate.setDefaultNightMode(if (savedDarkMode) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
        setContentView(R.layout.activity_main)
        applySystemBars(savedDarkMode)
        ContextCompat.registerReceiver(
            this,
            approvedAppsRefreshReceiver,
            IntentFilter(ACTION_REFRESH_APPROVED_APPS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        isLocked = intent.getBooleanExtra("locked", false)
            || getSharedPreferences("signal_dpc", MODE_PRIVATE).getBoolean("was_locked", false)
        val reason = intent.getStringExtra("reason") ?: ""

        val message = findViewById<TextView>(R.id.statusMessage)
        val badge = findViewById<TextView>(R.id.deviceStateBadge)
        val payBtn = findViewById<Button>(R.id.payButton)
        val supportBtn = findViewById<Button>(R.id.supportButton)
        findViewById<TextView>(R.id.whitelistApps).text = "Only apps approved for this device are shown."
        ApprovedAppLauncher.populate(this, findViewById(R.id.approvedAppsGrid))

        renderDeviceStatus(reason)
        renderCustomerSummary()

        findViewById<Button>(R.id.themeButton).setOnClickListener {
            val currentlyDark = getSharedPreferences("signal_dpc", MODE_PRIVATE).getBoolean("dark_mode", true)
            getSharedPreferences("signal_dpc", MODE_PRIVATE).edit().putBoolean("dark_mode", !currentlyDark).apply()
            val nextDark = !currentlyDark
            AppCompatDelegate.setDefaultNightMode(if (nextDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
            applySystemBars(nextDark)
            findViewById<Button>(R.id.themeButton).text = if (nextDark) "☼" else "☾"
        }
        findViewById<Button>(R.id.themeButton).text = if (savedDarkMode) "☼" else "☾"

        // Android does not allow regular apps to silently switch Wi-Fi/mobile data.
        // These shortcuts open the OS internet panel for the customer to control connectivity.
        val openInternetPanel = {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                else startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        findViewById<Button>(R.id.wifiButton).setOnClickListener { openInternetPanel() }
        findViewById<Button>(R.id.dataButton).setOnClickListener { openInternetPanel() }
        updateConnectionButtons()

        // Bottom navigation routes only to existing, working destinations.
        findViewById<TextView>(R.id.bottomHome).setOnClickListener {
            findViewById<android.widget.ScrollView>(R.id.dashboardScroll).smoothScrollTo(0, 0)
        }
        findViewById<TextView>(R.id.bottomPayments).setOnClickListener {
            startActivity(Intent(this, RepaymentActivity::class.java).putExtra("imei", currentImei))
        }
        findViewById<TextView>(R.id.bottomPayments).setOnLongClickListener {
            startActivity(Intent(this, RepaymentActivity::class.java).putExtra("imei", currentImei))
            true
        }
        findViewById<TextView>(R.id.bottomSupport).setOnClickListener { supportBtn.performClick() }
        findViewById<TextView>(R.id.bottomSettings).setOnClickListener {
            findViewById<Button>(R.id.themeButton).performClick()
        }

        findViewById<Button>(R.id.repaymentButton).setOnClickListener {
            startActivity(Intent(this, RepaymentActivity::class.java).putExtra("imei", currentImei))
        }

        // Pay button
        payBtn.setOnClickListener {
            val i = Intent(this, PaymentActivity::class.java).apply {
                putExtra("imei", currentImei)
                putExtra("amount", "0")
                putExtra("intent_id", "")
            }
            startActivity(i)
        }

        // Support button — dial the number
        supportBtn.setOnClickListener {
            val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$SUPPORT_NUMBER"))
            startActivity(i)
        }

        initialize()
    }


    /** Render the customer's balance and next due amount from authenticated server heartbeat cache. */
    private fun renderCustomerSummary() {
        val prefs = getSharedPreferences("signal_dpc", MODE_PRIVATE)
        val balance = prefs.getLong("outstanding_balance_ugx", -1L)
        val dueAmount = prefs.getLong("next_due_amount_ugx", 0L)
        val dueDate = prefs.getString("next_due_date", "").orEmpty()
        val money = java.text.NumberFormat.getNumberInstance(java.util.Locale("en", "UG"))
        findViewById<TextView>(R.id.balanceValue).text = if (balance >= 0L) {
            if (balance == 0L) "Fully paid" else "UGX ${money.format(balance)}"
        } else "UGX —"
        findViewById<TextView>(R.id.nextDueValue).text = when {
            balance < 0L -> "Next payment: connect to refresh your account"
            balance == 0L -> "No outstanding instalments"
            dueDate.isNotBlank() -> "Next payment: UGX ${money.format(dueAmount)} • Due $dueDate"
            else -> "Next payment details are being refreshed"
        }
    }

    /** Keep Android system bars aligned with the selected dashboard theme. */
    private fun applySystemBars(dark: Boolean) {
        window.statusBarColor = android.graphics.Color.parseColor(if (dark) "#050505" else "#F7F6F8")
        window.navigationBarColor = window.statusBarColor
        val flags = if (dark) 0 else android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags
    }

    /** Show actual active network transport; tapping either shortcut opens Android's Internet panel. */
    private fun updateConnectionButtons() {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        val internetAvailable = capabilities?.let { network ->
            network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } == true
        val wifiActive = internetAvailable && capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val mobileActive = internetAvailable && capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        findViewById<Button>(R.id.wifiButton).text =
            if (wifiActive) "◉  Wi-Fi\nConnected  ›" else "◉  Wi-Fi\nOpen settings  ›"
        findViewById<Button>(R.id.dataButton).text =
            if (mobileActive) "▥  Mobile Data\nConnected  ›" else "▥  Mobile Data\nOpen settings  ›"
    }

    /** Render the compact badge from the last authenticated server heartbeat, not a guessed local date. */
    private fun renderDeviceStatus(reason: String = "") {
        val prefs = getSharedPreferences("signal_dpc", MODE_PRIVATE)
        val serverStatus = prefs.getString("cached_device_status", "unknown") ?: "unknown"
        val unlockAuthorized = prefs.getBoolean("unlock_authorized", false)
        val cachedLocked = prefs.getBoolean("was_locked", false)
        isLocked = if (serverStatus == "active" && unlockAuthorized) {
            false
        } else {
            intent.getBooleanExtra("locked", false) || cachedLocked || serverStatus != "unknown"
        }

        val badge = findViewById<TextView>(R.id.deviceStateBadge)
        val message = findViewById<TextView>(R.id.statusMessage)
        badge.setTextColor(android.graphics.Color.WHITE)
        val paymentValue = findViewById<TextView>(R.id.paymentStatusValue)
        val deviceValue = findViewById<TextView>(R.id.deviceStatusValue)
        when {
            isLocked -> {
                paymentValue.text = "Pending"
                deviceValue.text = "Locked"
                badge.text = "● LOCKED"
                badge.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(190, 35, 45))
                message.text = getString(R.string.lock_message) + if (reason.isNotEmpty()) "\n$reason" else ""
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
                try { KioskController.startLockTask(this) } catch (_: Exception) {}
            }
            serverStatus == "active" && unlockAuthorized -> {
                paymentValue.text = "✓  Paid"
                deviceValue.text = "✓  Active"
                isLocked = false
                badge.text = "● PAID"
                badge.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(35, 145, 78))
                message.text = "Payments are up to date. Your device is active."
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
                try { KioskController.stopLockTask(this) } catch (_: Exception) {}
            }
            else -> {
                paymentValue.text = "Checking"
                deviceValue.text = "Checking"
                badge.text = "● CHECKING"
                badge.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.DKGRAY)
                message.text = "Checking your payment and device status securely…"
            }
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(approvedAppsRefreshReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (isLocked) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        updateConnectionButtons()
        try { ApprovedAppLauncher.populate(this, findViewById(R.id.approvedAppsGrid)) } catch (_: Exception) {}
        // Enforce cached schedule on every app open — works offline
        try { ScheduleEnforcer.enforceFromCache(this) } catch (_: Exception) {}
        renderDeviceStatus()
        renderCustomerSummary()
        if (isLocked) {
            try { KioskController.startLockTask(this) } catch (_: Exception) {}
        }
        if (currentImei.isNotBlank() && DpcCredentialStore.load(this) != null) {
            Thread {
                ApiClient.heartbeat(this@MainActivity, currentImei)
                runOnUiThread { refreshApprovedApps(); renderDeviceStatus() }
            }.start()
        }
    }

    private fun initialize() {
        val prefs = getSharedPreferences("signal_dpc", MODE_PRIVATE)
        currentImei = getDeviceIdentifier()
        prefs.edit().putString("imei", currentImei).apply()

        // Read provisioning extras that came from the enrollment QR
        // (imei hint + pending_plan_id + start_date baked in by the dashboard)
        val pendingImei = readProvisioningExtra("imei")
        val enrollmentToken = readProvisioningExtra("enrollment_token")
        val pendingPlanId = readProvisioningExtra("pending_plan_id")
        val startDate = readProvisioningExtra("start_date")

        // Persist for later use
        if (!pendingImei.isNullOrEmpty()) prefs.edit().putString("pending_imei", pendingImei).apply()
        if (!pendingPlanId.isNullOrEmpty()) prefs.edit().putString("pending_plan_id", pendingPlanId).apply()
        if (!startDate.isNullOrEmpty()) prefs.edit().putString("pending_start_date", startDate).apply()

        val effectiveImei = if (!pendingImei.isNullOrEmpty()) pendingImei else currentImei
        if (!pendingImei.isNullOrEmpty()) {
            currentImei = pendingImei
            prefs.edit().putString("imei", currentImei).apply()
        }

        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            // Push delivery is optional for enrollment. A temporary FCM failure must
            // never prevent the device from receiving its authenticated DPC credential.
            val fcmToken = if (task.isSuccessful) task.result.takeIf { it.isNotBlank() } else null
            if (fcmToken != null) {
                prefs.edit().putString("fcm_token", fcmToken).apply()
            } else {
                Log.w(TAG, "FCM token unavailable; continuing enrollment without push notifications")
            }

            Thread {
                var authenticated = DpcCredentialStore.load(this@MainActivity) != null
                if (!authenticated && !enrollmentToken.isNullOrBlank()) {
                    authenticated = ApiClient.enrollDevice(this@MainActivity, effectiveImei, enrollmentToken)
                }
                if (authenticated) {
                    val registeredFcmToken = fcmToken ?: prefs.getString("fcm_token", null)
                    ApiClient.registerDevice(this@MainActivity, effectiveImei, registeredFcmToken)
                    ApiClient.heartbeat(this@MainActivity, effectiveImei)
                    runOnUiThread { refreshApprovedApps(); renderDeviceStatus() }
                } else {
                    Log.e(TAG, "Device enrollment/authentication is incomplete; request a fresh admin QR code")
                }
                if (authenticated) prefs.edit().remove("provisioning_enrollment_token").apply()
            }.start()
        }

        DeviceController.blockUninstall(this)

        // Ensure base restrictions are applied even if onEnabled fired before
        if (KioskController.isDeviceOwner(this)) {
            try { applyBaseRestrictions() } catch (_: Exception) {}
        }

        if (!isLocked) {
            KeepAliveService.start(this)
        }
    }

    /**
     * Read a value the enrollment QR placed in the Device Owner
     * PROVISIONING_ADMIN_EXTRAS_BUNDLE. Returns null if not set.
     */
    private fun readProvisioningExtra(key: String): String? {
        // The DeviceAdminReceiver stores provisioning extras to SharedPreferences
        // under the key "provisioning_<original_key>" when the device is provisioned.
        return try {
            getSharedPreferences("signal_dpc", MODE_PRIVATE)
                .getString("provisioning_$key", null)
        } catch (e: Exception) {
            android.util.Log.w("SignalDPC.Main", "readProvisioningExtra($key) failed", e)
            null
        }
    }


    private fun applyBaseRestrictions() {
        val dpm = getSystemService(android.content.Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val admin = android.content.ComponentName(this, SignalDeviceAdminReceiver::class.java)

        val restrictions = listOf(
            android.os.UserManager.DISALLOW_FACTORY_RESET,
            android.os.UserManager.DISALLOW_SAFE_BOOT,
            android.os.UserManager.DISALLOW_DEBUGGING_FEATURES,
            android.os.UserManager.DISALLOW_ADD_USER,
            android.os.UserManager.DISALLOW_MODIFY_ACCOUNTS,
            android.os.UserManager.DISALLOW_UNINSTALL_APPS,
            android.os.UserManager.DISALLOW_APPS_CONTROL,
            android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            android.os.UserManager.DISALLOW_CONFIG_DATE_TIME,
            android.os.UserManager.DISALLOW_NETWORK_RESET,
            android.os.UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
            android.os.UserManager.DISALLOW_DATA_ROAMING,
            android.os.UserManager.DISALLOW_CONFIG_TETHERING
        )

        for (r in restrictions) {
            try { dpm.addUserRestriction(admin, r) } catch (_: Exception) {}
        }
    }

    private fun getDeviceIdentifier(): String {
        return try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
                @Suppress("DEPRECATION")
                tm.deviceId ?: Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            } else {
                Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            }
        } catch (e: Exception) {
            Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        }
    }
}
