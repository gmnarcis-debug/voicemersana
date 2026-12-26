package red.line.mersana.permissions

enum class RootStatus {
    UNKNOWN,
    NOT_ROOTED,
    ROOT_BINARY_DETECTED
}

data class PermissionSnapshot(
    val microphoneGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val backgroundServiceActive: Boolean = false,
    val rootStatus: RootStatus = RootStatus.UNKNOWN,
    val rootBinaryPath: String? = null
) {
    val essentialPermissionsReady: Boolean
        get() = microphoneGranted && notificationsGranted
}
