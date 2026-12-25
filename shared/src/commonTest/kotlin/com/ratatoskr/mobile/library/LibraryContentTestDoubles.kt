package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryCollection
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItemPage
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionPage
import com.ratatoskr.mobile.api.generated.model.LibraryFavorite
import com.ratatoskr.mobile.api.generated.model.LibraryPage
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.LibraryTagPage
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.api.generated.model.ReadStateResource
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult

internal fun libraryAnalysisJson(
    id: String = LIBRARY_ANALYSIS,
    version: String = "article_v1",
    result: String = """{"summary":"Summary","key_points":[]}""",
    title: String = "Title",
) =
    """{"analysis_id":"$id","family":"article","contract_version":"$version","provider":"p","model":"m","document_id":"opaque document","title":"$title","source_url":"https://example.test/a","analyzed_at":"2026-08-29T00:00:00Z","result":$result,"citations":[],"tags":[{"tag_id":"$LIBRARY_TAG","name":"Own"}],"read_state":"unread","favorite":false}"""

internal const val LIBRARY_ANALYSIS = "00000000-0000-4000-8000-000000000001"
internal const val LIBRARY_TAG = "00000000-0000-4000-8000-0000000000a1"
internal const val LIBRARY_TAG_2 = "00000000-0000-4000-8000-0000000000a2"
internal const val LIBRARY_COLLECTION = "00000000-0000-4000-8000-0000000000c1"

internal object SyntheticAuthorization : AuthorizedRequestExecutor {
    override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
        request(Authorization("https://platform.example.test", "access-token"))
}

/** Answers each call from [answers] by its text, and records the calls. An unexpected call fails the test. */
internal class ScriptedLibraryContentApi(
    private val answers: MutableMap<String, suspend () -> PlatformLibraryResult<*>> = mutableMapOf(),
) : PlatformLibraryContentApi {
    val calls = mutableListOf<String>()

    fun answer(
        call: String,
        result: suspend () -> PlatformLibraryResult<*>,
    ) {
        answers[call] = result
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> reply(call: String): PlatformLibraryResult<T> {
        calls += call
        return (answers[call] ?: error("unexpected call $call"))() as PlatformLibraryResult<T>
    }

    override suspend fun analysis(
        authorization: Authorization,
        analysisId: String,
    ): PlatformLibraryResult<LibraryAnalysis> = reply("analysis")

    override suspend fun document(
        authorization: Authorization,
        analysisId: String,
        offset: Long,
    ): PlatformLibraryResult<LibraryDocument> = reply("document $offset")

    override suspend fun replaceFavorite(
        authorization: Authorization,
        analysisId: String,
        favorite: Boolean,
    ): PlatformLibraryResult<LibraryFavorite> = reply("favorite $favorite")

    override suspend fun tags(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryTagPage> = reply("tags $offset")

    override suspend fun createTag(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryTag> = reply("create tag $name")

    override suspend fun renameTag(
        authorization: Authorization,
        tagId: String,
        name: String,
    ): PlatformLibraryResult<Unit> = reply("rename tag $name")

    override suspend fun deleteTag(
        authorization: Authorization,
        tagId: String,
    ): PlatformLibraryResult<Unit> = reply("delete tag")

    override suspend fun tagItems(
        authorization: Authorization,
        tagId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryPage> = reply("tag items $offset")

    override suspend fun setTag(
        authorization: Authorization,
        analysisId: String,
        tagId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit> = reply("set tag $tagId $included")

    override suspend fun collections(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionPage> = reply("collections $offset")

    override suspend fun createCollection(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryCollection> = reply("create collection $name")

    override suspend fun renameCollection(
        authorization: Authorization,
        collectionId: String,
        name: String,
    ): PlatformLibraryResult<Unit> = reply("rename collection $name")

    override suspend fun deleteCollection(
        authorization: Authorization,
        collectionId: String,
    ): PlatformLibraryResult<Unit> = reply("delete collection")

    override suspend fun collectionItems(
        authorization: Authorization,
        collectionId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionItemPage> = reply("collection items $offset")

    override suspend fun setCollectionItem(
        authorization: Authorization,
        collectionId: String,
        analysisId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit> = reply("set collection item $included")
}

internal class ReadStateOnlyRepository(
    private val result: LibraryRepositoryResult<ReadStateResource> =
        LibraryRepositoryResult.Success(ReadStateResource(ReadState.READ)),
) : LibraryRepository {
    override suspend fun recent(): LibraryRepositoryResult<LibraryPage> = error("not used")

    override suspend fun replaceReadState(
        analysisId: String,
        readState: ReadState,
    ): LibraryRepositoryResult<ReadStateResource> = result
}
