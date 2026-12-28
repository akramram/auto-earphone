package com.kurulabs.autoearphone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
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

/** Active outputs only: a connected but inactive A2DP device is not among them. */
fun AudioManager.earphones(): List<Output> {
    val types = if (Build.HARDWARE == "ranchu") BLUETOOTH_TYPES + EMULATOR_TYPES else BLUETOOTH_TYPES
    return getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type in types }
        .map { Output(it.type, it.address, it.productName.toString()) }
        .distinctBy { it.address }
}

/** Connected A2DP devices, active or not. [onChange] runs on the main thread when the proxy (dis)connects. */
@SuppressLint("MissingPermission") // guarded by the SecurityException catch
class A2dp(context: Context, private val onChange: () -> Unit) {
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private var proxy: BluetoothA2dp? = null

    val ready get() = proxy != null

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, connected: BluetoothProfile) {
            proxy = connected as BluetoothA2dp
            onChange()
        }

        override fun onServiceDisconnected(profile: Int) {
            proxy = null
            onChange()
        }
    }

    init {
        adapter?.getProfileProxy(context.applicationContext, listener, BluetoothProfile.A2DP)
    }

    fun connected(): List<Output> = try {
        proxy?.connectedDevices.orEmpty().map { Output(TYPE_A2DP, it.address, it.name ?: it.address) }
    } catch (e: SecurityException) {
        emptyList() // BLUETOOTH_CONNECT not granted yet
    }

    fun close() {
        proxy?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        proxy = null
    }
}
