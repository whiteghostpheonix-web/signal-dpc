package ug.co.signalelectronics.devicefinance

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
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

        // The device-admin receiver applies the baseline restrictions. The
        // normal app startup then exchanges the one-time server token and
        // registers/heartbeats the device. Do not block Setup Wizard on FCM.
        setResult(RESULT_OK)
        finish()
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
