package com.kurulabs.autoearphone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/**
 * `adb -s emulator-5554 shell am start -n com.kurulabs.autoearphone/.PreviewActivity --es state ROUTING`
 * with a [Kind] name, CONFIRM_CAR, or a readiness case: ALL_READY, PROBLEMS, DEBUG_OFF, CAR_CONNECTED.
 * Every device and reading here is fake and no button does anything.
 */
class PreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val state = intent.getStringExtra("state") ?: Kind.ROUTING.name
        val confirm = state == "CONFIRM_CAR"
        val kind = when (state) {
            "CONFIRM_CAR", "PROBLEMS" -> if (confirm) Kind.OFF else Kind.SHIZUKU_STOPPED
            "ALL_READY", "CAR_CONNECTED" -> Kind.ROUTING
            "DEBUG_OFF" -> Kind.OFF
            else -> Kind.valueOf(state)
        }

        val earphone = Output(TYPE_A2DP, "AA:BB:CC:DD:12:34", "Earbuds Aku")
        val car = Output(TYPE_A2DP, "AA:BB:CC:DD:56:78", "Mobil Saya")
        val choice = earphone.takeUnless { kind == Kind.NO_CHOICE }
        val away = kind == Kind.NOT_CONNECTED || kind == Kind.LOST
        val entries = if (away) listOf(car) else listOf(car, earphone)
        val active = when (kind) {
            Kind.ROUTING, Kind.AFTER_ANDROID_AUTO -> listOf(earphone)
            Kind.LEFT_ALONE -> emptyList()
            else -> listOf(car)
        }
        val off = kind in listOf(
            Kind.OFF, Kind.NO_BLUETOOTH_PERMISSION, Kind.SHIZUKU_MISSING, Kind.SHIZUKU_STOPPED,
            Kind.SHIZUKU_DENIED, Kind.BLUETOOTH_OFF, Kind.NO_CHOICE, Kind.NOT_CONNECTED,
        )
        val screen = Screen(kind, on = !off, name = choice?.name.orEmpty())
        val problems = state == "PROBLEMS"
        val shizuku = when (kind) {
            Kind.SHIZUKU_MISSING -> ShizukuState.NOT_INSTALLED
            Kind.SHIZUKU_STOPPED -> ShizukuState.NOT_RUNNING
            Kind.SHIZUKU_DENIED -> ShizukuState.NO_PERMISSION
            else -> ShizukuState.READY
        }
        val readiness = Readiness(
            shizuku = shizuku,
            developerOptions = true,
            wirelessDebugging = state != "DEBUG_OFF" && !problems,
            bluetoothOn = kind != Kind.BLUETOOTH_OFF,
            bluetoothAllowed = kind != Kind.NO_BLUETOOTH_PERMISSION,
            notificationsAllowed = !problems,
            choiceName = choice?.name,
            choiceConnected = !away && !problems,
            choiceActive = earphone in active && !problems,
            car = CarSeen(car.name, confirmed = state == "CAR_CONNECTED", holdsAudio = car in active),
            androidAuto = state == "CAR_CONNECTED" || kind == Kind.AFTER_ANDROID_AUTO,
        )
        val model = MainModel(
            screen,
            readinessRows(readiness, screen),
            deviceItems(if (problems) listOf(car) else entries, active, choice, guessed = setOf(car.address)),
            choice,
        )
        val actions = MainActions({}, {}, {}, { _, _ -> }, {}, {})
        setContent { AppTheme { MainScreen(model, actions, askAbout = car.takeIf { confirm }) } }
    }
}
