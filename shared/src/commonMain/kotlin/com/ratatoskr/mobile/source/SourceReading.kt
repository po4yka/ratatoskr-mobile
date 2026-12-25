package com.ratatoskr.mobile.source

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.plus

/** The rest of something that began in another answer, for as long as it is on the screen. */
class SourceReading<T>(
    val state: StateFlow<SourceState<Unit, T>>,
    val more: () -> Unit,
    val close: () -> Unit,
)

internal fun <T> sourceReading(
    access: StateFlow<SourceAccess>,
    scope: CoroutineScope,
    first: SourcePage<T>,
    read: suspend (cursor: String?) -> SourceResult<SourcePage<T>>,
): SourceReading<T> {
    val job = SupervisorJob(scope.coroutineContext[Job])
    val store = SourceStore<Unit, T>(access, scope + job) { _, cursor -> read(cursor) }
    store.start(Unit, first)
    return SourceReading(store.state, store::more, job::cancel)
}
