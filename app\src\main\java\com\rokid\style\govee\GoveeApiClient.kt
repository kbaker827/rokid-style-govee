package com.rokid.style.govee

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Govee OpenAPI REST client.
 *
 * Base URL: https://openapi.api.govee.com/router/api/v1
 *
 * All public functions are suspend functions that throw [GoveeApiException] on
 * network / API error.
 */
class GoveeApiClient(private val apiKey: String) {

    private val gson = Gson()
    private val json = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    // ─── Public API ──────────────────────────────────────────────────────────

    /** Fetch all devices registered to the account. */
    suspend fun listDevices(): List<GoveeDevice> = withContext(Dispatchers.IO) {
        val request = buildGet("$BASE_URL/user/devices")
        val body = execute(request)
        val response = gson.fromJson(body, DeviceListResponse::class.java)
        checkCode(response.code, response.message)
        response.data ?: emptyList()
    }

    /** Fetch the current state of a single device. */
    suspend fun getDeviceState(device: GoveeDevice): GoveeDeviceState = withContext(Dispatchers.IO) {
        val payload = DeviceStateRequest(
            requestId = newRequestId(),
            payload = DeviceStatePayload(sku = device.sku, device = device.device)
        )
        val request = buildPost("$BASE_URL/device/state", gson.toJson(payload))
        val body = execute(request)
        val response = gson.fromJson(body, DeviceStateResponse::class.java)
        checkCode(response.code, response.message)
        parseState(response.payload)
    }

    /** Turn a device on (value=1) or off (value=0). */
    suspend fun setPower(device: GoveeDevice, on: Boolean) = withContext(Dispatchers.IO) {
        sendControl(
            device,
            type = TYPE_ON_OFF,
            instance = INSTANCE_POWER,
            value = if (on) 1 else 0
        )
    }

    /** Set brightness 0-100. */
    suspend fun setBrightness(device: GoveeDevice, brightness: Int) = withContext(Dispatchers.IO) {
        sendControl(
            device,
            type = TYPE_RANGE,
            instance = INSTANCE_BRIGHTNESS,
            value = brightness.coerceIn(0, 100)
        )
    }

    /** Set colour by RGB. */
    suspend fun setColor(device: GoveeDevice, r: Int, g: Int, b: Int) = withContext(Dispatchers.IO) {
        val colorValue = mapOf("r" to r, "g" to g, "b" to b)
        sendControl(
            device,
            type = TYPE_COLOR,
            instance = INSTANCE_COLOR,
            value = colorValue
        )
    }

    /** Set colour temperature in Kelvin. */
    suspend fun setColorTemp(device: GoveeDevice, kelvin: Int) = withContext(Dispatchers.IO) {
        sendControl(
            device,
            type = TYPE_COLOR_TEMP,
            instance = INSTANCE_COLOR_TEMP,
            value = kelvin
        )
    }

    // ─── Internal helpers ────────────────────────────────────────────────────

    private fun sendControl(device: GoveeDevice, type: String, instance: String, value: Any) {
        val payload = DeviceControlRequest(
            requestId = newRequestId(),
            payload = DeviceControlPayload(
                sku = device.sku,
                device = device.device,
                capability = ControlCapability(type = type, instance = instance, value = value)
            )
        )
        val request = buildPost("$BASE_URL/device/control", gson.toJson(payload))
        val body = execute(request)
        val response = gson.fromJson(body, ControlResponse::class.java)
        checkCode(response.code, response.message)
    }

    private fun buildGet(url: String): Request =
        Request.Builder()
            .url(url)
            .header("Govee-API-Key", apiKey)
            .get()
            .build()

    private fun buildPost(url: String, json: String): Request =
        Request.Builder()
            .url(url)
            .header("Govee-API-Key", apiKey)
            .post(json.toRequestBody(this.json))
            .build()

    private fun execute(request: Request): String {
        val response = http.newCall(request).execute()
        val bodyStr = response.body?.string()
            ?: throw GoveeApiException("Empty response body from ${request.url}")
        if (!response.isSuccessful) {
            throw GoveeApiException("HTTP ${response.code}: $bodyStr")
        }
        return bodyStr
    }

    private fun checkCode(code: Int, message: String) {
        if (code != 200) throw GoveeApiException("Govee API error $code: $message")
    }

    private fun newRequestId(): String = UUID.randomUUID().toString()

    /**
     * Parse the capabilities list from a DeviceStatePayloadResponse into a
     * normalised GoveeDeviceState.
     */
    private fun parseState(payload: DeviceStatePayloadResponse?): GoveeDeviceState {
        var isOnline = true
        var isOn = false
        var brightness = 100
        var r = 255; var g = 255; var b = 255
        var colorTemp = 4000

        payload?.capabilities?.forEach { cap ->
            val raw = cap.state?.status
            when {
                cap.type == TYPE_ON_OFF && cap.instance == INSTANCE_POWER -> {
                    isOn = when (raw) {
                        is Number -> raw.toInt() == 1
                        is Boolean -> raw
                        else -> false
                    }
                }
                cap.type == TYPE_RANGE && cap.instance == INSTANCE_BRIGHTNESS -> {
                    brightness = (raw as? Number)?.toInt() ?: brightness
                }
                cap.type == TYPE_COLOR && cap.instance == INSTANCE_COLOR -> {
                    // Gson deserialises JSON objects as LinkedTreeMap<String,Any>
                    @Suppress("UNCHECKED_CAST")
                    val map = raw as? Map<String, Any>
                    if (map != null) {
                        r = (map["r"] as? Number)?.toInt() ?: r
                        g = (map["g"] as? Number)?.toInt() ?: g
                        b = (map["b"] as? Number)?.toInt() ?: b
                    }
                }
                cap.type == TYPE_COLOR_TEMP && cap.instance == INSTANCE_COLOR_TEMP -> {
                    colorTemp = (raw as? Number)?.toInt() ?: colorTemp
                }
                cap.type == "devices.capabilities.online" -> {
                    isOnline = when (raw) {
                        is Boolean -> raw
                        is Number -> raw.toInt() == 1
                        else -> true
                    }
                }
            }
        }

        return GoveeDeviceState(
            isOnline = isOnline,
            isOn = isOn,
            brightness = brightness,
            colorR = r,
            colorG = g,
            colorB = b,
            colorTemp = colorTemp
        )
    }

    companion object {
        private const val BASE_URL = "https://openapi.api.govee.com/router/api/v1"

        const val TYPE_ON_OFF      = "devices.capabilities.on_off"
        const val TYPE_RANGE       = "devices.capabilities.range"
        const val TYPE_COLOR       = "devices.capabilities.color_setting"
        const val TYPE_COLOR_TEMP  = "devices.capabilities.color_temp"

        const val INSTANCE_POWER       = "powerSwitch"
        const val INSTANCE_BRIGHTNESS  = "brightness"
        const val INSTANCE_COLOR       = "color"
        const val INSTANCE_COLOR_TEMP  = "colorTem"
    }
}

class GoveeApiException(message: String, cause: Throwable? = null) :
    Exception(message, cause)
