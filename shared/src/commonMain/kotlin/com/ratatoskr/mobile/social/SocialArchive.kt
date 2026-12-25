package com.ratatoskr.mobile.social

import com.ratatoskr.mobile.api.generated.model.InstagramDataExport
import com.ratatoskr.mobile.api.generated.model.InstagramDataExportPage
import com.ratatoskr.mobile.api.generated.model.InstagramListedPost
import com.ratatoskr.mobile.api.generated.model.InstagramListedPostPage
import com.ratatoskr.mobile.api.generated.model.InstagramMedia
import com.ratatoskr.mobile.api.generated.model.InstagramPost
import com.ratatoskr.mobile.api.generated.model.ThreadsDataExport
import com.ratatoskr.mobile.api.generated.model.ThreadsDataExportPage
import com.ratatoskr.mobile.api.generated.model.ThreadsListedPost
import com.ratatoskr.mobile.api.generated.model.ThreadsListedPostPage
import com.ratatoskr.mobile.api.generated.model.ThreadsPost
import com.ratatoskr.mobile.api.generated.model.ThreadsRelation
import com.ratatoskr.mobile.api.generated.model.XBookmark
import com.ratatoskr.mobile.api.generated.model.XListedPost
import com.ratatoskr.mobile.api.generated.model.XListedPostPage
import com.ratatoskr.mobile.api.generated.model.XPost
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceAnalysisStore
import com.ratatoskr.mobile.source.SourceFailure
import com.ratatoskr.mobile.source.SourceFamily
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceResult
import com.ratatoskr.mobile.source.SourceStore
import com.ratatoskr.mobile.source.isSourceId
import com.ratatoskr.mobile.source.page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlin.time.Instant

/** [service] is the name in the routes and in the capability document. */
enum class SocialProvider(
    val service: String,
    val label: String,
    /** Whether the service imports data exports and has a list of them. */
    val hasExports: Boolean = true,
) {
    Threads("threads", "Threads"),
    Instagram("instagram", "Instagram"),
    X("x", "X", hasExports = false),
}

/** A saved post, the same for every service. In a listing [text] is only its start. */
data class SocialPost(
    val sourceId: String,
    val author: String?,
    val collectedAt: Instant,
    val text: String?,
    val method: String,
    val authority: String,
    val availability: String,
    val observedAt: Instant?,
    val permalink: String,
    val media: List<InstagramMedia> = emptyList(),
    val relations: List<ThreadsRelation> = emptyList(),
    val publishedAt: Instant? = null,
    /** Null for a post that the person saved here. */
    val bookmark: SocialBookmark? = null,
)

/** What the scans of the bookmark list saw. None of the times is the one when the person saved it. */
data class SocialBookmark(
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    val removedAt: Instant?,
)

data class SocialExport(
    val state: String,
    val receivedAt: Instant,
    val sizeBytes: Long,
    val failure: String?,
    val found: SocialExportCounts?,
    val comparison: SocialExportComparison?,
)

/** The two services count different things, and a count that one does not give is null. */
data class SocialExportCounts(
    val posts: Long,
    val processed: Long? = null,
    val unknownRecords: Long? = null,
    val unknownSections: Long? = null,
)

data class SocialExportComparison(
    val matched: Long,
    val exportOnly: Long,
    val captureOnly: Long,
    val notComparable: Long,
    val disclaimer: String,
    val warnings: List<String>,
)

/** The saved posts of one service and its data exports. It only reads. */
class SocialArchive(
    val provider: SocialProvider,
    private val requests: SourceRequests,
    val access: StateFlow<SourceAccess>,
    val analysis: SourceAnalysisStore,
    scope: CoroutineScope,
) {
    val posts =
        SourceStore<Unit, SocialPost>(access, scope) { _, cursor ->
            when (provider) {
                SocialProvider.Threads ->
                    list("posts", cursor, ThreadsListedPostPage.serializer(), { hasIds(it.items) { post -> post.sourceId } }) { page ->
                        SourcePage(page.items.map { it.post() }, page.nextCursor)
                    }
                SocialProvider.Instagram ->
                    list("posts", cursor, InstagramListedPostPage.serializer(), { hasIds(it.items) { post -> post.sourceId } }) { page ->
                        SourcePage(page.items.map { it.post() }, page.nextCursor)
                    }
                SocialProvider.X ->
                    list("posts", cursor, XListedPostPage.serializer(), { hasIds(it.items) { post -> post.sourceId } }) { page ->
                        SourcePage(page.items.map { it.post() }, page.nextCursor)
                    }
            }
        }
    val post =
        SourceStore<String, SocialPost>(access, scope) { id, _ ->
            when (provider) {
                SocialProvider.Threads -> one(id, ThreadsPost.serializer()) { it.post() }
                SocialProvider.Instagram -> one(id, InstagramPost.serializer()) { it.post() }
                SocialProvider.X -> one(id, XPost.serializer()) { it.post() }
            }
        }
    val exports =
        SourceStore<Unit, SocialExport>(access, scope) { _, cursor ->
            when (provider) {
                SocialProvider.Threads ->
                    list("data-exports", cursor, ThreadsDataExportPage.serializer()) { page ->
                        SourcePage(page.items.map { it.export() }, page.nextCursor)
                    }
                SocialProvider.Instagram ->
                    list("data-exports", cursor, InstagramDataExportPage.serializer()) { page ->
                        SourcePage(page.items.map { it.export() }, page.nextCursor)
                    }
                SocialProvider.X -> SourceResult.Failed(SourceFailure.NotOffered)
            }
        }

    fun refresh() {
        posts.refresh()
        exports.refresh()
    }

    fun openPost(id: String) {
        if (post.state.value.key == id) analysis.refresh()
        post.open(id)
    }

    fun showAnalysis(post: SocialPost) = analysis.show(SourceReference(SourceFamily.Social, post.sourceId))

    private suspend fun <P, T> list(
        name: String,
        cursor: String?,
        serializer: KSerializer<P>,
        isValid: (P) -> Boolean = { true },
        convert: (P) -> SourcePage<T>,
    ): SourceResult<SourcePage<T>> =
        requests
            .read("/v1/${provider.service}/$name", serializer, parameters = mapOf("cursor" to cursor), isValid = isValid)
            .page(convert)

    private suspend fun <P> one(
        id: String,
        serializer: KSerializer<P>,
        convert: (P) -> SocialPost,
    ): SourceResult<SourcePage<SocialPost>> =
        requests
            .read("/v1/${provider.service}/posts/{id}", serializer, ids = mapOf("id" to id)) { convert(it).sourceId == id }
            .page { SourcePage(listOf(convert(it))) }
}

private fun <T> hasIds(
    items: List<T>,
    id: (T) -> String,
) = items.all { isSourceId(id(it)) }

private fun ThreadsListedPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = excerpt,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
    )

private fun ThreadsPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = text,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
        relations = relations,
    )

private fun InstagramListedPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = excerpt,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
        media = media,
    )

private fun InstagramPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = text,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
        media = media,
    )

private fun XListedPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = excerpt,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
        publishedAt = publishedAt,
        bookmark = bookmark?.seen(),
    )

private fun XPost.post() =
    SocialPost(
        sourceId = sourceId,
        author = author,
        collectedAt = collectedAt,
        text = text,
        method = acquisition.method,
        authority = acquisition.savedAuthority,
        availability = availability.state,
        observedAt = availability.observedAt,
        permalink = permalink,
        publishedAt = publishedAt,
        bookmark = bookmark?.seen(),
    )

private fun XBookmark.seen() = SocialBookmark(firstObservedSavedAt, lastObservedSavedAt, observedRemovedAt)

private fun ThreadsDataExport.export() =
    SocialExport(
        state = state,
        receivedAt = receivedAt,
        sizeBytes = sizeBytes,
        failure = failure,
        found = records?.let { SocialExportCounts(posts = it.posts.toLong(), processed = it.processed) },
        comparison =
            completeness?.let {
                SocialExportComparison(
                    matched = it.matched.toLong(),
                    exportOnly = it.exportOnly.toLong(),
                    captureOnly = it.captureOnly.toLong(),
                    notComparable = it.notComparable.toLong(),
                    disclaimer = it.disclaimer,
                    warnings = it.warnings,
                )
            },
    )

private fun InstagramDataExport.export() =
    SocialExport(
        state = state,
        receivedAt = receivedAt,
        sizeBytes = sizeBytes,
        failure = failure,
        found =
            records?.let {
                SocialExportCounts(posts = it.posts, unknownRecords = it.unknownRecords, unknownSections = it.unknownSections)
            },
        comparison =
            completeness?.let {
                SocialExportComparison(
                    matched = it.matched,
                    exportOnly = it.exportOnly,
                    captureOnly = it.captureOnly,
                    notComparable = it.notComparable,
                    disclaimer = it.disclaimer,
                    warnings = it.warnings,
                )
            },
    )
