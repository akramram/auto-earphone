package com.kurulabs.autoearphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import android.view.KeyEvent
import rikka.shizuku.Shizuku

/** Keeps the routing alive and re-applies it as the earphone and Shizuku come and go. */
class RoutingService : Service() {

    private lateinit var audio: AudioManager

    /** Address the policy is registered for, or being registered for. */
    private var routed: Output? = null

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = onDevices("added", added)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = onDevices("removed", removed)
    }
    private val binderReceived = Shizuku.OnBinderReceivedListener { log("Shizuku connected"); apply() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        log("Shizuku died")
        routed = null
        Shizu.release()
        apply()
    }
    private val periodic = object : Runnable {
        override fun run() {
            if (routed != null) takeSnapshot("periodic")
            Shizu.main.postDelayed(this, SNAPSHOT_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        audio = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
        )
        Shizu.onChange = {
            log("router process disconnected")
            routed = null
            publish("Routing lost: the router process stopped. Toggle off and on.")
        }
        Shizuku.addBinderReceivedListener(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        audio.registerAudioDeviceCallback(devices, Shizu.main)
        Shizu.main.postDelayed(periodic, SNAPSHOT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            log("stop requested")
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("Starting"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        running = true
        log("routing switched on")
        unroute() // the user may have picked another device
        apply()
        return START_NOT_STICKY // after a system kill the user must see it is off and switch it on
    }

    override fun onDestroy() {
        Shizu.onChange = null
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        audio.unregisterAudioDeviceCallback(devices)
        Shizu.main.removeCallbacks(periodic)
        unroute()
        Shizu.io.execute { Shizu.main.post { if (!running) Shizu.release() } }
        running = false
        log("routing switched off")
        publish("Off")
    }

    private fun onDevices(what: String, changed: Array<out AudioDeviceInfo>) {
        val sinks = changed.filter { it.isSink }
        if (sinks.isEmpty()) return
        log("devices $what: " + sinks.joinToString { "type=${it.type} ${it.productName}" })
        apply()
    }

    private fun apply() {
        val wanted = selectedAddress(this)
        val connected = audio.earphones()
        when (nextStep(running, Shizu.ready(), wanted, connected)) {
            Step.OFF -> Unit
            Step.NEED_SHIZUKU -> {
                routed = null
                publish("Not routing: ${Shizu.describe()}")
            }
            Step.NEED_DEVICE -> {
                val lost = routed != null
                if (lost) {
                    // Android would move the music to the phone speaker; pause it instead.
                    pauseMedia()
                    log("earphone lost, paused media and stopped routing")
                    unroute()
                    takeSnapshot("lost")
                }
                publish(
                    when {
                        wanted == null -> "Not routing. Pick your earphone first."
                        lost -> "Earphone gone. Routing stopped, media paused. $EARPHONE_HINT"
                        else -> "Not routing. $EARPHONE_HINT"
                    },
                )
            }
            Step.ROUTE -> {
                val target = connected.first { it.address == wanted }
                if (routed == target) return
                routed = target
                publish("Connecting to ${target.name}…")
                Shizu.withRouter(this) { router -> register(router, target) }
            }
        }
    }

    private fun register(router: IRouter, target: Output) {
        Shizu.io.execute {
            // Skip if the earphone vanished or the switch went off while we were queued.
            if (routed != target) return@execute
            val error = runCatching { router.start(target.type, target.address, target.name, Shizu.owner) }
                .getOrElse { it.toString() }
            Shizu.main.post {
                if (routed != target) return@post
                if (error.isEmpty()) {
                    log("policy registered for type=${target.type} ${target.name}")
                    takeSnapshot("registered")
                } else {
                    routed = null
                    log("register failed: $error")
                    publish("Not routing. Registration failed: ${error.substringBefore('\n')}")
                }
            }
        }
    }

    private fun takeSnapshot(reason: String) {
        val target = routed
        Shizu.snapshot(this, reason) { text ->
            if (target == null || routed != target) return@snapshot
            val ahead = mixesAheadOfOurs(parseMixes(text), target.address)
            log("snapshot $reason: mixes=${parseMixes(text).size} aheadOfOurs=$ahead")
            publish(
                when (ahead) {
                    null -> "Policy sent, but our mix is NOT in the audio policy dump. See diagnostics."
                    0 -> "Routing to ${target.name}"
                    else -> "Registered for ${target.name}, but $ahead other mix(es) come first and may take " +
                        "the audio. Disconnect Android Auto, toggle off and on, reconnect."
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

    private fun publish(text: String) {
        if (status != text) log("status: $text")
        status = text
        listener?.invoke()
        if (running) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RoutingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_earphone)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    private fun log(message: String) = EventLog.add(this, message)

    companion object {
        private const val CHANNEL = "routing"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "stop"
        private const val SNAPSHOT_MS = 60_000L
        private const val EARPHONE_HINT = "Waiting for the earphone. If it is connected, pick it in the " +
            "system media output switcher: only one classic Bluetooth audio device is active at a time."

        var running = false
            private set
        var status = "Off"
            private set
        var listener: (() -> Unit)? = null

        private fun prefs(context: Context) = context.getSharedPreferences("routing", MODE_PRIVATE)
        fun selectedAddress(context: Context): String? = prefs(context).getString("address", null)
        fun select(context: Context, address: String) = prefs(context).edit().putString("address", address).apply()
    }
}
