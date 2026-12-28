package com.kurulabs.autoearphone

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import rikka.shizuku.Shizuku

/** Gathers the Android facts behind [screenFor] and turns a [Screen] into text. */

const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

/** Broadcast by Android Auto, see androidx.car.app.connection.CarConnection. */
const val ACTION_CAR_CONNECTION = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"

fun Context.bluetoothAllowed() =
    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

fun Context.shizukuState(): ShizukuState = when {
    Shizuku.pingBinder() ->
        if (Shizu.ready()) ShizukuState.READY else ShizukuState.NO_PERMISSION
    runCatching { packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess -> ShizukuState.NOT_RUNNING
    else -> ShizukuState.NOT_INSTALLED
}

/** Connected A2DP devices (active or not), then other Bluetooth outputs. */
fun entries(audio: AudioManager, connected: List<Output>): List<Output> =
    // Classic outputs are already listed from the profile, with their whole address.
    connected + audio.earphones().filter { it.type != TYPE_A2DP }

fun activeOf(audio: AudioManager, entries: List<Output>): List<Output> {
    val outputs = audio.earphones()
    return entries.filter { matchOutputs(it, outputs).isNotEmpty() }
}

/** The A2DP devices holding the audio, apart from the chosen one. */
fun Context.activeA2dp(audio: AudioManager, connected: List<Output>): List<Output> {
    val choice = RoutingService.selected(this)
    return activeOf(audio, connected).filter { it.address != choice?.address }
}

/** The same query androidx.car.app's CarConnection makes; 2 is projection. null when nothing answers. */
fun Context.androidAutoConnected(): Boolean? = runCatching {
    val column = "CarConnectionState"
    contentResolver.query(Uri.parse("content://androidx.car.app.connection"), arrayOf(column), null, null, null)
        ?.use { it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(column)) == 2 }
}.getOrNull()

/** A "1"/"0" global setting; null when this app may not read it. Unset means off. */
fun Context.globalFlag(name: String): Boolean? =
    runCatching { Settings.Global.getString(contentResolver, name) == "1" }.getOrNull()

fun Context.bluetoothOn(): Boolean? = getSystemService(BluetoothManager::class.java).adapter?.isEnabled

fun Context.notificationsAllowed() =
    getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** Cars as remembered: guessed by [carGuess], or said so or denied by the owner. */
private fun Context.carPrefs() = getSharedPreferences("cars", Context.MODE_PRIVATE)

private fun Context.addresses(key: String): Set<String> = carPrefs().getStringSet(key, null).orEmpty()

private fun Context.setAddresses(key: String, value: Set<String>) {
    if (value != addresses(key)) carPrefs().edit().putStringSet(key, value).apply()
}

fun Context.guessedCars(): Set<String> = addresses("guessed") - addresses("rejected")

fun Context.confirmedCars(): Set<String> = addresses("confirmed")

/** While Android Auto is connected, remember which connected device is probably the car. */
fun Context.noteCar(audio: AudioManager, connected: List<Output>, takers: Set<String>) {
    if (androidAutoConnected() != true) return
    val choice = RoutingService.selected(this)
    setAddresses("guessed", addresses("guessed") + carGuess(connected, activeOf(audio, connected), takers, choice))
}

/** The owner's word, which no later guess overrides. */
fun Context.markCar(address: String, isCar: Boolean) {
    setAddresses("confirmed", if (isCar) addresses("confirmed") + address else addresses("confirmed") - address)
    setAddresses("rejected", if (isCar) addresses("rejected") - address else addresses("rejected") + address)
}

fun currentScreen(context: Context, connected: List<Output>): Screen {
    val audio = context.getSystemService(AudioManager::class.java)
    val choice = RoutingService.selected(context)
    val entries = entries(audio, connected)
    return screenFor(
        Facts(
            running = RoutingService.running,
            bluetoothAllowed = context.bluetoothAllowed(),
            bluetoothOn = context.bluetoothOn() != false,
            shizuku = context.shizukuState(),
            choiceName = choice?.name,
            choiceConnected = entries.any { it.address == choice?.address },
            anyConnected = entries.isNotEmpty(),
            phase = RoutingService.status,
        ),
    )
}

fun Screen.title(context: Context): String = context.getString(
    when (kind) {
        Kind.OFF -> R.string.off_title
        Kind.NO_BLUETOOTH_PERMISSION -> R.string.no_bluetooth_title
        Kind.SHIZUKU_MISSING -> R.string.shizuku_missing_title
        Kind.SHIZUKU_STOPPED -> R.string.shizuku_stopped_title
        Kind.SHIZUKU_DENIED -> R.string.shizuku_denied_title
        Kind.BLUETOOTH_OFF -> R.string.bluetooth_off_title
        Kind.NO_CHOICE -> R.string.no_choice_title
        Kind.NOT_CONNECTED -> R.string.not_connected_title
        Kind.LOST -> R.string.lost_title
        Kind.SWITCHING -> R.string.switching_title
        Kind.ROUTING -> R.string.routing_title
        Kind.LEFT_ALONE -> R.string.left_alone_title
        Kind.AFTER_ANDROID_AUTO -> R.string.after_auto_title
        Kind.GAVE_UP -> R.string.gave_up_title
        Kind.ROUTER_STOPPED -> R.string.router_stopped_title
        Kind.FAILED -> R.string.failed_title
    },
    name,
)

fun Screen.detail(context: Context): String = context.getString(
    when (kind) {
        Kind.OFF -> R.string.off_detail
        Kind.NO_BLUETOOTH_PERMISSION -> R.string.no_bluetooth_detail
        Kind.SHIZUKU_MISSING -> R.string.shizuku_missing_detail
        Kind.SHIZUKU_STOPPED -> R.string.shizuku_stopped_detail
        Kind.SHIZUKU_DENIED -> R.string.shizuku_denied_detail
        Kind.BLUETOOTH_OFF -> R.string.bluetooth_off_detail
        Kind.NO_CHOICE -> if (fix == null) R.string.no_choice_detail else R.string.no_device_detail
        Kind.NOT_CONNECTED -> R.string.not_connected_detail
        Kind.LOST -> if (on) R.string.lost_detail else R.string.not_connected_detail
        Kind.SWITCHING -> R.string.switching_detail
        Kind.ROUTING -> R.string.routing_detail
        Kind.LEFT_ALONE -> R.string.left_alone_detail
        Kind.AFTER_ANDROID_AUTO -> R.string.after_auto_detail
        Kind.GAVE_UP -> R.string.gave_up_detail
        Kind.ROUTER_STOPPED -> R.string.router_stopped_detail
        Kind.FAILED -> R.string.failed_detail
    },
    name,
)

fun Fix.label(context: Context): String = context.getString(
    when (this) {
        Fix.ALLOW_BLUETOOTH -> R.string.fix_allow_bluetooth
        Fix.GET_SHIZUKU -> R.string.fix_get_shizuku
        Fix.OPEN_SHIZUKU -> R.string.fix_open_shizuku
        Fix.GRANT_SHIZUKU -> R.string.fix_grant_shizuku
        Fix.BLUETOOTH_SETTINGS -> R.string.fix_bluetooth_settings
        Fix.RETRY -> R.string.fix_retry
    },
)

/** Shape differs per tone too, so colour is never the only signal. */
val Tone.icon: Int
    get() = when (this) {
        Tone.OFF -> R.drawable.ic_earphone
        Tone.BUSY -> R.drawable.ic_sync
        Tone.GOOD -> R.drawable.ic_check
        Tone.PROBLEM -> R.drawable.ic_warning
    }

val Tone.color: Int
    get() = when (this) {
        Tone.OFF -> R.color.tone_off
        Tone.BUSY -> R.color.tone_busy
        Tone.GOOD -> R.color.tone_good
        Tone.PROBLEM -> R.color.tone_problem
    }

val Item.label: Int
    get() = when (this) {
        Item.SHIZUKU -> R.string.item_shizuku
        Item.WIRELESS_DEBUGGING -> R.string.item_debugging
        Item.BLUETOOTH -> R.string.item_bluetooth
        Item.EARPHONE -> R.string.earphone
        Item.CAR -> R.string.item_car
        Item.ANDROID_AUTO -> R.string.item_auto
        Item.PERMISSIONS -> R.string.item_permissions
    }

val Item.icon: Int
    get() = when (this) {
        Item.SHIZUKU -> R.drawable.ic_key
        Item.WIRELESS_DEBUGGING -> R.drawable.ic_wifi
        Item.BLUETOOTH -> R.drawable.ic_bluetooth
        Item.EARPHONE -> R.drawable.ic_earphone
        Item.CAR -> R.drawable.ic_car
        Item.ANDROID_AUTO -> R.drawable.ic_screen
        Item.PERMISSIONS -> R.drawable.ic_shield
    }

val Level.icon: Int
    get() = when (this) {
        Level.ON -> R.drawable.ic_check
        Level.OFF -> R.drawable.ic_off
        Level.ATTENTION -> R.drawable.ic_warning
        Level.UNKNOWN -> R.drawable.ic_unknown
    }

fun Row.text(context: Context): String {
    val state = context.getString(
        when (note) {
            Note.SHIZUKU_MISSING -> R.string.note_shizuku_missing
            Note.SHIZUKU_STOPPED -> R.string.note_shizuku_stopped
            Note.SHIZUKU_DENIED -> R.string.note_shizuku_denied
            Note.SHIZUKU_READY -> R.string.note_ready
            Note.DEBUG_ON, Note.BLUETOOTH_ON -> R.string.on
            Note.DEBUG_NOT_NEEDED -> R.string.note_debug_not_needed
            Note.DEBUG_NEEDED -> R.string.note_debug_needed
            Note.DEVELOPER_OFF -> R.string.note_developer_off
            Note.DEBUG_UNKNOWN, Note.BLUETOOTH_UNKNOWN, Note.AUTO_UNKNOWN -> R.string.note_unknown
            Note.BLUETOOTH_OFF -> R.string.off
            Note.EARPHONE_NONE -> R.string.note_earphone_none
            Note.EARPHONE_AWAY -> R.string.note_away
            Note.EARPHONE_CONNECTED -> R.string.note_connected
            Note.EARPHONE_ACTIVE -> R.string.note_active
            Note.CAR_UNKNOWN -> R.string.note_car_unknown
            Note.CAR_HOLDS_AUDIO, Note.CAR_HOLDS_AUDIO_WHILE_OFF -> R.string.note_car_holds
            Note.CAR_IDLE -> R.string.note_car_idle
            Note.AUTO_ROUTE_FIRST -> R.string.note_auto_first
            Note.AUTO_ROUTE_LATE -> R.string.note_auto_late
            Note.AUTO_CONNECTED -> R.string.note_connected
            Note.AUTO_OFF -> R.string.note_auto_off
            Note.PERMISSIONS_OK -> R.string.note_permissions_ok
            Note.PERMISSION_NEARBY -> R.string.note_permission_nearby
            Note.PERMISSION_NOTIFICATIONS -> R.string.note_permission_notifications
        },
    )
    return when {
        name.isEmpty() -> state
        guess -> context.getString(R.string.note_named_guess, name, state)
        else -> context.getString(R.string.note_named, name, state)
    }
}
