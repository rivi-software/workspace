package software.rivi.workspace.design.components

import androidx.compose.runtime.Immutable
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException

/**
 * What a screen has of its data. [Failed] keeps what was shown, so a reload that fails shows its words over the stale
 * list rather than an empty screen. The state is immutable: a model holds it in a `mutableStateOf` and replaces it in
 * steps around the call, `state = state.begin()`, then `state = state.finish(value)` or `state = state.fail(error)`.
 */
@Immutable
sealed interface LoadState<out T> {
    data object Idle : LoadState<Nothing>

    data object Loading : LoadState<Nothing>

    data class Loaded<T>(val data: T) : LoadState<T>

    data class Failed<T>(val message: String, val previous: T?) : LoadState<T>

    /** What there is to show: the loaded value, or what a failed reload kept. */
    val value: T?
        get() =
            when (this) {
                is Loaded -> data
                is Failed -> previous
                Idle, Loading -> null
            }

    val isLoading: Boolean get() = this == Loading
}

/** Starts a load; what is shown stays while it runs. */
fun <T> LoadState<T>.begin(): LoadState<T> = if (value == null) LoadState.Loading else this

fun <T> LoadState<T>.finish(value: T): LoadState<T> = LoadState.Loaded(value)

/**
 * Records a failure with the server's words. A cancelled load (the screen went away) leaves the state as it was, and
 * the cancellation goes on up so the coroutine ends.
 */
fun <T> LoadState<T>.fail(error: Throwable): LoadState<T> {
    if (error is CancellationException) throw error
    val message = failureMessage(error) ?: return this
    return LoadState.Failed(message, value)
}

/**
 * The words for an error, or null for a cancellation nobody needs to read about. The kit's errors carry the person's
 * words in their message, the server's own for `ApiError.Server`.
 */
fun failureMessage(error: Throwable): String? {
    if (error is CancellationException) return null
    // A connection cut because its coroutine ended reads as an interrupted read, not a failure.
    if (error is InterruptedIOException && error.message == "interrupted") return null
    if (error is java.io.IOException) return "Couldn’t reach the workspace. Check your connection and try again."
    return error.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Try again."
}
