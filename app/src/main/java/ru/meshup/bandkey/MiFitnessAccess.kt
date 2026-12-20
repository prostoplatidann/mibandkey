package ru.meshup.bandkey

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/**
 * Talks to Shizuku: checks the binder, asks for permission and binds the shell
 * user service that reads Mi Fitness logs.
 */
object MiFitnessAccess {
    @Volatile
    private var shell: IMeshupShell? = null

    @Volatile
    private var binding = false

    private var args: Shizuku.UserServiceArgs? = null
    private var connection: ServiceConnection? = null

    fun binderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun granted(): Boolean = runCatching {
        binderAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission(code: Int) {
        runCatching { if (binderAlive()) Shizuku.requestPermission(code) }
    }

    fun connect(context: Context, onReady: (Boolean) -> Unit) {
        if (shell != null) {
            onReady(true)
            return
        }
        if (!granted() || binding) {
            onReady(false)
            return
        }
        binding = true
        val app = context.applicationContext
        val serviceArgs = Shizuku.UserServiceArgs(
            ComponentName(app.packageName, ShizukuShellService::class.java.name)
        ).daemon(false).processNameSuffix("shell").debuggable(false).version(1)
        val serviceConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                shell = IMeshupShell.Stub.asInterface(service)
                binding = false
                onReady(shell != null)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                shell = null
                binding = false
            }
        }
        args = serviceArgs
        connection = serviceConnection
        runCatching { Shizuku.bindUserService(serviceArgs, serviceConnection) }
            .onFailure {
                binding = false
                onReady(false)
            }
    }

    fun disconnect() {
        val serviceArgs = args
        val serviceConnection = connection
        if (serviceArgs != null && serviceConnection != null) {
            runCatching { Shizuku.unbindUserService(serviceArgs, serviceConnection, true) }
        }
        args = null
        connection = null
        shell = null
        binding = false
    }

    /** Text windows with the auth key, as (file name, window) pairs. */
    fun readKeyWindows(): List<Pair<String, String>> {
        val api = shell ?: return emptyList()
        val files = runCatching { api.scanFiles() }.getOrDefault(emptyArray())
        val out = ArrayList<Pair<String, String>>()
        for (path in files) {
            if (path.isNullOrEmpty()) continue
            val windows = runCatching { api.authKeyContexts(path, 4096) }.getOrDefault(emptyArray())
            val name = path.substringAfterLast('/')
            for (window in windows) {
                if (!window.isNullOrEmpty()) out.add(name to window)
            }
        }
        return out
    }
}