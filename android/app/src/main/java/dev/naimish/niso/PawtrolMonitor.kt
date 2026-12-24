package dev.naimish.niso

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

object PawtrolMonitor {
    private val DISTRACTION_PACKAGES = mapOf(
        "com.google.android.youtube" to "YouTube / Shorts",
        "com.instagram.android" to "Instagram",
        "com.instagram.lite" to "Instagram Lite"
    )

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun checkDistractionApp(context: Context): String? {
        if (!hasUsageAccess(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val end = System.currentTimeMillis()
        val start = end - 15_000L
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end) ?: return null
        val latest = stats.maxByOrNull { it.lastTimeUsed } ?: return null
        if (end - latest.lastTimeUsed > 15_000L) return null
        return DISTRACTION_PACKAGES[latest.packageName]
    }
}
