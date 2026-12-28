package com.kurulabs.autoearphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.KeyEvent
import rikka.shizuku.Shizuku

/**
 * Keeps the routing alive: takes the A2DP audio for the chosen earphone when another device (the car) holds
 * it, and re-applies the policy as the earphone and Shizuku come and go. Main thread only.
 */
class RoutingService : Service() {

    private lateinit var audio: AudioManager
    private lateinit var a2dp: A2dp

    /** The choice the policy is registered for, or being registered for. */
    private var routed: Output? = null

    /** Music is playing into the earphone, so losing it must pause. */
    private var onEarphone = false

    /** Set a while after the earphone stops being the output: later disconnects then pause nothing. */
    private val forgetEarphone = Runnable { onEarphone = false }

    /** The switch was just turned on or the device picked, so activating needs no other holder. */
    private var userAsked = false
    private var gaveUp = false
    private var activating = false
    private val budget = Budget()

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = onDevices("added", added)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = onDevices("removed", removed)
    }
    private val bluetooth = object : BroadcastReceiver() {
        @Suppress("DEPRECATION") // the typed getter needs API 33
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val who = device?.address?.let { "…${it.takeLast(5)}" } ?: "none"
            when (intent.action) {
                ACTION_A2DP_ACTIVE -> log("A2DP active device: $who")
                ACTION_HFP_ACTIVE -> log("HFP (call) active device: $who")
                else -> log("A2DP connection state of $who: ${intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)}")
            }
            if (intent.action == ACTION_A2DP_ACTIVE) {
                val choice = selected(context)
                if (device != null && choice != null && device.address != choice.address) takers += device.address
                noteCar()
            }
            apply()
        }
    }
    private val car = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = noteCar()
    }

    /** A2DP devices that took the audio from the chosen earphone while we ran; see [noteCar]. */
    private val takers = mutableSetOf<String>()

    private val binderReceived = Shizuku.OnBinderReceivedListener { log("Shizuku connected"); apply() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        log("Shizuku died")
        routed = null
        activating = false
        Shizu.release()
        apply()
    }
    private val periodic = object : Runnable {
        override fun run() {
            if (routed != null) takeSnapshot("periodic")
            Shizu.main.postDelayed(this, SNAPSHOT_MS)
        }
    }
    private val remoteSubmixSnapshot = Runnable { takeSnapshot("remote-submix") }
    private val activation = Runnable { activate() }
    private val recheck = Runnable { apply() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        audio = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
        )
        Shizu.onChange = {
            log("router process disconnected")
            routed = null
            activating = false
            publish(Phase.RouterStopped)
        }
        Shizuku.addBinderReceivedListener(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        audio.registerAudioDeviceCallback(devices, Shizu.main)
        val filter = IntentFilter().apply {
            addAction(ACTION_A2DP_ACTIVE)
            addAction(ACTION_HFP_ACTIVE)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(bluetooth, filter, RECEIVER_EXPORTED) // protected broadcasts from the Bluetooth app
        } else {
            registerReceiver(bluetooth, filter)
        }
        a2dp = A2dp(this) { apply() }
        registerReceiver(car, IntentFilter(ACTION_CAR_CONNECTION), if (Build.VERSION.SDK_INT >= 33) RECEIVER_EXPORTED else 0)
        Shizu.main.postDelayed(periodic, SNAPSHOT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            log("stop requested")
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        publish(Phase.Starting)
        noteCar()
        log("routing switched on, earphone: ${selected(this)?.redacted() ?: "none chosen"}")
        unroute() // the user may have picked another device
        onEarphone = false
        userAsked = true
        gaveUp = false
        budget.reset()
        apply()
        return START_NOT_STICKY // after a system kill the user must see it is off and switch it on
    }

    override fun onDestroy() {
        running = false
        Shizu.onChange = null
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        audio.unregisterAudioDeviceCallback(devices)
        unregisterReceiver(bluetooth)
        unregisterReceiver(car)
        a2dp.close()
        for (task in listOf(periodic, remoteSubmixSnapshot, activation, recheck, forgetEarphone)) Shizu.main.removeCallbacks(task)
        unroute()
        Shizu.io.execute { Shizu.main.post { if (!running) Shizu.release() } }
        log("routing switched off")
        publish(Phase.Idle)
    }

    private fun onDevices(what: String, changed: Array<out AudioDeviceInfo>) {
        val sinks = changed.filter { it.isSink }
        if (sinks.isEmpty()) return
        log("devices $what: " + sinks.joinToString { "type=${it.type} ${it.productName}" })
        // Remote submix outputs come and go with Android Auto's mixes; look once it has settled.
        if (sinks.any { it.type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX }) {
            Shizu.main.removeCallbacks(remoteSubmixSnapshot)
            Shizu.main.postDelayed(remoteSubmixSnapshot, SETTLE_MS)
        }
        apply()
    }

    private fun apply() {
        val choice = selected(this)
        val outputs = audio.earphones()
        when (nextStep(running, Shizu.ready(), choice, outputs, a2dp.connected())) {
            Step.OFF -> Unit
            Step.NEED_SHIZUKU -> {
                routed = null
                publish(Phase.NeedShizuku)
            }
            Step.NEED_DEVICE -> {
                if (choice != null && !a2dp.ready) {
                    publish(Phase.WaitingBluetooth)
                    return
                }
                val lost = onEarphone
                if (lost) {
                    // Android would move the music to the phone speaker; pause it instead.
                    onEarphone = false
                    pauseMedia()
                    log("earphone disconnected, paused media")
                }
                if (routed != null) {
                    unroute()
                    takeSnapshot("lost")
                }
                publish(
                    when {
                        choice == null -> Phase.NeedChoice
                        // Later device events must not replace "lost" with the milder "not connected".
                        lost || status == Phase.Lost(choice.name) -> Phase.Lost(choice.name)
                        else -> Phase.NotConnected(choice.name)
                    },
                )
            }
            Step.ACTIVATE -> {
                // A device switch, not a disconnect: no pause.
                if (routed != null) {
                    log("earphone no longer the active output, policy removed")
                    unroute()
                    // Not at once: a disconnect can look like a switch for a moment, and must still pause.
                    Shizu.main.postDelayed(forgetEarphone, SETTLE_MS)
                }
                if (gaveUp) return publish(Phase.GaveUp)
                if (shouldTake(userAsked, outputs)) {
                    publish(Phase.Switching(choice!!.name))
                    Shizu.main.removeCallbacks(activation)
                    Shizu.main.postDelayed(activation, DEBOUNCE_MS)
                } else {
                    publish(Phase.LeftAlone(choice!!.name))
                }
            }
            Step.ROUTE -> {
                userAsked = false
                Shizu.main.removeCallbacks(forgetEarphone)
                if (routed == choice) return
                routed = choice
                publish(Phase.Switching(choice!!.name))
                Shizu.withRouter(this) { router -> register(router, choice) }
            }
        }
    }

    private fun activate() {
        val choice = selected(this) ?: return
        val outputs = audio.earphones()
        if (activating || gaveUp || nextStep(running, Shizu.ready(), choice, outputs, a2dp.connected()) != Step.ACTIVATE ||
            !shouldTake(userAsked, outputs)
        ) {
            return
        }
        if (!budget.tryAcquire(SystemClock.elapsedRealtime())) {
            gaveUp = true
            log("gave up: 5 activations in 60 s")
            publish(Phase.GaveUp)
            return
        }
        activating = true
        log("activation requested for ${choice.redacted()}")
        Shizu.withRouter(this) { router ->
            Shizu.io.execute {
                val before = runCatching { router.bluetoothState() }.getOrElse { it.toString() }
                val error = runCatching { router.activate(choice.address) }.getOrElse { it.toString() }
                Shizu.main.post {
                    activating = false
                    log("before activation: $before")
                    log(if (error.isEmpty()) "activation accepted" else "activation failed: $error")
                    // The output normally appears well before this; if not, apply() tries again.
                    Shizu.main.removeCallbacks(recheck)
                    if (running) Shizu.main.postDelayed(recheck, RECHECK_MS)
                }
            }
        }
    }

    private fun register(router: IRouter, target: Output) {
        Shizu.io.execute {
            // Skip if the earphone vanished or the switch went off while we were queued.
            if (routed != target) return@execute
            val error = runCatching { router.start(target.type, target.address, target.name, Shizu.owner) }
                .getOrElse { it.toString() }
            val state = runCatching { router.bluetoothState() }.getOrElse { it.toString() }
            Shizu.main.post {
                if (routed != target) return@post
                if (error.isEmpty()) {
                    onEarphone = true
                    log("policy registered for ${target.redacted()}")
                    log(state)
                    takeSnapshot("registered")
                } else {
                    routed = null
                    log("register failed: $error")
                    publish(Phase.Failed)
                }
            }
        }
    }

    private fun takeSnapshot(reason: String) {
        val target = routed
        Shizu.snapshot(this, reason) { text ->
            if (target == null || routed != target) return@snapshot
            val mixes = parseMixes(text)
            val ahead = mixesAheadOfOurs(mixes, target.address)
            log("snapshot $reason: mixes=${mixes.size} aheadOfOurs=$ahead, ${mediaBinding(text, target.address)}")
            publish(
                when (ahead) {
                    null -> Phase.Failed // our mix is not in the audio policy dump
                    0 -> Phase.Routing(target.name)
                    else -> Phase.AfterOthers(target.name)
                },
            )
        }
    }

    private fun unroute() {
        routed = null
        val router = Shizu.router ?: return
        Shizu.io.execute { runCatching { router.stop() } }
    }

    private fun pauseMedia() {
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
    }

    private fun publish(phase: Phase) {
        if (status != phase) log("status: $phase")
        status = phase
        listener?.invoke()
        RoutingTileService.refresh()
        if (running) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun noteCar() = noteCar(audio, a2dp.connected(), takers)

    private fun notification(): Notification {
        val screen = currentScreen(this, a2dp.connected())
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RoutingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val detail = screen.detail(this)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(screen.kind.tone.icon)
            .setColor(getColor(screen.kind.tone.color))
            .setContentTitle(screen.title(this))
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_power), getString(R.string.turn_off), stop)
                    .build(),
            )
            .build()
    }

    private fun log(message: String) = EventLog.add(this, message)

    companion object {
        private const val CHANNEL = "routing"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "stop"
        private const val SNAPSHOT_MS = 60_000L
        private const val SETTLE_MS = 4_000L
        private const val DEBOUNCE_MS = 300L
        private const val RECHECK_MS = 3_000L

        // Hidden constants of BluetoothA2dp and BluetoothHeadset.
        private const val ACTION_A2DP_ACTIVE = "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        private const val ACTION_HFP_ACTIVE = "android.bluetooth.headset.profile.action.ACTIVE_DEVICE_CHANGED"

        var running = false
            private set
        var status: Phase = Phase.Idle
            private set
        var listener: (() -> Unit)? = null

        private fun prefs(context: Context) = context.getSharedPreferences("routing", MODE_PRIVATE)

        /** The device the user picked. Only [select] ever changes it. */
        fun selected(context: Context): Output? = prefs(context).run {
            val address = getString("device_address", null) ?: return null
            Output(getInt("device_type", TYPE_A2DP), address, getString("device_name", null).orEmpty())
        }

        fun select(context: Context, output: Output) = prefs(context).edit()
            .putString("device_address", output.address)
            .putInt("device_type", output.type)
            .putString("device_name", output.name)
            .apply()
    }
}
