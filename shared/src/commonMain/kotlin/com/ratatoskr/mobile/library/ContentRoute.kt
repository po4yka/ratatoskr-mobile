package com.ratatoskr.mobile.library

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object LibraryListRoute : NavKey

@Serializable
data object LibrarySearchRoute : NavKey

@Serializable
data object LibraryTagsRoute : NavKey

@Serializable
data class LibraryTagItemsRoute(
    val tagId: String,
    val name: String,
) : NavKey

@Serializable
data object LibraryCollectionsRoute : NavKey

@Serializable
data class ArticleReaderRoute(
    val analysisId: String,
) : NavKey

@Serializable
data class CollectionRoute(
    val collectionId: String,
) : NavKey

@Serializable
data class RepositoryRoute(
    val owner: String,
    val repository: String,
) : NavKey

data class ContentLinkConfiguration(
    val httpsHosts: Set<String> = emptySet(),
)

sealed interface ContentRouteResult {
    data class Accepted(
        val route: NavKey,
    ) : ContentRouteResult

    data object Invalid : ContentRouteResult
}

fun ContentRouteResult.routeIdOrNull(): String? =
    when (this) {
        is ContentRouteResult.Accepted ->
            when (val destination = route) {
                is ArticleReaderRoute -> destination.analysisId
                is CollectionRoute -> destination.collectionId
                is RepositoryRoute -> "${destination.owner}/${destination.repository}"
                else -> null
            }
        ContentRouteResult.Invalid -> null
    }

object ContentRouteTable {
    fun parse(
        value: String,
        configuration: ContentLinkConfiguration = ContentLinkConfiguration(),
    ): ContentRouteResult {
        ARTICLE.matchEntire(value)?.let { match ->
            return ContentRouteResult.Accepted(ArticleReaderRoute(match.groupValues[1]))
        }
        configuration.httpsHosts
            .asSequence()
            .filter(HOST::matches)
            .forEach { host ->
                Regex("^https://${Regex.escape(host)}/analyses/$CANONICAL_UUID$")
                    .matchEntire(value)
                    ?.let { return ContentRouteResult.Accepted(ArticleReaderRoute(it.groupValues[1])) }
                Regex("^https://${Regex.escape(host)}/collections/$CANONICAL_UUID$")
                    .matchEntire(value)
                    ?.let { return ContentRouteResult.Accepted(CollectionRoute(it.groupValues[1])) }
                Regex("^https://${Regex.escape(host)}/repos/($REPOSITORY_OWNER)/($REPOSITORY_NAME)$")
                    .matchEntire(value)
                    ?.let { return ContentRouteResult.Accepted(RepositoryRoute(it.groupValues[1], it.groupValues[2])) }
            }
        return ContentRouteResult.Invalid
    }

    private const val CANONICAL_UUID =
        "([0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})"
    private const val REPOSITORY_OWNER = "[a-z0-9](?:[a-z0-9-]{0,37}[a-z0-9])?"
    private const val REPOSITORY_NAME = "[a-z0-9](?:[a-z0-9._-]{0,98}[a-z0-9])?"
    private val HOST = Regex("^[a-z0-9](?:[a-z0-9.-]{0,251}[a-z0-9])?$")
    private val ARTICLE = Regex("^ratatoskr://library/analyses/$CANONICAL_UUID$")
}
