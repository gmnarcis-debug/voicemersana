package red.line.mersana.actions

import red.line.mersana.core.MersanaResult

/** Future contract for opening installed Android apps safely via PackageManager intents. */
interface AppActions {
    suspend fun openAppByName(appName: String): MersanaResult<Unit>
}
