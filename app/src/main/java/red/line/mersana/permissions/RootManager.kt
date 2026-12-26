package red.line.mersana.permissions

import android.os.Build
import java.io.File

/**
 * Passive, safe Root availability detector.
 * Strictly NEVER executes `su`, shell commands, or privileged system modifications in Stage 1.
 * Absence of Root never affects Mersana's core offline architecture.
 */
class RootManager(
    private val fileExistsProvider: (String) -> Boolean = { path -> File(path).exists() },
    private val buildTagsProvider: () -> String? = { Build.TAGS }
) {
    private val knownSuBinaryPaths = listOf(
        "/system/app/Superuser.apk",
        "/sbin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/su",
        "/su/bin/su",
        "/magisk/.core/bin/su"
    )

    fun detectRootStatus(): Pair<RootStatus, String?> {
        val detectedPath = knownSuBinaryPaths.firstOrNull { path ->
            runCatching { fileExistsProvider(path) }.getOrDefault(false)
        }
        return if (detectedPath != null) {
            RootStatus.ROOT_BINARY_DETECTED to detectedPath
        } else {
            // Note: test-keys alone does not guarantee active root access; keep status conservative.
            val tags = runCatching { buildTagsProvider() }.getOrNull()
            if (tags != null && tags.contains("test-keys")) {
                RootStatus.NOT_ROOTED to null
            } else {
                RootStatus.NOT_ROOTED to null
            }
        }
    }
}
