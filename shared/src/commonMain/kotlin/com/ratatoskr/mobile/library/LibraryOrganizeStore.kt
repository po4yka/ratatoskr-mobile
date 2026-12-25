package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.identity.Authorization
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface OrganizeCommand {
    data class CreateTag(
        val name: String,
    ) : OrganizeCommand

    data class RenameTag(
        val tagId: String,
        val name: String,
    ) : OrganizeCommand

    data class DeleteTag(
        val tagId: String,
    ) : OrganizeCommand

    data class CreateCollection(
        val name: String,
    ) : OrganizeCommand

    data class RenameCollection(
        val collectionId: String,
        val name: String,
    ) : OrganizeCommand

    data class DeleteCollection(
        val collectionId: String,
    ) : OrganizeCommand

    data class AddToCollection(
        val collectionId: String,
        val analysisId: String,
    ) : OrganizeCommand

    data class RemoveFromCollection(
        val collectionId: String,
        val analysisId: String,
    ) : OrganizeCommand
}

data class OrganizeState(
    val running: OrganizeCommand? = null,
    val completed: OrganizeCommand? = null,
    val failure: LibraryMutationError? = null,
)

/** Changes tags and collections, one change at a time. The lists change only after Platform confirmed it. */
class LibraryOrganizeStore(
    private val requests: LibraryContentRequests,
    private val access: StateFlow<LibraryAccess>,
    private val scope: CoroutineScope,
    private val onChanged: (OrganizeCommand) -> Unit,
) {
    private val mutableState = MutableStateFlow(OrganizeState())
    val state: StateFlow<OrganizeState> = mutableState.asStateFlow()

    fun run(command: OrganizeCommand) {
        if (mutableState.value.running != null) return
        if (access.value !is LibraryAccess.Available) {
            mutableState.value = OrganizeState(failure = LibraryMutationError.Unavailable)
            return
        }
        val request = command.request()
        if (request == null) {
            mutableState.value = OrganizeState(failure = LibraryMutationError.InvalidName)
            return
        }
        mutableState.value = OrganizeState(running = command)
        scope.launch {
            val result = requests.call(request)
            val confirmed = result is LibraryRepositoryResult.Success
            mutableState.value =
                OrganizeState(completed = command.takeIf { confirmed }, failure = result.mutationError())
            // A missing tag, collection or analysis means that the list on the screen is out of date.
            if (confirmed || result == LibraryRepositoryResult.NotFoundOrNotOwned) onChanged(command)
        }
    }

    /** Forgets the last outcome. A change that is under way still ends, and nothing starts beside it. */
    fun clear() {
        mutableState.update { OrganizeState(running = it.running) }
    }
}

private typealias OrganizeRequest = suspend PlatformLibraryContentApi.(Authorization) -> PlatformLibraryResult<*>

/** Null when the name of the command cannot be sent. */
private fun OrganizeCommand.request(): OrganizeRequest? =
    when (this) {
        is OrganizeCommand.CreateTag -> tagName(name)?.let { valid -> { createTag(it, valid) } }
        is OrganizeCommand.RenameTag -> tagName(name)?.let { valid -> { renameTag(it, tagId, valid) } }
        is OrganizeCommand.DeleteTag -> {
            { deleteTag(it, tagId) }
        }
        is OrganizeCommand.CreateCollection -> collectionName(name)?.let { valid -> { createCollection(it, valid) } }
        is OrganizeCommand.RenameCollection ->
            collectionName(name)?.let { valid -> { renameCollection(it, collectionId, valid) } }
        is OrganizeCommand.DeleteCollection -> {
            { deleteCollection(it, collectionId) }
        }
        is OrganizeCommand.AddToCollection -> {
            { setCollectionItem(it, collectionId, analysisId, included = true) }
        }
        is OrganizeCommand.RemoveFromCollection -> {
            { setCollectionItem(it, collectionId, analysisId, included = false) }
        }
    }

internal fun tagName(raw: String): String? = libraryName(raw, maximum = 128)

private fun collectionName(raw: String): String? = libraryName(raw, maximum = 256)

/** Platform counts Unicode scalars, so a surrogate pair counts once. */
private fun libraryName(
    raw: String,
    maximum: Int,
): String? =
    raw.trim().takeIf { name ->
        name.isNotEmpty() && '\u0000' !in name && name.count { !it.isLowSurrogate() } <= maximum
    }
