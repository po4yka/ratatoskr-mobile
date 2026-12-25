package com.ratatoskr.mobile

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.capture.CaptureSource
import com.ratatoskr.mobile.diagnostics.MobileDiagnosticEvent
import com.ratatoskr.mobile.diagnostics.MobileDiagnosticOutcome
import com.ratatoskr.mobile.diagnostics.MobileDiagnostics
import com.ratatoskr.mobile.github.AuthorizedGithubRepository
import com.ratatoskr.mobile.github.GithubAccess
import com.ratatoskr.mobile.github.GithubActionIdentity
import com.ratatoskr.mobile.github.GithubActionIdentityFactory
import com.ratatoskr.mobile.github.GithubApplicationGraph
import com.ratatoskr.mobile.github.KtorPlatformGithubApi
import com.ratatoskr.mobile.identity.CapabilityState
import com.ratatoskr.mobile.identity.DeviceIdentityState
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.IosKeychainCredentialStorage
import com.ratatoskr.mobile.identity.KtorPlatformIdentityApi
import com.ratatoskr.mobile.identity.MobileCapability
import com.ratatoskr.mobile.library.AuthorizedLibraryRepository
import com.ratatoskr.mobile.library.ContentLinkConfiguration
import com.ratatoskr.mobile.library.ContentRouteResult
import com.ratatoskr.mobile.library.ContentRouteTable
import com.ratatoskr.mobile.library.KtorPlatformLibraryApi
import com.ratatoskr.mobile.library.KtorPlatformLibraryContentApi
import com.ratatoskr.mobile.library.LibraryAccess
import com.ratatoskr.mobile.library.LibraryApplicationGraph
import com.ratatoskr.mobile.library.LibraryContentRequests
import com.ratatoskr.mobile.library.routeIdOrNull
import com.ratatoskr.mobile.notification.CompletionNotificationStore
import com.ratatoskr.mobile.notification.CompletionSubscriptionAvailability
import com.ratatoskr.mobile.notification.IntegrationPendingCompletionSubscriptionPort
import com.ratatoskr.mobile.notification.IntegrationPendingNativeNotificationPermissionPort
import com.ratatoskr.mobile.notification.NativeNotificationPermissionState
import com.ratatoskr.mobile.operation.AuthorizedOperationStatusRepository
import com.ratatoskr.mobile.operation.KtorPlatformOperationsApi
import com.ratatoskr.mobile.operation.OperationDetailStore
import com.ratatoskr.mobile.operation.OperationListStore
import com.ratatoskr.mobile.operation.OperationPollingDelay
import com.ratatoskr.mobile.operation.OperationRepositoryResult
import com.ratatoskr.mobile.operation.OperationStatusRepository
import com.ratatoskr.mobile.operation.unsentCaptures
import com.ratatoskr.mobile.presentation.MobileLocale
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.queue.QueueClock
import com.ratatoskr.mobile.queue.QueueJitter
import com.ratatoskr.mobile.queue.QueueKeyGenerator
import com.ratatoskr.mobile.queue.createIosQueuePersistence
import com.ratatoskr.mobile.share.CurrentCaptureOwner
import com.ratatoskr.mobile.share.ShareIntake
import com.ratatoskr.mobile.share.ShareIntakeRejection
import com.ratatoskr.mobile.share.ShareStagingStore
import com.ratatoskr.mobile.storage.ArtifactCleanupCoordinator
import com.ratatoskr.mobile.storage.ArtifactRetentionPolicy
import com.ratatoskr.mobile.storage.ClearDataResult
import com.ratatoskr.mobile.storage.IosArtifactLedger
import com.ratatoskr.mobile.storage.LocalStorageAction
import com.ratatoskr.mobile.storage.LocalStorageState
import com.ratatoskr.mobile.storage.LocalStorageStore
import com.ratatoskr.mobile.submission.CaptureSubmissionCoordinator
import com.ratatoskr.mobile.submission.DeviceAuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.FileCaptureSubmission
import com.ratatoskr.mobile.submission.ForegroundSubmissionScheduler
import com.ratatoskr.mobile.submission.KtorPlatformCaptureApi
import com.ratatoskr.mobile.submission.SubmissionDrainResult
import com.ratatoskr.mobile.submission.captureAccess
import com.ratatoskr.mobile.submission.hasWork
import com.ratatoskr.mobile.submission.isUnsettled
import com.ratatoskr.mobile.submission.kindsForRun
import com.ratatoskr.mobile.submission.readyToSubmit
import com.ratatoskr.mobile.submission.resumeWith
import com.ratatoskr.mobile.transfer.IosStagedArtifactSource
import com.ratatoskr.mobile.transfer.KtorFileCaptureTransport
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSUUID
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal enum class IosDrainOutcome {
    Idle,
    MoreWork,
    AuthRequired,
}

internal data class IosReconcileResult(
    val outcome: IosDrainOutcome,
    val nextWakeAt: Instant?,
)

internal class IosQueueDrainCoordinator(
    private val queue: CaptureQueue,
    private val submission: CaptureSubmissionCoordinator,
    private val owner: () -> CaptureOwner?,
    private val isUnsettled: () -> Boolean,
    private val kinds: suspend (CaptureOwner) -> Set<CaptureKind>?,
    private val operationRepository: OperationStatusRepository,
    private val clock: QueueClock,
) {
    suspend fun reconcile(): IosReconcileResult {
        val currentOwner =
            owner() ?: return IosReconcileResult(
                IosDrainOutcome.AuthRequired,
                if (isUnsettled()) clock.now() + OPERATION_REFRESH_INTERVAL else null,
            )
        val currentKinds = kinds(currentOwner) ?: return IosReconcileResult(IosDrainOutcome.AuthRequired, null)
        if (currentKinds.isEmpty()) {
            val wake = if (queue.hasWork(currentOwner)) clock.now() + OPERATION_REFRESH_INTERVAL else null
            return IosReconcileResult(IosDrainOutcome.Idle, wake)
        }

        val run = submission.drain(currentOwner, currentKinds)
        if (run.stoppedBy == SubmissionDrainResult.AuthRequired) {
            return IosReconcileResult(
                IosDrainOutcome.AuthRequired,
                submission.nextWakeAt(currentOwner, currentKinds, run),
            )
        }

        queue.pendingOperationRefreshes(currentOwner, MAX_OPERATION_REFRESHES_PER_RUN).forEach { record ->
            val operationId = record.operationId ?: return@forEach
            when (val refreshed = operationRepository.read(operationId)) {
                is OperationRepositoryResult.Success -> queue.applySnapshot(record.localId, refreshed.value)
                OperationRepositoryResult.Unauthorized ->
                    return IosReconcileResult(
                        IosDrainOutcome.AuthRequired,
                        submission.nextWakeAt(currentOwner, currentKinds, run),
                    )

                OperationRepositoryResult.NotFoundOrNotOwned,
                is OperationRepositoryResult.Unavailable,
                -> Unit
            }
        }

        val outcome = if (run.finishedAny) IosDrainOutcome.MoreWork else IosDrainOutcome.Idle
        val queueWake = submission.nextWakeAt(currentOwner, currentKinds, run)
        val operationWake =
            if (queue.pendingOperationRefreshes(currentOwner, 1).isNotEmpty()) {
                clock.now() + OPERATION_REFRESH_INTERVAL
            } else {
                null
            }
        return IosReconcileResult(outcome, earliest(queueWake, operationWake))
    }

    private fun earliest(
        first: Instant?,
        second: Instant?,
    ): Instant? =
        when {
            first == null -> second
            second == null -> first
            first <= second -> first
            else -> second
        }

    private companion object {
        const val MAX_OPERATION_REFRESHES_PER_RUN = 8
        val OPERATION_REFRESH_INTERVAL = 15.minutes
    }
}

/** One long-lived graph owned by the main iOS application, never by the Share Extension. */
class IosApplicationController(
    queuePath: String,
    keychainAccessGroup: String,
    private val scheduleNativeWake: (Long?) -> Unit,
    onProvenRevocation: () -> Boolean,
    localArtifactRoots: List<String>,
    eraseLocalData: () -> Boolean,
) {
    constructor(
        queuePath: String,
        keychainAccessGroup: String,
        scheduleNativeWake: (Long?) -> Unit,
    ) : this(
        queuePath,
        keychainAccessGroup,
        scheduleNativeWake,
        { true },
        listOf(queuePath.substringBeforeLast('/') + "/ratatoskr-staging"),
        { false },
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val diagnostics = MobileDiagnostics()
    private val clock = QueueClock { now() }
    private val client = HttpClient(Darwin) { followRedirects = false }
    private val queue =
        CaptureQueue(
            persistence = createIosQueuePersistence(queuePath),
            clock = clock,
            keyGenerator = QueueKeyGenerator { NSUUID.UUID().UUIDString.lowercase() },
            jitter = QueueJitter { Random.nextDouble() },
        )
    val sessions =
        DeviceSessionManager(
            api = KtorPlatformIdentityApi(client),
            storage = IosKeychainCredentialStorage(accessGroup = keychainAccessGroup),
            onSessionGranted = queue::resumeWith,
            onProvenRevocation = { onProvenRevocation() },
        )
    private val linkAccess = sessions.captureAccess(CaptureKind.Link, scope)
    private val fileAccess = sessions.captureAccess(CaptureKind.File, scope)
    private val artifactLedger = IosArtifactLedger(queue, localArtifactRoots)
    private val artifactCleanup = ArtifactCleanupCoordinator(artifactLedger)
    val localStorageStore =
        LocalStorageStore(
            initialUsage = ArtifactRetentionPolicy().usage(runBlocking { artifactLedger.inventory() }),
            cleanup = { artifactCleanup.cleanup(clock.now()).usage },
            erasure = { confirmed ->
                if (!confirmed) {
                    ClearDataResult.Cancelled
                } else if (eraseLocalData()) {
                    sessions.signOut()
                    ClearDataResult.Completed(NSUUID.UUID().UUIDString.lowercase())
                } else {
                    ClearDataResult.Failed(NSUUID.UUID().UUIDString.lowercase())
                }
            },
            scope = scope,
        )
    val notificationStore =
        CompletionNotificationStore(
            availability = CompletionSubscriptionAvailability.IntegrationPending,
            paired = false,
            permission = NativeNotificationPermissionState.NotDetermined,
            native = IntegrationPendingNativeNotificationPermissionPort,
            subscriptions = IntegrationPendingCompletionSubscriptionPort,
            scope = scope,
        )
    private val scheduler =
        ForegroundSubmissionScheduler(
            background = { instant -> scheduleNativeWake(instant?.toEpochMilliseconds()) },
            inFront = { sceneActive },
            startRun = { beginReconcile(onComplete = {}, onFailure = {}) },
        )
    private val authorizedRequests = DeviceAuthorizedRequestExecutor(sessions)
    private val libraryAccess =
        combine(sessions.state, sessions.capabilities) { identity, capabilities ->
            when {
                identity !is DeviceIdentityState.Paired -> LibraryAccess.PairingRequired
                capabilities !is CapabilityState.Ready ||
                    MobileCapability.LibrarySearch.wireName !in capabilities.snapshot.names ->
                    LibraryAccess.CapabilityUnavailable
                else ->
                    LibraryAccess.Available(
                        canReplaceReadState =
                            MobileCapability.LibraryReadState.wireName in capabilities.snapshot.names,
                    )
            }
        }.stateIn(scope, SharingStarted.Eagerly, LibraryAccess.PairingRequired)
    internal val library =
        LibraryApplicationGraph(
            repository = AuthorizedLibraryRepository(KtorPlatformLibraryApi(client), authorizedRequests),
            requests = LibraryContentRequests(KtorPlatformLibraryContentApi(client), authorizedRequests),
            access = libraryAccess,
            scope = scope,
        )
    private val githubAccess =
        combine(sessions.state, sessions.capabilities) { identity, capabilities ->
            val github = (capabilities as? CapabilityState.Ready)?.snapshot?.github
            when {
                identity !is DeviceIdentityState.Paired -> GithubAccess.PairingRequired
                github == null -> GithubAccess.CapabilityUnavailable
                else -> GithubAccess.Available(github)
            }
        }.stateIn(scope, SharingStarted.Eagerly, GithubAccess.PairingRequired)
    internal val github =
        GithubApplicationGraph(
            repository = AuthorizedGithubRepository(KtorPlatformGithubApi(client), authorizedRequests),
            access = githubAccess,
            scope = scope,
            identityFactory =
                GithubActionIdentityFactory {
                    GithubActionIdentity(
                        confirmationEvidenceRef = "mobile-confirmation:${NSUUID.UUID().UUIDString.lowercase()}",
                        idempotencyKey = "mobile-github-action.${NSUUID.UUID().UUIDString.lowercase()}",
                    )
                },
        )
    private val submission =
        CaptureSubmissionCoordinator(
            queue = queue,
            api = KtorPlatformCaptureApi(client, now = clock::now),
            authorizedRequests = authorizedRequests,
            files =
                FileCaptureSubmission(
                    queue = queue,
                    transport = { KtorFileCaptureTransport(client, it.origin, authorizedRequests, clock::now) },
                    artifact = { IosStagedArtifactSource(artifactLedger.path(it.stagedFileId), it.mediaType) },
                    deleteArtifact = { artifactLedger.delete(it) },
                ),
        )
    private val operationRepository =
        AuthorizedOperationStatusRepository(
            api = KtorPlatformOperationsApi(client),
            authorizedRequests = authorizedRequests,
        )
    private val coordinator =
        IosQueueDrainCoordinator(
            queue = queue,
            submission = submission,
            owner = ::currentOwner,
            isUnsettled = { sessions.state.value.isUnsettled() },
            kinds = { sessions.kindsForRun(queue, it) },
            operationRepository = operationRepository,
            clock = clock,
        )
    internal val shareStore = MutableStateFlow<ShareStagingStore?>(null)
    internal val shareRejection = MutableStateFlow<ShareIntakeRejection?>(null)
    internal val operationListStore =
        OperationListStore(operationRepository, scope) {
            currentOwner()?.let { queue.unsent(it).unsentCaptures(clock.now()) }.orEmpty()
        }
    internal var activeDetailStore: OperationDetailStore? = null
    internal var sceneActive = true
    internal val libraryRoute = MutableStateFlow<ContentRouteResult?>(null)
    private var contentLinkConfiguration = ContentLinkConfiguration()
    internal var locale = MobileLocale.English
        private set

    fun configureContentLinkHost(host: String) {
        contentLinkConfiguration = ContentLinkConfiguration(setOf(host))
    }

    fun configureLocale(languageCode: String) {
        locale = if (languageCode == "ru") MobileLocale.Russian else MobileLocale.English
    }

    fun acceptLibraryLink(value: String): Boolean {
        val parsed = ContentRouteTable.parse(value, contentLinkConfiguration)
        if (parsed !is ContentRouteResult.Accepted) {
            diagnostics.record(MobileDiagnosticEvent.LinkRejected, MobileDiagnosticOutcome.Rejected)
            return false
        }
        diagnostics.record(MobileDiagnosticEvent.LinkAccepted, MobileDiagnosticOutcome.Succeeded)
        libraryRoute.value = parsed
        return true
    }

    fun pendingLibraryRouteId(): String? = libraryRoute.value?.routeIdOrNull()

    fun localStorageState(): LocalStorageState = localStorageStore.state.value

    fun dispatchLocalStorage(action: LocalStorageAction) = localStorageStore.dispatch(action)

    fun start() {
        scope.launch {
            sessions.restore()
            reconcile()
        }
        scope.launch {
            sessions.readyToSubmit().collect {
                // A closed store after an erasure ends this run, not the app.
                beginReconcile(onComplete = {}, onFailure = {})
            }
        }
        scope.launch {
            sessions.state.collect { identity ->
                notificationStore.updatePaired(identity is DeviceIdentityState.Paired)
            }
        }
    }

    /** The person sees it before the next handoff, and it names nothing of the item. */
    fun reportUnreadableHandoff() {
        shareRejection.value = ShareIntakeRejection.UnreadableHandoff
    }

    internal fun dismissShareRejection() {
        shareRejection.value = null
    }

    fun presentShare(
        handoffId: String,
        originalText: String,
        url: String?,
        capturedAtEpochMilliseconds: Long,
        onCommitted: () -> Unit,
        onCancelled: () -> Unit,
        onFailure: () -> Unit,
    ) {
        if (shareStore.value != null) return
        val intake =
            if (url == null) {
                ShareIntake.UnsupportedText(originalText)
            } else {
                ShareIntake.Url(originalText, url)
            }
        shareStore.value =
            ShareStagingStore(
                initialIntake = intake,
                owner = CurrentCaptureOwner(::currentOwner),
                queue = queue,
                scheduler = scheduler,
                clock = clock,
                scope = scope,
                submissionAccess = linkAccess,
                captureSource = CaptureSource.IosShareExtension,
                captureCreatedAt = Instant.fromEpochMilliseconds(capturedAtEpochMilliseconds),
                idempotencyKey = "ios-share-$handoffId",
                onCommitted = {
                    onCommitted()
                    dismissShare()
                },
                onCancelled = {
                    onCancelled()
                    dismissShare()
                },
                onFailure = onFailure,
            )
    }

    fun presentFileShare(
        handoffId: String,
        stagedFileId: String,
        displayName: String,
        mediaType: String,
        byteSize: Long,
        sha256Hex: String,
        capturedAtEpochMilliseconds: Long,
        onCommitted: () -> Unit,
        onCancelled: () -> Unit,
        onFailure: () -> Unit,
    ) {
        if (shareStore.value != null) return
        shareStore.value =
            ShareStagingStore(
                initialIntake =
                    ShareIntake.File(
                        stagedFileId = stagedFileId,
                        displayName = displayName,
                        mediaType = mediaType,
                        byteSize = byteSize,
                        sha256Hex = sha256Hex,
                    ),
                owner = CurrentCaptureOwner(::currentOwner),
                queue = queue,
                scheduler = scheduler,
                clock = clock,
                scope = scope,
                submissionAccess = fileAccess,
                captureSource = CaptureSource.IosShareExtension,
                captureCreatedAt = Instant.fromEpochMilliseconds(capturedAtEpochMilliseconds),
                idempotencyKey = "ios-share-$handoffId",
                onCommitted = {
                    onCommitted()
                    dismissShare()
                },
                onCancelled = {
                    onCancelled()
                    dismissShare()
                },
                onFailure = onFailure,
            )
    }

    suspend fun reconcile(): Long? {
        val result = coordinator.reconcile()
        val wake = result.nextWakeAt?.toEpochMilliseconds()
        scheduleNativeWake(wake)
        return wake
    }

    fun beginReconcile(
        onComplete: (Long?) -> Unit,
        onFailure: () -> Unit,
    ): IosReconcileHandle {
        val job =
            scope.launch {
                try {
                    onComplete(reconcile())
                } catch (_: Throwable) {
                    onFailure()
                }
            }
        return IosReconcileHandle(job)
    }

    fun setSceneActive(active: Boolean) {
        sceneActive = active
        activeDetailStore?.setVisible(active)
        if (active) scope.launch { reconcile() }
    }

    internal fun createOperationDetailStore(operationId: String) =
        OperationDetailStore(
            operationId = operationId,
            repository = operationRepository,
            scope = scope,
            pollingDelay = OperationPollingDelay { delay(it) },
        )

    fun close() {
        shareStore.value?.close()
        activeDetailStore?.setVisible(false)
        scope.cancel()
        queue.close()
        client.close()
    }

    fun closeQueueForLocalErasure() {
        dismissShare()
        activeDetailStore?.setVisible(false)
        queue.close()
    }

    private fun currentOwner(): CaptureOwner? =
        (sessions.state.value as? DeviceIdentityState.Paired)?.let { CaptureOwner(it.origin, it.userId) }

    private fun dismissShare() {
        shareStore.value?.close()
        shareStore.value = null
    }

    private fun now(): Instant = Clock.System.now()
}

class IosReconcileHandle internal constructor(
    private val job: Job,
) {
    fun cancel() = job.cancel()
}

fun createIosCaptureQueue(path: String): CaptureQueue =
    CaptureQueue(
        persistence = createIosQueuePersistence(path),
        clock = QueueClock { Clock.System.now() },
        keyGenerator = QueueKeyGenerator { NSUUID.UUID().UUIDString.lowercase() },
        jitter = QueueJitter { Random.nextDouble() },
    )
