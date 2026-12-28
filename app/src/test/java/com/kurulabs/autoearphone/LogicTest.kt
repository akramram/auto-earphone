package com.kurulabs.autoearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    private val buds = Output(8, "AA:BB", "Buds")

    @Test
    fun stepFollowsSwitchThenShizukuThenDevice() {
        assertEquals(Step.OFF, nextStep(false, true, "AA:BB", listOf(buds)))
        assertEquals(Step.NEED_SHIZUKU, nextStep(true, false, "AA:BB", listOf(buds)))
        assertEquals(Step.NEED_DEVICE, nextStep(true, true, "AA:BB", emptyList()))
        assertEquals(Step.NEED_DEVICE, nextStep(true, true, "CC:DD", listOf(buds)))
        assertEquals(Step.NEED_DEVICE, nextStep(true, true, null, listOf(buds)))
        assertEquals(Step.ROUTE, nextStep(true, true, "AA:BB", listOf(buds)))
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
