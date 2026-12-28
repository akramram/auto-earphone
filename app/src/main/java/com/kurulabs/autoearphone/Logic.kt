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

enum class Step { OFF, NEED_SHIZUKU, NEED_DEVICE, ROUTE }

fun nextStep(enabled: Boolean, shizukuReady: Boolean, wanted: String?, connected: List<Output>): Step = when {
    !enabled -> Step.OFF
    !shizukuReady -> Step.NEED_SHIZUKU
    connected.none { it.address == wanted } -> Step.NEED_DEVICE
    else -> Step.ROUTE
}

private const val ANONYMIZED = "XX:XX:XX:XX:"

/**
 * The app process sees Bluetooth addresses as XX:XX:XX:XX:12:34; the shell process and dumpsys see them
 * whole. [seen] is the app's form, [full] the other side's.
 */
fun sameAddress(seen: String, full: String): Boolean =
    seen == full || (seen.startsWith(ANONYMIZED) && seen.takeLast(5).equals(full.takeLast(5), ignoreCase = true))

/**
 * The router's outputs that can be the app's [wanted] one. Exact matches win; an anonymized address also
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
