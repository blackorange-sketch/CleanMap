package app.cleanmap

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

object Shizu {
    enum class State { OFF, NO_PERMISSION, READY }

    fun state(): State = when {
        !Shizuku.pingBinder() -> State.OFF
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NO_PERMISSION
        else -> State.READY
    }

    private var service: IShellService? = null

    suspend fun service(): IShellService? {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        if (state() != State.READY) return null
        val result = CompletableDeferred<IShellService>()
        val args = Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name)
        ).daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE)
        Shizuku.bindUserService(args, object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                IShellService.Stub.asInterface(binder).also { service = it; result.complete(it) }
            }
            override fun onServiceDisconnected(name: ComponentName) { service = null }
        })
        return withTimeoutOrNull(10_000) { result.await() }
    }
}
