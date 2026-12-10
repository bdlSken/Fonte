package app.fonte.install

import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged process and streams an APK into `cmd package install` over a pipe.
 * Keeps no state across calls; Shizuku calls [destroy] to stop the process.
 */
class ShizukuUserService : IShizukuInstaller.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun install(apk: ParcelFileDescriptor, size: Long, installerPackage: String, userId: Int): String {
        if (size <= 0L || userId < 0 || !PACKAGE_NAME.matches(installerPackage)) {
            runCatching { apk.close() }
            return "Invalid install request"
        }

        val process = try {
            // `-i` must precede `--update-ownership`, because PackageManagerShellCommand sets
            // installerPackageName to "com.android.shell" if it is still null when `--update-ownership` is parsed.
            ProcessBuilder(
                "cmd", "package", "install",
                "-r",
                "-i", installerPackage,
                "--user", userId.toString(),
                "--install-reason", PackageManager.INSTALL_REASON_USER.toString(),
                "--package-source", PackageInstaller.PACKAGE_SOURCE_STORE.toString(),
                "--update-ownership",
                "-S", size.toString(),
            ).redirectErrorStream(true).start()
        } catch (e: Exception) {
            runCatching { apk.close() }
            return e.message ?: "Could not start package installer"
        }

        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(1024)
                    while (output.length < MAX_OUTPUT) {
                        val n = r.read(buf)
                        if (n <= 0) break
                        val room = MAX_OUTPUT - output.length
                        output.appendRange(buf, 0, minOf(n, room))
                    }
                    // Drain any remainder so `cmd` never blocks on stdout/stderr.
                    while (r.read(buf) > 0) {}
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        var writeError: Exception? = null
        try {
            ParcelFileDescriptor.AutoCloseInputStream(apk).use { input ->
                process.outputStream.use { out ->
                    val buf = ByteArray(BUFFER_SIZE)
                    var remaining = size
                    while (remaining > 0L) {
                        val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                    out.flush()
                }
            }
        } catch (e: Exception) {
            writeError = e
        }

        val code = process.waitFor()
        reader.join(READER_JOIN_MS)
        val text = output.toString().trim()
        return if (code == 0 && text.lines().any { it.trim() == "Success" }) {
            ""
        } else {
            text.ifEmpty { writeError?.message ?: "Install failed (exit $code)" }
        }
    }

    private companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_OUTPUT = 4096
        private const val READER_JOIN_MS = 5_000L
        private val PACKAGE_NAME = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$""")
    }
}
