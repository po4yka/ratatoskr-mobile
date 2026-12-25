package com.ratatoskr.mobile.identity

import com.ratatoskr.mobile.github.GithubAccess
import com.ratatoskr.mobile.library.LibraryAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn

fun DeviceSessionManager.libraryAccess(scope: CoroutineScope): StateFlow<LibraryAccess> =
    access(scope, LibraryAccess.PairingRequired) { capabilities ->
        val names = (capabilities as? CapabilityState.Ready)?.snapshot?.names.orEmpty()
        if (MobileCapability.LibrarySearch.wireName in names) {
            LibraryAccess.Available(canReplaceReadState = MobileCapability.LibraryReadState.wireName in names)
        } else {
            LibraryAccess.CapabilityUnavailable
        }
    }

fun DeviceSessionManager.githubAccess(scope: CoroutineScope): StateFlow<GithubAccess> =
    access(scope, GithubAccess.PairingRequired) { capabilities ->
        (capabilities as? CapabilityState.Ready)?.snapshot?.github?.let(GithubAccess::Available)
            ?: GithubAccess.CapabilityUnavailable
    }

/**
 * What the screens of an account may do. While the session is renewed or the capabilities are read again,
 * the last value stays: a screen that lost its access for a moment would drop what it shows and the answer
 * that it waits for.
 */
private fun <T : Any> DeviceSessionManager.access(
    scope: CoroutineScope,
    unpaired: T,
    paired: (CapabilityState) -> T,
): StateFlow<T> =
    combine(state, capabilities) { identity, capabilities ->
        when (identity) {
            DeviceIdentityState.Restoring, DeviceIdentityState.Refreshing -> null
            is DeviceIdentityState.Paired ->
                if (capabilities is CapabilityState.Ready || capabilities is CapabilityState.Stale) paired(capabilities) else null
            else -> unpaired
        }
    }.filterNotNull().stateIn(scope, SharingStarted.Eagerly, unpaired)
