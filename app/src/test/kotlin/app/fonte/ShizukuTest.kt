package app.fonte

import app.fonte.data.Asset
import app.fonte.data.Data
import app.fonte.data.Release
import app.fonte.data.Settings
import app.fonte.data.Store
import app.fonte.data.TrackedApp
import app.fonte.install.ShizukuInstaller
import app.fonte.install.ShizukuInstaller.Result
import app.fonte.source.Versions
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShizukuTest {
    @Test fun parseOutputMapsSuccessAndAbortsWithoutRefusing() {
        assertEquals(Result.Success, ShizukuInstaller.parseOutput(""))
        assertEquals(Result.Success, ShizukuInstaller.parseOutput("  \n "))
        assertEquals(Result.Failure("Install cancelled", refused = false), ShizukuInstaller.parseOutput("Failure [INSTALL_FAILED_ABORTED]"))
        assertEquals(Result.Failure("Install cancelled", refused = false), ShizukuInstaller.parseOutput("Failure [INSTALL_FAILED_TIMEOUT]"))
    }

    @Test fun parseOutputMapsKnownInstallFailuresAndRefuses() {
        val cases = listOf(
            "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]" to "Conflicts with the installed app (other signing key?)",
            "Failure [INSTALL_FAILED_CONFLICTING_PROVIDER]" to "Conflicts with the installed app (other signing key?)",
            "Failure [INSTALL_FAILED_DUPLICATE_PERMISSION]" to "Conflicts with the installed app (other signing key?)",
            "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]" to "Conflicts with the installed app (other signing key?)",
            "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" to "Not enough storage",
            "Failure [INSTALL_FAILED_INVALID_APK]" to "Invalid APK",
            "Failure [INSTALL_PARSE_FAILED_NO_CERTIFICATES]" to "Invalid APK",
            "Failure [INSTALL_FAILED_OLDER_SDK]" to "Not compatible with this device",
            "Failure [INSTALL_FAILED_NEWER_SDK]" to "Not compatible with this device",
            "Failure [INSTALL_FAILED_CPU_ABI_INCOMPATIBLE]" to "Not compatible with this device",
            "Failure [INSTALL_FAILED_NO_MATCHING_ABIS]" to "Not compatible with this device",
            "Failure [INSTALL_FAILED_DEPRECATED_SDK_VERSION]" to "Not compatible with this device",
            "Failure [INSTALL_FAILED_USER_RESTRICTED]" to "Blocked by the system",
            "Failure [INSTALL_FAILED_VERIFICATION_FAILURE]" to "Blocked by the system",
            "Failure [INSTALL_FAILED_TEST_ONLY]" to "Blocked by the system",
        )
        for ((raw, expected) in cases) {
            assertEquals(Result.Failure(expected, refused = true), ShizukuInstaller.parseOutput(raw), raw)
        }
    }

    @Test fun parseOutputFallsBackCleanly() {
        assertEquals(
            Result.Failure("INSTALL_FAILED_INTERNAL_ERROR", refused = true),
            ShizukuInstaller.parseOutput("Failure [INSTALL_FAILED_INTERNAL_ERROR]"),
        )
        assertEquals(
            Result.Failure("Install failed", refused = true),
            ShizukuInstaller.parseOutput("Failure []"),
        )
    }

    @Test fun storeRoundTripsShizukuSettingAndDefaultsMissingToFalse() {
        val encoded = Store.encode(Data(settings = Settings(shizuku = true)))
        assertTrue(Store.decode(encoded).settings.shizuku)

        val legacy = JSONObject().put("version", 2).put("settings", JSONObject().put("background", true))
        assertFalse(Store.decode(legacy).settings.shizuku)
    }

    @Test fun selfUpdatePointsToForkAndMigratesUpstreamEntry() {
        assertEquals("github.com", Library.SELF.host)
        assertEquals("bdlSken/Fonte", Library.SELF.path)

        val staleRelease = Release("v0.1.20", "0.1.20", assets = listOf(Asset("a.apk", "https://github.com/a.apk")))
        val upstream = TrackedApp(
            id = Library.UPSTREAM_SELF.id,
            source = Library.UPSTREAM_SELF,
            name = "Fonte",
            packageName = Library.SELF_PACKAGE,
            cert = "a".repeat(64),
            autoUpdate = false,
            latest = staleRelease,
            etag = "\"etag\"",
            checkedAt = 1234L,
            error = "Old error",
            refusedTag = "v0.1.20",
            installError = "Old install error",
        )
        val migrated = Library.migrateSelf(listOf(upstream))
        assertEquals(1, migrated.size)
        val entry = migrated.single()
        assertEquals(Library.SELF.id, entry.id)
        assertEquals(Library.SELF, entry.source)
        assertEquals("a".repeat(64), entry.cert)
        assertFalse(entry.autoUpdate)
        assertNull(entry.latest)
        assertNull(entry.etag)
        assertEquals(0L, entry.checkedAt)
        assertNull(entry.error)
        assertNull(entry.refusedTag)
        assertNull(entry.installError)

        val fork = upstream.copy(id = Library.SELF.id, source = Library.SELF)
        assertEquals(listOf(fork), Library.migrateSelf(listOf(upstream, fork)))
    }

    @Test fun forkVersionTagsOrderNewerThanPrevious() {
        assertTrue(Versions.compare("0.1.20-shizuku.2", "0.1.20-shizuku.1") > 0)
        assertTrue(Versions.compare("0.1.21-shizuku.1", "0.1.20-shizuku.2") > 0)
    }
}
