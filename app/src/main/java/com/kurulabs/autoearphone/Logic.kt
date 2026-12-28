package com.kurulabs.autoearphone

/** Pure routing and dump-parsing logic, unit tested without Android. */

/** Everything except calls (VOICE_COMMUNICATION, its signalling, ringtone). AudioAttributes.USAGE_* values. */
val ROUTED_USAGES = listOf(
    0, // UNKNOWN
    1, // MEDIA
    4, // ALARM
    5, // NOTIFICATION
    10, // NOTIFICATION_EVENT
    11, // ASSISTANCE_ACCESSIBILITY
    12, // ASSISTANCE_NAVIGATION_GUIDANCE
    13, // ASSISTANCE_SONIFICATION
    14, // GAME
    16, // ASSISTANT
)

data class Output(val type: Int, val address: String, val name: String)

/** ACTIVATE: the earphone is connected on A2DP, but another output holds the audio or none does. */
enum class Step { OFF, NEED_SHIZUKU, NEED_DEVICE, ACTIVATE, ROUTE }

/** [choice] is the device the user picked; nothing else is ever a target. */
fun nextStep(
    enabled: Boolean,
    shizukuReady: Boolean,
    choice: Output?,
    outputs: List<Output>,
    a2dpConnected: List<Output>,
): Step = when {
    !enabled -> Step.OFF
    !shizukuReady -> Step.NEED_SHIZUKU
    choice == null -> Step.NEED_DEVICE
    matchOutputs(choice, outputs).isNotEmpty() -> Step.ROUTE
    a2dpConnected.any { it.address == choice.address } -> Step.ACTIVATE
    else -> Step.NEED_DEVICE
}

/**
 * Whether to make a connected, inactive earphone active. Yes when the user just asked, or when another
 * A2DP device (the car) holds the audio. When none does, the user probably chose the phone speaker.
 */
fun shouldTake(userAsked: Boolean, outputs: List<Output>): Boolean = userAsked || outputs.any { it.type == TYPE_A2DP }

/** At most [max] activations in any [windowMs], so two parties cannot keep switching forever. */
class Budget(private val max: Int = 5, private val windowMs: Long = 60_000) {
    private val used = ArrayDeque<Long>()

    fun tryAcquire(now: Long): Boolean {
        while (used.isNotEmpty() && now - used.first() >= windowMs) used.removeFirst()
        if (used.size >= max) return false
        used.addLast(now)
        return true
    }

    fun reset() = used.clear()
}

/** AudioDeviceInfo.TYPE_BLUETOOTH_A2DP */
const val TYPE_A2DP = 8

private const val ANONYMIZED = "XX:XX:XX:XX:"

/**
 * The app's AudioDeviceInfo shows XX:XX:XX:XX:12:34; BluetoothDevice, the shell process and dumpsys show the
 * whole address. Either side may be the anonymized one.
 */
fun sameAddress(a: String, b: String): Boolean = a.equals(b, ignoreCase = true) ||
    ((a.startsWith(ANONYMIZED) || b.startsWith(ANONYMIZED)) && a.takeLast(5).equals(b.takeLast(5), ignoreCase = true))

/**
 * The [outputs] that can be the [wanted] device. Exact matches win; an anonymized address also
 * needs the same type and name. The caller must refuse anything but exactly one: the car is an output too.
 */
fun matchOutputs(wanted: Output, outputs: List<Output>): List<Output> {
    val sameType = outputs.filter { it.type == wanted.type }.distinct()
    return sameType.filter { it.address == wanted.address }.ifEmpty {
        sameType.filter { it.name == wanted.name && sameAddress(wanted.address, it.address) }
    }
}

/** For logs: type, name and only the last two octets of the address. */
fun Output.redacted() = "type=$type name=$name address=…${address.takeLast(5)}"

data class Mix(val routeFlags: String, val address: String)

/** Reads the mix list, in match order, from `dumpsys media.audio_policy`. */
fun parseMixes(dump: String): List<Mix> =
    dump.split(Regex("Audio Policy Mix \\d+ \\(")).drop(1).map { block ->
        fun field(name: String) =
            Regex("- $name:[ \\t]*(.*)").find(block)?.groupValues?.get(1)?.trim().orEmpty()
        Mix(field("Route Flags"), field("device address"))
    }

/** How many mixes are matched before our render mix, or null when ours is not registered. */
fun mixesAheadOfOurs(mixes: List<Mix>, address: String): Int? =
    mixes.indexOfFirst { sameAddress(address, it.address) && it.routeFlags == "MIX_ROUTE_FLAG_RENDER" }
        .takeIf { it >= 0 }

/**
 * Whether media tracks in `dumpsys media.audio_policy` are bound to our render mix (by its pointer), for
 * the event log: the only proof from the car of where music goes.
 */
fun mediaBinding(dump: String, address: String): String {
    val ours = Regex("Audio Policy Mix \\d+ \\((0x[0-9a-f]+)\\):").findAll(dump)
        .zip(parseMixes(dump).asSequence())
        .firstOrNull { (_, mix) -> mix.routeFlags == "MIX_ROUTE_FLAG_RENDER" && sameAddress(address, mix.address) }
        ?.first?.groupValues?.get(1)
    val bound = dump.split("Port ID: ").drop(1)
        .filter { "Usage: AUDIO_USAGE_MEDIA " in it }
        .mapNotNull { Regex("DAP Primary Mix: (\\S+)").find(it)?.groupValues?.get(1) }
    val onOurs = bound.count { it == ours }
    return "media tracks: $onOurs on our mix, ${bound.size - onOurs} elsewhere"
}
