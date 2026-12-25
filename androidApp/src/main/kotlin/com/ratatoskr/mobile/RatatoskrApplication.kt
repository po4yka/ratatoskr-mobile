package com.ratatoskr.mobile

import android.app.Application
import android.app.NotificationManager
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.github.AuthorizedGithubRepository
import com.ratatoskr.mobile.github.GithubAccess
import com.ratatoskr.mobile.github.GithubActionIdentity
import com.ratatoskr.mobile.github.GithubActionIdentityFactory
import com.ratatoskr.mobile.github.GithubApplicationGraph
import com.ratatoskr.mobile.github.KtorPlatformGithubApi
import com.ratatoskr.mobile.identity.AndroidKeystoreCredentialStorage
import com.ratatoskr.mobile.identity.CapabilityState
import com.ratatoskr.mobile.identity.DeviceIdentityState
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.KtorPlatformIdentityApi
import com.ratatoskr.mobile.identity.MobileCapability
import com.ratatoskr.mobile.library.AuthorizedLibraryRepository
import com.ratatoskr.mobile.library.KtorPlatformLibraryApi
import com.ratatoskr.mobile.library.KtorPlatformLibraryContentApi
import com.ratatoskr.mobile.library.LibraryAccess
import com.ratatoskr.mobile.library.LibraryApplicationGraph
import com.ratatoskr.mobile.library.LibraryContentRequests
import com.ratatoskr.mobile.notification.CompletionNotificationStore
import com.ratatoskr.mobile.notification.CompletionSubscriptionAvailability
import com.ratatoskr.mobile.notification.IntegrationPendingCompletionSubscriptionPort
import com.ratatoskr.mobile.notification.IntegrationPendingNativeNotificationPermissionPort
import com.ratatoskr.mobile.notification.NativeNotificationPermissionState
import com.ratatoskr.mobile.notification.createAndroidCaptureStatusNotifier
import com.ratatoskr.mobile.operation.AuthorizedOperationStatusRepository
import com.ratatoskr.mobile.operation.KtorPlatformOperationsApi
import com.ratatoskr.mobile.operation.OperationDetailStore
import com.ratatoskr.mobile.operation.OperationListStore
import com.ratatoskr.mobile.operation.OperationPollingDelay
import com.ratatoskr.mobile.operation.OperationRepositoryResult
import com.ratatoskr.mobile.operation.unsentCaptures
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.queue.QueueClock
import com.ratatoskr.mobile.queue.QueueJitter
import com.ratatoskr.mobile.queue.QueueKeyGenerator
import com.ratatoskr.mobile.queue.createAndroidQueuePersistence
import com.ratatoskr.mobile.share.AndroidStagedArtifactStore
import com.ratatoskr.mobile.share.ContentResolverAndroidContentSource
import com.ratatoskr.mobile.share.CurrentCaptureOwner
import com.ratatoskr.mobile.share.ShareIntake
import com.ratatoskr.mobile.share.ShareStagingStore
import com.ratatoskr.mobile.share.ShareSubmissionAccess
import com.ratatoskr.mobile.storage.AndroidArtifactLedger
import com.ratatoskr.mobile.storage.AndroidEraseBoundary
import com.ratatoskr.mobile.storage.AndroidEraseGenerationStore
import com.ratatoskr.mobile.storage.AndroidLocalDataErasure
import com.ratatoskr.mobile.storage.ArtifactCleanupCoordinator
import com.ratatoskr.mobile.storage.ArtifactRetentionPolicy
import com.ratatoskr.mobile.storage.ClearDataResult
import com.ratatoskr.mobile.storage.LocalStorageStore
import com.ratatoskr.mobile.submission.CaptureSubmissionCoordinator
import com.ratatoskr.mobile.submission.DeviceAuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.FileCaptureSubmission
import com.ratatoskr.mobile.submission.KtorPlatformCaptureApi
import com.ratatoskr.mobile.submission.QueueDrainOutcome
import com.ratatoskr.mobile.submission.QueueDrainer
import com.ratatoskr.mobile.submission.QueueDrainerProvider
import com.ratatoskr.mobile.submission.SubmissionDrainResult
import com.ratatoskr.mobile.submission.SubmissionRuns
import com.ratatoskr.mobile.submission.WorkManagerSubmissionScheduler
import com.ratatoskr.mobile.submission.captureAccess
import com.ratatoskr.mobile.submission.readyToSubmit
import com.ratatoskr.mobile.submission.resumeWith
import com.ratatoskr.mobile.submission.submittableKinds
import com.ratatoskr.mobile.transfer.FileStagedArtifactSource
import com.ratatoskr.mobile.transfer.KtorFileCaptureTransport
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class RatatoskrApplication :
    Application(),
    QueueDrainerProvider {
    lateinit var container: AndroidApplicationContainer
        private set

    override val queueDrainer: QueueDrainer
        get() = container.queueDrainer

    override fun onCreate() {
        super.onCreate()
        val startupCredentials = AndroidKeystoreCredentialStorage(this)
        check(
            AndroidLocalDataErasure(
                context = this,
                credentials = startupCredentials,
                closeQueue = {},
                databaseNames = listOf(QUEUE_DATABASE),
                stagedRoots = listOf(java.io.File(noBackupFilesDir, STAGING_DIRECTORY)),
                preferenceNames = emptyList(),
                cacheRoots = listOf(cacheDir),
                boundary = LiveAndroidEraseBoundary(this),
            ).resumeIfNeeded(),
        ) { "Local data erasure must complete before application stores open" }
        container = AndroidApplicationContainer(this)
        container.start()
    }

    private companion object {
        const val QUEUE_DATABASE = "ratatoskr-capture-queue.db"
        const val STAGING_DIRECTORY = "ratatoskr-staging"
    }
}

class AndroidApplicationContainer(
    application: Application,
) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clock = QueueClock { Instant.fromEpochMilliseconds(System.currentTimeMillis()) }
    private val client =
        HttpClient(OkHttp) {
            followRedirects = false
        }
    private val credentials = AndroidKeystoreCredentialStorage(application)
    val queue =
        CaptureQueue(
            persistence = createAndroidQueuePersistence(application),
            clock = clock,
            keyGenerator = QueueKeyGenerator { UUID.randomUUID().toString() },
            jitter = QueueJitter { Random.nextDouble() },
        )
    val eraseGeneration = AndroidEraseGenerationStore(application)
    private val eraser =
        AndroidLocalDataErasure(
            context = application,
            credentials = credentials,
            closeQueue = queue::close,
            databaseNames = listOf("ratatoskr-capture-queue.db"),
            stagedRoots = listOf(java.io.File(application.noBackupFilesDir, "ratatoskr-staging")),
            preferenceNames = emptyList(),
            cacheRoots = listOf(application.cacheDir),
            boundary = LiveAndroidEraseBoundary(application),
            generationStore = eraseGeneration,
        )
    val sessions =
        DeviceSessionManager(
            KtorPlatformIdentityApi(client),
            credentials,
            onSessionGranted = queue::resumeWith,
            onProvenRevocation = { eraser.begin("proven_remote_revocation") },
        )
    private val authorizedRequests = DeviceAuthorizedRequestExecutor(sessions)
    private val linkAccess = sessions.captureAccess(CaptureKind.Link, appScope)
    private val fileAccess = sessions.captureAccess(CaptureKind.File, appScope)
    internal var shareSubmissionAccess: (CaptureKind) -> StateFlow<ShareSubmissionAccess> = { kind ->
        when (kind) {
            CaptureKind.Link -> linkAccess
            CaptureKind.File -> fileAccess
        }
    }
    val scheduler = SubmissionRuns(WorkManagerSubmissionScheduler(application))
    val artifactStore =
        AndroidStagedArtifactStore(
            root = java.io.File(application.noBackupFilesDir, "ratatoskr-staging"),
            source = ContentResolverAndroidContentSource(application.contentResolver),
            idFactory = { UUID.randomUUID().toString() },
        )
    private val artifactLedger = AndroidArtifactLedger(queue, artifactStore)
    private val cleanup = ArtifactCleanupCoordinator(artifactLedger)
    val localStorageStore =
        LocalStorageStore(
            initialUsage = ArtifactRetentionPolicy().usage(runBlocking { artifactLedger.inventory() }),
            cleanup = { cleanup.cleanup(clock.now()).usage },
            erasure = { confirmed ->
                if (!confirmed) {
                    ClearDataResult.Cancelled
                } else if (eraser.begin("confirmed_clear_data")) {
                    sessions.signOut()
                    ClearDataResult.Completed(eraseGeneration.current())
                } else {
                    ClearDataResult.Failed(eraseGeneration.current())
                }
            },
            scope = appScope,
        )
    val notificationStore =
        CompletionNotificationStore(
            availability = CompletionSubscriptionAvailability.IntegrationPending,
            paired = false,
            permission = NativeNotificationPermissionState.NotDetermined,
            native = IntegrationPendingNativeNotificationPermissionPort,
            subscriptions = IntegrationPendingCompletionSubscriptionPort,
            scope = appScope,
        )

    private val notifier = createAndroidCaptureStatusNotifier(application)
    private val submission =
        CaptureSubmissionCoordinator(
            queue = queue,
            api = KtorPlatformCaptureApi(client, now = { clock.now() }),
            authorizedRequests = authorizedRequests,
            files =
                FileCaptureSubmission(
                    queue = queue,
                    transport = {
                        KtorFileCaptureTransport(client, it.origin, authorizedRequests, now = { clock.now() })
                    },
                    artifact = { FileStagedArtifactSource(artifactStore.file(it.stagedFileId), it.mediaType) },
                    deleteArtifact = { artifactStore.deleteUnreferenced(it) },
                ),
        )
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
        }.stateIn(appScope, SharingStarted.Eagerly, LibraryAccess.PairingRequired)
    val library =
        LibraryApplicationGraph(
            repository =
                AuthorizedLibraryRepository(
                    KtorPlatformLibraryApi(client),
                    authorizedRequests,
                ),
            requests = LibraryContentRequests(KtorPlatformLibraryContentApi(client), authorizedRequests),
            access = libraryAccess,
            scope = appScope,
        )
    private val githubAccess =
        combine(sessions.state, sessions.capabilities) { identity, capabilities ->
            val github = (capabilities as? CapabilityState.Ready)?.snapshot?.github
            when {
                identity !is DeviceIdentityState.Paired -> GithubAccess.PairingRequired
                github == null ->
                    GithubAccess.CapabilityUnavailable
                else -> GithubAccess.Available(github)
            }
        }.stateIn(appScope, SharingStarted.Eagerly, GithubAccess.PairingRequired)
    val github =
        GithubApplicationGraph(
            repository = AuthorizedGithubRepository(KtorPlatformGithubApi(client), authorizedRequests),
            access = githubAccess,
            scope = appScope,
            identityFactory =
                GithubActionIdentityFactory {
                    GithubActionIdentity(
                        confirmationEvidenceRef = "mobile-confirmation:${UUID.randomUUID()}",
                        idempotencyKey = "mobile-github-action.${UUID.randomUUID()}",
                    )
                },
        )
    internal var operationRepository: com.ratatoskr.mobile.operation.OperationStatusRepository =
        AuthorizedOperationStatusRepository(
            api = KtorPlatformOperationsApi(client),
            authorizedRequests = DeviceAuthorizedRequestExecutor(sessions),
        )
    val queueDrainer =
        QueueDrainer { scheduler.run { nextAt -> drain(nextAt) } }

    private suspend fun drain(nextAt: (Instant?) -> Unit): QueueDrainOutcome {
        val paired =
            sessions.state.value as? DeviceIdentityState.Paired
                ?: return QueueDrainOutcome.AuthRequired.also {
                    if (sessions.state.value.isUnsettled()) nextAt(clock.now() + OPERATION_REFRESH_INTERVAL)
                }
        val kinds = sessions.submittableKinds()
        val owner = CaptureOwner(paired.origin, paired.userId)
        if (kinds.isEmpty()) {
            if (hasWork(owner)) nextAt(clock.now() + OPERATION_REFRESH_INTERVAL)
            return QueueDrainOutcome.Idle
        }
        val run = submission.drain(owner, kinds)
        if (run.stoppedBy == SubmissionDrainResult.AuthRequired) {
            nextAt(submission.nextWakeAt(owner, kinds, run))
            return QueueDrainOutcome.AuthRequired
        }
        queue.pendingOperationRefreshes(owner, MAX_OPERATION_REFRESHES_PER_RUN).forEach { record ->
            val operationId = record.operationId ?: return@forEach
            if (record.projection == null) notifier.accepted(operationId)
            when (val refreshed = operationRepository.read(operationId)) {
                is OperationRepositoryResult.Success -> {
                    queue.applySnapshot(record.localId, refreshed.value)
                    if (refreshed.value.status.isTerminal()) notifier.terminal(operationId)
                }
                OperationRepositoryResult.Unauthorized -> {
                    nextAt(submission.nextWakeAt(owner, kinds, run))
                    return QueueDrainOutcome.AuthRequired
                }
                OperationRepositoryResult.NotFoundOrNotOwned,
                is OperationRepositoryResult.Unavailable,
                -> Unit
            }
        }
        val hasTrackedOperations = queue.pendingOperationRefreshes(owner, 1).isNotEmpty()
        nextAt(
            submission.nextWakeAt(owner, kinds, run)
                ?: if (hasTrackedOperations) clock.now() + OPERATION_REFRESH_INTERVAL else null,
        )
        return if (run.finishedAny) QueueDrainOutcome.MoreWork else QueueDrainOutcome.Idle
    }

    private suspend fun hasWork(owner: CaptureOwner): Boolean =
        queue.nextWakeAt(owner) != null || queue.pendingOperationRefreshes(owner, 1).isNotEmpty()

    /** The session is being read or renewed, so it can be there a moment later. */
    private fun DeviceIdentityState.isUnsettled(): Boolean = this == DeviceIdentityState.Restoring || this == DeviceIdentityState.Refreshing

    fun start() {
        appScope.launch { sessions.restore() }
        appScope.launch {
            sessions.state.collectLatest { identity ->
                notificationStore.updatePaired(identity is DeviceIdentityState.Paired)
            }
        }
        appScope.launch { sessions.readyToSubmit().collect { scheduler.schedule(clock.now()) } }
    }

    fun createShareStore(
        intake: ShareIntake,
        scope: CoroutineScope,
    ) = ShareStagingStore(
        initialIntake = intake,
        owner =
            CurrentCaptureOwner(::currentOwner),
        queue = queue,
        scheduler = scheduler,
        clock = clock,
        scope = scope,
        submissionAccess = shareSubmissionAccess(if (intake is ShareIntake.File) CaptureKind.File else CaptureKind.Link),
        onCancelled = {
            (intake as? ShareIntake.File)?.let { artifactStore.deleteUnreferenced(it.stagedFileId) }
        },
    )

    fun createOperationListStore(scope: CoroutineScope) =
        OperationListStore(operationRepository, scope) {
            currentOwner()?.let { queue.unsent(it).unsentCaptures(clock.now()) }.orEmpty()
        }

    private fun currentOwner(): CaptureOwner? =
        (sessions.state.value as? DeviceIdentityState.Paired)?.let { CaptureOwner(it.origin, it.userId) }

    fun createOperationDetailStore(
        operationId: String,
        scope: CoroutineScope,
    ) = OperationDetailStore(
        operationId = operationId,
        repository = operationRepository,
        scope = scope,
        pollingDelay = OperationPollingDelay { delay(it) },
    )

    private companion object {
        const val MAX_OPERATION_REFRESHES_PER_RUN = 8
        val OPERATION_REFRESH_INTERVAL = 15.minutes
    }
}

private class LiveAndroidEraseBoundary(
    context: Application,
) : AndroidEraseBoundary {
    private val workManager = WorkManager.getInstance(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun cancelWorkAndNotifications() {
        workManager.cancelAllWorkByTag(WorkManagerSubmissionScheduler.UNIQUE_WORK_NAME).result.get()
        notifications.cancelAll()
    }

    override fun residueCount(): Int {
        val work =
            workManager.getWorkInfosByTag(WorkManagerSubmissionScheduler.UNIQUE_WORK_NAME).get().count {
                it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
            }
        return work + notifications.activeNotifications.size
    }
}

private fun OperationStatus.isTerminal(): Boolean =
    this == OperationStatus.SUCCEEDED ||
        this == OperationStatus.PARTIALLY_SUCCEEDED ||
        this == OperationStatus.FAILED ||
        this == OperationStatus.CANCELLED
