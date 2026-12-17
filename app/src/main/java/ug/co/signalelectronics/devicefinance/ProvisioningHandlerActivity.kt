package ug.co.signalelectronics.devicefinance

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.os.UserManager
import android.util.Log

/**
 * Android 12+ requires a DPC to explicitly select its provisioning mode and
 * acknowledge policy compliance during fully managed QR enrolment.
 *
 * Keep this activity deliberately small: the receiver and normal app startup
 * remain responsible for applying policy and completing server enrolment.
 */
class ProvisioningHandlerActivity : Activity() {
    companion object {
        private const val TAG = "SignalDPC.Provisioning"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        when (intent?.action) {
            DevicePolicyManager.ACTION_GET_PROVISIONING_MODE -> handleProvisioningMode()
            DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE -> handlePolicyCompliance()
            else -> {
                Log.w(TAG, "Unsupported provisioning action")
                setResult(RESULT_CANCELED)
                finish()
            }
        }
    }

    private fun handleProvisioningMode() {
        captureAdminExtras(intent.getParcelableExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
        ) as? PersistableBundle)

        val allowed = intent.getIntegerArrayListExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES
        )
        val fullyManaged = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE

        if (allowed != null && !allowed.contains(fullyManaged)) {
            Log.e(TAG, "Fully managed device mode is not allowed by the provisioning request")
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val result = Intent().putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, fullyManaged)
        setResult(RESULT_OK, result)
        finish()
    }

    private fun handlePolicyCompliance() {
        captureAdminExtras(intent.getParcelableExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
        ) as? PersistableBundle)

        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!dpm.isDeviceOwnerApp(packageName)) {
            Log.e(TAG, "Provisioning compliance invoked before Signal DPC became device owner")
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        // Apply baseline policy during Android 12+ compliance, before Setup Wizard
        // is allowed to finish. Do not rely only on the legacy receiver callback.
        if (!applyBaselineRestrictions(dpm)) {
            Log.e(TAG, "Baseline device policy could not be fully applied")
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        // Server enrollment continues after Setup Wizard; do not block setup on FCM.
        setResult(RESULT_OK)
        finish()
    }

    private fun applyBaselineRestrictions(dpm: DevicePolicyManager): Boolean {
        val admin = android.content.ComponentName(this, SignalDeviceAdminReceiver::class.java)
        val restrictions = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_DEBUGGING_FEATURES,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_APPS_CONTROL,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            UserManager.DISALLOW_NETWORK_RESET,
            UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
            UserManager.DISALLOW_DATA_ROAMING,
            UserManager.DISALLOW_CONFIG_TETHERING
        )

        return try {
            restrictions.forEach { restriction -> dpm.addUserRestriction(admin, restriction) }
            dpm.setStatusBarDisabled(admin, false)
            dpm.setLockTaskPackages(admin, emptyArray())
            val applied = dpm.getUserRestrictions(admin)
            val missing = restrictions.filterNot { applied.getBoolean(it, false) }
            if (missing.isNotEmpty()) {
                Log.e(TAG, "Required restrictions not applied: $missing")
                false
            } else {
                DeviceController.blockUninstall(this)
                Log.i(TAG, "Verified ${restrictions.size} baseline device restrictions")
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed applying baseline device restrictions", e)
            false
        }
    }

    private fun captureAdminExtras(extras: PersistableBundle?) {
        if (extras == null) return
        val editor = getSharedPreferences("signal_dpc", MODE_PRIVATE).edit()
        for (key in extras.keySet()) {
            val value = extras.getString(key)
            if (value != null) {
                editor.putString("provisioning_$key", value)
                // Enrollment credentials are deliberately never written to logs.
            }
        }
        editor.apply()
    }
}
