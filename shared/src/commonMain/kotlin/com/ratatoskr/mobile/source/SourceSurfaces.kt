package com.ratatoskr.mobile.source

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.presentation.AccessibleAction
import com.ratatoskr.mobile.presentation.AccessibleHeading
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.LocalMobileLocale

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceLine(text: SourceText) = BasicText(text.of(LocalMobileLocale.current))

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceFact(
    name: SourceText,
    value: SourceText,
) = SourceLine(SourceText("${name.english}: ${value.english}", "${name.russian}: ${value.russian}"))

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceHeading(text: SourceText) = AccessibleHeading(text.of(LocalMobileLocale.current))

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceAction(
    label: SourceText,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = AccessibleAction(label.of(LocalMobileLocale.current), enabled = enabled, onClick = onClick)

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceEntry(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/** A read with its states: loading, failed, empty and partial. Only the last page can tell that there is nothing. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun <T> SourceContent(
    state: SourceState<*, T>,
    service: SourceText,
    missing: SourceText,
    onMore: () -> Unit,
    empty: SourceText? = null,
    entry: @Composable (T) -> Unit,
) {
    state.items?.forEach { entry(it) }
    if (empty != null && state.items?.isEmpty() == true && state.next == null) SourceLine(empty)
    SourceFoot(state, service, missing, onMore)
}

/** What stands below the part that is loaded. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceFoot(
    state: SourceState<*, *>,
    service: SourceText,
    missing: SourceText,
    onMore: () -> Unit,
    more: SourceText = MORE,
) {
    val locale = LocalMobileLocale.current
    val failure = state.failure
    when {
        state.loading -> AccessibleStatus(LOADING.of(locale))
        failure != null -> {
            AccessibleStatus(failure.text(service, missing).of(locale))
            if (failure.canRetry) SourceAction(RETRY, onClick = onMore)
        }
        state.next != null -> SourceAction(more, onClick = onMore)
    }
}

/** The way from a record to its analysis. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceAnalysisLink(
    state: SourceState<SourceReference, LibrarySourceAnalysis>,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
) = SourceContent(
    state = state,
    service = LIBRARY,
    missing = SourceText("The library has no analysis of this source.", "В библиотеке нет анализа этого источника."),
    onMore = onRetry,
) { analysis ->
    SourceFact(SourceText("Analyzed", "Анализ от"), analysis.analyzedAt.shown())
    SourceAction(SourceText("Open the analysis", "Открыть анализ")) { onOpen(analysis.analysisId) }
}

internal val BACK = SourceText("Back", "Назад")
internal val REFRESH = SourceText("Refresh", "Обновить")
private val LOADING = SourceText("Loading…", "Загрузка…")
private val RETRY = SourceText("Try again", "Попробовать ещё раз")
private val MORE = SourceText("Load more", "Загрузить ещё")
private val LIBRARY = SourceText("The library", "Библиотека")
