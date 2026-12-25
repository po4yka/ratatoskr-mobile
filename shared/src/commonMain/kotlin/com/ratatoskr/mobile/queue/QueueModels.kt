package com.ratatoskr.mobile.queue

import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.api.generated.model.OperationView
import com.ratatoskr.mobile.capture.CaptureCodec
import com.ratatoskr.mobile.capture.CaptureFile
import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.capture.CaptureRequest
import com.ratatoskr.mobile.transfer.UploadCheckpoint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Serializable
enum class QueueState {
    Queued,
    InFlight,
    RetryWait,
    AuthRequired,
    PermanentFailure,
    Accepted,
    Tracking,
    Completed,
    ResolutionConflict,
    Cancelled,
}

@Serializable
enum class QueueFailure {
    Connectivity,
    ServerUnavailable,
    RateLimited,
    Authentication,
    Validation,
    Policy,
    Size,
    LocalFile,
    UnsupportedFile,
    ServerStorageFull,
    InvalidResponse,
}

@Serializable
data class OperationProjection(
    val operationId: String,
    val status: OperationStatus,
    val retryable: Boolean,
    val progressPercent: Int?,
    val stage: String?,
    val statusChangedAt: Instant,
    val terminatedAt: Instant?,
    val warningCount: Int,
    val errorCount: Int,
    val resultCount: Int,
)

object OperationProjector {
    fun apply(
        current: OperationProjection?,
        expectedOperationId: String,
        snapshot: OperationView,
    ): QueueResult<OperationProjection> {
        if (snapshot.operationId != expectedOperationId) {
            return QueueResult.Failure(QueueRejection.OperationMismatch)
        }
        val terminal = snapshot.status.isTerminal()
        if (snapshot.statusChangedAt < snapshot.acceptedAt || terminal != (snapshot.terminatedAt != null)) {
            return QueueResult.Failure(QueueRejection.ProjectionConflict)
        }
        if (current != null) {
            if (snapshot.statusChangedAt < current.statusChangedAt) return QueueResult.Success(current)
            if (snapshot.statusChangedAt == current.statusChangedAt) {
                return if (snapshot.status == current.status) {
                    QueueResult.Success(current)
                } else {
                    QueueResult.Failure(QueueRejection.ProjectionConflict)
                }
            }
            if (current.status.isTerminal()) return QueueResult.Success(current)
        }
        return QueueResult.Success(
            OperationProjection(
                operationId = snapshot.operationId,
                status = snapshot.status,
                retryable = snapshot.retryable,
                progressPercent = snapshot.progressPercent,
                stage = snapshot.stage,
                statusChangedAt = snapshot.statusChangedAt,
                terminatedAt = snapshot.terminatedAt,
                warningCount = snapshot.warnings?.size ?: 0,
                errorCount = snapshot.errors?.size ?: 0,
                resultCount = snapshot.results?.size ?: 0,
            ),
        )
    }

    private fun OperationStatus.isTerminal() =
        this == OperationStatus.SUCCEEDED ||
            this == OperationStatus.PARTIALLY_SUCCEEDED ||
            this == OperationStatus.FAILED ||
            this == OperationStatus.CANCELLED
}

@Serializable
data class QueueRecord(
    val localId: String,
    val idempotencyKey: String,
    val requestFingerprint: String,
    val request: CaptureRequest,
    val state: QueueState,
    val attemptCount: Int = 0,
    val nextEligibleAt: Instant,
    /** The time that the server named with the last failure. */
    val serverRetryAt: Instant? = null,
    val claimToken: String? = null,
    val leaseExpiresAt: Instant? = null,
    val failure: QueueFailure? = null,
    val operationId: String? = null,
    val conflictingOperationId: String? = null,
    val projection: OperationProjection? = null,
    val failedAt: Instant? = null,
    @Transient val uploadCheckpoint: UploadCheckpoint? = null,
) {
    /**
     * An accepted operation has the whole file. A capture that failed for good keeps it for the
     * retention time, which starts at [failedAt].
     */
    val stagedArtifactReclaimable: Boolean
        get() =
            request.payload is CapturePayload.FileReference &&
                (operationId != null || state == QueueState.PermanentFailure || state == QueueState.Cancelled)
}

/** What a capture sends. Platform offers the two on their own, so the queue can take one without the other. */
enum class CaptureKind {
    Link,
    File,
}

data class QueueClaim(
    val record: QueueRecord,
    val token: String,
)

data class QueueLimits(
    val maxUnfinishedRecords: Int = 500,
    val maxInlinePayloadBytes: Int = 10 * 1024 * 1024,
    val maxTextBytes: Int = 100 * 1024,
    val maxUrlLength: Int = 2048,
    val maxStagedFileBytes: Long = CaptureFile.MAX_BYTES,
)

data class RetryPolicy(
    val baseDelay: Duration = 30.seconds,
    val maxDelay: Duration = 6.hours,
    val maxServerDelay: Duration = 24.hours,
    /** A server that is away says nothing about a capture, so only the age of a capture ends it. */
    val maxAge: Duration = 30.days,
)

class BackoffPolicy(
    private val policy: RetryPolicy = RetryPolicy(),
    private val jitter: QueueJitter,
) {
    /** When the capture is tried again, or null when this failure ends it. */
    fun schedule(
        attemptCount: Int,
        failure: QueueFailure,
        createdAt: Instant,
        now: Instant,
        serverRetryAt: Instant? = null,
    ): Instant? {
        if (failure !in RETRYABLE_FAILURES || now - createdAt >= policy.maxAge) return null

        var ceiling = policy.baseDelay
        var doublings = attemptCount - 1
        while (doublings > 0 && ceiling < policy.maxDelay) {
            ceiling = (ceiling * 2).coerceAtMost(policy.maxDelay)
            doublings -= 1
        }
        val fraction = jitter.fraction().coerceIn(0.0, 1.0)
        val localTime = now + ceiling / 2 + ceiling / 2 * fraction
        val boundedServerTime = serverRetryAt?.coerceAtMost(now + policy.maxServerDelay)
        return if (boundedServerTime != null && boundedServerTime > localTime) boundedServerTime else localTime
    }

    private companion object {
        val RETRYABLE_FAILURES =
            setOf(
                QueueFailure.Connectivity,
                QueueFailure.ServerUnavailable,
                QueueFailure.RateLimited,
                QueueFailure.ServerStorageFull,
            )
    }
}

sealed interface QueueResult<out T> {
    data class Success<T>(
        val value: T,
    ) : QueueResult<T>

    data class Failure(
        val reason: QueueRejection,
    ) : QueueResult<Nothing>
}

enum class QueueRejection {
    InvalidCapture,
    CapacityExceeded,
    IdempotencyConflict,
    NotFound,
    StaleClaim,
    OperationMismatch,
    ProjectionConflict,
    TransferIdentityMismatch,
}

fun interface QueueClock {
    fun now(): Instant
}

fun interface QueueKeyGenerator {
    fun next(): String
}

fun interface QueueJitter {
    fun fraction(): Double
}

interface QueuePersistence {
    suspend fun <T> transaction(block: suspend QueueTransaction.() -> T): T

    fun close()
}

interface QueueTransaction {
    suspend fun records(): List<QueueRecord>

    suspend fun insert(record: QueueRecord)

    suspend fun update(record: QueueRecord)
}

class CaptureQueue(
    private val persistence: QueuePersistence,
    private val clock: QueueClock,
    private val keyGenerator: QueueKeyGenerator,
    private val jitter: QueueJitter,
    private val limits: QueueLimits = QueueLimits(),
    private val retryPolicy: RetryPolicy = RetryPolicy(),
) {
    private val mutex = Mutex()

    suspend fun enqueue(
        request: CaptureRequest,
        idempotencyKey: String? = null,
    ): QueueResult<QueueRecord> =
        mutex.withLock {
            val rejection = CaptureCodec.validate(request, limits)
            if (rejection != null) return@withLock QueueResult.Failure(rejection)
            val fingerprint = CaptureCodec.encode(request)
            persistence.transaction {
                val existing = records()
                val resolvedKey = idempotencyKey ?: keyGenerator.next()
                val matching = existing.firstOrNull { it.idempotencyKey == resolvedKey }
                if (matching != null) {
                    return@transaction if (matching.requestFingerprint == fingerprint) {
                        QueueResult.Success(matching)
                    } else {
                        QueueResult.Failure(QueueRejection.IdempotencyConflict)
                    }
                }
                val unfinished = existing.filterNot { it.state.isTerminalQueueState() }
                val inlineBytes = unfinished.sumOf { it.request.inlinePayloadBytes() } + request.inlinePayloadBytes()
                if (unfinished.size >= limits.maxUnfinishedRecords || inlineBytes > limits.maxInlinePayloadBytes) {
                    return@transaction QueueResult.Failure(QueueRejection.CapacityExceeded)
                }
                val record =
                    QueueRecord(
                        localId = keyGenerator.next(),
                        idempotencyKey = resolvedKey,
                        requestFingerprint = fingerprint,
                        request = request,
                        state = QueueState.Queued,
                        nextEligibleAt = request.createdAt,
                    )
                insert(record)
                QueueResult.Success(record)
            }
        }

    suspend fun inspect(localId: String): QueueRecord? =
        mutex.withLock {
            persistence.transaction { records().firstOrNull { it.localId == localId } }
        }

    suspend fun snapshot(): List<QueueRecord> =
        mutex.withLock {
            persistence.transaction { records().toList() }
        }

    /**
     * Keeps what the server has of the file, and renews the claim. An upload may take longer than one
     * lease, and nothing else may send the same capture while it runs.
     */
    suspend fun recordUploadCheckpoint(
        localId: String,
        claimToken: String,
        checkpoint: UploadCheckpoint,
        leaseDuration: Duration,
    ): QueueResult<QueueRecord> =
        mutex.withLock {
            persistence.transaction {
                val current =
                    records().firstOrNull { it.localId == localId }
                        ?: return@transaction QueueResult.Failure(QueueRejection.NotFound)
                if (current.state != QueueState.InFlight || current.claimToken != claimToken) {
                    return@transaction QueueResult.Failure(QueueRejection.StaleClaim)
                }
                val file = current.request.payload as? CapturePayload.FileReference
                if (
                    file == null ||
                    checkpoint.captureLocalId != current.localId ||
                    checkpoint.captureIdempotencyKey != current.idempotencyKey ||
                    checkpoint.declaration.declaredSizeBytes != file.byteSize ||
                    checkpoint.declaration.mediaType != file.mediaType
                ) {
                    return@transaction QueueResult.Failure(QueueRejection.TransferIdentityMismatch)
                }
                val updated =
                    current.copy(
                        uploadCheckpoint = checkpoint,
                        leaseExpiresAt = clock.now() + leaseDuration,
                    )
                update(updated)
                QueueResult.Success(updated)
            }
        }

    suspend fun pendingSubmissions(
        owner: CaptureOwner,
        limit: Int = 8,
    ): List<QueueRecord> =
        mutex.withLock {
            if (limit <= 0) return@withLock emptyList()
            persistence.transaction {
                records()
                    .filter { it.request.owner == owner && it.submissionWakeAt() != null }
                    .sortedWith(workOrder)
                    .take(limit)
            }
        }

    suspend fun pendingOperationRefreshes(
        owner: CaptureOwner,
        limit: Int = 8,
    ): List<QueueRecord> =
        mutex.withLock {
            if (limit <= 0) return@withLock emptyList()
            persistence.transaction {
                records()
                    .asSequence()
                    .filter { it.request.owner == owner }
                    .filter { it.state == QueueState.Accepted || it.state == QueueState.Tracking }
                    .sortedWith(workOrder)
                    .take(limit)
                    .toList()
            }
        }

    /** The captures of this account that no operation has yet, the oldest first. */
    suspend fun unsent(owner: CaptureOwner): List<QueueRecord> =
        mutex.withLock {
            persistence.transaction {
                records()
                    .filter { it.request.owner == owner && it.operationId == null && it.state != QueueState.Cancelled }
                    .sortedWith(compareBy<QueueRecord> { it.request.createdAt }.thenBy { it.localId })
            }
        }

    /**
     * [kinds] is what Platform takes now. Another capture waits, so it asks for no wake. An open claim
     * keeps every other one closed, so nothing can be claimed before it ends. A [pause] moves the wake
     * at least that far from now.
     */
    suspend fun nextWakeAt(
        owner: CaptureOwner,
        kinds: Set<CaptureKind> = CaptureKind.entries.toSet(),
        pause: Duration = Duration.ZERO,
    ): Instant? =
        mutex.withLock {
            persistence.transaction {
                val ownerRecords = records().filter { it.request.owner == owner }
                val earliest =
                    ownerRecords
                        .filter { it.request.kind in kinds }
                        .mapNotNull { it.submissionWakeAt() }
                        .minOrNull() ?: return@transaction null
                val now = clock.now()
                listOfNotNull(earliest, ownerRecords.openClaimEnd(now), (now + pause).takeIf { pause > Duration.ZERO }).max()
            }
        }

    suspend fun claimReady(
        owner: CaptureOwner,
        leaseDuration: Duration,
        kinds: Set<CaptureKind> = CaptureKind.entries.toSet(),
    ): QueueClaim? =
        mutex.withLock {
            if (leaseDuration <= Duration.ZERO) return@withLock null
            val now = clock.now()
            persistence.transaction {
                val ownerRecords = records().filter { it.request.owner == owner }
                if (ownerRecords.openClaimEnd(now) != null) return@transaction null
                val selected =
                    ownerRecords
                        .filter { it.request.kind in kinds && it.isReadyAt(now) }
                        .minWithOrNull(workOrder) ?: return@transaction null
                val token = keyGenerator.next()
                val claimed =
                    selected.copy(
                        state = QueueState.InFlight,
                        claimToken = token,
                        leaseExpiresAt = now + leaseDuration,
                    )
                update(claimed)
                QueueClaim(claimed, token)
            }
        }

    suspend fun recordFailure(
        localId: String,
        claimToken: String,
        failure: QueueFailure,
        serverRetryAt: Instant? = null,
    ): QueueResult<QueueRecord> =
        mutex.withLock {
            persistence.transaction {
                val current =
                    records().firstOrNull { it.localId == localId }
                        ?: return@transaction QueueResult.Failure(QueueRejection.NotFound)
                if (current.state != QueueState.InFlight || current.claimToken != claimToken) {
                    return@transaction QueueResult.Failure(QueueRejection.StaleClaim)
                }
                val attemptCount =
                    if (failure == QueueFailure.Authentication) {
                        current.attemptCount
                    } else {
                        current.attemptCount + 1
                    }
                val retryAt =
                    BackoffPolicy(
                        policy = retryPolicy,
                        jitter = jitter,
                    ).schedule(
                        attemptCount = attemptCount,
                        failure = failure,
                        createdAt = current.request.createdAt,
                        now = clock.now(),
                        serverRetryAt = serverRetryAt,
                    )
                val state =
                    when {
                        failure == QueueFailure.Authentication -> QueueState.AuthRequired
                        retryAt != null -> QueueState.RetryWait
                        else -> QueueState.PermanentFailure
                    }
                val updated =
                    current.copy(
                        state = state,
                        attemptCount = attemptCount,
                        nextEligibleAt = retryAt ?: current.nextEligibleAt,
                        serverRetryAt = serverRetryAt,
                        claimToken = null,
                        leaseExpiresAt = null,
                        failure = failure,
                        failedAt = clock.now().takeIf { state == QueueState.PermanentFailure },
                    )
                update(updated)
                QueueResult.Success(updated)
            }
        }

    /** The captures of [owner] that wait for an authorization are tried again after [delay], as they were. */
    suspend fun resumeAuthRequired(
        owner: CaptureOwner,
        delay: Duration,
    ) = mutex.withLock {
        persistence.transaction {
            val eligibleAt = clock.now() + delay
            records()
                .filter { it.request.owner == owner && it.state == QueueState.AuthRequired }
                .forEach { update(it.copy(state = QueueState.Queued, failure = null, nextEligibleAt = eligibleAt)) }
        }
    }

    suspend fun recordAccepted(
        localId: String,
        operationId: String,
    ): QueueResult<QueueRecord> =
        mutex.withLock {
            persistence.transaction {
                val current =
                    records().firstOrNull { it.localId == localId }
                        ?: return@transaction QueueResult.Failure(QueueRejection.NotFound)
                val updated =
                    when (val existingOperationId = current.operationId) {
                        null -> {
                            releaseWaiting(current.request.owner)
                            current.copy(
                                state = QueueState.Accepted,
                                claimToken = null,
                                leaseExpiresAt = null,
                                failure = null,
                                operationId = operationId,
                            )
                        }
                        operationId -> return@transaction QueueResult.Success(current)
                        else ->
                            current.copy(
                                state = QueueState.ResolutionConflict,
                                claimToken = null,
                                leaseExpiresAt = null,
                                conflictingOperationId = operationId,
                            )
                    }
                update(updated)
                QueueResult.Success(updated)
            }
        }

    /**
     * An accepted capture proves that the server answers, so the others need not sit out their delay. It
     * does not prove that the server has room. A capture that is ready already keeps its time, so one
     * that fails on its own stays behind the ones that were released before it.
     */
    private suspend fun QueueTransaction.releaseWaiting(owner: CaptureOwner) {
        val now = clock.now()
        records()
            .filter { it.request.owner == owner && it.state == QueueState.RetryWait }
            .filter { it.failure != QueueFailure.ServerStorageFull }
            .forEach { waiting ->
                val readyAt = maxOf(now, waiting.serverRetryAt ?: now)
                if (readyAt < waiting.nextEligibleAt) update(waiting.copy(nextEligibleAt = readyAt))
            }
    }

    suspend fun applySnapshot(
        localId: String,
        snapshot: OperationView,
    ): QueueResult<QueueRecord> =
        mutex.withLock {
            persistence.transaction {
                val current =
                    records().firstOrNull { it.localId == localId }
                        ?: return@transaction QueueResult.Failure(QueueRejection.NotFound)
                val operationId =
                    current.operationId
                        ?: return@transaction QueueResult.Failure(QueueRejection.OperationMismatch)
                when (val projected = OperationProjector.apply(current.projection, operationId, snapshot)) {
                    is QueueResult.Failure -> projected
                    is QueueResult.Success -> {
                        val projection = projected.value
                        val updated =
                            current.copy(
                                state =
                                    if (projection.status.isTerminalOperationStatus()) {
                                        QueueState.Completed
                                    } else {
                                        QueueState.Tracking
                                    },
                                projection = projection,
                            )
                        if (updated != current) update(updated)
                        QueueResult.Success(updated)
                    }
                }
            }
        }

    fun close() = persistence.close()
}

private fun List<QueueRecord>.openClaimEnd(now: Instant): Instant? =
    filter { it.state == QueueState.InFlight }
        .mapNotNull { it.leaseExpiresAt }
        .filter { it > now }
        .maxOrNull()

private fun QueueRecord.submissionWakeAt(): Instant? =
    when (state) {
        QueueState.Queued,
        QueueState.RetryWait,
        -> nextEligibleAt
        QueueState.InFlight -> leaseExpiresAt
        else -> null
    }

private val workOrder =
    compareBy<QueueRecord> { it.nextEligibleAt }
        .thenBy { it.request.createdAt }
        .thenBy { it.localId }

private fun QueueRecord.isReadyAt(now: Instant): Boolean =
    when (state) {
        QueueState.Queued -> nextEligibleAt <= now
        QueueState.RetryWait -> nextEligibleAt <= now
        QueueState.InFlight -> leaseExpiresAt?.let { it <= now } == true
        else -> false
    }

private fun QueueState.isTerminalQueueState(): Boolean =
    this == QueueState.PermanentFailure ||
        this == QueueState.Completed ||
        this == QueueState.ResolutionConflict ||
        this == QueueState.Cancelled

private fun OperationStatus.isTerminalOperationStatus(): Boolean =
    this == OperationStatus.SUCCEEDED ||
        this == OperationStatus.PARTIALLY_SUCCEEDED ||
        this == OperationStatus.FAILED ||
        this == OperationStatus.CANCELLED

val CaptureRequest.kind: CaptureKind
    get() = if (payload is CapturePayload.FileReference) CaptureKind.File else CaptureKind.Link

private fun CaptureRequest.inlinePayloadBytes(): Int =
    when (val value = payload) {
        is CapturePayload.Url -> value.value.encodeToByteArray().size
        is CapturePayload.TextNote -> value.text.encodeToByteArray().size
        is CapturePayload.FileReference -> 0
    }
