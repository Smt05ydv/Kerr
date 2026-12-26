package com.example.kerr.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

object SystemIntentRouter {

    /** Returns a confirmation message if handled natively, or null if the UI LLM Agent should take over. */
    fun tryHandleDirectIntent(context: Context, spokenCommand: String): String? {
        val lower = spokenCommand.lowercase().trim()

        val intent: Intent? = when {
            "wi-fi" in lower || "wifi" in lower ->
                Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" in lower ->
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "hotspot" in lower || "tethering" in lower ->
                Intent(Settings.ACTION_WIRELESS_SETTINGS)
            lower.startsWith("set alarm") || lower.startsWith("wake me") ->
                Intent(AlarmClock.ACTION_SHOW_ALARMS)
            lower.startsWith("navigate to ") || lower.startsWith("directions to ") -> {
                val place = spokenCommand.substringAfter("to ", "").trim()
                if (place.isNotEmpty()) Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(place)}")) else null
            }
            else -> null
        }

        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            "Opened system screen for '$spokenCommand'"
        } else {
            null
        }
    }
}