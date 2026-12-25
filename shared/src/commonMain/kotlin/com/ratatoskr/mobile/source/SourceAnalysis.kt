package com.ratatoskr.mobile.source

import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.isLibraryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** What a source id names, in the words of the library. */
enum class SourceFamily(
    val wireName: String,
) {
    Repository("repository"),
    Social("social"),
    Conversation("ai_archive_conversation"),
    Project("ai_archive_project"),
}

data class SourceReference(
    val family: SourceFamily,
    val sourceId: String,
)

typealias SourceAnalysisStore = SourceStore<SourceReference, LibrarySourceAnalysis>

/** The way from a record of a source to its analysis in the library. */
fun sourceAnalysisStore(
    requests: SourceRequests,
    access: StateFlow<SourceAccess>,
    scope: CoroutineScope,
): SourceAnalysisStore =
    SourceStore(access, scope) { source, _ ->
        requests
            .read(
                "/v1/library/sources/${source.family.wireName}/{source_id}/analysis",
                LibrarySourceAnalysis.serializer(),
                ids = mapOf("source_id" to source.sourceId),
            ) { isLibraryId(it.analysisId) }
            .single()
    }

internal fun <T> SourceResult<T>.single(): SourceResult<SourcePage<T>> = page { SourcePage(listOf(it)) }

internal fun <P, T> SourceResult<P>.page(convert: (P) -> SourcePage<T>): SourceResult<SourcePage<T>> =
    when (this) {
        is SourceResult.Success -> SourceResult.Success(convert(value))
        is SourceResult.Failed -> this
    }
