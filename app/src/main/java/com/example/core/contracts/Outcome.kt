package com.example.core.contracts

/**
 * Pure typed result ADT representing either a successful [Ok] value or a typed [Err] failure.
 *
 * Designed for domain and security boundaries (such as `Outcome<T, VaultError>`) where
 * failure modes must be explicit, composable, and never silently swallowed.
 */
sealed interface Outcome<out T, out E> {
    data class Ok<out T>(val value: T) : Outcome<T, Nothing>

    data class Err<out E>(val error: E) : Outcome<Nothing, E>

    val isOk: Boolean
        get() = this is Ok

    val isErr: Boolean
        get() = this is Err

    fun getOrNull(): T? = when (this) {
        is Ok -> value
        is Err -> null
    }

    fun errorOrNull(): E? = when (this) {
        is Ok -> null
        is Err -> error
    }

    companion object {
        fun <T> ok(value: T): Outcome<T, Nothing> = Ok(value)

        fun <E> err(error: E): Outcome<Nothing, E> = Err(error)
    }
}

inline fun <T, E, R> Outcome<T, E>.map(transform: (T) -> R): Outcome<R, E> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}

inline fun <T, E, R> Outcome<T, E>.flatMap(transform: (T) -> Outcome<R, E>): Outcome<R, E> = when (this) {
    is Outcome.Ok -> transform(value)
    is Outcome.Err -> this
}

inline fun <T, E, F> Outcome<T, E>.mapError(transform: (E) -> F): Outcome<T, F> = when (this) {
    is Outcome.Ok -> this
    is Outcome.Err -> Outcome.Err(transform(error))
}

inline fun <T, E, R> Outcome<T, E>.fold(
    onOk: (T) -> R,
    onErr: (E) -> R,
): R = when (this) {
    is Outcome.Ok -> onOk(value)
    is Outcome.Err -> onErr(error)
}

inline fun <T, E> Outcome<T, E>.getOrElse(defaultValue: (E) -> T): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Err -> defaultValue(error)
}

inline fun <T, E> Outcome<T, E>.recover(transform: (E) -> T): Outcome<T, Nothing> = when (this) {
    is Outcome.Ok -> this
    is Outcome.Err -> Outcome.Ok(transform(error))
}

inline fun <T, E> Outcome<T, E>.onOk(action: (T) -> Unit): Outcome<T, E> {
    if (this is Outcome.Ok) action(value)
    return this
}

inline fun <T, E> Outcome<T, E>.onErr(action: (E) -> Unit): Outcome<T, E> {
    if (this is Outcome.Err) action(error)
    return this
}
