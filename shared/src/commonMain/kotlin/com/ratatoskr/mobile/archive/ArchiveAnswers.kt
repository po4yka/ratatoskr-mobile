package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceResult
import kotlinx.serialization.KSerializer

/** One answer of the contract of a service, and the record that the app makes of it. */
internal class ArchiveAnswer<P, T>(
    private val answer: KSerializer<P>,
    private val convert: (P) -> T,
) {
    suspend fun read(
        requests: SourceRequests,
        path: String,
        ids: Map<String, String>,
        parameters: Map<String, String?>,
        isValid: (T) -> Boolean,
    ): SourceResult<T> =
        when (val result = requests.read(path, answer, ids, parameters) { isValid(convert(it)) }) {
            is SourceResult.Success -> SourceResult.Success(convert(result.value))
            is SourceResult.Failed -> result
        }
}

/** The answers that every service has. */
internal interface ArchiveAnswers {
    val conversations: ArchiveAnswer<*, SourcePage<ArchiveConversation>>
    val conversation: ArchiveAnswer<*, ArchiveConversation>
    val messages: ArchiveAnswer<*, SourcePage<ArchiveMessage>>
    val part: ArchiveAnswer<*, ArchivePart>
    val projects: ArchiveAnswer<*, SourcePage<ArchiveProject>>
    val project: ArchiveAnswer<*, ArchiveProject>
    val imports: ArchiveAnswer<*, SourcePage<ArchiveImport>>
}
