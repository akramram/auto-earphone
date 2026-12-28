package com.kurulabs.autoearphone

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private lateinit var audio: AudioManager
    private var a2dp: A2dp? = null
    private var model by mutableStateOf<MainModel?>(null)

    // Shizuku may arrive after onResume, and the shell reading needs it.
    private val binderReceived = Shizuku.OnBinderReceivedListener { readDebugging() }
    private val binderDead = Shizuku.OnBinderDeadListener { readDebugging() }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> readDebugging() }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = render()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = render()
    }
    /** Android Auto, Bluetooth on/off, and which device holds the audio. */
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = render()
    }
    private val settings = object : ContentObserver(Shizu.main) {
        override fun onChange(selfChange: Boolean) = readDebugging()
    }

    /** Read through Shizuku when the app's own reading is missing or cannot be trusted. */
    private var debuggingByShell: Boolean? = null
    private var developerByShell: Boolean? = null

    /** null when unconfirmed; see [developerOptions]. */
    private var developer: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        audio = getSystemService(AudioManager::class.java)
        logRawSettings()
        val actions = MainActions(
            toggle = ::setRouting,
            fix = ::fix,
            pick = ::pick,
            markCar = { output, isCar ->
                markCar(output.address, isCar)
                render()
            },
            open = ::open,
            diagnostics = { startActivity(Intent(this, DiagnosticsActivity::class.java)) },
        )
        setContent { AppTheme { model?.let { MainScreen(it, actions) } } }
        if (savedInstanceState == null) {
            val wanted = buildList {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        }
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        audio.registerAudioDeviceCallback(devices, Shizu.main)
        val filter = IntentFilter().apply {
            addAction(ACTION_CAR_CONNECTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction("android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED")
        }
        registerReceiver(changes, filter, if (Build.VERSION.SDK_INT >= 33) RECEIVER_EXPORTED else 0)
        for (name in listOf(ADB_WIFI, DEVELOPER)) {
            contentResolver.registerContentObserver(Settings.Global.getUriFor(name), false, settings)
        }
        RoutingService.listener = ::render
        a2dp = A2dp(this, ::render)
    }

    /** Also covers coming back from Shizuku or Bluetooth settings. */
    override fun onResume() {
        super.onResume()
        readDebugging()
    }

    override fun onStop() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        audio.unregisterAudioDeviceCallback(devices)
        unregisterReceiver(changes)
        contentResolver.unregisterContentObserver(settings)
        RoutingService.listener = null
        a2dp?.close()
        a2dp = null
        super.onStop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render() // Bluetooth addresses are only visible once BLUETOOTH_CONNECT is granted
        // Denied for good: the system shows no dialog any more, so send the user to the app's settings.
        if (requestCode == REQUEST_FIX &&
            permissions.indices.any {
                grantResults[it] != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(permissions[it])
            }
        ) {
            open(appDetails(packageName))
        }
    }

    private fun render() {
        val connected = a2dp?.connected().orEmpty()
        val entries = entries(audio, connected)
        // Never preselected: a Bluetooth device can just as well be the car.
        val choice = RoutingService.selected(this)
        noteCar(audio, connected, emptySet())
        val active = activeOf(audio, entries)
        val devices = deviceItems(entries, active, choice, guessedCars(), confirmedCars())
        val screen = currentScreen(this, connected)
        val car = devices.filter { it.likelyCar }.maxByOrNull { it.confirmedCar }
        val wireless = globalFlag(ADB_WIFI) ?: debuggingByShell
        developer = developerOptions(globalFlag(DEVELOPER), developerByShell, wireless)
        val readiness = Readiness(
            shizuku = shizukuState(),
            wirelessDebugging = wireless,
            bluetoothOn = bluetoothOn(),
            bluetoothAllowed = bluetoothAllowed(),
            notificationsAllowed = notificationsAllowed(),
            choiceName = choice?.name,
            choiceConnected = entries.any { it.address == choice?.address },
            choiceActive = active.any { it.address == choice?.address },
            car = car?.let { CarSeen(it.output.name, it.confirmedCar, it.active) },
            androidAuto = androidAutoConnected(),
        )
        model = MainModel(screen, readinessRows(readiness, screen), devices, choice)
    }

    private fun readDebugging() {
        debuggingByShell = null
        developerByShell = null
        val wireless = globalFlag(ADB_WIFI)
        val unsure = wireless == null || (wireless != true && globalFlag(DEVELOPER) != true)
        if (unsure && Shizu.ready()) {
            Shizu.withRouter(this) { router ->
                Shizu.io.execute {
                    val values = runCatching { router.globalSetting(ADB_WIFI) to router.globalSetting(DEVELOPER) }
                    Shizu.main.post {
                        // A failed call (the router was released meanwhile) must not erase an earlier answer.
                        values.onSuccess { (debugging, options) ->
                            debuggingByShell = flag(debugging)
                            developerByShell = flag(options)
                        }
                        if (!RoutingService.running) Shizu.release()
                        render()
                    }
                }
            }
        }
        render()
    }

    /** Once per process: what the app itself reads, so a phone's log shows null, "0" or a refusal. */
    private fun logRawSettings() {
        if (rawLogged) return
        rawLogged = true
        for (name in listOf(DEVELOPER, ADB_WIFI)) {
            val raw = runCatching { Settings.Global.getString(contentResolver, name)?.let { "\"$it\"" } ?: "null" }
            EventLog.add(this, "app reads $name = ${raw.getOrElse { it.toString() }}")
        }
    }

    private fun pick(output: Output) {
        markCar(output.address, false) // they say it is their earphone
        RoutingService.select(this, output)
        if (RoutingService.running) setRouting(true) // re-apply to the new choice
        render()
    }

    private fun setRouting(on: Boolean) {
        val intent = Intent(this, RoutingService::class.java)
        if (!on) {
            stopService(intent)
        } else if (!bluetoothAllowed()) {
            // Required to see the earphone address and to run a connectedDevice foreground service.
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_FIX)
        } else {
            startForegroundService(intent)
        }
    }

    private fun fix(fix: Fix) {
        when (fix) {
            Fix.ALLOW_BLUETOOTH -> requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_FIX)
            Fix.GET_SHIZUKU -> open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            Fix.OPEN_SHIZUKU -> openShizuku()
            // After "deny and don't ask again" only Shizuku itself can grant it.
            Fix.GRANT_SHIZUKU -> if (Shizuku.shouldShowRequestPermissionRationale()) openShizuku() else Shizuku.requestPermission(1)
            Fix.BLUETOOTH_SETTINGS -> open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            Fix.RETRY -> setRouting(true)
        }
    }

    /** A readiness row: the closest setting to it. Nothing is ever changed from here. */
    private fun open(row: Row) {
        when (row.item) {
            Item.SHIZUKU -> when (shizukuState()) {
                ShizukuState.NOT_INSTALLED -> fix(Fix.GET_SHIZUKU)
                ShizukuState.NO_PERMISSION -> fix(Fix.GRANT_SHIZUKU)
                ShizukuState.NOT_RUNNING, ShizukuState.READY -> openShizuku()
            }
            Item.WIRELESS_DEBUGGING -> openWirelessDebugging()
            Item.BLUETOOTH, Item.EARPHONE, Item.CAR -> fix(Fix.BLUETOOTH_SETTINGS)
            Item.ANDROID_AUTO -> openAndroidAuto()
            Item.PERMISSIONS -> openPermissions(row.note)
        }
    }

    private fun openWirelessDebugging() {
        if (developer == false) {
            // Developer options appear after tapping the build number on this screen seven times.
            open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        } else {
            val highlight = Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") }
            open(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                    .putExtra(":settings:show_fragment_args", highlight),
                Intent(Settings.ACTION_SETTINGS),
            )
        }
    }

    /** Android Auto has no documented settings action, so try what it may answer to, then its app page. */
    private fun openAndroidAuto() = open(
        Intent("com.google.android.projection.gearhead.SETTINGS").setPackage(ANDROID_AUTO),
        Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(ANDROID_AUTO),
        appDetails(ANDROID_AUTO),
        Intent(Settings.ACTION_SETTINGS),
    )

    private fun openPermissions(note: Note) {
        val missing = when {
            note == Note.PERMISSION_NEARBY -> Manifest.permission.BLUETOOTH_CONNECT
            note == Note.PERMISSION_NOTIFICATIONS && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                Manifest.permission.POST_NOTIFICATIONS
            else -> null
        }
        when {
            missing != null -> requestPermissions(arrayOf(missing), REQUEST_FIX)
            note == Note.PERMISSION_NOTIFICATIONS -> open(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                appDetails(packageName),
            )
            else -> open(appDetails(packageName))
        }
    }

    private fun appDetails(name: String) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$name"))

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) open(launch) else fix(Fix.GET_SHIZUKU)
    }

    /** The first intent that opens wins. */
    private fun open(vararg intents: Intent) {
        for (intent in intents) {
            val result = runCatching { startActivity(intent) }
            EventLog.add(this, "open ${intent.action}: ${result.exceptionOrNull() ?: "ok"}")
            if (result.isSuccess) return
        }
    }

    private companion object {
        var rawLogged = false
        const val REQUEST_FIX = 2
        const val ADB_WIFI = "adb_wifi_enabled"
        const val DEVELOPER = Settings.Global.DEVELOPMENT_SETTINGS_ENABLED
        const val ANDROID_AUTO = "com.google.android.projection.gearhead"
    }
}
