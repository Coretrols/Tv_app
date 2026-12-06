package com.localstream.tv.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isSetupComplete: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETE, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETE, value).apply()

    var channelCount: Int
        get() = prefs.getInt(KEY_CHANNEL_COUNT, DEFAULT_CHANNEL_COUNT)
            .coerceIn(MIN_CHANNELS, MAX_CHANNELS)
        set(value) = prefs.edit()
            .putInt(KEY_CHANNEL_COUNT, value.coerceIn(MIN_CHANNELS, MAX_CHANNELS))
            .apply()

    var pinEnabled: Boolean
        get() = prefs.getBoolean(KEY_PIN_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_PIN_ENABLED, value).apply()

    var pinCode: String
        get() = prefs.getString(KEY_PIN_CODE, DEFAULT_PIN) ?: DEFAULT_PIN
        set(value) {
            val sanitized = value.filter { it.isDigit() }.take(PIN_LENGTH).padEnd(PIN_LENGTH, '0')
            prefs.edit().putString(KEY_PIN_CODE, sanitized).apply()
        }

    var assignmentMode: AssignmentMode
        get() = AssignmentMode.fromKey(prefs.getString(KEY_ASSIGNMENT_MODE, AssignmentMode.AUTO.key))
        set(value) = prefs.edit().putString(KEY_ASSIGNMENT_MODE, value.key).apply()

    var lastWatchedChannel: Int
        get() = prefs.getInt(KEY_LAST_CHANNEL, 1).coerceIn(1, channelCount)
        set(value) = prefs.edit()
            .putInt(KEY_LAST_CHANNEL, value.coerceIn(1, channelCount))
            .apply()

    fun getManualChannelMap(): Map<Int, String> {
        val raw = prefs.getString(KEY_MANUAL_MAP, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val result = mutableMapOf<Int, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val channelNum = k.toIntOrNull() ?: continue
                val categoryName = json.optString(k, "")
                if (categoryName.isNotBlank()) {
                    result[channelNum] = categoryName
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun setManualChannelMap(map: Map<Int, String>) {
        val json = JSONObject()
        for ((channel, category) in map) {
            if (category.isNotBlank()) {
                json.put(channel.toString(), category)
            }
        }
        prefs.edit().putString(KEY_MANUAL_MAP, json.toString()).apply()
    }

    fun saveWizardConfig(
        channels: Int,
        enablePin: Boolean,
        pin: String,
        mode: AssignmentMode,
        manualAssignments: Map<Int, String>
    ) {
        val clampedChannels = channels.coerceIn(MIN_CHANNELS, MAX_CHANNELS)
        val sanitizedPin = pin.filter { it.isDigit() }.take(PIN_LENGTH).padEnd(PIN_LENGTH, '0')
        val json = JSONObject()
        for ((channel, category) in manualAssignments) {
            if (channel in 1..clampedChannels && category.isNotBlank()) {
                json.put(channel.toString(), category)
            }
        }
        prefs.edit()
            .putBoolean(KEY_SETUP_COMPLETE, true)
            .putInt(KEY_CHANNEL_COUNT, clampedChannels)
            .putBoolean(KEY_PIN_ENABLED, enablePin)
            .putString(KEY_PIN_CODE, sanitizedPin)
            .putString(KEY_ASSIGNMENT_MODE, mode.key)
            .putString(KEY_MANUAL_MAP, json.toString())
            .apply()
    }

    fun verifyPin(candidate: String): Boolean {
        return !pinEnabled || candidate == pinCode
    }

    companion object {
        private const val PREFS_NAME = "local_stream_tv_prefs"
        private const val KEY_SETUP_COMPLETE = "setup_complete"
        private const val KEY_CHANNEL_COUNT = "channel_count"
        private const val KEY_PIN_ENABLED = "pin_enabled"
        private const val KEY_PIN_CODE = "pin_code"
        private const val KEY_ASSIGNMENT_MODE = "assignment_mode"
        private const val KEY_MANUAL_MAP = "manual_channel_map"
        private const val KEY_LAST_CHANNEL = "last_watched_channel"

        const val MIN_CHANNELS = 1
        const val MAX_CHANNELS = 20
        const val DEFAULT_CHANNEL_COUNT = 5
        const val PIN_LENGTH = 4
        const val DEFAULT_PIN = "0000"
    }
}
