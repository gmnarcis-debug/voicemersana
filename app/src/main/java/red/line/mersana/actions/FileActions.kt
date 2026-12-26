package red.line.mersana.actions

import red.line.mersana.core.MersanaResult

/** Future contract for read-only on-device file search with zero cloud upload. */
interface FileActions {
    suspend fun searchLocalFiles(query: String): MersanaResult<List<String>>
}
