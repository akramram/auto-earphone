package com.kurulabs.autoearphone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs in a Shizuku process (shell uid), not in the app process.
 * AudioPolicy, AudioMix and AudioMixingRule are @SystemApi, hence the reflection.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "WrongConstant", "MissingPermission") // runs as shell
class RouterService(base: Context) : IRouter.Stub() {

    private val context = ShellContext(base)
    private val audio = base.getSystemService(AudioManager::class.java)
    private var policy: Any? = null

    @Synchronized
    override fun start(deviceType: Int, address: String, name: String, owner: IBinder): String = try {
        stop()
        val wanted = Output(deviceType, address, name)
        val devices = outputs()
        val matches = matchOutputs(wanted, devices.map { it.toOutput() })
        check(matches.size == 1) {
            if (matches.isEmpty()) {
                "no connected output matches ${wanted.redacted()}"
            } else {
                "${matches.size} outputs match ${wanted.redacted()}, not guessing which is the earphone. " +
                    "Disconnect the other one, for example the car's media audio."
            }
        }
        val device = devices.first { it.toOutput() == matches.single() }
        owner.linkToDeath({ destroy() }, 0)
        register(device)
        ""
    } catch (e: Exception) {
        val cause = e.cause ?: e // unwrap InvocationTargetException
        Log.e(TAG, "start failed", cause)
        // First line is for the status text, the rest only matters in the event log.
        val seen = runCatching { outputs().joinToString("; ") { it.toOutput().redacted() } }.getOrElse { "$it" }
        "$cause\nrouter sees: $seen"
    }

    private fun register(device: AudioDeviceInfo) {
        val ruleBuilder = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        val rules = ruleBuilder.getConstructor().newInstance()
        val addRule = ruleBuilder.getMethod("addRule", AudioAttributes::class.java, Int::class.javaPrimitiveType)
        for (usage in ROUTED_USAGES) {
            addRule.invoke(rules, AudioAttributes.Builder().setUsage(usage).build(), RULE_MATCH_ATTRIBUTE_USAGE)
        }
        val rule = ruleBuilder.getMethod("build").invoke(rules)

        val ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
        val mixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        val mixBuilder = mixBuilderClass.getConstructor(ruleClass).newInstance(rule)
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(48_000)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
        mixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(mixBuilder, ROUTE_FLAG_RENDER)
        mixBuilderClass.getMethod("setDevice", AudioDeviceInfo::class.java).invoke(mixBuilder, device)
        val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)

        val policyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
        val policyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val policyBuilder = policyBuilderClass.getConstructor(Context::class.java).newInstance(context)
        policyBuilderClass.getMethod("addMix", Class.forName("android.media.audiopolicy.AudioMix"))
            .invoke(policyBuilder, mix)
        policyBuilderClass.getMethod("setLooper", Looper::class.java).invoke(policyBuilder, Looper.getMainLooper())
        val built = policyBuilderClass.getMethod("build").invoke(policyBuilder)

        val result = AudioManager::class.java.getMethod("registerAudioPolicy", policyClass).invoke(audio, built)
        // 0 is AudioManager.SUCCESS, which is hidden.
        check(result == 0) { "registerAudioPolicy returned $result" }
        policy = built
    }

    private var a2dp: BluetoothA2dp? = null

    /**
     * BluetoothA2dp.setActiveDevice: A2DP only, and its binder asks just for BLUETOOTH_CONNECT. Android
     * itself may then move the call (HFP) device too; this app never sets it.
     */
    @Synchronized
    override fun activate(address: String): String = try {
        val proxy = a2dpProxy()
        val device = proxy.connectedDevices.firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?: error("not connected on A2DP")
        val accepted = BluetoothA2dp::class.java
            .getMethod("setActiveDevice", BluetoothDevice::class.java)
            .invoke(proxy, device) as Boolean
        if (accepted) "" else "refused by the Bluetooth stack"
    } catch (e: Exception) {
        val cause = e.cause ?: e
        Log.e(TAG, "activate failed", cause)
        cause.toString()
    }

    override fun bluetoothState(): String = runCatching {
        val adapter = adapter()
        fun active(profile: Int) = runCatching {
            val devices = BluetoothAdapter::class.java.getMethod("getActiveDevices", Int::class.javaPrimitiveType)
                .invoke(adapter, profile) as List<*>
            devices.filterIsInstance<BluetoothDevice>().joinToString { it.redacted() }.ifEmpty { "none" }
        }.getOrElse { "unknown (${it.cause ?: it})" }
        val connected = a2dpProxy().connectedDevices.joinToString { it.redacted() }.ifEmpty { "none" }
        "a2dp connected: $connected; a2dp active: ${active(BluetoothProfile.A2DP)}; " +
            "hfp active: ${active(BluetoothProfile.HEADSET)}"
    }.getOrElse { "bluetooth state unavailable: ${it.cause ?: it}" }

    private fun BluetoothDevice.redacted() = "$name …${address.takeLast(5)}"

    /** An adapter that calls as the shell; the cached system one would call as this app's package. */
    private fun adapter(): BluetoothAdapter {
        // Shizuku's process may not have run the mainline module setup that Bluetooth needs.
        runCatching {
            Class.forName("android.app.ActivityThread").getMethod("initializeMainlineModules").invoke(null)
        }
        val manager = BluetoothManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }
            .newInstance(context)
        return checkNotNull(manager.adapter) { "no Bluetooth adapter" }
    }

    /** Waits for the profile proxy; binder threads only, the callback arrives on the main thread. */
    private fun a2dpProxy(): BluetoothA2dp {
        a2dp?.let { return it }
        val latch = CountDownLatch(1)
        var proxy: BluetoothProfile? = null
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, connected: BluetoothProfile) {
                proxy = connected
                latch.countDown()
            }

            override fun onServiceDisconnected(profile: Int) {
                a2dp = null
            }
        }
        check(adapter().getProfileProxy(context, listener, BluetoothProfile.A2DP)) { "no A2DP proxy" }
        check(latch.await(3, TimeUnit.SECONDS)) { "A2DP proxy did not connect" }
        return (proxy as BluetoothA2dp).also { a2dp = it }
    }

    @Synchronized
    override fun stop() {
        val current = policy ?: return
        policy = null
        // If this throws, the process exit in destroy() still drops the policy (binder death).
        runCatching {
            AudioManager::class.java
                .getMethod("unregisterAudioPolicy", Class.forName("android.media.audiopolicy.AudioPolicy"))
                .invoke(audio, current)
        }.onFailure { Log.e(TAG, "unregister failed", it) }
    }

    override fun globalSetting(name: String): String = runCatching {
        val process = ProcessBuilder("settings", "get", "global", name).start()
        process.inputStream.use { it.reader().readText().trim() }
    }.getOrDefault("")

    override fun snapshot(out: ParcelFileDescriptor) {
        runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(out).use { stream ->
                val writer = stream.writer()
                writer.appendLine("uid=${Process.myUid()} pid=${Process.myPid()} policyRegistered=${policy != null}")
                for (name in PERMISSIONS) {
                    val granted = context.checkSelfPermission("android.permission.$name") == PackageManager.PERMISSION_GRANTED
                    writer.appendLine("permission $name=${if (granted) "GRANTED" else "DENIED"}")
                }
                writer.appendLine(bluetoothState())
                for (d in outputs()) {
                    writer.appendLine("output type=${d.type} name=${d.productName} address=${d.address}")
                }
                for (service in listOf("media.audio_policy", "audio")) {
                    writer.appendLine("\n===== dumpsys $service =====")
                    writer.flush()
                    val dumpsys = ProcessBuilder("dumpsys", service).redirectErrorStream(true).start()
                    dumpsys.inputStream.use { it.copyTo(stream) }
                }
            }
        }.onFailure { Log.e(TAG, "snapshot failed", it) }
    }

    override fun destroy() {
        stop()
        exitProcess(0)
    }

    private fun outputs() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

    private fun AudioDeviceInfo.toOutput() = Output(type, address, productName.toString())

    /** AudioService checks the caller's package against its uid, so claim the shell package. */
    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = SHELL
        override fun getOpPackageName() = SHELL
        override fun getApplicationContext(): Context = this
        override fun createDeviceContext(deviceId: Int): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build()
    }

    private companion object {
        const val TAG = "AutoEarphoneRouter"
        const val SHELL = "com.android.shell"
        const val RULE_MATCH_ATTRIBUTE_USAGE = 0x1
        const val ROUTE_FLAG_RENDER = 0x1
        val PERMISSIONS = listOf(
            "MODIFY_AUDIO_ROUTING", "MANAGE_AUDIO_POLICY", "CAPTURE_AUDIO_OUTPUT", "BLUETOOTH_CONNECT",
        )
    }
}
