package com.kurulabs.autoearphone

/** The readiness list under the main control: one row per prerequisite, derived without Android. */

enum class Item { SHIZUKU, WIRELESS_DEBUGGING, BLUETOOTH, EARPHONE, CAR, ANDROID_AUTO, PERMISSIONS }

enum class Level { ATTENTION, UNKNOWN, OFF, ON }

/** The plain state a row shows. */
enum class Note(val level: Level) {
    SHIZUKU_MISSING(Level.ATTENTION),
    SHIZUKU_STOPPED(Level.ATTENTION),
    SHIZUKU_DENIED(Level.ATTENTION),
    SHIZUKU_READY(Level.ON),
    DEBUG_ON(Level.ON),
    /** Off, but Shizuku already runs: only needed again after a phone restart. */
    DEBUG_NOT_NEEDED(Level.OFF),
    DEBUG_NEEDED(Level.ATTENTION),
    DEBUG_UNKNOWN(Level.UNKNOWN),
    BLUETOOTH_ON(Level.ON),
    BLUETOOTH_OFF(Level.ATTENTION),
    BLUETOOTH_UNKNOWN(Level.UNKNOWN),
    EARPHONE_NONE(Level.ATTENTION),
    EARPHONE_AWAY(Level.ATTENTION),
    EARPHONE_CONNECTED(Level.ON),
    EARPHONE_ACTIVE(Level.ON),
    CAR_UNKNOWN(Level.UNKNOWN),
    CAR_HOLDS_AUDIO(Level.ATTENTION),
    /** Holding the audio is normal while routing is off. */
    CAR_HOLDS_AUDIO_WHILE_OFF(Level.ON),
    CAR_IDLE(Level.ON),
    AUTO_ROUTE_FIRST(Level.ON),
    AUTO_ROUTE_LATE(Level.ATTENTION),
    AUTO_CONNECTED(Level.ON),
    AUTO_OFF(Level.OFF),
    AUTO_UNKNOWN(Level.UNKNOWN),
    PERMISSIONS_OK(Level.ON),
    PERMISSION_NEARBY(Level.ATTENTION),
    PERMISSION_NOTIFICATIONS(Level.ATTENTION),
}

/** [name] is the earphone or car; [guess] marks a car the owner has not confirmed. */
data class Row(val item: Item, val note: Note, val name: String = "", val guess: Boolean = false)

data class CarSeen(val name: String, val confirmed: Boolean, val holdsAudio: Boolean)

/** A "1"/"0" setting as text; anything else, including a missing one, is unknown. */
fun flag(raw: String?): Boolean? = when (raw) {
    "1" -> true
    "0" -> false
    else -> null
}

/**
 * Whether developer options are on. Android 17 lets the app read "off" or nothing while they are on, so only
 * [shell] (read through Shizuku) can say they are off. Wireless debugging being on proves they are on.
 */
fun developerOptions(app: Boolean?, shell: Boolean?, wirelessDebugging: Boolean?): Boolean? =
    if (app == true || wirelessDebugging == true) true else shell

/** null means it could not be read, never "no". */
data class Readiness(
    val shizuku: ShizukuState,
    val wirelessDebugging: Boolean?,
    val bluetoothOn: Boolean?,
    val bluetoothAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val choiceName: String?,
    val choiceConnected: Boolean,
    val choiceActive: Boolean,
    val car: CarSeen?,
    val androidAuto: Boolean?,
)

/** The row whose problem the status card already shows, with its own button. */
private fun covered(main: Kind, state: Readiness): Set<Item> = when (main) {
    Kind.NO_BLUETOOTH_PERMISSION -> setOfNotNull(Item.PERMISSIONS.takeIf { state.notificationsAllowed })
    Kind.SHIZUKU_MISSING, Kind.SHIZUKU_STOPPED, Kind.SHIZUKU_DENIED -> setOf(Item.SHIZUKU)
    Kind.BLUETOOTH_OFF -> setOf(Item.BLUETOOTH, Item.EARPHONE)
    Kind.NO_CHOICE, Kind.NOT_CONNECTED, Kind.LOST, Kind.LEFT_ALONE -> setOf(Item.EARPHONE)
    Kind.GAVE_UP -> setOf(Item.CAR)
    Kind.AFTER_ANDROID_AUTO -> setOf(Item.ANDROID_AUTO)
    Kind.OFF, Kind.SWITCHING, Kind.ROUTING, Kind.ROUTER_STOPPED, Kind.FAILED -> emptySet()
}

/** Rows needing attention come first, the rest keep the order of [Item]. */
fun readinessRows(state: Readiness, screen: Screen): List<Row> = with(state) {
    val shizukuRow = Row(
        Item.SHIZUKU,
        when (shizuku) {
            ShizukuState.NOT_INSTALLED -> Note.SHIZUKU_MISSING
            ShizukuState.NOT_RUNNING -> Note.SHIZUKU_STOPPED
            ShizukuState.NO_PERMISSION -> Note.SHIZUKU_DENIED
            ShizukuState.READY -> Note.SHIZUKU_READY
        },
    )
    val running = shizuku == ShizukuState.READY || shizuku == ShizukuState.NO_PERMISSION
    val debugging = Row(
        Item.WIRELESS_DEBUGGING,
        when {
            wirelessDebugging == true -> Note.DEBUG_ON
            running && wirelessDebugging == false -> Note.DEBUG_NOT_NEEDED
            wirelessDebugging == false -> Note.DEBUG_NEEDED
            else -> Note.DEBUG_UNKNOWN
        },
    )
    val bluetooth = Row(
        Item.BLUETOOTH,
        when (bluetoothOn) {
            true -> Note.BLUETOOTH_ON
            false -> Note.BLUETOOTH_OFF
            null -> Note.BLUETOOTH_UNKNOWN
        },
    )
    val earphone = Row(
        Item.EARPHONE,
        when {
            choiceName == null -> Note.EARPHONE_NONE
            !choiceConnected -> Note.EARPHONE_AWAY
            choiceActive -> Note.EARPHONE_ACTIVE
            else -> Note.EARPHONE_CONNECTED
        },
        name = choiceName.orEmpty(),
    )
    val carRow = if (car == null) {
        Row(Item.CAR, Note.CAR_UNKNOWN)
    } else {
        val note = when {
            !car.holdsAudio -> Note.CAR_IDLE
            // Only a problem when there is an earphone it is keeping the audio from.
            screen.on && choiceConnected -> Note.CAR_HOLDS_AUDIO
            else -> Note.CAR_HOLDS_AUDIO_WHILE_OFF
        }
        Row(Item.CAR, note, name = car.name, guess = !car.confirmed)
    }
    val auto = Row(
        Item.ANDROID_AUTO,
        when {
            androidAuto == null -> Note.AUTO_UNKNOWN
            !androidAuto -> Note.AUTO_OFF
            screen.kind == Kind.ROUTING -> Note.AUTO_ROUTE_FIRST
            screen.kind == Kind.AFTER_ANDROID_AUTO -> Note.AUTO_ROUTE_LATE
            else -> Note.AUTO_CONNECTED
        },
    )
    val permissions = Row(
        Item.PERMISSIONS,
        when {
            // Nearby devices is the one already on the status card, so then only notifications are left to say.
            !notificationsAllowed && (bluetoothAllowed || screen.kind == Kind.NO_BLUETOOTH_PERMISSION) ->
                Note.PERMISSION_NOTIFICATIONS
            !bluetoothAllowed -> Note.PERMISSION_NEARBY
            else -> Note.PERMISSIONS_OK
        },
    )
    val hidden = covered(screen.kind, state)
    listOf(shizukuRow, debugging, bluetooth, earphone, carRow, auto, permissions)
        .filterNot { it.item in hidden }
        .sortedBy { it.note.level != Level.ATTENTION }
}

/**
 * Which connected A2DP device is probably the car, to remember while Android Auto is connected: whatever holds
 * or took the audio instead of the earphone, or else, once an earphone is chosen, the only other device.
 */
fun carGuess(connected: List<Output>, active: List<Output>, takers: Set<String>, choice: Output?): Set<String> {
    val others = connected.map { it.address }.filter { it != choice?.address }
    val holding = others.filter { address -> address in takers || active.any { it.address == address } }
    return holding.ifEmpty { others.takeIf { choice != null && it.size == 1 }.orEmpty() }.toSet()
}
