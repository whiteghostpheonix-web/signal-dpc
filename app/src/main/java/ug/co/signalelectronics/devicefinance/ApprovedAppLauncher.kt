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

/** Shows only installed packages explicitly approved by the DPC policy. */
object ApprovedAppLauncher {
    private data class Entry(val label: String, val icon: android.graphics.drawable.Drawable, val intent: Intent)

    fun populate(context: Context, grid: GridLayout) {
        grid.removeAllViews()
        grid.columnCount = 4
        val packageManager = context.packageManager
        val packages = (listOf(context.packageName) + KioskController.approvedPackages(context)).distinct()
        val entries = packages.mapNotNull { packageName ->
            try {
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return@mapNotNull null
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                Entry(packageManager.getApplicationLabel(appInfo).toString(), packageManager.getApplicationIcon(appInfo), launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { null }
        }
        if (entries.isEmpty()) {
            val empty = TextView(context).apply {
                text = "No approved apps are currently installed."
                setTextColor(if (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES) Color.LTGRAY else Color.DKGRAY)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(context, 8), dp(context, 16), dp(context, 8), dp(context, 16))
            }
            grid.addView(empty, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }
        entries.forEach { entry ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "Open ${entry.label}, approved app"
                setPadding(dp(context, 3), dp(context, 7), dp(context, 3), dp(context, 7))
                setOnClickListener { try { context.startActivity(entry.intent) } catch (_: Exception) { } }
            }
            val icon = ImageView(context).apply {
                setImageDrawable(entry.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = null
            }
            item.addView(icon, LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)))
            val dark = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val label = TextView(context).apply {
                text = entry.label
                setTextColor(if (dark) Color.WHITE else Color.rgb(35, 30, 31))
                textSize = 10.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(context, 5), 0, 0)
            }
            item.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val params = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0
                height = dp(context, 78)
                setMargins(dp(context, 2), dp(context, 2), dp(context, 2), dp(context, 2))
            }
            grid.addView(item, params)
        }
    }

    private fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
