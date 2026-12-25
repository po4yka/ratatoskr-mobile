package com.ratatoskr.mobile.identity

import com.ratatoskr.mobile.github.GithubAccess
import com.ratatoskr.mobile.library.LibraryAccess
import com.ratatoskr.mobile.source.SourceAccess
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

/** Whether the account may read the service that Platform names [service]. The reads themselves tell whether it answers. */
fun DeviceSessionManager.serviceAccess(
    scope: CoroutineScope,
    service: String,
): StateFlow<SourceAccess> = offered(scope) { service in it.services }

/** Whether the account may look up an analysis in the library. */
fun DeviceSessionManager.analysisAccess(scope: CoroutineScope): StateFlow<SourceAccess> =
    offered(scope) { MobileCapability.LibrarySearch.wireName in it.names }

/** After a failed read of the capabilities the last document still tells what the deployment offers. */
private fun DeviceSessionManager.offered(
    scope: CoroutineScope,
    isOffered: (CapabilitySnapshot) -> Boolean,
): StateFlow<SourceAccess> =
    access(scope, SourceAccess.PairingRequired) { capabilities ->
        val snapshot =
            when (capabilities) {
                is CapabilityState.Ready -> capabilities.snapshot
                is CapabilityState.Stale -> capabilities.snapshot
                CapabilityState.Empty, CapabilityState.Loading -> null
            }
        when {
            snapshot == null -> SourceAccess.CapabilitiesUnknown
            isOffered(snapshot) -> SourceAccess.Available
            else -> SourceAccess.NotOffered
        }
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
