package red.line.mersana.actions

import red.line.mersana.core.MersanaResult

/** Future contract for calling contacts and composing messages (always requires explicit confirmation). */
interface PhoneActions {
    suspend fun initiateCall(contactIdentifier: String, confirmed: Boolean): MersanaResult<Unit>
    suspend fun sendMessage(recipient: String, body: String, confirmed: Boolean): MersanaResult<Unit>
}
