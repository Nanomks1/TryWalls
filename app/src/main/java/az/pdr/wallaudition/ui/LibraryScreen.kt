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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import az.pdr.wallaudition.live.LivePermissions
import az.pdr.wallaudition.live.LiveSessionController
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.SortingLogic
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface LibraryState {
    data object NoFolder : LibraryState
    data class Scanning(val foundCount: Int) : LibraryState
    data class Ready(val wallpapers: List<Wallpaper>) : LibraryState
    data object Empty : LibraryState
}

private data class ViewerSession(
    val items: List<Wallpaper>,
    val startIndex: Int,
    val filter: LibraryFilter,
)

private data class IndexingProgress(
    val done: Int,
    val total: Int,
)

/**
 * Library grid using a fast two-stage SAF scan:
 * 1) Metadata scan shows the grid immediately with a live count.
 * 2) Bounded parallel fingerprinting runs quietly in the background and
 *    pauses while the full-screen viewer is open.
 * Decisions/edits resolve fingerprints via [resolvedFingerprints] so zero
 * actions are lost even if the user starts sorting immediately.
 */
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val repository = remember { LibraryRepository(context) }
    val store = remember { DecisionStore(context) }
    val editStore = remember { EditStore(context) }
    val liveController = remember { LiveSessionController.getInstance(context) }
    val liveState by liveController.state.collectAsState()
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<LibraryState>(LibraryState.Scanning(0)) }
    var session by remember { mutableStateOf<ViewerSession?>(null) }
    var liveSetupSession by remember { mutableStateOf<ViewerSession?>(null) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var overlayMode by remember { mutableStateOf(store.overlayMode) }
    var gridColumns by remember { mutableIntStateOf(store.gridColumns) }
    var canUndo by remember { mutableStateOf(false) }
    var onboarded by remember { mutableStateOf(store.onboarded) }
    var indexingProgress by remember { mutableStateOf<IndexingProgress?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }

    val resolvedFingerprints = remember { mutableStateMapOf<String, String>() }
    val decisions = remember { mutableStateMapOf<String, Decision>() }
    val edits = remember { mutableStateMapOf<String, EditState>() }

    fun keyOf(wallpaper: Wallpaper): String =
        resolvedFingerprints[wallpaper.uri.toString()] ?: wallpaper.fingerprint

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

    suspend fun ensureKey(wallpaper: Wallpaper): String {
        val existing = keyOf(wallpaper)
        if (existing.isNotEmpty()) return existing
        val computed = repository.ensureFingerprint(wallpaper)
        resolvedFingerprints[wallpaper.uri.toString()] = computed
        return computed
    }

    fun scan(useCacheFirst: Boolean = true) {
        val folder = repository.savedFolder()
        if (folder == null) {
            state = LibraryState.NoFolder
            return
        }
        scanJob?.cancel()
        indexingProgress = null
        scanJob = scope.launch {
            if (useCacheFirst) {
                val cached = runCatching { repository.loadCached(folder) }.getOrDefault(emptyList())
                if (cached.isNotEmpty()) {
                    cached.forEach { if (it.hasFingerprint) resolvedFingerprints[it.uri.toString()] = it.fingerprint }
                    state = LibraryState.Ready(cached)
                } else {
                    state = LibraryState.Scanning(0)
                }
            } else {
                resolvedFingerprints.clear()
                state = LibraryState.Scanning(0)
            }
            hydrateStores()
            val scanned = runCatching {
                repository.scanMetadata(folder) { count ->
                    if (state is LibraryState.Scanning) {
                        state = LibraryState.Scanning(count)
                    }
                }
            }.getOrDefault(emptyList())
            scanned.forEach {
                if (it.hasFingerprint) {
                    resolvedFingerprints[it.uri.toString()] = it.fingerprint
                }
            }
            state = if (scanned.isEmpty()) LibraryState.Empty else LibraryState.Ready(scanned)
        }
    }

    LaunchedEffect(Unit) { scan(useCacheFirst = true) }

    // Sync decisions and newly resolved fingerprints from the live floating session.
    LaunchedEffect(liveState.decisions, liveState.resolvedFingerprints, liveState.canUndo) {
        if (liveState.resolvedFingerprints.isNotEmpty()) {
            resolvedFingerprints.putAll(liveState.resolvedFingerprints)
        }
        if (liveState.isActive || liveState.decisions.isNotEmpty()) {
            decisions.putAll(liveState.decisions)
            canUndo = liveState.canUndo
        }
    }

    // Background fingerprinting runs only while browsing the library grid;
    // it pauses automatically when the full-screen viewer or live session is open.
    val readyState = state as? LibraryState.Ready
    LaunchedEffect(readyState?.wallpapers, session == null, liveState.isActive) {
        if (session != null || liveState.isActive || readyState == null) return@LaunchedEffect
        val pending = readyState.wallpapers.filter { keyOf(it).isEmpty() }
        if (pending.isEmpty()) {
            indexingProgress = null
            return@LaunchedEffect
        }
        val total = readyState.wallpapers.size
        val alreadyDone = total - pending.size
        indexingProgress = IndexingProgress(done = alreadyDone, total = total)
        repository.computePendingFingerprints(pending) { batch, doneBatch, _ ->
            resolvedFingerprints.putAll(batch)
            indexingProgress = IndexingProgress(done = alreadyDone + doneBatch, total = total)
        }
        indexingProgress = null
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            repository.saveFolder(uri)
            scan(useCacheFirst = false)
        }
    }

    BackHandler(enabled = session != null) { session = null }
    BackHandler(enabled = liveSetupSession != null) { liveSetupSession = null }

    if (!onboarded) {
        OnboardingScreen(onDone = {
            store.onboarded = true
            onboarded = true
        })
        return
    }

    val pendingLiveSetup = liveSetupSession
    if (pendingLiveSetup != null) {
        LiveSessionSetupScreen(
            itemCount = pendingLiveSetup.items.size,
            onPreparePreview = {
                liveController.preparePreview(
                    items = pendingLiveSetup.items,
                    startIndex = pendingLiveSetup.startIndex,
                    filter = pendingLiveSetup.filter,
                    initialDecisions = decisions.toMap(),
                    initialFingerprints = resolvedFingerprints.toMap(),
                    hasUndo = canUndo,
                )
            },
            onBeforeWallpaperChooser = {
                liveController.preparePreview(
                    items = pendingLiveSetup.items,
                    startIndex = pendingLiveSetup.startIndex,
                    filter = pendingLiveSetup.filter,
                    initialDecisions = decisions.toMap(),
                    initialFingerprints = resolvedFingerprints.toMap(),
                    hasUndo = canUndo,
                )
                liveController.markAwaitingWallpaperApply()
            },
            onStartSession = {
                liveController.startSession(
                    items = pendingLiveSetup.items,
                    startIndex = pendingLiveSetup.startIndex,
                    filter = pendingLiveSetup.filter,
                    initialDecisions = decisions.toMap(),
                    initialFingerprints = resolvedFingerprints.toMap(),
                    hasUndo = canUndo,
                )
                liveSetupSession = null
                LivePermissions.goHome(context)
            },
            onClose = { liveSetupSession = null },
        )
        return
    }

    val activeSession = session
    if (activeSession != null) {
        SortingPagerScreen(
            sessionItems = activeSession.items,
            startIndex = activeSession.startIndex,
            activeFilter = activeSession.filter,
            keyOf = ::keyOf,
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
            onLastSeenChange = { wallpaper ->
                scope.launch {
                    val key = ensureKey(wallpaper)
                    store.lastSeenFingerprint = key
                }
            },
            onDecide = { wallpaper, decision ->
                scope.launch {
                    val key = ensureKey(wallpaper)
                    val previous = decisions[key]
                    decisions[key] = decision
                    canUndo = true
                    withContext(Dispatchers.IO) {
                        store.pushUndo(key, previous)
                        store.saveDecision(key, decision)
                    }
                }
            },
            onUndo = { onRestored ->
                scope.launch {
                    val restored = withContext(Dispatchers.IO) {
                        val undone = store.popUndo() ?: return@withContext null
                        store.saveDecision(undone.fingerprint, undone.previous)
                        Triple(undone.fingerprint, undone.previous, store.hasUndo())
                    }
                    if (restored == null) {
                        canUndo = false
                        onRestored(null)
                    } else {
                        val (fp, prev, moreUndo) = restored
                        if (prev == null) decisions.remove(fp) else decisions[fp] = prev
                        canUndo = moreUndo
                        onRestored(fp)
                    }
                }
            },
            onEditChange = { wallpaper, newEdit ->
                val existing = keyOf(wallpaper)
                if (existing.isNotEmpty()) {
                    if (newEdit.isDefault) edits.remove(existing) else edits[existing] = newEdit
                } else {
                    scope.launch {
                        val resolved = ensureKey(wallpaper)
                        if (newEdit.isDefault) edits.remove(resolved) else edits[resolved] = newEdit
                    }
                }
            },
            onEditPersist = { wallpaper, newEdit ->
                scope.launch {
                    val resolved = ensureKey(wallpaper)
                    withContext(Dispatchers.IO) {
                        editStore.save(resolved, newEdit)
                    }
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

            is LibraryState.Scanning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text = if (current.foundCount > 0) {
                            stringResource(R.string.library_scanning_count, current.foundCount)
                        } else {
                            stringResource(R.string.library_scanning)
                        },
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
                val decidedCount = wallpapers.count {
                    val key = keyOf(it)
                    key.isNotEmpty() && decisions.containsKey(key)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 2.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.library_progress, decidedCount, wallpapers.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    indexingProgress?.let { progress ->
                        Text(
                            text = stringResource(
                                R.string.library_indexing_progress,
                                progress.done,
                                progress.total,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                indexingProgress?.let { progress ->
                    val fraction = if (progress.total > 0) {
                        (progress.done.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                val visible = SortingLogic.filterItems(
                    items = wallpapers,
                    filter = filter,
                    decisionOf = { item ->
                        val key = keyOf(item)
                        if (key.isEmpty()) null else decisions[key]
                    },
                )
                if (liveState.endedNoticePending) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.live_ended_reminder),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        liveController.dismissEndedNotice()
                                        LivePermissions.openSystemWallpaperPicker(context)
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("live_restore_wallpaper_button"),
                                ) {
                                    Text(stringResource(R.string.live_open_wallpaper_picker))
                                }
                                TextButton(
                                    onClick = { liveController.dismissEndedNotice() },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("live_dismiss_reminder_button"),
                                ) {
                                    Text(stringResource(R.string.live_dismiss))
                                }
                            }
                        }
                    }
                }
                val resumeIndex = SortingLogic.resumeIndex(
                    items = wallpapers,
                    lastSeenKey = store.lastSeenFingerprint,
                    keyOf = ::keyOf,
                    decisionOf = { item ->
                        val key = keyOf(item)
                        if (key.isEmpty()) null else decisions[key]
                    },
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (visible.isNotEmpty()) {
                        item {
                            AssistChip(
                                onClick = {
                                    val liveStart = if (filter == LibraryFilter.ALL && resumeIndex >= 0) {
                                        resumeIndex
                                    } else {
                                        0
                                    }
                                    liveSetupSession = ViewerSession(
                                        items = visible,
                                        startIndex = liveStart,
                                        filter = filter,
                                    )
                                },
                                label = { Text(stringResource(R.string.live_start_chip)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("start_live_session_chip"),
                            )
                        }
                    }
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
                            LibraryFilter.KEEP -> wallpapers.count { decisions[keyOf(it)] == Decision.KEEP }
                            LibraryFilter.MAYBE -> wallpapers.count { decisions[keyOf(it)] == Decision.MAYBE }
                            LibraryFilter.REJECT -> wallpapers.count { decisions[keyOf(it)] == Decision.REJECT }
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
                            val decision = keyOf(wallpaper).takeIf { it.isNotEmpty() }?.let { decisions[it] }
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
                                decision?.let {
                                    Text(
                                        text = stringResource(it.labelRes()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = it.contentColor(),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(it.containerColor())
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
