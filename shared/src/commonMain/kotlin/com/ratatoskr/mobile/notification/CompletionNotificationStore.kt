package com.ratatoskr.mobile.notification

import androidx.navigation3.runtime.NavKey
import com.ratatoskr.mobile.diagnostics.MobileDiagnosticEvent
import com.ratatoskr.mobile.diagnostics.MobileDiagnosticOutcome
import com.ratatoskr.mobile.diagnostics.MobileDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.concurrent.Volatile

@Serializable
data object NotificationSettingsRoute : NavKey

enum class CompletionSubscriptionAvailability {
    IntegrationPending,
    Available,
}

enum class NativeNotificationPermissionState {
    NotDetermined,
    Granted,
    Denied,
}

enum class CompletionNotificationEffectiveState {
    Unpaired,
    IntegrationPending,
    Disabled,
    PermissionRequired,
    PermissionDenied,
    Enabling,
    Enabled,
}

data class CompletionNotificationState(
    val paired: Boolean,
    val availability: CompletionSubscriptionAvailability,
    val permission: NativeNotificationPermissionState,
    val enabledByUser: Boolean,
    val subscriptionHandlePresent: Boolean,
    val effective: CompletionNotificationEffectiveState,
)

interface NativeNotificationPermissionPort {
    suspend fun requestPermission(): NativeNotificationPermissionState

    suspend fun openSettings()

    suspend fun clearNotifications()
}

interface CompletionSubscriptionPort {
    suspend fun subscribe(): String

    suspend fun unsubscribe(handle: String)
}

object IntegrationPendingNativeNotificationPermissionPort : NativeNotificationPermissionPort {
    override suspend fun requestPermission(): NativeNotificationPermissionState =
        error("Native notification permission cannot be requested without a public subscription contract")

    override suspend fun openSettings() = Unit

    override suspend fun clearNotifications() = Unit
}

object IntegrationPendingCompletionSubscriptionPort : CompletionSubscriptionPort {
    override suspend fun subscribe(): String = error("Platform completion subscription is absent from the pinned public contract")

    override suspend fun unsubscribe(handle: String) = Unit
}

/**
 * The way to a subscription: the choice of the person, the permission of the system, then the server. Answers come
 * on other threads than the questions, so an answer is compared with the current attempt in the step that shows it.
 */
class CompletionNotificationStore(
    availability: CompletionSubscriptionAvailability,
    paired: Boolean,
    permission: NativeNotificationPermissionState,
    private val native: NativeNotificationPermissionPort,
    private val subscriptions: CompletionSubscriptionPort,
    private val scope: CoroutineScope,
    private val diagnostics: MobileDiagnostics = MobileDiagnostics(),
) {
    /** Another one after each change of the pairing, the availability or the choice of the person. */
    @Volatile private var attempt = Attempt()
    private val mutableState =
        MutableStateFlow(
            CompletionNotificationState(
                paired = paired,
                availability = availability,
                permission = permission,
                enabledByUser = false,
                subscriptionHandlePresent = false,
                effective =
                    effective(
                        paired = paired,
                        availability = availability,
                        enabled = false,
                        permission = permission,
                        subscribed = false,
                        inFlight = false,
                    ),
            ),
        )
    val state: StateFlow<CompletionNotificationState> = mutableState

    fun enable() {
        val asked = attempt
        val current = mutableState.value
        if (!current.paired) return
        if (!current.enabledByUser && !show(current, current.with(enabled = true))) return enable()
        proceed(asked)
    }

    fun disable() = startAgain { it.with(enabled = false) }

    fun updateAvailability(value: CompletionSubscriptionAvailability) {
        if (mutableState.value.availability == value) return
        startAgain { it.with(availability = value) }
        proceed(attempt)
    }

    fun updatePaired(value: Boolean) {
        if (mutableState.value.paired == value) return
        startAgain(ended = { if (!value) native.clearNotifications() }) { it.with(paired = value, enabled = false) }
    }

    /** Ends the attempt and gives its subscription back. Nothing that still runs for it can change the state. */
    private fun startAgain(
        ended: suspend () -> Unit = {},
        change: (CompletionNotificationState) -> CompletionNotificationState,
    ) {
        val old = attempt
        attempt = Attempt()
        record(mutableState.updateAndGet(change))
        scope.launch {
            giveBack(old)
            ended()
        }
    }

    /** Takes the next step, unless one is under way or nothing is left to do. */
    private fun proceed(asked: Attempt) {
        val current = mutableState.value
        if (asked !== attempt ||
            !current.paired ||
            !current.enabledByUser ||
            current.availability != CompletionSubscriptionAvailability.Available ||
            current.subscriptionHandlePresent ||
            current.effective == CompletionNotificationEffectiveState.Enabling
        ) {
            return
        }
        if (current.permission == NativeNotificationPermissionState.Denied) {
            if (asked.settingsOpened.compareAndSet(expect = false, update = true)) scope.launch { native.openSettings() }
            return
        }
        if (!show(current, current.with(inFlight = true))) return proceed(asked)
        scope.launch {
            if (current.permission == NativeNotificationPermissionState.Granted) subscribe(asked) else requestPermission(asked)
        }
    }

    private suspend fun requestPermission(asked: Attempt) {
        val result = native.requestPermission()
        answer(asked) { it.with(permission = result) }
        if (result == NativeNotificationPermissionState.Granted) proceed(asked)
    }

    private suspend fun subscribe(asked: Attempt) {
        asked.subscription.value = subscriptions.subscribe()
        answer(asked) { it.with(subscribed = true) }
        // The attempt can end at any moment. Whoever comes last gives the subscription back.
        if (asked !== attempt) giveBack(asked)
    }

    private suspend fun giveBack(ended: Attempt) {
        ended.subscription.getAndUpdate { null }?.let { subscriptions.unsubscribe(it) }
    }

    private fun answer(
        asked: Attempt,
        change: (CompletionNotificationState) -> CompletionNotificationState,
    ) {
        val shown = mutableState.updateAndGet { if (asked === attempt) change(it) else it }
        if (asked === attempt) record(shown)
    }

    /** False when [current] is not the state any more. Then the caller looks again. */
    private fun show(
        current: CompletionNotificationState,
        next: CompletionNotificationState,
    ): Boolean = mutableState.compareAndSet(current, next).also { if (it) record(next) }

    private fun record(state: CompletionNotificationState) {
        diagnostics.record(
            MobileDiagnosticEvent.NotificationStateChanged,
            when (state.effective) {
                CompletionNotificationEffectiveState.Enabled -> MobileDiagnosticOutcome.Succeeded
                CompletionNotificationEffectiveState.PermissionDenied -> MobileDiagnosticOutcome.Rejected
                CompletionNotificationEffectiveState.IntegrationPending -> MobileDiagnosticOutcome.Unavailable
                else -> MobileDiagnosticOutcome.Started
            },
        )
    }

    private class Attempt {
        val subscription = MutableStateFlow<String?>(null)
        val settingsOpened = MutableStateFlow(false)
    }

    private companion object {
        fun CompletionNotificationState.with(
            paired: Boolean = this.paired,
            availability: CompletionSubscriptionAvailability = this.availability,
            permission: NativeNotificationPermissionState = this.permission,
            enabled: Boolean = enabledByUser,
            subscribed: Boolean = false,
            inFlight: Boolean = false,
        ) = CompletionNotificationState(
            paired = paired,
            availability = availability,
            permission = permission,
            enabledByUser = enabled,
            subscriptionHandlePresent = subscribed,
            effective = effective(paired, availability, enabled, permission, subscribed, inFlight),
        )

        fun effective(
            paired: Boolean,
            availability: CompletionSubscriptionAvailability,
            enabled: Boolean,
            permission: NativeNotificationPermissionState,
            subscribed: Boolean,
            inFlight: Boolean,
        ): CompletionNotificationEffectiveState =
            when {
                !paired -> CompletionNotificationEffectiveState.Unpaired
                availability == CompletionSubscriptionAvailability.IntegrationPending ->
                    CompletionNotificationEffectiveState.IntegrationPending
                !enabled -> CompletionNotificationEffectiveState.Disabled
                subscribed -> CompletionNotificationEffectiveState.Enabled
                inFlight -> CompletionNotificationEffectiveState.Enabling
                permission == NativeNotificationPermissionState.Denied ->
                    CompletionNotificationEffectiveState.PermissionDenied
                else -> CompletionNotificationEffectiveState.PermissionRequired
            }
    }
}
