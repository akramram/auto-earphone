package com.kurulabs.autoearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    // What the app holds: the whole address from BluetoothDevice, an anonymized one from AudioDeviceInfo.
    private val choice = Output(8, "AA:BB:CC:DD:12:34", "Earbuds")
    private val activeEarphone = Output(8, "XX:XX:XX:XX:12:34", "Earbuds")
    private val activeCar = Output(8, "XX:XX:XX:XX:56:78", "Car")

    private fun step(outputs: List<Output>, connected: List<Output> = listOf(choice), picked: Output? = choice) =
        nextStep(true, true, picked, outputs, connected)

    @Test
    fun switchAndShizukuComeFirst() {
        assertEquals(Step.OFF, nextStep(false, true, choice, listOf(activeEarphone), listOf(choice)))
        assertEquals(Step.NEED_SHIZUKU, nextStep(true, false, choice, listOf(activeEarphone), listOf(choice)))
    }

    @Test
    fun routesOnlyTheChosenDevice() {
        assertEquals(Step.ROUTE, step(listOf(activeEarphone)))
        assertEquals(Step.NEED_DEVICE, step(listOf(activeCar), picked = null))
        assertEquals(Step.NEED_DEVICE, step(listOf(activeCar), connected = emptyList()))
    }

    @Test
    fun connectedButInactiveEarphoneNeedsActivation() {
        assertEquals(Step.ACTIVATE, step(listOf(activeCar)))
        assertEquals(Step.ACTIVATE, step(emptyList()))
    }

    @Test
    fun takesFromAnotherDeviceButNotFromThePhoneSpeaker() {
        assertTrue(shouldTake(userAsked = false, listOf(activeCar)))
        assertFalse(shouldTake(userAsked = false, emptyList()))
        assertTrue(shouldTake(userAsked = true, emptyList()))
    }

    @Test
    fun budgetAllowsFivePerMinute() {
        val budget = Budget()
        repeat(5) { assertTrue(budget.tryAcquire(it * 1000L)) }
        assertFalse(budget.tryAcquire(59_999))
        assertTrue(budget.tryAcquire(60_000))
        assertFalse(budget.tryAcquire(60_001))
        budget.reset()
        assertTrue(budget.tryAcquire(60_002))
    }

    private fun client(usage: String, mix: String) = """
        1. Port ID: 15; Session ID: 73; uid 10001; State: Active
             Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: $usage Source: AUDIO_SOURCE_DEFAULT }
             DAP Primary Mix: $mix
    """

    @Test
    fun saysWhereMediaTracksAreBound() {
        val dump = mix(1, "MIX_ROUTE_FLAG_RENDER", choice.address) +
            client("AUDIO_USAGE_MEDIA", "0xb400") + client("AUDIO_USAGE_MEDIA", "0x0") +
            client("AUDIO_USAGE_ASSISTANCE_SONIFICATION", "0xb400")
        assertEquals("media tracks: 1 on our mix, 1 elsewhere", mediaBinding(dump, choice.address))
        assertEquals("media tracks: 0 on our mix, 0 elsewhere", mediaBinding("nothing", choice.address))
    }

    @Test
    fun callsAreNotRouted() {
        for (callUsage in listOf(2, 3, 6)) assertFalse(callUsage in ROUTED_USAGES)
    }

    private val seen = Output(8, "XX:XX:XX:XX:12:34", "Earbuds")
    private val earphone = Output(8, "AA:BB:CC:DD:12:34", "Earbuds")
    private val car = Output(8, "11:22:33:44:55:66", "Car")

    @Test
    fun anonymizedAddressMatchesTailTypeAndName() {
        assertEquals(listOf(earphone), matchOutputs(seen, listOf(car, earphone)))
    }

    @Test
    fun exactAddressWinsOverName() {
        assertEquals(listOf(earphone), matchOutputs(earphone.copy(name = "renamed"), listOf(car, earphone)))
    }

    @Test
    fun twoCandidatesAreBothReturned() {
        val twin = earphone.copy(address = "00:00:00:00:12:34")
        assertEquals(listOf(earphone, twin), matchOutputs(seen, listOf(earphone, twin)))
    }

    @Test
    fun noCandidate() {
        val others = listOf(car, earphone.copy(type = 26), earphone.copy(name = "Car"))
        assertEquals(emptyList<Output>(), matchOutputs(seen, others))
        assertEquals(emptyList<Output>(), matchOutputs(car.copy(address = "99:99:99:99:99:99"), listOf(car)))
    }

    @Test
    fun anonymizedAddressFindsOurMixInTheDump() {
        val dump = mix(1, "MIX_ROUTE_FLAG_LOOP_BACK", "addr=1") + mix(2, "MIX_ROUTE_FLAG_RENDER", earphone.address)
        assertEquals(1, mixesAheadOfOurs(parseMixes(dump), seen.address))
    }

    // Layout written by AudioPolicyMix::dump, android-17.0.0_r2.
    private fun mix(number: Int, flags: String, address: String) = """
          Audio Policy Mix $number (0xb400):
          - mix type: MIX_TYPE_PLAYERS
          - Route Flags: $flags
          - device type: AUDIO_DEVICE_OUT_BLUETOOTH_A2DP
          - device address: $address
          - virtual device id: 0
    """

    @Test
    fun countsMixesMatchedBeforeOurs() {
        val dump = mix(1, "MIX_ROUTE_FLAG_LOOP_BACK", "addr=1") + mix(2, "MIX_ROUTE_FLAG_RENDER", "AA:BB")
        assertEquals(1, mixesAheadOfOurs(parseMixes(dump), "AA:BB"))
        assertEquals(0, mixesAheadOfOurs(parseMixes(mix(1, "MIX_ROUTE_FLAG_RENDER", "AA:BB")), "AA:BB"))
    }

    @Test
    fun missingMixIsNull() {
        assertNull(mixesAheadOfOurs(parseMixes("no mixes here"), "AA:BB"))
        assertNull(mixesAheadOfOurs(parseMixes(mix(1, "MIX_ROUTE_FLAG_LOOP_BACK", "AA:BB")), "AA:BB"))
    }

    @Test
    fun emptyAddressDoesNotSwallowTheNextLine() {
        assertEquals("", parseMixes(mix(1, "MIX_ROUTE_FLAG_RENDER", "")).single().address)
    }
}
