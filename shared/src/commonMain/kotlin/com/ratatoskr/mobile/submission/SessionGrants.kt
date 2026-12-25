package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.identity.CapabilityState
import com.ratatoskr.mobile.identity.DeviceIdentityState
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.SessionGrant
import com.ratatoskr.mobile.queue.CaptureQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapNotNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * A new session of an account is a new chance for the captures that waited for one. A capture gets here
 * after Platform refused a session that was just renewed, so a renewal alone tries it again only later:
 * a server that refuses every session must not be asked in a loop.
 */
suspend fun CaptureQueue.resumeWith(
    session: DeviceIdentityState.Paired,
    grant: SessionGrant,
) = resumeAuthRequired(
    owner = CaptureOwner(session.origin, session.userId),
    delay =
        when (grant) {
            SessionGrant.Pairing -> Duration.ZERO
            SessionGrant.Refresh -> RETRY_AFTER_REFRESH
        },
)

/**
 * The device id, when Platform starts to take captures from it: after a pairing, when it takes another
 * kind, and when it answers again. A session that is renewed or capabilities that are read again change
 * nothing.
 */
fun DeviceSessionManager.readyToSubmit(): Flow<String> =
    combine(state, capabilities) { identity, capabilities ->
        val kinds = submittableKinds()
        when {
            identity is DeviceIdentityState.Paired && kinds.isNotEmpty() -> identity.deviceId to kinds
            capabilities is CapabilityState.Stale -> null to kinds
            else -> null
        }
    }.filterNotNull().distinctUntilChanged().mapNotNull { (deviceId, _) -> deviceId }

private val RETRY_AFTER_REFRESH = 15.minutes
