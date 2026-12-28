package com.kurulabs.autoearphone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var audio: AudioManager
    private lateinit var shizukuText: TextView
    private lateinit var grant: Button
    private lateinit var devicesGroup: RadioGroup
    private lateinit var chosenText: TextView
    private var a2dp: A2dp? = null
    private lateinit var toggle: Switch
    private lateinit var statusText: TextView

    private val binderReceived = Shizuku.OnBinderReceivedListener { render() }
    private val binderDead = Shizuku.OnBinderDeadListener { render() }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> render() }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = listDevices()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = listDevices()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(AudioManager::class.java)
        buildUi()
        val wanted = buildList {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        audio.registerAudioDeviceCallback(devices, Shizu.main)
        RoutingService.listener = ::render
        a2dp = A2dp(this, ::listDevices)
        listDevices()
    }

    override fun onStop() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        audio.unregisterAudioDeviceCallback(devices)
        RoutingService.listener = null
        a2dp?.close()
        a2dp = null
        super.onStop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        listDevices() // Bluetooth addresses are only visible once BLUETOOTH_CONNECT is granted
    }

    private fun buildUi() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        shizukuText = TextView(this)
        grant = Button(this).apply {
            setText(R.string.grant_shizuku)
            setOnClickListener { Shizuku.requestPermission(1) }
        }
        chosenText = TextView(this).apply { textSize = 18f }
        devicesGroup = RadioGroup(this)
        toggle = Switch(this).apply {
            setText(R.string.route_switch)
            textSize = 18f
            setPadding(0, pad, 0, pad)
            setOnClickListener { setRouting(isChecked) }
        }
        statusText = TextView(this).apply { textSize = 16f }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(context).apply { setText(R.string.calls_note) })
            addView(shizukuText.apply { setPadding(0, pad, 0, 0) })
            addView(grant)
            addView(chosenText.apply { setPadding(0, pad, 0, 0) })
            addView(devicesGroup)
            addView(toggle)
            addView(statusText)
            addView(Button(context).apply {
                setText(R.string.diagnostics)
                setOnClickListener { startActivity(Intent(context, DiagnosticsActivity::class.java)) }
            })
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }

    private fun setRouting(on: Boolean) {
        val intent = Intent(this, RoutingService::class.java)
        if (!on) {
            stopService(intent)
        } else if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            // Required to see the earphone address and to run a connectedDevice foreground service.
            toggle.isChecked = false
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
        } else {
            startForegroundService(intent)
        }
    }

    /** Connected A2DP devices (active or not), then other Bluetooth outputs. */
    private fun listDevices() {
        val outputs = audio.earphones()
        val connected = a2dp?.connected().orEmpty()
        // Never preselected: a Bluetooth device can just as well be the car.
        val choice = RoutingService.selected(this)
        // Classic outputs are already listed from the profile, with their whole address.
        val entries = connected + outputs.filter { it.type != TYPE_A2DP }
        devicesGroup.removeAllViews()
        for (entry in entries) {
            val active = matchOutputs(entry, outputs).isNotEmpty()
            devicesGroup.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = getString(
                    if (active) R.string.device_active else R.string.device_inactive,
                    entry.name,
                    entry.address.takeLast(5),
                )
                isChecked = entry.address == choice?.address
                setOnClickListener {
                    RoutingService.select(context, entry)
                    listDevices()
                    if (RoutingService.running) setRouting(true) // re-apply to the new choice
                }
            })
        }
        chosenText.text = if (choice == null) {
            getString(R.string.earphone_none)
        } else {
            getString(R.string.earphone_chosen, choice.name, choice.address.takeLast(5))
        }
        if (entries.none { it.address == choice?.address }) {
            devicesGroup.addView(TextView(this).apply {
                setText(if (entries.isEmpty()) R.string.no_earphone else R.string.earphone_missing)
            })
        }
        render()
    }

    private fun render() {
        shizukuText.text = Shizu.describe()
        grant.visibility = if (Shizuku.pingBinder() && !Shizu.ready()) View.VISIBLE else View.GONE
        toggle.isChecked = RoutingService.running
        statusText.text = RoutingService.status
    }
}
