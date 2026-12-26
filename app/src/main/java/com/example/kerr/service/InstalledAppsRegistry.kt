package com.example.kerr.service

import android.content.Context
import android.content.Intent

data class AppInfo(
    val label: String,
    val packageName: String
)

object InstalledAppsRegistry {

    fun getLaunchableApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        return pm.queryIntentActivities(mainIntent, 0)
            .mapNotNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = resolveInfo.loadLabel(pm)?.toString()?.trim() ?: return@mapNotNull null
                AppInfo(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Formats a compact list for the LLM prompt, e.g. "BigBasket=com.bigbasket.mobileapp, WhatsApp=com.whatsapp" */
    fun formatForPrompt(context: Context, userCommand: String): String {
        val allApps = getLaunchableApps(context)
        val lowerCmd = userCommand.lowercase()
        val commonKeywords = listOf("whatsapp", "blinkit", "zepto", "swiggy", "bigbasket", "youtube", "chrome", "settings", "maps", "uber", "ola")

        val relevant = allApps.filter { app ->
            val appLower = app.label.lowercase()
            appLower in lowerCmd || commonKeywords.any { it in appLower }
        }.ifEmpty { allApps.take(15) }

        return relevant.joinToString(", ") { "${it.label}=${it.packageName}" }
    }
}