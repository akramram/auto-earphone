package com.kurulabs.autoearphone

/** What the screen, notification and tile show, derived without Android so it can be unit tested. */

/** What RoutingService is doing. */
sealed interface Phase {
    data object Idle : Phase
    data object Starting : Phase
    data object NeedShizuku : Phase
    data object WaitingBluetooth : Phase
    data object NeedChoice : Phase
    data class NotConnected(val name: String) : Phase
    data class Lost(val name: String) : Phase
    data class Switching(val name: String) : Phase
    data class LeftAlone(val name: String) : Phase
    data class Routing(val name: String) : Phase
    data class AfterOthers(val name: String) : Phase
    data object GaveUp : Phase
    data object RouterStopped : Phase
    data object Failed : Phase
}

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

/** The one action offered for a state. */
enum class Fix { ALLOW_BLUETOOTH, GET_SHIZUKU, OPEN_SHIZUKU, GRANT_SHIZUKU, BLUETOOTH_SETTINGS, RETRY }

enum class Tone { OFF, BUSY, GOOD, PROBLEM }

enum class Kind(val tone: Tone, val fix: Fix? = null) {
    OFF(Tone.OFF),
    NO_BLUETOOTH_PERMISSION(Tone.PROBLEM, Fix.ALLOW_BLUETOOTH),
    SHIZUKU_MISSING(Tone.PROBLEM, Fix.GET_SHIZUKU),
    SHIZUKU_STOPPED(Tone.PROBLEM, Fix.OPEN_SHIZUKU),
    SHIZUKU_DENIED(Tone.PROBLEM, Fix.GRANT_SHIZUKU),
    BLUETOOTH_OFF(Tone.PROBLEM, Fix.BLUETOOTH_SETTINGS),
    NO_CHOICE(Tone.PROBLEM),
    NOT_CONNECTED(Tone.PROBLEM, Fix.BLUETOOTH_SETTINGS),
    LOST(Tone.PROBLEM, Fix.BLUETOOTH_SETTINGS),
    SWITCHING(Tone.BUSY),
    ROUTING(Tone.GOOD),
    LEFT_ALONE(Tone.PROBLEM, Fix.RETRY),
    AFTER_ANDROID_AUTO(Tone.PROBLEM, Fix.BLUETOOTH_SETTINGS),
    GAVE_UP(Tone.PROBLEM, Fix.BLUETOOTH_SETTINGS),
    ROUTER_STOPPED(Tone.PROBLEM, Fix.RETRY),
    FAILED(Tone.PROBLEM, Fix.RETRY),
}

data class Facts(
    val running: Boolean,
    val bluetoothAllowed: Boolean,
    val bluetoothOn: Boolean,
    val shizuku: ShizukuState,
    val choiceName: String?,
    val choiceConnected: Boolean,
    val anyConnected: Boolean,
    val phase: Phase,
)

data class Screen(val kind: Kind, val on: Boolean, val name: String, val fix: Fix? = kind.fix)

fun screenFor(facts: Facts): Screen {
    fun screen(kind: Kind) = Screen(kind, facts.running, facts.choiceName.orEmpty())
    // These hold whether routing is on or off, and win over whatever the service last said.
    when {
        !facts.bluetoothAllowed -> return screen(Kind.NO_BLUETOOTH_PERMISSION)
        facts.shizuku == ShizukuState.NOT_INSTALLED -> return screen(Kind.SHIZUKU_MISSING)
        facts.shizuku == ShizukuState.NOT_RUNNING -> return screen(Kind.SHIZUKU_STOPPED)
        facts.shizuku == ShizukuState.NO_PERMISSION -> return screen(Kind.SHIZUKU_DENIED)
        !facts.bluetoothOn -> return screen(Kind.BLUETOOTH_OFF)
        // With nothing connected the list is empty, so the way forward is Bluetooth settings.
        facts.choiceName == null -> return screen(Kind.NO_CHOICE)
            .copy(fix = Fix.BLUETOOTH_SETTINGS.takeUnless { facts.anyConnected })
    }
    if (!facts.running) return screen(if (facts.choiceConnected) Kind.OFF else Kind.NOT_CONNECTED)
    return screen(
        when (facts.phase) {
            Phase.Idle, Phase.Starting, Phase.NeedShizuku, Phase.WaitingBluetooth, Phase.NeedChoice,
            is Phase.Switching,
            -> Kind.SWITCHING
            is Phase.NotConnected -> Kind.NOT_CONNECTED
            is Phase.Lost -> Kind.LOST
            is Phase.LeftAlone -> Kind.LEFT_ALONE
            is Phase.Routing -> Kind.ROUTING
            is Phase.AfterOthers -> Kind.AFTER_ANDROID_AUTO
            Phase.GaveUp -> Kind.GAVE_UP
            Phase.RouterStopped -> Kind.ROUTER_STOPPED
            Phase.Failed -> Kind.FAILED
        },
    )
}

/** A device in the picker. [likelyCar] ones are confirmed before they can become the earphone. */
data class DeviceItem(
    val output: Output,
    val active: Boolean,
    val chosen: Boolean,
    val likelyCar: Boolean,
    val confirmedCar: Boolean = false,
)

/** Chosen first, likely cars last. [guessed] come from [carGuess], [confirmed] from the owner. */
fun deviceItems(
    entries: List<Output>,
    active: List<Output>,
    choice: Output?,
    guessed: Set<String>,
    confirmed: Set<String> = emptySet(),
): List<DeviceItem> =
    entries.map {
        val chosen = it.address == choice?.address
        val sure = !chosen && it.address in confirmed
        DeviceItem(
            it,
            active = it in active,
            chosen = chosen,
            likelyCar = sure || (!chosen && it.address in guessed),
            confirmedCar = sure,
        )
    }.sortedWith(compareByDescending<DeviceItem> { it.chosen }.thenBy { it.likelyCar })
