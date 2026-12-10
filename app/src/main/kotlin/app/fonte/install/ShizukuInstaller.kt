package app.fonte.install

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import app.fonte.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File
import java.io.IOException

/**
 * Installs verified APKs through Shizuku's [ShizukuUserService] so updates and installs skip system prompts.
 * Keeps [status] up to date from Shizuku binder and permission callbacks.
 */
class ShizukuInstaller(private val context: Context, private val scope: CoroutineScope) {
    enum class Status {
        NotInstalled,
        NotRunning,
        Unsupported,
        PermissionRequired,
        Ready,
    }

    sealed interface Result {
        data object Success : Result
        data class Failure(val message: String, val refused: Boolean) : Result
    }

    private val _status = MutableStateFlow(Status.NotInstalled)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val bindLock = Mutex()
    private val installLock = Mutex()
    @Volatile private var service: IShizukuInstaller? = null

    init {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { code, _ ->
            if (code == REQUEST_CODE) refresh()
        }
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            _status.value = probe()
        }
    }

    /** Probes current Shizuku availability synchronously. Call off the main thread. */
    fun probe(): Status {
        // Check the binder before package installation so Sui (which runs without the Shizuku app) works too.
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (alive) {
            if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) return Status.Unsupported
            val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
            return if (granted) Status.Ready else Status.PermissionRequired
        }
        val installed = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        }.isSuccess
        return if (installed) Status.NotRunning else Status.NotInstalled
    }

    /** Probes and throws a user-facing [IOException] if Shizuku cannot install right now. */
    fun requireReady() {
        val current = probe()
        _status.value = current
        when (current) {
            Status.Ready -> return
            Status.NotInstalled -> throw IOException("Shizuku is not installed")
            Status.NotRunning -> throw IOException("Shizuku is not running")
            Status.Unsupported -> throw IOException("Update Shizuku to use it with Fonte")
            Status.PermissionRequired -> throw IOException("Allow Fonte in Shizuku")
        }
    }

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
        }
    }

    fun launchIntent(): Intent? = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)

    suspend fun install(file: File): Result = withContext(Dispatchers.IO) {
        requireReady()
        installLock.withLock {
            val svc = connect()
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val userId = Process.myUid() / PER_USER_RANGE
            val output = try {
                svc.install(pfd, file.length(), context.packageName, userId)
            } catch (e: Exception) {
                service = null
                throw IOException("Shizuku connection lost", e)
            } finally {
                runCatching { pfd.close() }
            }
            parseOutput(output)
        }
    }

    private suspend fun connect(): IShizukuInstaller = bindLock.withLock {
        service?.takeIf { runCatching { it.asBinder().isBinderAlive }.getOrDefault(false) }?.let { return it }
        service = null
        val ready = CompletableDeferred<IShizukuInstaller>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val stub = IShizukuInstaller.Stub.asInterface(binder)
                service = stub
                ready.complete(stub)
            }

            override fun onServiceDisconnected(name: ComponentName) {
                service = null
                ready.completeExceptionally(IOException("Shizuku connection lost"))
            }
        }
        val args = serviceArgs()
        try {
            Shizuku.bindUserService(args, conn)
            return withTimeout(BIND_TIMEOUT_MS) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            runCatching { Shizuku.unbindUserService(args, conn, false) }
            throw IOException("Shizuku install service timed out", e)
        } catch (e: CancellationException) {
            runCatching { Shizuku.unbindUserService(args, conn, false) }
            throw e
        } catch (e: Exception) {
            runCatching { Shizuku.unbindUserService(args, conn, false) }
            throw IOException("Could not start the Shizuku install service", e)
        }
    }

    private fun serviceArgs() = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShizukuUserService::class.java.name),
    )
        .daemon(false)
        .processNameSuffix("shizuku")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_URL = "https://shizuku.rikka.app/"
        private const val REQUEST_CODE = 1001
        private const val BIND_TIMEOUT_MS = 10_000L
        private const val PER_USER_RANGE = 100_000

        /** Maps raw `cmd package install` failure text to a user-facing [Result]. */
        fun parseOutput(output: String): Result {
            val text = output.trim()
            if (text.isEmpty()) return Result.Success
            return when {
                "INSTALL_FAILED_ABORTED" in text || "INSTALL_FAILED_TIMEOUT" in text ->
                    Result.Failure("Install cancelled", refused = false)
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in text ||
                    "INSTALL_FAILED_CONFLICTING_PROVIDER" in text ||
                    "INSTALL_FAILED_DUPLICATE_PERMISSION" in text ||
                    "INSTALL_FAILED_VERSION_DOWNGRADE" in text ->
                    Result.Failure("Conflicts with the installed app (other signing key?)", refused = true)
                "INSTALL_FAILED_INSUFFICIENT_STORAGE" in text ->
                    Result.Failure("Not enough storage", refused = true)
                "INSTALL_FAILED_INVALID_APK" in text || "INSTALL_PARSE_FAILED_" in text ->
                    Result.Failure("Invalid APK", refused = true)
                "INSTALL_FAILED_OLDER_SDK" in text ||
                    "INSTALL_FAILED_NEWER_SDK" in text ||
                    "INSTALL_FAILED_CPU_ABI_INCOMPATIBLE" in text ||
                    "INSTALL_FAILED_NO_MATCHING_ABIS" in text ||
                    "INSTALL_FAILED_DEPRECATED_SDK_VERSION" in text ->
                    Result.Failure("Not compatible with this device", refused = true)
                "INSTALL_FAILED_USER_RESTRICTED" in text ||
                    "INSTALL_FAILED_VERIFICATION_FAILURE" in text ||
                    "INSTALL_FAILED_TEST_ONLY" in text ->
                    Result.Failure("Blocked by the system", refused = true)
                else ->
                    Result.Failure(
                        text.removePrefix("Failure").trim().trim('[', ']').ifBlank { "Install failed" },
                        refused = true,
                    )
            }
        }
    }
}
