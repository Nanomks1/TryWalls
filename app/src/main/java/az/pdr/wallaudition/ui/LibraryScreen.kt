package az.pdr.wallaudition.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.EditStore
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.SortingLogic
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface LibraryState {
    data object NoFolder : LibraryState
    data object Scanning : LibraryState
    data class Ready(val wallpapers: List<Wallpaper>) : LibraryState
    data object Empty : LibraryState
}

private data class ViewerSession(
    val items: List<Wallpaper>,
    val startIndex: Int,
    val filter: LibraryFilter,
)

/**
 * Library grid backed by SQLite + partial file fingerprints for fast cold
 * starts on large collections (+1,143 images). Opens SortingPagerScreen on a
 * snapshot of the active filter so swiping never jumps to unrelated items.
 */
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val repository = remember { LibraryRepository(context) }
    val store = remember { DecisionStore(context) }
    val editStore = remember { EditStore(context) }
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<LibraryState>(LibraryState.Scanning) }
    var session by remember { mutableStateOf<ViewerSession?>(null) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var overlayMode by remember { mutableStateOf(store.overlayMode) }
    var gridColumns by remember { mutableIntStateOf(store.gridColumns) }
    var canUndo by remember { mutableStateOf(false) }
    var onboarded by remember { mutableStateOf(store.onboarded) }
    val decisions = remember { mutableStateMapOf<String, Decision>() }
    val edits = remember { mutableStateMapOf<String, EditState>() }

    suspend fun hydrateStores() {
        val (loadedDecisions, loadedEdits, hasUndo) = withContext(Dispatchers.IO) {
            Triple(
                store.loadDecisions(),
                editStore.loadAll(),
                store.hasUndo(),
            )
        }
        decisions.clear()
        decisions.putAll(loadedDecisions)
        edits.clear()
        edits.putAll(loadedEdits)
        canUndo = hasUndo
    }

    fun scan(useCacheFirst: Boolean = true) {
        val folder = repository.savedFolder()
        if (folder == null) {
            state = LibraryState.NoFolder
            return
        }
        scope.launch {
            if (useCacheFirst) {
                val cached = runCatching { repository.loadCached(folder) }.getOrDefault(emptyList())
                if (cached.isNotEmpty()) {
                    state = LibraryState.Ready(cached)
                } else {
                    state = LibraryState.Scanning
                }
            } else {
                state = LibraryState.Scanning
            }
            hydrateStores()
            val refreshed = runCatching { repository.scan(folder) }.getOrDefault(emptyList())
            state = if (refreshed.isEmpty()) LibraryState.Empty else LibraryState.Ready(refreshed)
        }
    }

    LaunchedEffect(Unit) { scan(useCacheFirst = true) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            repository.saveFolder(uri)
            scan(useCacheFirst = false)
        }
    }

    BackHandler(enabled = session != null) { session = null }

    if (!onboarded) {
        OnboardingScreen(onDone = {
            store.onboarded = true
            onboarded = true
        })
        return
    }

    val activeSession = session
    if (activeSession != null) {
        SortingPagerScreen(
            sessionItems = activeSession.items,
            startIndex = activeSession.startIndex,
            activeFilter = activeSession.filter,
            decisions = decisions,
            edits = edits,
            overlayMode = overlayMode,
            gridColumns = gridColumns,
            canUndo = canUndo,
            onOverlayModeChange = {
                overlayMode = it
                store.overlayMode = it
            },
            onGridColumnsChange = {
                gridColumns = it
                store.gridColumns = it
            },
            onLastSeenChange = { store.lastSeenFingerprint = it },
            onDecide = { wallpaper, decision ->
                val previous = decisions[wallpaper.fingerprint]
                decisions[wallpaper.fingerprint] = decision
                canUndo = true
                scope.launch(Dispatchers.IO) {
                    store.pushUndo(wallpaper.fingerprint, previous)
                    store.saveDecision(wallpaper.fingerprint, decision)
                }
            },
            onUndo = { onRestored ->
                scope.launch {
                    val restoredFingerprint = withContext(Dispatchers.IO) {
                        val undone = store.popUndo() ?: return@withContext null
                        store.saveDecision(undone.fingerprint, undone.previous)
                        Triple(undone.fingerprint, undone.previous, store.hasUndo())
                    }
                    if (restoredFingerprint == null) {
                        canUndo = false
                        onRestored(null)
                    } else {
                        val (fp, prev, moreUndo) = restoredFingerprint
                        if (prev == null) decisions.remove(fp) else decisions[fp] = prev
                        canUndo = moreUndo
                        onRestored(fp)
                    }
                }
            },
            onEditChange = { fingerprint, newEdit ->
                if (newEdit.isDefault) edits.remove(fingerprint) else edits[fingerprint] = newEdit
            },
            onEditPersist = { fingerprint, newEdit ->
                scope.launch(Dispatchers.IO) {
                    editStore.save(fingerprint, newEdit)
                }
            },
            onClose = { session = null },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
        )
        when (val current = state) {
            LibraryState.NoFolder -> CenteredMessage(
                text = stringResource(R.string.library_no_folder),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
                buttonTestTag = "pick_folder_button",
            )

            LibraryState.Scanning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.library_scanning),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }

            LibraryState.Empty -> CenteredMessage(
                text = stringResource(R.string.library_empty),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
                buttonTestTag = "pick_folder_empty_button",
            )

            is LibraryState.Ready -> {
                val wallpapers = current.wallpapers
                val decidedCount = wallpapers.count { decisions.containsKey(it.fingerprint) }
                Text(
                    text = stringResource(R.string.library_progress, decidedCount, wallpapers.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp, end = 16.dp),
                )
                val resumeIndex = SortingLogic.resumeIndex(
                    items = wallpapers,
                    lastSeenKey = store.lastSeenFingerprint,
                    keyOf = { it.fingerprint },
                    decisionOf = { decisions[it.fingerprint] },
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (resumeIndex >= 0 && decidedCount < wallpapers.size) {
                        item {
                            AssistChip(
                                onClick = {
                                    session = ViewerSession(
                                        items = wallpapers,
                                        startIndex = resumeIndex,
                                        filter = LibraryFilter.ALL,
                                    )
                                },
                                label = { Text(stringResource(R.string.library_resume)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("resume_chip"),
                            )
                        }
                    }
                    item {
                        AssistChip(
                            onClick = { picker.launch(null) },
                            label = { Text(stringResource(R.string.library_change_folder)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("change_folder_chip"),
                        )
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(LibraryFilter.entries) { entry ->
                        val count = when (entry) {
                            LibraryFilter.ALL -> wallpapers.size
                            LibraryFilter.UNDECIDED -> wallpapers.size - decidedCount
                            LibraryFilter.KEEP -> wallpapers.count { decisions[it.fingerprint] == Decision.KEEP }
                            LibraryFilter.MAYBE -> wallpapers.count { decisions[it.fingerprint] == Decision.MAYBE }
                            LibraryFilter.REJECT -> wallpapers.count { decisions[it.fingerprint] == Decision.REJECT }
                        }
                        FilterChip(
                            selected = filter == entry,
                            onClick = { filter = entry },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.library_filter_count,
                                        stringResource(entry.labelRes()),
                                        count,
                                    ),
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("filter_chip_${entry.name.lowercase()}"),
                        )
                    }
                }
                val visible = SortingLogic.filterItems(
                    items = wallpapers,
                    filter = filter,
                    decisionOf = { decisions[it.fingerprint] },
                )
                if (visible.isEmpty()) {
                    CenteredMessage(text = stringResource(R.string.library_filter_empty))
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 96.dp),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(
                            items = visible,
                            key = { _, item -> item.uri.toString() },
                        ) { index, wallpaper ->
                            val thumbRequest = remember(wallpaper.uri) {
                                ImageRequest.Builder(context)
                                    .data(wallpaper.uri)
                                    .size(300)
                                    .build()
                            }
                            Box(
                                modifier = Modifier
                                    .aspectRatio(0.55f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable {
                                        session = ViewerSession(
                                            items = visible,
                                            startIndex = index,
                                            filter = filter,
                                        )
                                    },
                            ) {
                                AsyncImage(
                                    model = thumbRequest,
                                    contentDescription = wallpaper.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                decisions[wallpaper.fingerprint]?.let { decision ->
                                    Text(
                                        text = stringResource(decision.labelRes()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = decision.contentColor(),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(decision.containerColor())
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
