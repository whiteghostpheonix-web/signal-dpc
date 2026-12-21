package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.provider.Settings
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device-local, Keystore-encrypted cache of the last authenticated finance policy.
 * The server timestamp is advanced with elapsedRealtime while the device stays booted.
 * Across reboot, wall-clock rollback is detected against an encrypted high-water mark.
 */
object OfflinePolicyStore {
    private const val PREFS = "signal_dpc_offline_policy"
    private const val CIPHER_KEY = "policy_ciphertext"
    private const val IV_KEY = "policy_iv"
    private const val KEY_ALIAS = "signal_dpc_offline_policy_v1"
    private const val CLOCK_ROLLBACK_TOLERANCE_MS = 120_000L

    data class Policy(
        val schedule: String,
        val deviceStatus: String,
        val unlockAuthorized: Boolean,
        val serverTimeMillis: Long,
        val receivedElapsedMillis: Long,
        val bootCount: Int,
        val lastWallMillis: Long,
        val timeTampered: Boolean
    )

    data class TrustedTime(val millis: Long, val tampered: Boolean)

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(context: Context, plain: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        // Commit ciphertext and IV together so a partial write is never accepted as a policy.
        val ok = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(IV_KEY, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(CIPHER_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()
        check(ok) { "Could not persist offline policy" }
    }

    fun save(
        context: Context,
        scheduleJson: String,
        deviceStatus: String,
        unlockAuthorized: Boolean,
        serverTimeMillis: Long
    ) {
        require(serverTimeMillis > 0L) { "Authenticated server time is required" }
        JSONArray(scheduleJson)
        val boot = bootCount(context)
        val wall = System.currentTimeMillis()
        val policy = JSONObject().apply {
            put("schedule", scheduleJson)
            put("device_status", deviceStatus)
            put("unlock_authorized", unlockAuthorized)
            put("server_time_ms", serverTimeMillis)
            put("received_elapsed_ms", SystemClock.elapsedRealtime())
            put("boot_count", boot)
            put("last_wall_ms", wall)
            put("time_tampered", false)
        }
        encrypt(context, policy.toString())
    }

    fun hasStoredPolicy(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.contains(IV_KEY) || prefs.contains(CIPHER_KEY)
    }

    fun load(context: Context): Policy? {
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val iv = prefs.getString(IV_KEY, null) ?: return null
            val data = prefs.getString(CIPHER_KEY, null) ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            val json = JSONObject(String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8))
            Policy(
                schedule = json.getString("schedule"),
                deviceStatus = json.getString("device_status"),
                unlockAuthorized = json.getBoolean("unlock_authorized"),
                serverTimeMillis = json.getLong("server_time_ms"),
                receivedElapsedMillis = json.getLong("received_elapsed_ms"),
                bootCount = json.getInt("boot_count"),
                lastWallMillis = json.getLong("last_wall_ms"),
                timeTampered = json.optBoolean("time_tampered", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Same-boot time comes from server time + monotonic elapsedRealtime, never wall clock.
     * After reboot, a backwards wall-clock jump is tampering; a forward jump can only
     * cause early enforcement, never extend the payment grace period.
     */
    fun trustedNow(context: Context, policy: Policy): TrustedTime {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val boot = bootCount(context)
        val sameBoot = boot == policy.bootCount && elapsed >= policy.receivedElapsedMillis
        val rollback = wall + CLOCK_ROLLBACK_TOLERANCE_MS < policy.lastWallMillis
        val trusted = if (sameBoot) {
            policy.serverTimeMillis + (elapsed - policy.receivedElapsedMillis)
        } else {
            maxOf(policy.serverTimeMillis, wall, policy.lastWallMillis)
        }
        val updated = JSONObject().apply {
            put("schedule", policy.schedule)
            put("device_status", policy.deviceStatus)
            put("unlock_authorized", policy.unlockAuthorized)
            put("server_time_ms", trusted)
            put("received_elapsed_ms", elapsed)
            put("boot_count", boot)
            put("last_wall_ms", maxOf(wall, policy.lastWallMillis, trusted))
            put("time_tampered", policy.timeTampered || rollback)
        }
        try { encrypt(context, updated.toString()) } catch (_: Exception) { /* Retain prior authenticated policy; enforcement still uses it. */ }
        return TrustedTime(trusted, policy.timeTampered || rollback)
    }

    fun clearTamperAfterAuthenticatedSync(context: Context) {
        val policy = load(context) ?: return
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val trusted = maxOf(policy.serverTimeMillis, wall, policy.lastWallMillis)
        val json = JSONObject().apply {
            put("schedule", policy.schedule)
            put("device_status", policy.deviceStatus)
            put("unlock_authorized", policy.unlockAuthorized)
            put("server_time_ms", trusted)
            put("received_elapsed_ms", elapsed)
            put("boot_count", bootCount(context))
            put("last_wall_ms", maxOf(wall, trusted, policy.lastWallMillis))
            put("time_tampered", false)
        }
        try { encrypt(context, json.toString()) } catch (_: Exception) { }
    }

    private fun bootCount(context: Context): Int =
        try { Settings.Global.getInt(context.contentResolver, "boot_count", -1) } catch (_: Exception) { -1 }
}
