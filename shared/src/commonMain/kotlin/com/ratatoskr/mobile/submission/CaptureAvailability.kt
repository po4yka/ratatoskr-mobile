package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.identity.CapabilityState
import com.ratatoskr.mobile.identity.DeviceIdentityState
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.MobileCapability
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.share.ShareSubmissionAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

private val CaptureKind.capability: MobileCapability
    get() =
        when (this) {
            CaptureKind.Link -> MobileCapability.ContentSubmit
            CaptureKind.File -> MobileCapability.ContentSubmitFile
        }

/** What the paired Platform takes now. A capture of another kind stays in the queue. */
fun DeviceSessionManager.submittableKinds(): Set<CaptureKind> =
    CaptureKind.entries.filterTo(mutableSetOf()) { isCapabilityAvailable(it.capability) }

/**
 * What Platform takes in one run, or null when the pairing ended. It is nothing while the session is being
 * renewed, so the caller asks for another run. A run with work reads capabilities that
 * are not ready, because nothing else reads them when the network is back.
 */
suspend fun DeviceSessionManager.kindsForRun(
    queue: CaptureQueue,
    owner: CaptureOwner,
): Set<CaptureKind>? {
    if (queue.hasWork(owner)) ensureCapabilities()
    val identity = state.value
    return when {
        identity is DeviceIdentityState.Paired -> submittableKinds()
        identity.isUnsettled() -> emptySet()
        else -> null
    }
}

/** The session is being read or renewed, so it can be there a moment later. */
fun DeviceIdentityState.isUnsettled(): Boolean = this == DeviceIdentityState.Restoring || this == DeviceIdentityState.Refreshing

suspend fun CaptureQueue.hasWork(owner: CaptureOwner): Boolean =
    nextWakeAt(owner) != null || pendingOperationRefreshes(owner, 1).isNotEmpty()

/** Whether the share surface may offer a capture of this kind. */
fun DeviceSessionManager.captureAccess(
    kind: CaptureKind,
    scope: CoroutineScope,
): StateFlow<ShareSubmissionAccess> =
    combine(state, capabilities) { identity, capabilities ->
        when {
            identity !is DeviceIdentityState.Paired -> ShareSubmissionAccess.PairingRequired
            capabilities !is CapabilityState.Ready -> ShareSubmissionAccess.ServerNotReached
            kind.capability.wireName in capabilities.snapshot.names -> ShareSubmissionAccess.Available
            else -> ShareSubmissionAccess.CapabilityUnavailable
        }
    }.stateIn(scope, SharingStarted.Eagerly, ShareSubmissionAccess.PairingRequired)
