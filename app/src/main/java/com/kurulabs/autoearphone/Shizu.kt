package com.kurulabs.autoearphone

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/** The app's single connection to Shizuku and to [RouterService]. Main thread only, except [io] work. */
object Shizu {
    /** Binder calls block, so they all go through this one thread, in order. */
    val io = Executors.newSingleThreadExecutor()
    val main = Handler(Looper.getMainLooper())

    /** Its death tells RouterService that the app is gone. */
    val owner = Binder()

    var router: IRouter? = null
        private set
    var onChange: (() -> Unit)? = null

    private val waiting = mutableListOf<(IRouter) -> Unit>()
    private var args: Shizuku.UserServiceArgs? = null

    fun ready() = Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun describe(): String = when {
        !Shizuku.pingBinder() -> "Shizuku: not running"
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Shizuku: running, permission not granted"
        else -> "Shizuku: ready (uid ${Shizuku.getUid()})"
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val bound = IRouter.Stub.asInterface(service)
            router = bound
            waiting.toList().also { waiting.clear() }.forEach { it(bound) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            router = null
            onChange?.invoke()
        }
    }

    /** Runs [action] with the bound router, binding first if needed. No-op without Shizuku. */
    fun withRouter(context: Context, action: (IRouter) -> Unit) {
        router?.let { return action(it) }
        if (!ready()) return
        waiting += action
        val serviceArgs = args ?: Shizuku.UserServiceArgs(
            ComponentName(context.packageName, RouterService::class.java.name),
        ).daemon(false).processNameSuffix("router").version(
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toInt(),
        ).also { args = it }
        Shizuku.bindUserService(serviceArgs, connection)
    }

    /** Kills the router process, which also drops any policy it still holds. */
    fun release() {
        waiting.clear()
        router = null
        args?.let { if (Shizuku.pingBinder()) Shizuku.unbindUserService(it, connection, true) }
    }

    /** Stores one snapshot; [done] gets the text on the main thread. */
    fun snapshot(context: Context, reason: String, done: (String) -> Unit = {}) {
        val app = context.applicationContext
        withRouter(app) { router ->
            io.execute {
                val text = runCatching {
                    val (read, write) = ParcelFileDescriptor.createPipe()
                    write.use { router.snapshot(it) }
                    val file = EventLog.newSnapshot(app, reason)
                    ParcelFileDescriptor.AutoCloseInputStream(read).use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    }
                    file.readText()
                }.getOrElse { "snapshot failed: $it" }
                main.post { done(text) }
            }
        }
    }
}
