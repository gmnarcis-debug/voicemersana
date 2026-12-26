package red.line.mersana.core

/**
 * Type-safe result wrapper used across domain, repository, and command layers.
 */
sealed class MersanaResult<out T> {
    data class Success<T>(val data: T, val message: String? = null) : MersanaResult<T>()

    data class Deferred(
        val featureName: String,
        val reason: String
    ) : MersanaResult<Nothing>()

    data class Error(
        val code: String,
        val message: String,
        val cause: Throwable? = null
    ) : MersanaResult<Nothing>()
}
