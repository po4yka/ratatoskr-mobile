package com.ratatoskr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.ratatoskr.mobile.github.GithubApplicationGraph
import com.ratatoskr.mobile.github.GithubDetailRoute
import com.ratatoskr.mobile.github.GithubDetailSurface
import com.ratatoskr.mobile.identity.DeviceIdentityAction
import com.ratatoskr.mobile.identity.DeviceIdentityUiState
import com.ratatoskr.mobile.identity.DeviceIdentityViewModel
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.IdentityFailure
import com.ratatoskr.mobile.library.ArticleReaderRoute
import com.ratatoskr.mobile.library.CollectionRoute
import com.ratatoskr.mobile.library.ContentRouteResult
import com.ratatoskr.mobile.library.LibraryAccess
import com.ratatoskr.mobile.library.LibraryApplicationGraph
import com.ratatoskr.mobile.library.LibraryCollectionSurface
import com.ratatoskr.mobile.library.LibraryCollectionsRoute
import com.ratatoskr.mobile.library.LibraryCollectionsSurface
import com.ratatoskr.mobile.library.LibraryListRoute
import com.ratatoskr.mobile.library.LibraryListSurface
import com.ratatoskr.mobile.library.LibraryPagedState
import com.ratatoskr.mobile.library.LibraryReaderActions
import com.ratatoskr.mobile.library.LibraryReaderState
import com.ratatoskr.mobile.library.LibraryReaderSurface
import com.ratatoskr.mobile.library.LibrarySearchRoute
import com.ratatoskr.mobile.library.LibrarySearchSurface
import com.ratatoskr.mobile.library.LibraryTagItemsRoute
import com.ratatoskr.mobile.library.LibraryTagItemsSurface
import com.ratatoskr.mobile.library.LibraryTagsRoute
import com.ratatoskr.mobile.library.LibraryTagsSurface
import com.ratatoskr.mobile.library.LibraryUnavailability
import com.ratatoskr.mobile.library.OrganizeCommand
import com.ratatoskr.mobile.library.RepositoryRoute
import com.ratatoskr.mobile.notification.CompletionNotificationStore
import com.ratatoskr.mobile.notification.NotificationSettingsRoute
import com.ratatoskr.mobile.notification.NotificationSettingsSurface
import com.ratatoskr.mobile.operation.OperationDetailRoute
import com.ratatoskr.mobile.operation.OperationDetailStore
import com.ratatoskr.mobile.operation.OperationDetailSurface
import com.ratatoskr.mobile.operation.OperationListRoute
import com.ratatoskr.mobile.operation.OperationListStore
import com.ratatoskr.mobile.operation.OperationListSurface
import com.ratatoskr.mobile.presentation.AccessibleAction
import com.ratatoskr.mobile.presentation.AccessibleHeading
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.presentation.MobileLocale
import com.ratatoskr.mobile.presentation.MobileStringKey
import com.ratatoskr.mobile.presentation.MobileStrings
import com.ratatoskr.mobile.presentation.ValueTextField
import com.ratatoskr.mobile.share.ShareIntakeRejection
import com.ratatoskr.mobile.share.ShareRejectionSurface
import com.ratatoskr.mobile.share.ShareStagingStore
import com.ratatoskr.mobile.share.ShareStagingSurface
import com.ratatoskr.mobile.source.GithubCatalogRoute
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceApplicationGraph
import com.ratatoskr.mobile.source.SourceRoute
import com.ratatoskr.mobile.source.SourceScreen
import com.ratatoskr.mobile.storage.LocalStorageRoute
import com.ratatoskr.mobile.storage.LocalStorageStore
import com.ratatoskr.mobile.storage.LocalStorageSurface

@Composable
@Suppress("ktlint:standard:function-naming")
fun RatatoskrApp(
    sessionManager: DeviceSessionManager,
    shareStore: ShareStagingStore? = null,
    shareRejection: ShareIntakeRejection? = null,
    onDismissShareRejection: () -> Unit = {},
    operationListStore: OperationListStore? = null,
    initialOperationId: String? = null,
    operationDetailStore: ((String) -> OperationDetailStore)? = null,
    detailPollingVisible: Boolean = true,
    onDetailStoreActive: (OperationDetailStore?) -> Unit = {},
    library: LibraryApplicationGraph? = null,
    github: GithubApplicationGraph? = null,
    sources: SourceApplicationGraph? = null,
    initialContentRoute: ContentRouteResult? = null,
    localStorageStore: LocalStorageStore? = null,
    notificationStore: CompletionNotificationStore? = null,
    locale: MobileLocale = MobileLocale.English,
) {
    val identityViewModel = viewModel { DeviceIdentityViewModel(sessionManager) }
    val state by identityViewModel.uiState.collectAsState()
    var route: NavKey? by remember(initialOperationId, initialContentRoute) {
        mutableStateOf(
            (initialContentRoute as? ContentRouteResult.Accepted)?.route
                ?: initialOperationId?.let(::OperationDetailRoute),
        )
    }

    var readerOrigin: NavKey by remember { mutableStateOf(LibraryListRoute) }

    fun openAnalysis(
        analysisId: String,
        origin: NavKey,
    ) {
        readerOrigin = origin
        route = ArticleReaderRoute(analysisId)
    }

    CompositionLocalProvider(LocalMobileLocale provides locale) {
        Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
            if (shareRejection != null) {
                ShareRejectionSurface(shareRejection, onDismissShareRejection)
            } else if (shareStore != null) {
                val stagingState by shareStore.state.collectAsState()
                ShareStagingSurface(stagingState, shareStore::dispatch)
            } else {
                when (val currentRoute = route) {
                    GithubDetailRoute -> {
                        val graph = github
                        if (graph == null) {
                            IdentitySurface(
                                state,
                                identityViewModel::dispatch,
                                onOpenOperations = { route = OperationListRoute },
                                onOpenLibrary = { route = LibraryListRoute },
                            )
                        } else {
                            val detail by graph.detailStore.state.collectAsState()
                            GithubDetailSurface(
                                state = detail,
                                onSelect = graph.detailStore::select,
                                onConfirm = graph.detailStore::confirm,
                                onCancel = graph.detailStore::cancel,
                                onRetryUncertain = graph.detailStore::retryUncertain,
                                onBack = { route = null },
                            )
                        }
                    }
                    is SourceRoute -> {
                        if (sources == null) {
                            LaunchedEffect(Unit) { route = null }
                        } else {
                            SourceScreen(
                                route = currentRoute,
                                graph = sources,
                                onRoute = { route = it },
                                onOpenAnalysis = { openAnalysis(it, currentRoute) },
                            )
                        }
                    }
                    OperationListRoute -> {
                        val store = operationListStore
                        if (store == null) {
                            IdentitySurface(
                                state,
                                identityViewModel::dispatch,
                                onOpenOperations = { route = OperationListRoute },
                            )
                        } else {
                            val operations by store.state.collectAsState()
                            val unsent by store.unsent.collectAsState()
                            LaunchedEffect(store) { store.refresh() }
                            OperationListSurface(
                                state = operations,
                                unsent = unsent,
                                onRefresh = store::refresh,
                                onOpen = { route = OperationDetailRoute(it) },
                            )
                        }
                    }
                    is OperationDetailRoute -> {
                        val store =
                            remember(currentRoute.operationId) {
                                operationDetailStore?.invoke(currentRoute.operationId)
                            }
                        if (store == null) {
                            IdentitySurface(
                                state,
                                identityViewModel::dispatch,
                                onOpenOperations = { route = OperationListRoute },
                            )
                        } else {
                            val detail by store.state.collectAsState()
                            DisposableEffect(store) {
                                onDetailStoreActive(store)
                                onDispose {
                                    store.setVisible(false)
                                    onDetailStoreActive(null)
                                }
                            }
                            DisposableEffect(store, detailPollingVisible) {
                                store.setVisible(detailPollingVisible)
                                onDispose { store.setVisible(false) }
                            }
                            OperationDetailSurface(
                                state = detail,
                                onRetry = store::retry,
                                onPair = { route = null },
                                onCancel = store::cancel,
                                onOpenAnalysis = { openAnalysis(it, currentRoute) },
                            )
                        }
                    }
                    LibraryListRoute -> {
                        val graph = library
                        if (graph == null) {
                            IdentitySurface(
                                state,
                                identityViewModel::dispatch,
                                onOpenOperations = { route = OperationListRoute },
                                onOpenLibrary = { route = LibraryListRoute },
                            )
                        } else {
                            val libraryState by graph.listStore.state.collectAsState()
                            LaunchedEffect(graph.listStore) { graph.listStore.refresh() }
                            LibraryListSurface(
                                state = libraryState,
                                onRefresh = graph.listStore::refresh,
                                onReplaceReadState = graph.listStore::replaceReadState,
                                onOpen = { openAnalysis(it, LibraryListRoute) },
                                onOpenSearch = { route = LibrarySearchRoute },
                                onOpenTags = { route = LibraryTagsRoute },
                                onOpenCollections = { route = LibraryCollectionsRoute },
                            )
                        }
                    }
                    LibrarySearchRoute -> {
                        val graph = library
                        if (graph == null) {
                            route = LibraryListRoute
                        } else {
                            val searchState by graph.searchStore.state.collectAsState()
                            LibrarySearchSurface(
                                state = searchState,
                                onQueryChanged = graph.searchStore::updateQuery,
                                onSubmit = graph.searchStore::submit,
                                onRetry = graph.searchStore::retry,
                                onLoadMore = graph.searchStore::loadMore,
                                onOpen = { openAnalysis(it.analysisId, LibrarySearchRoute) },
                            )
                        }
                    }
                    LibraryTagsRoute ->
                        LibraryScreen(library, onMissing = { route = null }) { graph ->
                            val tags by graph.tags.state.collectAsState()
                            val organize by graph.organizeStore.state.collectAsState()
                            LaunchedEffect(graph) {
                                graph.organizeStore.clear()
                                graph.tags.refresh()
                            }
                            ReloadWhenAvailable(graph, (tags as? LibraryPagedState.Unavailable)?.reason, graph.tags::refresh)
                            LibraryTagsSurface(
                                state = tags,
                                organize = organize,
                                onRun = graph.organizeStore::run,
                                onOpen = { route = LibraryTagItemsRoute(it.tagId, it.name) },
                                onRefresh = graph.tags::refresh,
                                onLoadMore = graph.tags::loadMore,
                                onBack = { route = LibraryListRoute },
                            )
                        }
                    is LibraryTagItemsRoute ->
                        LibraryScreen(library, onMissing = { route = null }) { graph ->
                            val store = remember(graph, currentRoute.tagId) { graph.tagItems(currentRoute.tagId) }
                            val items by store.state.collectAsState()
                            LaunchedEffect(store) { store.refresh() }
                            ReloadWhenAvailable(graph, (items as? LibraryPagedState.Unavailable)?.reason, store::refresh)
                            LibraryTagItemsSurface(
                                name = currentRoute.name,
                                state = items,
                                onOpen = { openAnalysis(it, currentRoute) },
                                onRefresh = store::refresh,
                                onLoadMore = store::loadMore,
                                onBack = { route = LibraryTagsRoute },
                            )
                        }
                    LibraryCollectionsRoute ->
                        LibraryScreen(library, onMissing = { route = null }) { graph ->
                            val collections by graph.collections.state.collectAsState()
                            val organize by graph.organizeStore.state.collectAsState()
                            LaunchedEffect(graph) {
                                graph.organizeStore.clear()
                                graph.collections.refresh()
                            }
                            ReloadWhenAvailable(graph, (collections as? LibraryPagedState.Unavailable)?.reason, graph.collections::refresh)
                            LibraryCollectionsSurface(
                                state = collections,
                                organize = organize,
                                onRun = graph.organizeStore::run,
                                onOpen = { route = CollectionRoute(it) },
                                onRefresh = graph.collections::refresh,
                                onLoadMore = graph.collections::loadMore,
                                onBack = { route = LibraryListRoute },
                            )
                        }
                    is CollectionRoute ->
                        LibraryScreen(library, onMissing = { route = null }) { graph ->
                            val store =
                                remember(graph, currentRoute.collectionId) {
                                    graph.collectionItems(currentRoute.collectionId)
                                }
                            val items by store.state.collectAsState()
                            val organize by graph.organizeStore.state.collectAsState()
                            LaunchedEffect(store) {
                                graph.organizeStore.clear()
                                store.refresh()
                            }
                            ReloadWhenAvailable(graph, (items as? LibraryPagedState.Unavailable)?.reason, store::refresh)
                            LibraryCollectionSurface(
                                collectionId = currentRoute.collectionId,
                                state = items,
                                organize = organize,
                                onRun = graph.organizeStore::run,
                                onOpen = { openAnalysis(it, currentRoute) },
                                onRefresh = store::refresh,
                                onLoadMore = store::loadMore,
                                onBack = { route = LibraryCollectionsRoute },
                            )
                        }
                    is RepositoryRoute -> {
                        val graph = github
                        if (graph == null) {
                            route = null
                        } else {
                            LaunchedEffect(currentRoute) {
                                graph.detailStore.load(
                                    "https://github.com/${currentRoute.owner}/${currentRoute.repository}",
                                )
                                route = GithubDetailRoute
                            }
                            BasicText(MobileStrings.value(MobileStringKey.RepositoryOpening, locale))
                        }
                    }
                    is ArticleReaderRoute ->
                        LibraryScreen(library, onMissing = { route = null }) { graph ->
                            val reader by graph.readerStore.state.collectAsState()
                            val tags by graph.tags.state.collectAsState()
                            val collections by graph.collections.state.collectAsState()
                            val organize by graph.organizeStore.state.collectAsState()
                            LaunchedEffect(graph, currentRoute) {
                                graph.organizeStore.clear()
                                graph.readerStore.load(currentRoute.analysisId)
                            }
                            ReloadWhenAvailable(graph, (reader as? LibraryReaderState.Unavailable)?.reason) {
                                graph.readerStore.load(currentRoute.analysisId)
                            }
                            LibraryReaderSurface(
                                state = reader,
                                tags = tags,
                                collections = collections,
                                organize = organize,
                                actions =
                                    LibraryReaderActions(
                                        onBack = { route = readerOrigin },
                                        onRetry = { graph.readerStore.load(currentRoute.analysisId) },
                                        onLoadMoreDocument = graph.readerStore::loadMoreDocument,
                                        onFavorite = graph.readerStore::replaceFavorite,
                                        onReadState = graph.readerStore::replaceReadState,
                                        onShowTags = graph.tags::refresh,
                                        onLoadMoreTags = graph.tags::loadMore,
                                        onSetTag = graph.readerStore::setTag,
                                        onCreateTag = graph.readerStore::createTag,
                                        onShowCollections = graph.collections::refresh,
                                        onLoadMoreCollections = graph.collections::loadMore,
                                        onAddToCollection = { collectionId ->
                                            graph.organizeStore.run(
                                                OrganizeCommand.AddToCollection(collectionId, currentRoute.analysisId),
                                            )
                                        },
                                    ),
                            )
                        }
                    LocalStorageRoute -> {
                        val store = localStorageStore
                        if (store == null) {
                            route = null
                        } else {
                            val storageState by store.state.collectAsState()
                            LocalStorageSurface(storageState, store::dispatch) { route = null }
                        }
                    }
                    NotificationSettingsRoute -> {
                        val store = notificationStore
                        if (store == null) {
                            route = null
                        } else {
                            val notificationState by store.state.collectAsState()
                            NotificationSettingsSurface(
                                state = notificationState,
                                onEnable = store::enable,
                                onDisable = store::disable,
                                onBack = { route = null },
                            )
                        }
                    }
                    else -> {
                        val githubAccess =
                            sources
                                ?.github
                                ?.access
                                ?.collectAsState()
                                ?.value
                        IdentitySurface(
                            state,
                            identityViewModel::dispatch,
                            onOpenOperations = { route = OperationListRoute },
                            onOpenLibrary = { route = LibraryListRoute },
                            onOpenStorage = localStorageStore?.let { { route = LocalStorageRoute } },
                            onOpenNotifications = notificationStore?.let { { route = NotificationSettingsRoute } },
                            onOpenGithub =
                                {
                                    sources?.github?.refresh()
                                    route = GithubCatalogRoute
                                }.takeIf { githubAccess == SourceAccess.Available },
                        )
                    }
                }
            }
        }
    }
}

/** Shows a library screen. Without a library graph there is nothing to show, so the route ends. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun LibraryScreen(
    library: LibraryApplicationGraph?,
    onMissing: () -> Unit,
    content: @Composable (LibraryApplicationGraph) -> Unit,
) {
    if (library == null) {
        LaunchedEffect(Unit) { onMissing() }
    } else {
        content(library)
    }
}

/** A link can open a screen before the session is restored, so the screen reads again when it may. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun ReloadWhenAvailable(
    graph: LibraryApplicationGraph,
    reason: LibraryUnavailability?,
    reload: () -> Unit,
) {
    val access by graph.access.collectAsState()
    val waited =
        reason == LibraryUnavailability.RePairingRequired || reason == LibraryUnavailability.CapabilityUnavailable
    LaunchedEffect(access) {
        if (waited && access is LibraryAccess.Available) reload()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun IdentitySurface(
    state: DeviceIdentityUiState,
    dispatch: (DeviceIdentityAction) -> Unit,
    onOpenOperations: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onOpenStorage: (() -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    onOpenGithub: (() -> Unit)? = null,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AccessibleHeading("Ratatoskr")
        when (state) {
            is DeviceIdentityUiState.PairingForm -> PairingForm(state, dispatch)
            DeviceIdentityUiState.Working -> BasicText("Working…")
            is DeviceIdentityUiState.Paired ->
                PairedSession(
                    state,
                    dispatch,
                    onOpenOperations,
                    onOpenLibrary,
                    onOpenStorage,
                    onOpenNotifications,
                    onOpenGithub,
                )
            DeviceIdentityUiState.RePairingRequired -> {
                BasicText("This device session was revoked and local data was erased. Restart Ratatoskr to pair again.")
            }
            DeviceIdentityUiState.ErasureIncomplete ->
                BasicText(
                    "This device session was revoked, but some local data could not be erased. " +
                        "Close Ratatoskr completely and open it again to repeat the erasure.",
                )
            is DeviceIdentityUiState.Failed -> BasicText(state.failure.safeMessage())
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun PairingForm(
    state: DeviceIdentityUiState.PairingForm,
    dispatch: (DeviceIdentityAction) -> Unit,
) {
    BasicText("Pair this device with your Platform identity.")
    PairingTextField(
        value = state.origin,
        onValueChange = { dispatch(DeviceIdentityAction.OriginChanged(it)) },
        label = "Platform HTTPS origin",
    )
    PairingTextField(
        value = state.code,
        onValueChange = { dispatch(DeviceIdentityAction.CodeChanged(it)) },
        label = "Pairing code",
        secure = true,
    )
    PairingTextField(
        value = state.displayName,
        onValueChange = { dispatch(DeviceIdentityAction.DisplayNameChanged(it)) },
        label = "Device name (optional)",
    )
    state.error?.let { BasicText(it.safeMessage(), style = TextStyle(color = Color(0xFFB00020))) }
    ActionButton(
        label = "Pair device",
        enabled = state.origin.isNotBlank() && state.code.isNotBlank(),
        onClick = { dispatch(DeviceIdentityAction.SubmitPairing) },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun PairedSession(
    state: DeviceIdentityUiState.Paired,
    dispatch: (DeviceIdentityAction) -> Unit,
    onOpenOperations: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenStorage: (() -> Unit)?,
    onOpenNotifications: (() -> Unit)?,
    onOpenGithub: (() -> Unit)?,
) {
    BasicText("Paired with ${state.origin}")
    state.pairingFailure?.let { BasicText(it.safeMessage(), style = TextStyle(color = Color(0xFFB00020))) }
    BasicText(if (state.capabilitiesFresh) "Capabilities are current" else "Capabilities are unavailable or stale")
    if (state.capabilities.isNotEmpty()) {
        BasicText(state.capabilities.sorted().joinToString(separator = "\n"))
    }
    ActionButton("Refresh capabilities") { dispatch(DeviceIdentityAction.RefreshCapabilities) }
    ActionButton("Operations", onClick = onOpenOperations)
    ActionButton("Library", onClick = onOpenLibrary)
    onOpenGithub?.let { ActionButton("GitHub", onClick = it) }
    onOpenStorage?.let { ActionButton("Local storage", onClick = it) }
    onOpenNotifications?.let { ActionButton("Operation notifications", onClick = it) }
    ActionButton("Sign out on this device") { dispatch(DeviceIdentityAction.SignOut) }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun PairingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    secure: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(label)
        ValueTextField(
            value = value,
            onValueChange = onValueChange,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color.Gray)
                    .padding(12.dp),
            singleLine = true,
            secure = secure,
        )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ActionButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    AccessibleAction(label, enabled = enabled, onClick = onClick)
}

private fun IdentityFailure.safeMessage(): String =
    when (this) {
        IdentityFailure.InvalidOrigin -> "Enter a canonical HTTPS Platform origin."
        IdentityFailure.Validation -> "The pairing request is not valid."
        IdentityFailure.PairingRefused -> "The pairing code cannot be accepted."
        IdentityFailure.Unauthorized -> "Authorization is no longer available."
        is IdentityFailure.Unavailable -> "Platform is temporarily unavailable."
        IdentityFailure.Uncertain -> "The pairing outcome is uncertain. Request a new code."
        IdentityFailure.InvalidResponse -> "Platform returned an invalid response."
        IdentityFailure.SecureStorage -> "Secure device storage is unavailable."
    }
