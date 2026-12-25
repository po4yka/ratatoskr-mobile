package com.ratatoskr.mobile.github

import com.ratatoskr.mobile.identity.GithubServiceCapability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

sealed interface GithubAccess {
    data object PairingRequired : GithubAccess

    data object CapabilityUnavailable : GithubAccess

    data class Available(
        val capability: GithubServiceCapability,
    ) : GithubAccess
}

data class GithubActionIdentity(
    val confirmationEvidenceRef: String,
    val idempotencyKey: String,
)

fun interface GithubActionIdentityFactory {
    fun create(): GithubActionIdentity
}

data class GithubPreviewFingerprint(
    val target: GithubRepositoryTarget,
    val accountRef: String?,
    val availableActions: Set<GithubActionMode>,
    val capabilityActions: Set<GithubActionMode>,
)

data class GithubPendingConfirmation(
    val mode: GithubActionMode,
    val title: String,
    val disclosure: String,
    val fingerprint: GithubPreviewFingerprint,
)

enum class GithubDetailFailure {
    Unavailable,
    InvalidResponse,
}

sealed interface GithubDetailState {
    data object Idle : GithubDetailState

    /** Names the repository, so that the answer for one cannot take the place of the wait for another. */
    data class Loading(
        val canonicalUrl: String,
    ) : GithubDetailState

    data object RePairingRequired : GithubDetailState

    data class Failed(
        val failure: GithubDetailFailure,
        val canRetry: Boolean,
    ) : GithubDetailState

    data class Content(
        val preview: GithubRepositoryPreview,
        val actions: Set<GithubActionMode>,
        val pending: GithubPendingConfirmation? = null,
        val result: GithubActionPresentation? = null,
        val submitting: Boolean = false,
        val outcomeUnknown: Boolean = false,
        val uncertainRetryAvailable: Boolean = false,
    ) : GithubDetailState
}

/**
 * One repository and the actions on it. Answers come on other threads than the questions, so an answer is compared
 * with the last question in the same step that shows it.
 */
class GithubDetailStore(
    private val repository: GithubRepository,
    private val access: StateFlow<GithubAccess>,
    private val identityFactory: GithubActionIdentityFactory,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<GithubDetailState>(GithubDetailState.Idle)
    val state: StateFlow<GithubDetailState> = mutableState.asStateFlow()

    /** Another one for each opening, and when the access ends. */
    @Volatile private var opening = Any()

    /** The last action that was sent. Its answer may show, and after an uncertain one it can be sent again. */
    @Volatile private var sent: SentAction? = null

    init {
        scope.launch {
            access.collectLatest(::applyAccess)
        }
    }

    fun load(canonicalUrl: String) {
        val asked = Any()
        opening = asked
        val currentAccess = access.value
        if (currentAccess !is GithubAccess.Available) {
            applyAccess(currentAccess)
            return
        }
        mutableState.value = GithubDetailState.Loading(canonicalUrl)
        scope.launch {
            val result = repository.preview(canonicalUrl)
            mutableState.update { current ->
                if (asked !== opening) return@update current
                when (val now = access.value) {
                    GithubAccess.PairingRequired -> GithubDetailState.RePairingRequired
                    GithubAccess.CapabilityUnavailable ->
                        GithubDetailState.Failed(GithubDetailFailure.Unavailable, canRetry = false)
                    is GithubAccess.Available -> result.toState(canonicalUrl, now.capability)
                }
            }
        }
    }

    fun select(mode: GithubActionMode) {
        val current = mutableState.value as? GithubDetailState.Content ?: return
        if (current.submitting || mode !in current.actions) return
        val fingerprint = current.fingerprint() ?: return
        if (mode == GithubActionMode.Metadata) {
            val action = SentAction(current.request(mode, identityFactory.create()), fingerprint)
            if (!submit(current, action)) select(mode)
            return
        }
        if (mode == GithubActionMode.Star && current.preview.accountRef == null) return
        val disclosure =
            when (mode) {
                GithubActionMode.Track ->
                    "Ratatoskr will request desired backup tracking for ${current.preview.target.fullName}. " +
                        "This is not a completed backup and does not perform a GitHub write."
                GithubActionMode.Star ->
                    "For ${current.preview.target.fullName}, Ratatoskr will use ${current.preview.accountRef} for an " +
                        "external GitHub star, update metadata, and request desired backup tracking."
                GithubActionMode.Metadata -> return
            }
        val asking =
            current.copy(
                pending =
                    GithubPendingConfirmation(
                        mode = mode,
                        title = if (mode == GithubActionMode.Star) "Confirm GitHub star" else "Confirm tracking",
                        disclosure = disclosure,
                        fingerprint = fingerprint,
                    ),
                result = null,
                outcomeUnknown = false,
                uncertainRetryAvailable = false,
            )
        if (!mutableState.compareAndSet(current, asking)) select(mode)
    }

    fun confirm(pending: GithubPendingConfirmation) {
        val current = mutableState.value as? GithubDetailState.Content ?: return
        if (current.submitting || current.pending != pending || current.fingerprint() != pending.fingerprint) return
        val action = SentAction(current.request(pending.mode, identityFactory.create()), pending.fingerprint)
        if (!submit(current, action)) confirm(pending)
    }

    fun cancel(pending: GithubPendingConfirmation) =
        mutableState.update { current ->
            if (current is GithubDetailState.Content && current.pending == pending) current.copy(pending = null) else current
        }

    fun retryUncertain() {
        val current = mutableState.value as? GithubDetailState.Content ?: return
        val uncertain = sent ?: return
        if (!current.outcomeUnknown || !current.uncertainRetryAvailable) return
        if (current.fingerprint() != uncertain.fingerprint) {
            if (!mutableState.compareAndSet(current, current.copy(uncertainRetryAvailable = false))) retryUncertain()
            return
        }
        if (!submit(current, SentAction(uncertain.request, uncertain.fingerprint))) retryUncertain()
    }

    /** False when [current] is not on the screen any more. Then nothing is sent, and the caller looks again. */
    private fun submit(
        current: GithubDetailState.Content,
        action: SentAction,
    ): Boolean {
        val before = sent
        sent = action
        val submitting =
            current.copy(
                pending = null,
                result = null,
                submitting = true,
                outcomeUnknown = false,
                uncertainRetryAvailable = false,
            )
        if (!mutableState.compareAndSet(current, submitting)) {
            sent = before
            return false
        }
        scope.launch {
            val response = repository.action(action.request)
            mutableState.update { latest ->
                if (sent !== action || latest !is GithubDetailState.Content || latest.preview != current.preview) {
                    return@update latest
                }
                when (response) {
                    is GithubRepositoryResult.Success -> latest.copy(result = response.value.present(), submitting = false)
                    GithubRepositoryResult.Unauthorized -> GithubDetailState.RePairingRequired
                    GithubRepositoryResult.InvalidResponse ->
                        GithubDetailState.Failed(GithubDetailFailure.InvalidResponse, canRetry = false)
                    is GithubRepositoryResult.Unavailable ->
                        if (response.outcomeUnknown) {
                            latest.copy(
                                submitting = false,
                                outcomeUnknown = true,
                                uncertainRetryAvailable = latest.actions.isNotEmpty(),
                            )
                        } else {
                            GithubDetailState.Failed(GithubDetailFailure.Unavailable, response.retryable)
                        }
                }
            }
        }
        return true
    }

    private fun GithubRepositoryResult<GithubRepositoryPreview>.toState(
        requestedUrl: String,
        capability: GithubServiceCapability,
    ): GithubDetailState =
        when (this) {
            is GithubRepositoryResult.Success -> value.toContent(requestedUrl, capability)
            GithubRepositoryResult.Unauthorized -> GithubDetailState.RePairingRequired
            GithubRepositoryResult.InvalidResponse ->
                GithubDetailState.Failed(GithubDetailFailure.InvalidResponse, canRetry = false)
            is GithubRepositoryResult.Unavailable ->
                GithubDetailState.Failed(GithubDetailFailure.Unavailable, retryable)
        }

    private fun GithubRepositoryPreview.toContent(
        requestedUrl: String,
        capability: GithubServiceCapability,
    ): GithubDetailState {
        if (
            target.canonicalUrl != requestedUrl ||
            !capability.repositoryPreview ||
            !capability.actions.containsAll(availableActions) ||
            (GithubActionMode.Star in availableActions && accountRef == null)
        ) {
            return GithubDetailState.Failed(GithubDetailFailure.InvalidResponse, canRetry = false)
        }
        return GithubDetailState.Content(this, availableActions)
    }

    private fun applyAccess(currentAccess: GithubAccess) {
        when (currentAccess) {
            GithubAccess.PairingRequired -> {
                opening = Any()
                sent = null
                mutableState.value = GithubDetailState.RePairingRequired
            }
            GithubAccess.CapabilityUnavailable -> {
                opening = Any()
                mutableState.update { it.withoutActions(GithubDetailFailure.Unavailable) }
            }
            is GithubAccess.Available ->
                mutableState.update { current ->
                    if (current is GithubDetailState.Content) current.with(currentAccess.capability) else current
                }
        }
    }

    private fun GithubDetailState.Content.with(capability: GithubServiceCapability): GithubDetailState {
        if (!capability.repositoryPreview || !capability.actions.containsAll(preview.availableActions)) {
            return withoutActions(GithubDetailFailure.InvalidResponse)
        }
        val fingerprint =
            GithubPreviewFingerprint(
                preview.target,
                preview.accountRef,
                preview.availableActions,
                capability.actions,
            )
        return copy(
            actions = preview.availableActions,
            pending = pending?.takeIf { it.fingerprint == fingerprint },
            uncertainRetryAvailable = uncertainRetryAvailable && sent?.fingerprint == fingerprint,
        )
    }

    /** The answer of an action that was sent stays on the screen. Everything else ends with the capability. */
    private fun GithubDetailState.withoutActions(failure: GithubDetailFailure): GithubDetailState =
        if (this is GithubDetailState.Content && (submitting || result != null)) {
            copy(actions = emptySet(), pending = null)
        } else {
            GithubDetailState.Failed(failure, canRetry = false)
        }

    private fun GithubDetailState.Content.fingerprint(): GithubPreviewFingerprint? {
        val capability = (access.value as? GithubAccess.Available)?.capability ?: return null
        return GithubPreviewFingerprint(preview.target, preview.accountRef, preview.availableActions, capability.actions)
    }

    private fun GithubDetailState.Content.request(
        mode: GithubActionMode,
        identity: GithubActionIdentity,
    ): GithubActionRequest =
        GithubActionRequest(
            mode = mode,
            target = preview.target,
            accountRef = preview.accountRef.takeIf { mode == GithubActionMode.Star },
            confirmationEvidenceRef = identity.confirmationEvidenceRef,
            idempotencyKey = identity.idempotencyKey,
        )

    /** Compared by identity, so that a repeated request still counts as a new one. */
    private class SentAction(
        val request: GithubActionRequest,
        val fingerprint: GithubPreviewFingerprint,
    )
}

class GithubApplicationGraph(
    repository: GithubRepository,
    access: StateFlow<GithubAccess>,
    scope: CoroutineScope,
    identityFactory: GithubActionIdentityFactory,
) {
    val detailStore = GithubDetailStore(repository, access, identityFactory, scope)
}
