package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.identity.CapabilityState
import com.ratatoskr.mobile.identity.DeviceIdentityState
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.MobileCapability
import com.ratatoskr.mobile.queue.CaptureKind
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
