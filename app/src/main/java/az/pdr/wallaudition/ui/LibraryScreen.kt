package az.pdr.wallaudition.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.app.Activity
import az.pdr.wallaudition.R
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.EditStore
import az.pdr.wallaudition.editor.WallpaperOutput
import az.pdr.wallaudition.overlay.RealOverlay
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DayNightTag
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.OverlayMode
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private sealed interface LibraryState {
    data object NoFolder : LibraryState
    data object Scanning : LibraryState
    data class Ready(val wallpapers: List<Wallpaper>) : LibraryState
    data object Empty : LibraryState
}

private enum class LibraryFilter { ALL, UNDECIDED, KEEP, MAYBE, REJECT, DAY, NIGHT }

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
    var showWizard by remember { mutableStateOf(false) }
    var showDayNight by remember { mutableStateOf(false) }
    val decisions = remember {
        mutableStateMapOf<String, Decision>().apply { putAll(store.loadDecisions()) }
    }
    val tags = remember {
        mutableStateMapOf<String, DayNightTag>().apply { putAll(store.loadTags()) }
    }
    var onboarded by remember { mutableStateOf(store.onboarded) }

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

    BackHandler(enabled = openIndex != null) { openIndex = null }
    BackHandler(enabled = showWizard) { showWizard = false }
    BackHandler(enabled = showDayNight) { showDayNight = false }

    if (!onboarded) {
        OnboardingScreen(onDone = {
            store.onboarded = true
            onboarded = true
        })
        return
    }
    if (showWizard) {
        RealOverlayWizard(onClose = { showWizard = false })
        return
    }
    if (showDayNight) {
        DayNightScreen(onClose = { showDayNight = false })
        return
    }

    val current = state
    val opened = openIndex
    if (current is LibraryState.Ready && opened != null) {
        SortingPager(
            wallpapers = current.wallpapers,
            startIndex = opened,
            decisions = decisions,
            tags = tags,
            onTag = { wallpaper, tag ->
                if (tag == null) {
                    tags.remove(wallpaper.uri.toString())
                } else {
                    tags[wallpaper.uri.toString()] = tag
                }
                store.saveTag(wallpaper.uri, tag)
            },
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
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                )
                val lastSeenIndex = wallpapers.indexOfFirst {
                    it.uri.toString() == store.lastSeenUri
                }
                val resumeIndex = if (lastSeenIndex < 0) {
                    -1
                } else {
                    (0 until wallpapers.size)
                        .map { (lastSeenIndex + it) % wallpapers.size }
                        .firstOrNull {
                            !decisions.containsKey(
                                wallpapers[it].uri.toString(),
                            )
                        } ?: -1
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (resumeIndex >= 0 && decidedCount < wallpapers.size) {
                        item {
                            AssistChip(
                                onClick = { openIndex = resumeIndex },
                                label = {
                                    Text(stringResource(R.string.library_resume))
                                },
                            )
                        }
                    }
                    item {
                        AssistChip(
                            onClick = { showDayNight = true },
                            label = {
                                Text(stringResource(R.string.day_night_title))
                            },
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { showWizard = true },
                            label = {
                                Text(stringResource(R.string.real_overlay_title))
                            },
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { picker.launch(null) },
                            label = {
                                Text(
                                    stringResource(R.string.library_change_folder),
                                )
                            },
                        )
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
                            LibraryFilter.DAY -> wallpapers.count {
                                val tag = tags[it.uri.toString()]
                                tag == DayNightTag.DAY || tag == DayNightTag.BOTH
                            }
                            LibraryFilter.NIGHT -> wallpapers.count {
                                val tag = tags[it.uri.toString()]
                                tag == DayNightTag.NIGHT || tag == DayNightTag.BOTH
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
                        LibraryFilter.DAY -> {
                            val tag = tags[wallpaper.uri.toString()]
                            tag == DayNightTag.DAY || tag == DayNightTag.BOTH
                        }
                        LibraryFilter.NIGHT -> {
                            val tag = tags[wallpaper.uri.toString()]
                            tag == DayNightTag.NIGHT || tag == DayNightTag.BOTH
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 92.dp),
                    contentPadding = PaddingValues(8.dp),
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
                                .aspectRatio(0.55f)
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
    LibraryFilter.DAY -> R.string.day_night_day
    LibraryFilter.NIGHT -> R.string.day_night_night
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
    tags: Map<String, DayNightTag>,
    onTag: (Wallpaper, DayNightTag?) -> Unit,
    store: DecisionStore,
    onDecide: (Wallpaper, Decision?) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val storeContext = LocalContext.current
    val pagerState = rememberPagerState(
        initialPage = startIndex,
        pageCount = { wallpapers.size },
    )
    var overlayMode by remember { mutableStateOf(store.overlayMode) }
    var gridColumns by remember { mutableStateOf(store.gridColumns) }
    val undoStack = remember { mutableListOf<UndoEntry>() }
    var canUndo by remember { mutableStateOf(false) }
    val editStore = remember { EditStore(storeContext) }
    var editing by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(EditState()) }
    var outputStatus by remember { mutableStateOf<String?>(null) }

    // Full-screen means full-screen: hide status/navigation bars while
    // judging so the preview matches the real home/lock screen.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let {
            WindowCompat.getInsetsController(it, view)
        }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        store.lastSeenUri = wallpapers[pagerState.currentPage].uri.toString()
        edit = editStore.load(wallpapers[pagerState.currentPage].uri)
        outputStatus = null
    }

    fun updateEdit(newEdit: EditState) {
        edit = newEdit
        editStore.save(wallpapers[pagerState.currentPage].uri, newEdit)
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
            // While editing, drags position the crop; they must not
            // also swipe to another wallpaper.
            userScrollEnabled = !editing,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val isCurrent = page == pagerState.currentPage
            val pageEdit = if (isCurrent) edit else EditState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(page, editing) {
                        if (editing) {
                            // Judgement gestures are off while editing.
                            detectTransformGestures { _, pan, zoom, _ ->
                                updateEdit(
                                    edit.copy(
                                        scale = (edit.scale * zoom)
                                            .coerceIn(1f, 4f),
                                        offsetX = (edit.offsetX +
                                            pan.x / size.width)
                                            .coerceIn(-0.5f, 0.5f),
                                        offsetY = (edit.offsetY +
                                            pan.y / size.height)
                                            .coerceIn(-0.5f, 0.5f),
                                    ),
                                )
                            }
                        } else {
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
                        }
                    },
            ) {
                AsyncImage(
                    model = wallpapers[page].uri,
                    contentDescription = wallpapers[page].name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = pageEdit.scale
                            scaleY = pageEdit.scale
                            translationX = pageEdit.offsetX * size.width
                            translationY = pageEdit.offsetY * size.height
                            if (pageEdit.blur > 0.01f &&
                                android.os.Build.VERSION.SDK_INT >=
                                android.os.Build.VERSION_CODES.S
                            ) {
                                val radius = pageEdit.blur * 60f
                                renderEffect = BlurEffect(
                                    radius, radius, TileMode.Clamp,
                                )
                            }
                        },
                )
                if (pageEdit.dim > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = pageEdit.dim)),
                    )
                }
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
                    if (editing) R.string.editor_done else R.string.editor_edit,
                ),
                onClick = { editing = !editing },
            )
            ControlButton(
                text = stringResource(
                    when (overlayMode) {
                        OverlayMode.HOME -> R.string.overlay_home
                        OverlayMode.LOCK -> R.string.overlay_lock
                        OverlayMode.REAL_HOME -> R.string.overlay_real_home
                        OverlayMode.REAL_LOCK -> R.string.overlay_real_lock
                        OverlayMode.NONE -> R.string.overlay_none
                    },
                ),
                onClick = {
                    val context = storeContext
                    val modes = buildList {
                        add(OverlayMode.HOME)
                        add(OverlayMode.LOCK)
                        if (RealOverlay.homeFile(context).exists()) {
                            add(OverlayMode.REAL_HOME)
                        }
                        if (RealOverlay.lockFile(context).exists()) {
                            add(OverlayMode.REAL_LOCK)
                        }
                        add(OverlayMode.NONE)
                    }
                    val nextIndex = (modes.indexOf(overlayMode) + 1) % modes.size
                    overlayMode = modes[nextIndex]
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
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
            if (editing) {
                EditPanel(
                    edit = edit,
                    status = outputStatus,
                    onEdit = { updateEdit(it) },
                    onSet = { target ->
                        scope.launch {
                            val ok = WallpaperOutput.setWallpaper(
                                storeContext, currentWallpaper.uri, edit, target,
                            )
                            outputStatus = if (ok) "set" else "failed"
                        }
                    },
                    onExport = {
                        scope.launch {
                            val ok = WallpaperOutput.export(
                                storeContext, currentWallpaper.uri, edit,
                            )
                            outputStatus = if (ok) "exported" else "failed"
                        }
                    },
                    onShare = {
                        scope.launch {
                            WallpaperOutput.share(
                                storeContext, currentWallpaper.uri, edit,
                            )
                        }
                    },
                )
            }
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        val currentTag = tags[currentWallpaper.uri.toString()]
                        val nextTag = when (currentTag) {
                            null -> DayNightTag.DAY
                            DayNightTag.DAY -> DayNightTag.NIGHT
                            DayNightTag.NIGHT -> DayNightTag.BOTH
                            DayNightTag.BOTH -> null
                        }
                        onTag(currentWallpaper, nextTag)
                    },
                ) {
                    Text(
                        text = stringResource(
                            when (tags[currentWallpaper.uri.toString()]) {
                                null -> R.string.tag_none
                                DayNightTag.DAY -> R.string.tag_day
                                DayNightTag.NIGHT -> R.string.tag_night
                                DayNightTag.BOTH -> R.string.tag_both
                            },
                        ),
                        color = Color.White,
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

@Composable
private fun EditPanel(
    edit: EditState,
    status: String?,
    onEdit: (EditState) -> Unit,
    onSet: (WallpaperOutput.Target) -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.editor_hint),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = stringResource(R.string.editor_dim),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
        Slider(
            value = edit.dim,
            onValueChange = { onEdit(edit.copy(dim = it)) },
            valueRange = 0f..0.8f,
        )
        Text(
            text = stringResource(R.string.editor_blur),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
        Slider(
            value = edit.blur,
            onValueChange = { onEdit(edit.copy(blur = it)) },
            valueRange = 0f..1f,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onSet(WallpaperOutput.Target.HOME) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.editor_set_home)) }
            Button(
                onClick = { onSet(WallpaperOutput.Target.LOCK) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.editor_set_lock)) }
            Button(
                onClick = { onSet(WallpaperOutput.Target.BOTH) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.editor_set_both)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.editor_export), color = Color.White)
            }
            TextButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.editor_share), color = Color.White)
            }
            TextButton(
                onClick = { onEdit(EditState()) },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.editor_reset), color = Color.White)
            }
        }
        status?.let {
            Text(
                text = stringResource(
                    when (it) {
                        "set" -> R.string.editor_status_set
                        "exported" -> R.string.editor_status_exported
                        else -> R.string.editor_status_failed
                    },
                ),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
