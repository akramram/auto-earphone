package com.kurulabs.autoearphone

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

private val BLUETOOTH_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_HEARING_AID,
)

/** The emulator has no Bluetooth audio, so it offers its speaker to exercise the whole path. */
private val EMULATOR_TYPES = setOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)

fun AudioManager.earphones(): List<Output> {
    val types = if (Build.HARDWARE == "ranchu") BLUETOOTH_TYPES + EMULATOR_TYPES else BLUETOOTH_TYPES
    return getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type in types }
        .map { Output(it.type, it.address, it.productName.toString()) }
        .distinctBy { it.address }
}
