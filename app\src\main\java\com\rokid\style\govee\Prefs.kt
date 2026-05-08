package com.rokid.style.govee

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Thin wrapper around SharedPreferences so the rest of the app never touches
 * raw preference keys.
 */
class Prefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit { putString(KEY_API_KEY, value) }

    var pollIntervalSeconds: Int
        get() = prefs.getInt(KEY_POLL_INTERVAL, DEFAULT_POLL_INTERVAL)
        set(value) = prefs.edit { putInt(KEY_POLL_INTERVAL, value) }

    var serviceEnabled: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_SERVICE_ENABLED, value) }

    companion object {
        private const val PREF_FILE = "rokid_govee_prefs"
        private const val KEY_API_KEY = "govee_api_key"
        private const val KEY_POLL_INTERVAL = "poll_interval_seconds"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        const val DEFAULT_POLL_INTERVAL = 30
    }
}
