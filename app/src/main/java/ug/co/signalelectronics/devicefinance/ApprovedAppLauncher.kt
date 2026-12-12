package ug.co.signalelectronics.devicefinance

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView

/** Renders only installed, launchable packages that the DPC has actually allowlisted. */
object ApprovedAppLauncher {
    private data class Entry(val label: String, val icon: android.graphics.drawable.Drawable, val intent: Intent)

    fun populate(context: Context, grid: GridLayout) {
        grid.removeAllViews()
        grid.columnCount = 3
        val packageManager = context.packageManager
        val packages = (listOf(context.packageName) + KioskController.approvedPackages(context)).distinct()
        val entries = packages.mapNotNull { packageName ->
            try {
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return@mapNotNull null
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                Entry(
                    packageManager.getApplicationLabel(appInfo).toString(),
                    packageManager.getApplicationIcon(appInfo),
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                null
            }
        }

        if (entries.isEmpty()) {
            val empty = TextView(context).apply {
                text = "No approved apps are currently installed on this device."
                setTextColor(Color.LTGRAY)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(context, 12), dp(context, 18), dp(context, 12), dp(context, 18))
            }
            grid.addView(empty, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }

        entries.forEach { entry ->
            val card = MaterialCardView(context).apply {
                radius = dp(context, 18).toFloat()
                cardElevation = dp(context, 1).toFloat()
                setCardBackgroundColor(Color.rgb(35, 38, 34))
                strokeColor = Color.rgb(65, 68, 60)
                strokeWidth = dp(context, 1)
                isClickable = true
                isFocusable = true
                contentDescription = "Open ${entry.label}, approved app"
                setOnClickListener {
                    try {
                        context.startActivity(entry.intent)
                    } catch (_: Exception) {
                        // An app can be removed between drawing the launcher and tapping it.
                    }
                }
            }

            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(context, 8), dp(context, 12), dp(context, 8), dp(context, 10))
            }
            val icon = ImageView(context).apply {
                setImageDrawable(entry.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = null
            }
            content.addView(icon, LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)))
            val label = TextView(context).apply {
                text = entry.label
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(context, 7), 0, 0)
            }
            content.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(content)

            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = dp(context, 112)
                setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4))
            }
            grid.addView(card, params)
        }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
