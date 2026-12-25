package com.ratatoskr.mobile.social

import androidx.compose.runtime.Composable
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.LibraryColumn
import com.ratatoskr.mobile.library.SourceAddress
import com.ratatoskr.mobile.source.BACK
import com.ratatoskr.mobile.source.NOT_KNOWN
import com.ratatoskr.mobile.source.REFRESH
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceAnalysisLink
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceEntry
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown

data class SocialArchiveActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onMorePosts: () -> Unit,
    val onMoreExports: () -> Unit,
    val onOpen: (String) -> Unit,
)

@Composable
@Suppress("ktlint:standard:function-naming")
fun SocialArchiveSurface(
    provider: SocialProvider,
    posts: SourceState<Unit, SocialPost>,
    exports: SourceState<Unit, SocialExport>,
    actions: SocialArchiveActions,
) {
    LibraryColumn {
        SourceAction(BACK, onClick = actions.onBack)
        SourceHeading(SourceText(provider.label, provider.label))
        SourceAction(REFRESH, enabled = !posts.loading, onClick = actions.onRefresh)
        SourceHeading(SourceText("Posts", "Публикации"))
        SourceContent(posts, provider.archive, NOT_OFFERED, actions.onMorePosts, provider.empty) { post ->
            SourceEntry {
                SourceAction(post.title()) { actions.onOpen(post.sourceId) }
                SourceLine(post.shownText())
                SourceLine(post.origin(provider))
                post.goneText(provider)?.let { SourceLine(it) }
            }
        }
        // Nothing can be uploaded here, so without an export there is nothing to say about them.
        if (!exports.items.isNullOrEmpty() || exports.next != null || exports.failure != null) {
            SourceHeading(SourceText("Data exports", "Выгрузки данных"))
            SourceContent(exports, provider.archive, NOT_OFFERED, actions.onMoreExports) { export ->
                SourceEntry { export.lines().forEach { SourceLine(it) } }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun SocialPostSurface(
    provider: SocialProvider,
    state: SourceState<String, SocialPost>,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    LibraryColumn {
        SourceAction(
            SourceText("All posts of ${provider.label}", "Все публикации ${provider.label}"),
            onClick = onBack,
        )
        SourceContent(state, provider.archive, NO_SUCH_POST, onRetry) { post ->
            SourceHeading(post.title())
            post.text?.let { SourceLine(SourceText(it, it)) }
            post.missingText().forEach { SourceLine(it) }
            SourceAddress(post.permalink)
            SourceHeading(SourceText("Provenance", "Происхождение"))
            SourceFact(
                if (post.bookmark == null) AUTHOR_NOT_CONFIRMED else SourceText("Author", "Автор"),
                post.author?.let { SourceText(it, it) } ?: NOT_KNOWN,
            )
            if (provider == SocialProvider.X) SourceFact(SourceText("Published", "Опубликована"), post.publishedAt.shown())
            SourceFact(
                if (post.bookmark == null) SourceText("Collected", "Получена") else SourceText("Start of the scan", "Начало обхода"),
                post.collectedAt.shown(),
            )
            SourceFact(SourceText("How it was saved", "Как сохранена"), post.methodText())
            SourceFact(SourceText("Why it is here", "Почему она здесь"), post.authorityText())
            SourceFact(SourceText("At ${provider.label}", "В ${provider.label}"), post.atProvider())
            post.bookmark?.let { Bookmark(provider, post, it) }
            if (post.media.isNotEmpty()) {
                SourceHeading(SourceText("Media", "Медиа"))
                post.media.forEach { SourceFact(SourceText(it.type, it.type), if (it.archived) ARCHIVED else NOT_ARCHIVED) }
            }
            if (post.relations.isNotEmpty()) {
                SourceHeading(SourceText("Refers to", "Ссылается на"))
                post.relations.forEach {
                    SourceFact(SourceText(it.relationKind, it.relationKind), SourceText(it.targetPostId, it.targetPostId))
                }
            }
            SourceHeading(SourceText("Analysis", "Анализ"))
            SourceAnalysisLink(analysis, onRetryAnalysis, onOpenAnalysis)
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun Bookmark(
    provider: SocialProvider,
    post: SocialPost,
    bookmark: SocialBookmark,
) {
    SourceHeading(SourceText("Bookmark", "Закладка"))
    SourceLine(
        SourceText(
            "${provider.label} does not say when you saved it. These are the times of the scans that saw it.",
            "${provider.label} не сообщает, когда вы её сохранили. Это время обходов, которые её видели.",
        ),
    )
    post.goneText(provider)?.let { SourceLine(it) }
    SourceFact(SourceText("First seen by a scan", "Обход впервые увидел"), bookmark.firstSeenAt.shown())
    SourceFact(SourceText("Last seen by a scan", "Обход видел в последний раз"), bookmark.lastSeenAt.shown())
    bookmark.removedAt?.let { SourceFact(SourceText("Seen as removed", "Обход увидел, что её нет"), it.shown()) }
}

private fun SocialPost.shownText(): SourceText = text?.let { SourceText(it, it) } ?: NO_TEXT

private val SocialProvider.archive get() = SourceText("The archive of $label", "Архив $label")
private val SocialProvider.empty
    get() =
        SourceText(
            "Your archive has no post of $label yet. Save one with the browser extension or by its link.",
            "В вашем архиве пока нет публикаций $label. Сохраните публикацию расширением браузера или по ссылке.",
        )
private val AUTHOR_NOT_CONFIRMED = SourceText("Author, not confirmed", "Автор, не подтверждён")
private val ARCHIVED = SourceText("its file is in the archive", "файл есть в архиве")
private val NOT_ARCHIVED = SourceText("its file is not in the archive", "файла нет в архиве")
private val NOT_OFFERED = SourceText("Your Ratatoskr does not offer this list", "Ваш Ratatoskr не предлагает этот список")
private val NO_SUCH_POST = SourceText("Your archive has no such post.", "В вашем архиве нет такой публикации.")
