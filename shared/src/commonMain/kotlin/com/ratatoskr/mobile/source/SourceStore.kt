package com.ratatoskr.mobile.source

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/** Whether an account may read a service now. */
enum class SourceAccess {
    PairingRequired,
    CapabilitiesUnknown,
    NotOffered,
    Available,
}

data class SourcePage<out T>(
    val items: List<T>,
    val next: String? = null,
)

data class SourceState<K, T>(
    /** What was asked for, or null when nothing is open. */
    val key: K? = null,
    /** Null until the first answer came. */
    val items: List<T>? = null,
    val next: String? = null,
    val loading: Boolean = false,
    val failure: SourceFailure? = null,
) {
    /** The one record that a store of single records holds. */
    val record: T? get() = items?.firstOrNull()
}

/**
 * What was read for one key: a list that grows by its cursor, or a single record. Another key starts from
 * nothing, and a late answer to an earlier question is dropped.
 */
class SourceStore<K : Any, T>(
    private val access: StateFlow<SourceAccess>,
    private val scope: CoroutineScope,
    private val read: suspend (key: K, cursor: String?) -> SourceResult<SourcePage<T>>,
) {
    private val mutableState = MutableStateFlow(SourceState<K, T>())
    val state: StateFlow<SourceState<K, T>> = mutableState.asStateFlow()

    @Volatile private var generation = 0
    private var failedAtStart = false

    init {
        scope.launch {
            access.collect { current ->
                val shown = mutableState.value
                when {
                    shown.key == null -> Unit
                    current == SourceAccess.PairingRequired -> {
                        generation += 1
                        mutableState.value = SourceState(shown.key, failure = SourceFailure.PairingRequired)
                    }
                    current == SourceAccess.Available && shown.failure in WAITS_FOR_ACCESS -> refresh()
                }
            }
        }
    }

    /** Opens [key] with a first part that another read brought. */
    fun start(
        key: K,
        first: SourcePage<T>,
    ) {
        if (mutableState.value.key == null) mutableState.value = SourceState(key, first.items, first.next)
    }

    /** Reads [key] unless it is there already. */
    fun show(key: K) {
        val shown = mutableState.value
        if (shown.key == key && (shown.loading || (shown.items != null && shown.failure == null))) return
        if (shown.key != key) mutableState.value = SourceState(key)
        refresh()
    }

    /** Reads [key] also when it is there already, because the person came to see how it is now. */
    fun open(key: K) = if (mutableState.value.key == key) refresh() else show(key)

    /** Reads the open key from its start. What is shown stays until the answer replaces it. */
    fun refresh() = read(cursor = null)

    /** Reads the next part, or repeats the read that failed. */
    fun more() {
        val shown = mutableState.value
        when {
            shown.loading -> Unit
            // A place that the server does not know any more leads nowhere.
            shown.failure == SourceFailure.Refused || (shown.failure != null && failedAtStart) -> refresh()
            shown.next != null -> read(shown.next)
        }
    }

    private fun read(cursor: String?) {
        val shown = mutableState.value
        val key = shown.key ?: return
        generation += 1
        val asked = generation
        failedAtStart = cursor == null
        val closed = access.value.failure()
        if (closed != null) {
            mutableState.value = shown.copy(loading = false, failure = closed)
            return
        }
        mutableState.value = shown.copy(loading = true, failure = null)
        scope.launch {
            val result = read(key, cursor)
            // The answer comes on another thread than the questions, so both are compared in one step.
            mutableState.update { current ->
                if (asked != generation) return@update current
                when (result) {
                    is SourceResult.Success -> {
                        val before = if (cursor == null) emptyList() else shown.items.orEmpty()
                        SourceState(key, before + result.value.items, result.value.next)
                    }
                    is SourceResult.Failed ->
                        when (result.failure) {
                            SourceFailure.Missing, SourceFailure.PairingRequired -> SourceState(key, failure = result.failure)
                            else -> shown.copy(loading = false, failure = result.failure)
                        }
                }
            }
        }
    }

    private fun SourceAccess.failure(): SourceFailure? =
        when (this) {
            SourceAccess.PairingRequired -> SourceFailure.PairingRequired
            SourceAccess.CapabilitiesUnknown -> SourceFailure.CapabilitiesUnknown
            SourceAccess.NotOffered -> SourceFailure.NotOffered
            SourceAccess.Available -> null
        }

    private companion object {
        val WAITS_FOR_ACCESS =
            setOf(SourceFailure.PairingRequired, SourceFailure.CapabilitiesUnknown, SourceFailure.NotOffered)
    }
}
