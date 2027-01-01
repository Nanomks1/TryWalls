package az.pdr.trywalls.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.trywalls.R
import az.pdr.trywalls.library.LibraryRepository
import az.pdr.trywalls.library.Wallpaper
import az.pdr.trywalls.sorting.Decision
import az.pdr.trywalls.sorting.DecisionStore
import az.pdr.trywalls.sorting.OverlayMode
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private sealed interface LibraryState {
    data object NoFolder : LibraryState
    data object Scanning : LibraryState
    data class Ready(val wallpapers: List<Wallpaper>) : LibraryState
    data object Empty : LibraryState
}

private enum class LibraryFilter { ALL, UNDECIDED, KEEP, MAYBE, REJECT }

/**
 * Phase 1 library + phase 2 sorting: pick the folder once, browse a fast
 * grid with decision filters, open any image full-screen under the default
 * overlay, and sort with keep/maybe/reject buttons (or vertical swipes),
 * undo, and resume. Decisions persist by image URI.
 */
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val repository = remember { LibraryRepository(context) }
    val store = remember { DecisionStore(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<LibraryState>(LibraryState.Scanning) }
    var openIndex by remember { mutableStateOf<Int?>(null) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    val decisions = remember {
        mutableStateMapOf<String, Decision>().apply { putAll(store.loadDecisions()) }
    }

    fun scan() {
        val folder = repository.savedFolder()
        if (folder == null) {
            state = LibraryState.NoFolder
            return
        }
        state = LibraryState.Scanning
        scope.launch {
            val wallpapers = runCatching { repository.scan(folder) }
                .getOrDefault(emptyList())
            state = if (wallpapers.isEmpty()) {
                LibraryState.Empty
            } else {
                LibraryState.Ready(wallpapers)
            }
        }
    }

    LaunchedEffect(Unit) { scan() }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            repository.saveFolder(uri)
            scan()
        }
    }

    val current = state
    val opened = openIndex
    if (current is LibraryState.Ready && opened != null) {
        SortingPager(
            wallpapers = current.wallpapers,
            startIndex = opened,
            decisions = decisions,
            store = store,
            onDecide = { wallpaper, decision ->
                if (decision == null) {
                    decisions.remove(wallpaper.uri.toString())
                } else {
                    decisions[wallpaper.uri.toString()] = decision
                }
                store.saveDecision(wallpaper.uri, decision)
            },
            onClose = { openIndex = null },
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
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp),
        )
        when (current) {
            LibraryState.NoFolder -> CenteredMessage(
                text = stringResource(R.string.library_no_folder),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
            )

            LibraryState.Scanning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.library_scanning),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }

            LibraryState.Empty -> CenteredMessage(
                text = stringResource(R.string.library_empty),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
            )

            is LibraryState.Ready -> {
                val wallpapers = current.wallpapers
                val decidedCount = wallpapers.count {
                    decisions.containsKey(it.uri.toString())
                }
                Text(
                    text = stringResource(
                        R.string.library_progress,
                        decidedCount,
                        wallpapers.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                )
                val resumeIndex = wallpapers.indexOfFirst {
                    it.uri.toString() == store.lastSeenUri
                }
                if (resumeIndex >= 0 && decidedCount < wallpapers.size) {
                    TextButton(
                        onClick = { openIndex = resumeIndex },
                        modifier = Modifier.padding(start = 12.dp),
                    ) {
                        Text(stringResource(R.string.library_resume))
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(LibraryFilter.entries) { entry ->
                        val count = when (entry) {
                            LibraryFilter.ALL -> wallpapers.size
                            LibraryFilter.UNDECIDED -> wallpapers.size - decidedCount
                            LibraryFilter.KEEP -> wallpapers.count {
                                decisions[it.uri.toString()] == Decision.KEEP
                            }
                            LibraryFilter.MAYBE -> wallpapers.count {
                                decisions[it.uri.toString()] == Decision.MAYBE
                            }
                            LibraryFilter.REJECT -> wallpapers.count {
                                decisions[it.uri.toString()] == Decision.REJECT
                            }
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
                        )
                    }
                }
                val visible = wallpapers.filter { wallpaper ->
                    val decision = decisions[wallpaper.uri.toString()]
                    when (filter) {
                        LibraryFilter.ALL -> true
                        LibraryFilter.UNDECIDED -> decision == null
                        LibraryFilter.KEEP -> decision == Decision.KEEP
                        LibraryFilter.MAYBE -> decision == Decision.MAYBE
                        LibraryFilter.REJECT -> decision == Decision.REJECT
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 110.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(
                        items = visible,
                        key = { it.uri.toString() },
                    ) { wallpaper ->
                        Box(
                            modifier = Modifier
                                .aspectRatio(0.6f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    openIndex = wallpapers.indexOf(wallpaper)
                                },
                        ) {
                            AsyncImage(
                                model = wallpaper.uri,
                                contentDescription = wallpaper.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            decisions[wallpaper.uri.toString()]?.let { decision ->
                                Text(
                                    text = stringResource(decision.labelRes()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(decision.color())
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { picker.launch(null) },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 8.dp),
                ) {
                    Text(stringResource(R.string.library_change_folder))
                }
            }
        }
    }
}

private fun LibraryFilter.labelRes(): Int = when (this) {
    LibraryFilter.ALL -> R.string.filter_all
    LibraryFilter.UNDECIDED -> R.string.filter_undecided
    LibraryFilter.KEEP -> R.string.decision_keep
    LibraryFilter.MAYBE -> R.string.decision_maybe
    LibraryFilter.REJECT -> R.string.decision_reject
}

private fun Decision.labelRes(): Int = when (this) {
    Decision.KEEP -> R.string.decision_keep
    Decision.MAYBE -> R.string.decision_maybe
    Decision.REJECT -> R.string.decision_reject
}

private fun Decision.color(): Color = when (this) {
    Decision.KEEP -> Color(0xFF2E7D32)
    Decision.MAYBE -> Color(0xFFEF8F00)
    Decision.REJECT -> Color(0xFFC62828)
}

@Composable
private fun CenteredMessage(
    text: String,
    buttonText: String,
    onButton: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            Button(
                onClick = onButton,
                modifier = Modifier.padding(top = 20.dp),
            ) {
                Text(buttonText)
            }
        }
    }
}

private data class UndoEntry(
    val wallpaper: Wallpaper,
    val previous: Decision?,
    val page: Int,
)

@Composable
private fun SortingPager(
    wallpapers: List<Wallpaper>,
    startIndex: Int,
    decisions: Map<String, Decision>,
    store: DecisionStore,
    onDecide: (Wallpaper, Decision?) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = startIndex,
        pageCount = { wallpapers.size },
    )
    var overlayMode by remember { mutableStateOf(store.overlayMode) }
    var gridColumns by remember { mutableStateOf(store.gridColumns) }
    val undoStack = remember { mutableListOf<UndoEntry>() }
    var canUndo by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        store.lastSeenUri = wallpapers[pagerState.currentPage].uri.toString()
    }

    fun decide(decision: Decision) {
        val page = pagerState.currentPage
        val wallpaper = wallpapers[page]
        undoStack.add(
            UndoEntry(wallpaper, decisions[wallpaper.uri.toString()], page),
        )
        canUndo = true
        onDecide(wallpaper, decision)
        // Advance to the next undecided wallpaper, wrapping once.
        val next = (1..wallpapers.size)
            .map { (page + it) % wallpapers.size }
            .firstOrNull { index ->
                index != page &&
                    !decisions.containsKey(wallpapers[index].uri.toString())
            }
        if (next != null) {
            scope.launch { pagerState.animateScrollToPage(next) }
        }
    }

    fun undo() {
        val entry = undoStack.removeLastOrNull() ?: return
        canUndo = undoStack.isNotEmpty()
        onDecide(entry.wallpaper, entry.previous)
        scope.launch { pagerState.animateScrollToPage(entry.page) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(page) {
                        var dragY = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragY = 0f },
                            onVerticalDrag = { _, amount -> dragY += amount },
                            onDragEnd = {
                                when {
                                    dragY < -140f -> decide(Decision.KEEP)
                                    dragY > 140f -> decide(Decision.REJECT)
                                }
                            },
                        )
                    },
            ) {
                AsyncImage(
                    model = wallpapers[page].uri,
                    contentDescription = wallpapers[page].name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                DefaultOverlay(mode = overlayMode, gridColumns = gridColumns)
            }
        }

        // Top controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            ControlButton(stringResource(R.string.library_back), onClose)
            Box(Modifier.weight(1f))
            ControlButton(
                text = stringResource(
                    when (overlayMode) {
                        OverlayMode.HOME -> R.string.overlay_home
                        OverlayMode.LOCK -> R.string.overlay_lock
                        OverlayMode.NONE -> R.string.overlay_none
                    },
                ),
                onClick = {
                    overlayMode = when (overlayMode) {
                        OverlayMode.HOME -> OverlayMode.LOCK
                        OverlayMode.LOCK -> OverlayMode.NONE
                        OverlayMode.NONE -> OverlayMode.HOME
                    }
                    store.overlayMode = overlayMode
                },
            )
            if (overlayMode == OverlayMode.HOME) {
                ControlButton(
                    text = if (gridColumns == 4) "4×5" else "5×6",
                    onClick = {
                        gridColumns = if (gridColumns == 4) 5 else 4
                        store.gridColumns = gridColumns
                    },
                )
            }
        }

        // Bottom: position, current decision, decision bar
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val currentWallpaper = wallpapers[pagerState.currentPage]
            val currentDecision = decisions[currentWallpaper.uri.toString()]
            Text(
                text = stringResource(
                    R.string.library_position,
                    pagerState.currentPage + 1,
                    wallpapers.size,
                ) + if (currentDecision != null) {
                    " · " + stringResource(currentDecision.labelRes())
                } else {
                    ""
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                DecisionButton(
                    text = stringResource(R.string.decision_reject),
                    color = Decision.REJECT.color(),
                    modifier = Modifier.weight(1f),
                    onClick = { decide(Decision.REJECT) },
                )
                DecisionButton(
                    text = stringResource(R.string.decision_maybe),
                    color = Decision.MAYBE.color(),
                    modifier = Modifier.weight(1f),
                    onClick = { decide(Decision.MAYBE) },
                )
                DecisionButton(
                    text = stringResource(R.string.decision_keep),
                    color = Decision.KEEP.color(),
                    modifier = Modifier.weight(1f),
                    onClick = { decide(Decision.KEEP) },
                )
            }
            if (canUndo) {
                TextButton(onClick = { undo() }) {
                    Text(
                        text = stringResource(R.string.sorting_undo),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.45f)),
    ) {
        Text(text = text, color = Color.White)
    }
}

@Composable
private fun DecisionButton(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = Color.White,
        ),
        modifier = modifier,
    ) {
        Text(text)
    }
}
