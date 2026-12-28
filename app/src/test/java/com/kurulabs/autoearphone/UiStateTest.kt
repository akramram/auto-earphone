package com.kurulabs.autoearphone

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStateTest {
    private val ready = Facts(
        running = true,
        bluetoothAllowed = true,
        bluetoothOn = true,
        shizuku = ShizukuState.READY,
        choiceName = "Buds",
        choiceConnected = true,
        anyConnected = true,
        phase = Phase.Routing("Buds"),
    )

    private fun kind(facts: Facts) = screenFor(facts).kind

    @Test
    fun eachPhaseHasItsState() {
        val expected = mapOf(
            Phase.Starting to Kind.SWITCHING,
            Phase.WaitingBluetooth to Kind.SWITCHING,
            Phase.Switching("Buds") to Kind.SWITCHING,
            Phase.Routing("Buds") to Kind.ROUTING,
            Phase.NotConnected("Buds") to Kind.NOT_CONNECTED,
            Phase.Lost("Buds") to Kind.LOST,
            Phase.LeftAlone("Buds") to Kind.LEFT_ALONE,
            Phase.AfterOthers("Buds") to Kind.AFTER_ANDROID_AUTO,
            Phase.GaveUp to Kind.GAVE_UP,
            Phase.RouterStopped to Kind.ROUTER_STOPPED,
            Phase.Failed to Kind.FAILED,
        )
        for ((phase, kind) in expected) assertEquals("$phase", kind, kind(ready.copy(phase = phase)))
    }

    @Test
    fun setupProblemsShowOnAndOffAndBeatAStaleStatus() {
        for (running in listOf(true, false)) {
            val facts = ready.copy(running = running)
            assertEquals(Kind.NO_BLUETOOTH_PERMISSION, kind(facts.copy(bluetoothAllowed = false)))
            assertEquals(Kind.SHIZUKU_MISSING, kind(facts.copy(shizuku = ShizukuState.NOT_INSTALLED)))
            assertEquals(Kind.SHIZUKU_STOPPED, kind(facts.copy(shizuku = ShizukuState.NOT_RUNNING)))
            assertEquals(Kind.SHIZUKU_DENIED, kind(facts.copy(shizuku = ShizukuState.NO_PERMISSION)))
            assertEquals(Kind.BLUETOOTH_OFF, kind(facts.copy(bluetoothOn = false)))
            assertEquals(Kind.NO_CHOICE, kind(facts.copy(choiceName = null)))
        }
    }

    @Test
    fun offIsOffUnlessTheEarphoneIsAway() {
        val off = ready.copy(running = false, phase = Phase.Idle)
        assertEquals(Kind.OFF, kind(off))
        assertEquals(Kind.NOT_CONNECTED, kind(off.copy(choiceConnected = false)))
    }

    @Test
    fun noChoiceOffersBluetoothOnlyWhenThereIsNothingToPick() {
        assertNull(screenFor(ready.copy(choiceName = null)).fix)
        assertEquals(Fix.BLUETOOTH_SETTINGS, screenFor(ready.copy(choiceName = null, anyConnected = false)).fix)
    }

    @Test
    fun everyProblemHasAnActionExceptPickingFromTheList() {
        for (kind in Kind.entries.filter { it.tone == Tone.PROBLEM && it != Kind.NO_CHOICE }) {
            assertTrue("$kind", kind.fix != null)
        }
    }

    private val wf = Output(8, "AA:AA:AA:AA:00:01", "Buds")
    private val car = Output(8, "AA:AA:AA:AA:00:02", "Car")
    private val speaker = Output(8, "AA:AA:AA:AA:00:03", "Speaker")

    @Test
    fun chosenComesFirstAndCarsLast() {
        val items = deviceItems(listOf(car, speaker, wf), active = listOf(car), choice = wf, guessed = setOf(car.address))
        assertEquals(listOf("Buds", "Speaker", "Car"), items.map { it.output.name })
        assertEquals(listOf(false, false, true), items.map { it.likelyCar })
    }

    @Test
    fun theChosenDeviceIsNeverCalledACar() {
        val items = deviceItems(listOf(wf), emptyList(), choice = wf, guessed = setOf(wf.address))
        assertEquals(false, items.single().likelyCar)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }

    @Test
    fun textContrastIsAa() {
        for (dark in listOf(false, true)) {
            for (tone in Tone.entries) {
                val c = toneColors(tone, dark)
                assertTrue("$tone dark=$dark container", contrast(c.container, c.onContainer) >= 4.5f)
                assertTrue("$tone dark=$dark fill", contrast(c.fill, c.onFill) >= 4.5f)
            }
            val s = if (dark) DarkColors else LightColors
            for (background in listOf(s.background, s.surfaceContainer)) {
                for (text in listOf(s.onSurface, s.onSurfaceVariant, s.primary)) {
                    assertTrue("$text on $background", contrast(text, background) >= 4.5f)
                }
            }
        }
    }
}
