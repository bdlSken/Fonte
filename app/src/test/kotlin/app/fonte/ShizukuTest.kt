package app.fonte

import app.fonte.data.Data
import app.fonte.data.Settings
import app.fonte.data.Store
import app.fonte.install.ShizukuInstaller
import app.fonte.install.ShizukuInstaller.Result
import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
