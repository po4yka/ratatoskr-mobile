package com.ratatoskr.mobile.operation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.presentation.AccessibleAction
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.presentation.MobileLocale
import com.ratatoskr.mobile.presentation.MobileStringKey
import com.ratatoskr.mobile.presentation.MobileStrings
import kotlinx.serialization.Serializable

@Serializable
data object OperationListRoute : NavKey

@Serializable
data class OperationDetailRoute(
    val operationId: String,
) : NavKey

@Composable
@Suppress("ktlint:standard:function-naming")
fun OperationListSurface(
    state: OperationListState,
    unsent: List<UnsentCapture> = emptyList(),
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
) {
    var staleOperations by remember { mutableStateOf(emptyList<OperationPresentation>()) }
    if (state is OperationListState.Content) {
        SideEffect { staleOperations = state.operations }
    }
    StatusColumn("Operations") {
        UnsentRows(unsent)
        when (state) {
            OperationListState.Idle -> BasicText("Open operations to load status.")
            OperationListState.Loading -> BasicText("Loading operations…")
            OperationListState.Empty -> BasicText("No operations yet.")
            is OperationListState.Content -> OperationRows(state.operations, onOpen)
            OperationListState.Offline -> {
                BasicText("Offline")
                if (staleOperations.isNotEmpty()) {
                    BasicText("Last known status")
                    OperationRows(staleOperations, onOpen)
                }
                StatusButton("Retry", onRefresh)
            }
            OperationListState.RePairingRequired -> BasicText("Pair device to view operations.")
            is OperationListState.Failed -> {
                BasicText("Operations are unavailable.")
                if (state.canRetry) StatusButton("Retry", onRefresh)
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun UnsentRows(captures: List<UnsentCapture>) {
    if (captures.isEmpty()) return
    val locale = LocalMobileLocale.current
    BasicText(MobileStrings.value(MobileStringKey.UnsentTitle, locale), Modifier.semantics { heading() })
    captures.forEach { capture ->
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            BasicText(capture.title)
            BasicText(capture.reason.text(locale))
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun OperationRows(
    operations: List<OperationPresentation>,
    onOpen: (String) -> Unit,
) {
    operations.forEach { operation ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(operation.operationId) }
                    .padding(vertical = 12.dp),
        ) {
            BasicText(operation.kind)
            BasicText(operation.status.label())
            operation.stage?.let { BasicText(it.replace('_', ' ')) }
            operation.progressPercent?.let { BasicText("$it%") }
            BasicText(operation.statusChangedAt.toString())
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun OperationDetailSurface(
    state: OperationDetailState,
    onRetry: () -> Unit,
    onPair: () -> Unit,
    onCancel: () -> Unit = {},
    onOpenAnalysis: (String) -> Unit = {},
) {
    val locale = LocalMobileLocale.current
    StatusColumn("Operation status") {
        when (state) {
            OperationDetailState.Idle -> BasicText("Open an operation to load status.")
            OperationDetailState.Loading -> BasicText("Loading operation…")
            is OperationDetailState.Content -> {
                val operation = state.operation
                AccessibleStatus(operation.status.label())
                operation.progressPercent?.let { BasicText("$it%") }
                operation.stage?.let { BasicText(it.replace('_', ' ')) }
                BasicText("${operation.warningCount} ${countLabel(operation.warningCount, "warning")}")
                AccessibleStatus(
                    "${operation.errorCount} ${countLabel(operation.errorCount, "error")}",
                    live = false,
                )
                BasicText("${operation.resultCount} ${countLabel(operation.resultCount, "result")}")
                operation.problemCodes
                    .map { operationProblemText(it, locale) }
                    .distinct()
                    .forEach { AccessibleStatus(it, live = false) }
                operation.analysisId?.let { analysisId ->
                    StatusButton(MobileStrings.value(MobileStringKey.OperationOpenAnalysis, locale)) {
                        onOpenAnalysis(analysisId)
                    }
                }
                CancelControl(state, locale, onCancel)
            }
            OperationDetailState.Offline -> {
                BasicText("Offline")
                StatusButton("Retry", onRetry)
            }
            OperationDetailState.RePairingRequired -> {
                BasicText("Authorization is no longer available.")
                StatusButton("Pair device", onPair)
            }
            OperationDetailState.NotFoundOrNotOwned -> BasicText("Operation is unavailable.")
            is OperationDetailState.Failed -> {
                BasicText("Operation status could not be refreshed.")
                if (state.requiresManualRetry) StatusButton("Retry", onRetry)
            }
        }
    }
}

/** Stopping loses the rest of the result, so the first press only asks. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun CancelControl(
    state: OperationDetailState.Content,
    locale: MobileLocale,
    onCancel: () -> Unit,
) {
    var asking by remember(state.operation.operationId) { mutableStateOf(false) }

    fun string(key: MobileStringKey) = MobileStrings.value(key, locale)
    when (state.cancellation) {
        OperationCancellation.None -> Unit
        OperationCancellation.Sending -> AccessibleStatus(string(MobileStringKey.OperationCancelSending))
        OperationCancellation.Requested -> AccessibleStatus(string(MobileStringKey.OperationCancelRequested))
        OperationCancellation.NotPossible -> AccessibleStatus(string(MobileStringKey.OperationCancelNotPossible))
        OperationCancellation.Failed -> AccessibleStatus(string(MobileStringKey.OperationCancelFailed))
    }
    val pending =
        state.cancellation == OperationCancellation.Sending || state.cancellation == OperationCancellation.Requested
    if (!state.operation.cancellable || pending) return
    if (asking) {
        AccessibleStatus(string(MobileStringKey.OperationCancelExplanation))
        StatusButton(string(MobileStringKey.OperationCancelConfirm)) {
            asking = false
            onCancel()
        }
        StatusButton(string(MobileStringKey.OperationCancelKeep)) { asking = false }
    } else {
        StatusButton(string(MobileStringKey.OperationCancelAction)) { asking = true }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun StatusColumn(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(
            title,
            modifier = Modifier.semantics { heading() },
            style = TextStyle(fontSize = 28.sp),
        )
        content()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun StatusButton(
    label: String,
    onClick: () -> Unit,
) {
    AccessibleAction(label, onClick = onClick)
}

private fun OperationStatus.label(): String =
    when (this) {
        OperationStatus.ACCEPTED -> "Accepted"
        OperationStatus.QUEUED -> "Queued"
        OperationStatus.RUNNING -> "Running"
        OperationStatus.SUCCEEDED -> "Completed"
        OperationStatus.PARTIALLY_SUCCEEDED -> "Partially completed"
        OperationStatus.FAILED -> "Failed"
        OperationStatus.CANCELLED -> "Cancelled"
    }

private fun countLabel(
    count: Int,
    singular: String,
): String = if (count == 1) singular else "${singular}s"
