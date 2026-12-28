package com.kurulabs.autoearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {
    private val ready = Readiness(
        shizuku = ShizukuState.READY,
        wirelessDebugging = true,
        bluetoothOn = true,
        bluetoothAllowed = true,
        notificationsAllowed = true,
        choiceName = "Buds",
        choiceConnected = true,
        choiceActive = true,
        car = CarSeen("Car", confirmed = true, holdsAudio = false),
        androidAuto = true,
    )

    private fun rows(state: Readiness, kind: Kind = Kind.ROUTING, on: Boolean = true) =
        readinessRows(state, Screen(kind, on, "Buds"))

    private fun note(state: Readiness, item: Item, kind: Kind = Kind.ROUTING, on: Boolean = true) =
        rows(state, kind, on).single { it.item == item }.note

    @Test
    fun allReadyListsEveryItemInOrder() {
        assertEquals(Item.entries, rows(ready).map { it.item })
        assertTrue(rows(ready).none { it.note.level == Level.ATTENTION })
    }

    @Test
    fun problemsSortFirst() {
        val state = ready.copy(notificationsAllowed = false, bluetoothOn = false)
        assertEquals(
            listOf(Item.BLUETOOTH, Item.PERMISSIONS, Item.SHIZUKU),
            rows(state).take(3).map { it.item },
        )
    }

    @Test
    fun wirelessDebuggingOffIsFineWhileShizukuRuns() {
        val off = ready.copy(wirelessDebugging = false)
        assertEquals(Note.DEBUG_NOT_NEEDED, note(off, Item.WIRELESS_DEBUGGING))
        assertEquals(Level.OFF, Note.DEBUG_NOT_NEEDED.level)
        val stopped = off.copy(shizuku = ShizukuState.NOT_RUNNING)
        assertEquals(Note.DEBUG_NEEDED, note(stopped, Item.WIRELESS_DEBUGGING))
    }

    @Test
    fun aMissingSettingIsUnknown() {
        assertEquals(true, flag("1"))
        assertEquals(false, flag("0"))
        for (raw in listOf(null, "", "null")) assertNull("$raw", flag(raw))
    }

    @Test
    fun developerOptionsAreOffOnlyWhenTheShellSaysSo() {
        // Android 17: the app says off (or nothing) while wireless debugging is on.
        assertEquals(true, developerOptions(app = false, shell = null, wirelessDebugging = true))
        assertEquals(true, developerOptions(app = null, shell = false, wirelessDebugging = true))
        assertEquals(true, developerOptions(app = true, shell = null, wirelessDebugging = false))
        assertEquals(true, developerOptions(app = false, shell = true, wirelessDebugging = false))
        assertEquals(false, developerOptions(app = false, shell = false, wirelessDebugging = false))
        assertEquals(false, developerOptions(app = null, shell = false, wirelessDebugging = null))
        // Unconfirmed is unknown, so Developer options are opened rather than About phone.
        assertNull(developerOptions(app = false, shell = null, wirelessDebugging = false))
        assertNull(developerOptions(app = null, shell = null, wirelessDebugging = null))
    }

    @Test
    fun whatCannotBeReadIsUnknownNotOff() {
        val state = ready.copy(wirelessDebugging = null, bluetoothOn = null, androidAuto = null)
        assertEquals(Note.DEBUG_UNKNOWN, note(state, Item.WIRELESS_DEBUGGING))
        assertEquals(Note.BLUETOOTH_UNKNOWN, note(state, Item.BLUETOOTH))
        assertEquals(Note.AUTO_UNKNOWN, note(state, Item.ANDROID_AUTO))
    }

    @Test
    fun theStatusCardsProblemIsNotRepeated() {
        val covered = mapOf(
            Kind.SHIZUKU_STOPPED to Item.SHIZUKU,
            Kind.LOST to Item.EARPHONE,
            Kind.GAVE_UP to Item.CAR,
            Kind.AFTER_ANDROID_AUTO to Item.ANDROID_AUTO,
            Kind.BLUETOOTH_OFF to Item.BLUETOOTH,
        )
        for ((kind, item) in covered) assertFalse("$kind", rows(ready, kind).any { it.item == item })
    }

    @Test
    fun nearbyPermissionOnTheCardLeavesOnlyNotificationsInTheList() {
        val state = ready.copy(bluetoothAllowed = false)
        assertFalse(rows(state, Kind.NO_BLUETOOTH_PERMISSION).any { it.item == Item.PERMISSIONS })
        assertEquals(
            Note.PERMISSION_NOTIFICATIONS,
            note(state.copy(notificationsAllowed = false), Item.PERMISSIONS, Kind.NO_BLUETOOTH_PERMISSION),
        )
    }

    @Test
    fun carHoldingAudioOnlyMattersWhileOn() {
        val holding = ready.copy(car = CarSeen("Car", confirmed = false, holdsAudio = true))
        assertEquals(Note.CAR_HOLDS_AUDIO, note(holding, Item.CAR, Kind.SWITCHING))
        assertEquals(Note.CAR_HOLDS_AUDIO_WHILE_OFF, note(holding, Item.CAR, Kind.OFF, on = false))
        assertEquals(
            Note.CAR_HOLDS_AUDIO_WHILE_OFF,
            note(holding.copy(choiceConnected = false), Item.CAR, Kind.LOST),
        )
        assertTrue(rows(holding).single { it.item == Item.CAR }.guess)
        assertEquals(Note.CAR_UNKNOWN, note(ready.copy(car = null), Item.CAR))
    }

    @Test
    fun androidAutoRowSaysWhetherWeWereFirst() {
        assertEquals(Note.AUTO_ROUTE_FIRST, note(ready, Item.ANDROID_AUTO))
        assertEquals(Note.AUTO_CONNECTED, note(ready, Item.ANDROID_AUTO, Kind.OFF, on = false))
        assertEquals(Note.AUTO_OFF, note(ready.copy(androidAuto = false), Item.ANDROID_AUTO))
    }

    private val wf = Output(8, "01", "Buds")
    private val car = Output(8, "02", "Car")
    private val speaker = Output(8, "03", "Speaker")

    @Test
    fun carIsGuessedFromWhoHoldsOrTookTheAudio() {
        val all = listOf(wf, car, speaker)
        assertEquals(setOf("02"), carGuess(all, listOf(car), emptySet(), wf))
        assertEquals(setOf("02"), carGuess(all, listOf(wf), setOf("02"), wf))
        // Already taken back and nothing observed: only a lone other device is a safe guess.
        assertEquals(setOf("02"), carGuess(listOf(wf, car), listOf(wf), emptySet(), wf))
        assertEquals(emptySet<String>(), carGuess(all, listOf(wf), emptySet(), wf))
        assertEquals(emptySet<String>(), carGuess(listOf(wf), emptyList(), emptySet(), null))
    }
}
