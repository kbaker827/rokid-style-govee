package com.rokid.style.govee

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Parses a recognised voice-command string, calls the appropriate
 * [GoveeApiClient] method(s), and speaks back a confirmation via [TtsManager].
 *
 * Command patterns (all case-insensitive):
 *   "all on" / "lights on"           → turn all devices on
 *   "all off" / "lights off"         → turn all devices off
 *   "brightness N" / "dim N"
 *     / "set brightness N"           → set all devices brightness to N %
 *   "refresh"                        → reload device list
 *   "status" / "summary"             → speak summary of current states
 *   "<name> on"                      → turn named device on
 *   "<name> off"                     → turn named device off
 *   "<name> brightness N"            → set named device brightness
 *   anything else                    → "Unknown command: <text>"
 */
class VoiceCommandHandler(
    private val scope: CoroutineScope,
    private val tts: TtsManager,
    private val getDevices: () -> List<DeviceWithState>,
    private val apiClientProvider: () -> GoveeApiClient?,
    private val onRefreshRequested: () -> Unit
) {

    fun handle(rawText: String) {
        val text = rawText.trim().lowercase()
        Log.i(TAG, "Handling command: \"$text\"")

        scope.launch {
            try {
                processCommand(text)
            } catch (e: GoveeApiException) {
                Log.e(TAG, "API error while handling command", e)
                tts.speak("Error: ${e.message}")
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error while handling command", e)
                tts.speak("Something went wrong.")
            }
        }
    }

    private suspend fun processCommand(text: String) {
        val client = apiClientProvider()
        if (client == null) {
            tts.speak("Govee API key not configured. Please open settings.")
            return
        }

        val devices = getDevices()
        if (devices.isEmpty()) {
            tts.speak("No devices found. Try saying refresh.")
            return
        }

        // ── "all on" / "lights on" ─────────────────────────────────────────
        if (text == "all on" || text == "lights on" || text == "turn all on" || text == "turn lights on") {
            var count = 0
            devices.forEach { dws ->
                if (dws.device.controllable) {
                    client.setPower(dws.device, on = true)
                    count++
                }
            }
            tts.speak("All lights on. $count device${plural(count)} turned on.")
            return
        }

        // ── "all off" / "lights off" ───────────────────────────────────────
        if (text == "all off" || text == "lights off" || text == "turn all off" || text == "turn lights off") {
            var count = 0
            devices.forEach { dws ->
                if (dws.device.controllable) {
                    client.setPower(dws.device, on = false)
                    count++
                }
            }
            tts.speak("All lights off. $count device${plural(count)} turned off.")
            return
        }

        // ── "refresh" ──────────────────────────────────────────────────────
        if (text == "refresh" || text == "reload" || text == "update devices") {
            tts.speak("Refreshing device list.")
            onRefreshRequested()
            return
        }

        // ── "status" / "summary" ───────────────────────────────────────────
        if (text == "status" || text == "summary" || text == "device status" || text == "device summary") {
            speakSummary(devices)
            return
        }

        // ── "brightness N" / "dim N" / "set brightness N" ─────────────────
        parseBrightnessAll(text)?.let { level ->
            devices.forEach { dws ->
                if (dws.device.controllable) client.setBrightness(dws.device, level)
            }
            tts.speak("All lights brightness ${level}%.")
            return
        }

        // ── Per-device commands: "<name> on/off" or "<name> brightness N" ──
        val matched = findDeviceByName(text, devices)
        if (matched != null) {
            val (dws, remainder) = matched
            val name = dws.device.deviceName

            // "<name> on"
            if (remainder == "on" || remainder == "turn on") {
                client.setPower(dws.device, on = true)
                tts.speak("$name turned on.")
                return
            }
            // "<name> off"
            if (remainder == "off" || remainder == "turn off") {
                client.setPower(dws.device, on = false)
                tts.speak("$name turned off.")
                return
            }
            // "<name> brightness N"
            parseBrightnessValue(remainder)?.let { level ->
                client.setBrightness(dws.device, level)
                tts.speak("$name brightness ${level}%.")
                return
            }

            tts.speak("I found $name but did not understand what to do. Try on, off, or brightness followed by a number.")
            return
        }

        // ── Unknown ────────────────────────────────────────────────────────
        tts.speak("Unknown command: $rawText")
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private suspend fun speakSummary(devices: List<DeviceWithState>) {
        val total = devices.size
        val onCount = devices.count { it.state?.isOn == true }
        val offlineCount = devices.count { it.state?.isOnline == false }
        val sb = StringBuilder()
        sb.append("You have $total light${plural(total)}. ")
        sb.append("$onCount on, ${total - onCount} off")
        if (offlineCount > 0) sb.append(", $offlineCount offline")
        sb.append(".")
        // Name each device that is on
        val onDevices = devices.filter { it.state?.isOn == true }.map { it.device.deviceName }
        if (onDevices.isNotEmpty()) {
            sb.append(" On: ${onDevices.joinToString(", ")}.")
        }
        tts.speak(sb.toString())
    }

    /**
     * Matches patterns like:
     *   "brightness 50", "dim 50", "set brightness 50", "brightness to 50"
     * Returns the integer value (0-100) or null.
     */
    private fun parseBrightnessAll(text: String): Int? {
        val patterns = listOf(
            Regex("""^(?:set )?brightness(?: to)? (\d{1,3})$"""),
            Regex("""^dim(?: to)? (\d{1,3})$""")
        )
        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            val value = match.groupValues[1].toIntOrNull() ?: continue
            return value.coerceIn(0, 100)
        }
        return null
    }

    /**
     * Parses "brightness N", "brightness to N", "dim N" from the remainder
     * after a device name has been stripped.
     */
    private fun parseBrightnessValue(remainder: String): Int? {
        val patterns = listOf(
            Regex("""^(?:set )?brightness(?: to)? (\d{1,3})$"""),
            Regex("""^dim(?: to)? (\d{1,3})$"""),
            Regex("""^(\d{1,3})(?:\s*percent)?$""")
        )
        for (pattern in patterns) {
            val match = pattern.find(remainder.trim()) ?: continue
            val value = match.groupValues[1].toIntOrNull() ?: continue
            return value.coerceIn(0, 100)
        }
        return null
    }

    /**
     * Tries to find a device whose name appears at the start of [text].
     * Returns the [DeviceWithState] and the remainder of the text after the
     * device name (trimmed), or null if no device name is found.
     *
     * Uses a longest-match approach so "living room lamp" is preferred over
     * "living room" if both exist.
     */
    private fun findDeviceByName(
        text: String,
        devices: List<DeviceWithState>
    ): Pair<DeviceWithState, String>? {
        var bestMatch: Pair<DeviceWithState, String>? = null
        var bestLength = 0

        for (dws in devices) {
            val name = dws.device.deviceName.lowercase().trim()
            if (text.startsWith(name)) {
                val remainder = text.removePrefix(name).trim()
                if (name.length > bestLength) {
                    bestLength = name.length
                    bestMatch = Pair(dws, remainder)
                }
            }
        }
        return bestMatch
    }

    private fun plural(n: Int) = if (n == 1) "" else "s"

    companion object {
        private const val TAG = "VoiceCommandHandler"
    }
}
