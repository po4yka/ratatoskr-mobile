package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.api.generated.model.OperationList
import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.api.generated.model.OperationSummary
import com.ratatoskr.mobile.api.generated.model.OperationView
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

sealed interface OperationRepositoryResult<out T> {
    data class Success<T>(
        val value: T,
    ) : OperationRepositoryResult<T>

    data object Unauthorized : OperationRepositoryResult<Nothing>

    data object NotFoundOrNotOwned : OperationRepositoryResult<Nothing>

    data class Unavailable(
        val retryable: Boolean,
    ) : OperationRepositoryResult<Nothing>
}

interface OperationStatusRepository {
    suspend fun list(cursor: String? = null): OperationRepositoryResult<OperationList>

    suspend fun read(operationId: String): OperationRepositoryResult<OperationView>

    suspend fun cancel(operationId: String): OperationRepositoryResult<OperationCancelOutcome>
}

fun interface OperationPollingDelay {
    suspend fun wait(duration: Duration)
}

data class OperationPresentation(
    val operationId: String,
    val kind: String,
    val status: OperationStatus,
    val statusChangedAt: Instant,
    val progressPercent: Int?,
    val stage: String?,
    val warningCount: Int,
    val errorCount: Int,
    val resultCount: Int,
    val cancellable: Boolean = false,
    val problemCodes: List<String> = emptyList(),
    val analysisId: String? = null,
)

/** What the user knows about the request to stop the visible operation. */
enum class OperationCancellation {
    None,
    Sending,
    Requested,
    NotPossible,
    Failed,
}

sealed interface OperationListState {
    data object Idle : OperationListState

    data object Loading : OperationListState

    data object Empty : OperationListState

    data class Content(
        val operations: List<OperationPresentation>,
    ) : OperationListState

    data object Offline : OperationListState

    data object RePairingRequired : OperationListState

    data class Failed(
        val canRetry: Boolean,
    ) : OperationListState
}

sealed interface OperationDetailState {
    data object Idle : OperationDetailState

    data object Loading : OperationDetailState

    data class Content(
        val operation: OperationPresentation,
        val cancellation: OperationCancellation = OperationCancellation.None,
    ) : OperationDetailState

    data object Offline : OperationDetailState

    data object RePairingRequired : OperationDetailState

    data object NotFoundOrNotOwned : OperationDetailState

    data class Failed(
        val requiresManualRetry: Boolean,
    ) : OperationDetailState
}

class OperationListStore(
    private val repository: OperationStatusRepository,
    private val scope: CoroutineScope,
    private val loadUnsent: suspend () -> List<UnsentCapture> = { emptyList() },
) {
    private val mutableUnsent = MutableStateFlow<List<UnsentCapture>>(emptyList())
    val unsent: StateFlow<List<UnsentCapture>> = mutableUnsent.asStateFlow()
    private val mutableState = MutableStateFlow<OperationListState>(OperationListState.Idle)
    val state: StateFlow<OperationListState> = mutableState.asStateFlow()

    fun refresh() {
        if (mutableState.value == OperationListState.Loading) return
        mutableState.value = OperationListState.Loading
        scope.launch {
            mutableUnsent.value = loadUnsent()
            mutableState.value =
                when (val result = repository.list()) {
                    is OperationRepositoryResult.Success -> {
                        val rows = result.value.operations.map { it.presentation() }
                        if (rows.isEmpty()) OperationListState.Empty else OperationListState.Content(rows)
                    }
                    OperationRepositoryResult.Unauthorized -> OperationListState.RePairingRequired
                    OperationRepositoryResult.NotFoundOrNotOwned -> OperationListState.Failed(canRetry = false)
                    is OperationRepositoryResult.Unavailable ->
                        if (result.retryable) OperationListState.Offline else OperationListState.Failed(canRetry = true)
                }
        }
    }
}

/**
 * One operation, read again while it is visible. The answers to a read and to a request to stop come on other
 * threads than the questions, so each one changes what is on the screen in one step.
 */
class OperationDetailStore(
    val operationId: String,
    private val repository: OperationStatusRepository,
    private val scope: CoroutineScope,
    private val pollingDelay: OperationPollingDelay,
    private val failureCap: Int = 3,
) {
    private val mutableState = MutableStateFlow<OperationDetailState>(OperationDetailState.Idle)
    val state: StateFlow<OperationDetailState> = mutableState.asStateFlow()
    private var visible = false
    private var pollingJob: Job? = null
    private var consecutiveFailures = 0

    @Volatile private var cancellation = OperationCancellation.None

    /** Another one for each start of the reads, and when they end. */
    @Volatile private var reading = Any()

    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        if (visible) startPolling() else pollingJob?.cancel()
    }

    fun retry() {
        consecutiveFailures = 0
        pollingJob?.cancel()
        startPolling(force = true)
    }

    /** Asks Platform to stop the visible operation. The status changes only when Platform reports it. */
    fun cancel() {
        val current = mutableState.value as? OperationDetailState.Content ?: return
        if (!current.operation.cancellable || cancellation.isPending()) return
        showCancellation(OperationCancellation.Sending)
        scope.launch {
            val result = repository.cancel(operationId)
            val outcome =
                when (result) {
                    is OperationRepositoryResult.Success ->
                        when (result.value) {
                            OperationCancelOutcome.Requested -> OperationCancellation.Requested
                            OperationCancelOutcome.AlreadyFinished -> OperationCancellation.None
                            OperationCancelOutcome.NotCancellable -> OperationCancellation.NotPossible
                        }
                    OperationRepositoryResult.Unauthorized -> {
                        end(OperationDetailState.RePairingRequired)
                        return@launch
                    }
                    OperationRepositoryResult.NotFoundOrNotOwned -> {
                        end(OperationDetailState.NotFoundOrNotOwned)
                        return@launch
                    }
                    is OperationRepositoryResult.Unavailable -> OperationCancellation.Failed
                }
            showCancellation(outcome)
        }
    }

    private fun end(state: OperationDetailState) {
        reading = Any()
        pollingJob?.cancel()
        cancellation = OperationCancellation.None
        mutableState.value = state
    }

    private fun showCancellation(cancellation: OperationCancellation) {
        this.cancellation = cancellation
        mutableState.update { if (it is OperationDetailState.Content) content(it.operation) else it }
    }

    /** The newest of both. A stage changes also without the status, and nothing but the results after the end. */
    private fun OperationPresentation.after(shown: OperationPresentation?): OperationPresentation =
        when {
            shown == null -> this
            shown.status.isTerminal() ->
                if (status == shown.status) copy(stage = shown.stage, progressPercent = shown.progressPercent) else shown
            statusChangedAt < shown.statusChangedAt -> shown
            else -> this
        }

    private fun content(operation: OperationPresentation) =
        OperationDetailState.Content(
            operation,
            if (operation.status.isTerminal()) OperationCancellation.None else cancellation,
        )

    private fun show(
        asked: Any,
        state: OperationDetailState,
    ) = mutableState.update { if (asked === reading) state else it }

    private fun startPolling(force: Boolean = false) {
        if (!visible && !force) return
        if (pollingJob?.isActive == true) return
        val asked = Any()
        reading = asked
        pollingJob =
            scope.launch {
                mutableState.update {
                    if (asked === reading && it !is OperationDetailState.Content) OperationDetailState.Loading else it
                }
                while (visible || force) {
                    when (val result = repository.read(operationId)) {
                        is OperationRepositoryResult.Success -> {
                            consecutiveFailures = 0
                            val candidate = result.value.presentation()
                            mutableState.update { current ->
                                val shown = (current as? OperationDetailState.Content)?.operation
                                if (asked !== reading) current else content(candidate.after(shown))
                            }
                            val visibleOperation =
                                (mutableState.value as? OperationDetailState.Content)?.operation
                            if (visibleOperation?.status?.isTerminal() == true) break
                        }
                        OperationRepositoryResult.Unauthorized -> {
                            show(asked, OperationDetailState.RePairingRequired)
                            break
                        }
                        OperationRepositoryResult.NotFoundOrNotOwned -> {
                            show(asked, OperationDetailState.NotFoundOrNotOwned)
                            break
                        }
                        is OperationRepositoryResult.Unavailable -> {
                            consecutiveFailures += 1
                            if (consecutiveFailures >= failureCap || !result.retryable) {
                                show(asked, OperationDetailState.Failed(requiresManualRetry = true))
                                break
                            }
                            show(asked, OperationDetailState.Offline)
                        }
                    }
                    pollingDelay.wait(POLL_INTERVAL)
                    if (force) break
                }
            }
    }

    private companion object {
        val POLL_INTERVAL = 2.seconds
    }
}

class AuthorizedOperationStatusRepository(
    private val api: PlatformOperationsApi,
    private val authorizedRequests: AuthorizedRequestExecutor,
) : OperationStatusRepository {
    override suspend fun list(cursor: String?): OperationRepositoryResult<OperationList> =
        execute { authorization -> api.list(authorization, cursor) }

    override suspend fun read(operationId: String): OperationRepositoryResult<OperationView> =
        execute { authorization -> api.read(authorization, operationId) }

    override suspend fun cancel(operationId: String): OperationRepositoryResult<OperationCancelOutcome> =
        execute { authorization -> api.cancel(authorization, operationId) }

    private suspend fun <T> execute(
        request: suspend (com.ratatoskr.mobile.identity.Authorization) -> PlatformOperationsResult<T>,
    ): OperationRepositoryResult<T> =
        when (
            val result =
                authorizedRequests.execute { authorization ->
                    when (val response = request(authorization)) {
                        PlatformOperationsResult.Unauthorized -> AuthorizedResult.Unauthorized
                        else -> AuthorizedResult.Success(response)
                    }
                }
        ) {
            is AuthorizedResult.Success -> result.value.repositoryResult()
            AuthorizedResult.Unauthorized -> OperationRepositoryResult.Unauthorized
            is AuthorizedResult.Failure -> OperationRepositoryResult.Unavailable(result.retryable)
        }

    private fun <T> PlatformOperationsResult<T>.repositoryResult(): OperationRepositoryResult<T> =
        when (this) {
            is PlatformOperationsResult.Success -> OperationRepositoryResult.Success(value)
            PlatformOperationsResult.Unauthorized -> OperationRepositoryResult.Unauthorized
            PlatformOperationsResult.NotFoundOrNotOwned -> OperationRepositoryResult.NotFoundOrNotOwned
            is PlatformOperationsResult.Unavailable -> OperationRepositoryResult.Unavailable(retryable)
        }
}

private fun OperationSummary.presentation() =
    OperationPresentation(
        operationId = operationId,
        kind = kind,
        status = status,
        statusChangedAt = statusChangedAt,
        progressPercent = progressPercent,
        stage = stage,
        warningCount = 0,
        errorCount = 0,
        resultCount = 0,
    )

private fun OperationView.presentation() =
    OperationPresentation(
        operationId = operationId,
        kind = kind,
        status = status,
        statusChangedAt = statusChangedAt,
        progressPercent = progressPercent,
        stage = stage,
        warningCount = warnings?.size ?: 0,
        errorCount = errors?.size ?: 0,
        resultCount = results?.size ?: 0,
        cancellable = cancellable && !status.isTerminal(),
        problemCodes = (errors.orEmpty().map { it.code } + warnings.orEmpty().map { it.code }).distinct(),
        analysisId =
            results.orEmpty().firstNotNullOfOrNull { result ->
                if (result.resultKind == ANALYSIS_RESULT) ANALYSIS_TARGET.matchEntire(result.target)?.groupValues?.get(1) else null
            },
    )

private const val ANALYSIS_RESULT = "knowledge.analysis"
private val ANALYSIS_TARGET =
    Regex("^analysis:([0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})$")

private fun OperationCancellation.isPending() = this == OperationCancellation.Sending || this == OperationCancellation.Requested

private fun OperationStatus.isTerminal(): Boolean =
    this == OperationStatus.SUCCEEDED ||
        this == OperationStatus.PARTIALLY_SUCCEEDED ||
        this == OperationStatus.FAILED ||
        this == OperationStatus.CANCELLED
