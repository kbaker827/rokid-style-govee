package com.rokid.style.govee

import com.google.gson.annotations.SerializedName

// ─── Device list ─────────────────────────────────────────────────────────────

data class DeviceListResponse(
    val code: Int,
    val message: String,
    val data: List<GoveeDevice>?
)

data class GoveeDevice(
    val sku: String,
    val device: String,           // MAC address / device ID
    val deviceName: String,
    val type: String,
    val controllable: Boolean,
    val retrievable: Boolean,
    val supportCmds: List<String>?,
    val capabilities: List<GoveeCapability>?
)

data class GoveeCapability(
    val type: String,
    val instance: String,
    val parameters: Any?          // left as Any – not inspected at runtime
)

// ─── Device state ─────────────────────────────────────────────────────────────

data class DeviceStateRequest(
    val requestId: String,
    val payload: DeviceStatePayload
)

data class DeviceStatePayload(
    val sku: String,
    val device: String
)

data class DeviceStateResponse(
    val code: Int,
    val message: String,
    val payload: DeviceStatePayloadResponse?
)

data class DeviceStatePayloadResponse(
    val sku: String,
    val device: String,
    val capabilities: List<StateCapability>?
)

data class StateCapability(
    val type: String,
    val instance: String,
    val state: StateValue?
)

data class StateValue(
    val status: Any?   // 1/0 for powerSwitch, Int for brightness, Map for color
)

/** Parsed / normalised device state we pass around the app. */
data class GoveeDeviceState(
    val isOnline: Boolean,
    val isOn: Boolean,
    val brightness: Int,          // 0-100
    val colorR: Int,
    val colorG: Int,
    val colorB: Int,
    val colorTemp: Int            // Kelvin
)

// ─── Device control ───────────────────────────────────────────────────────────

data class DeviceControlRequest(
    val requestId: String,
    val payload: DeviceControlPayload
)

data class DeviceControlPayload(
    val sku: String,
    val device: String,
    val capability: ControlCapability
)

data class ControlCapability(
    val type: String,
    val instance: String,
    val value: Any
)

data class ControlResponse(
    val code: Int,
    val message: String
)

// ─── Combined live model used by the UI / service ────────────────────────────

data class DeviceWithState(
    val device: GoveeDevice,
    val state: GoveeDeviceState?
)
