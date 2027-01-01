package az.pdr.wallaudition.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.SoftwareBlur
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.OverlayMode
import az.pdr.wallaudition.sorting.SortingLogic
import az.pdr.wallaudition.ui.theme.decisionPalette
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SortingPagerScreen(
    sessionItems: List<Wallpaper>,
    startIndex: Int,
    activeFilter: LibraryFilter,
    keyOf: (Wallpaper) -> String,
    decisions: Map<String, Decision>,
    edits: Map<String, EditState>,
    overlayMode: OverlayMode,
    gridColumns: Int,
    canUndo: Boolean,
    onOverlayModeChange: (OverlayMode) -> Unit,
    onGridColumnsChange: (Int) -> Unit,
    onLastSeenChange: (Wallpaper) -> Unit,
    onDecide: (Wallpaper, Decision) -> Unit,
    onUndo: ((String?) -> Unit) -> Unit,
    onEditChange: (Wallpaper, EditState) -> Unit,
    onEditPersist: (Wallpaper, EditState) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = MaterialTheme.decisionPalette
    val safeStart = startIndex.coerceIn(0, (sessionItems.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeStart,
        pageCount = { sessionItems.size },
    )
    val density = LocalDensity.current
    var editing by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var bottomReserveDp by remember { mutableStateOf(OverlayLayoutMath.BOTTOM_RESERVE_DP) }
    var pendingSaveJob by remember { mutableStateOf<Job?>(null) }
    var pendingSaveItem by remember { mutableStateOf<Wallpaper?>(null) }
    var pendingSaveEdit by remember { mutableStateOf<EditState?>(null) }

    fun flushPendingEdit() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
        val item = pendingSaveItem
        val value = pendingSaveEdit
        if (item != null && value != null) {
            onEditPersist(item, value)
        }
        pendingSaveItem = null
        pendingSaveEdit = null
    }

    fun updateEditDebounced(wallpaper: Wallpaper, newEdit: EditState) {
        val clamped = CropMath.clamp(newEdit)
        onEditChange(wallpaper, clamped)
        pendingSaveItem = wallpaper
        pendingSaveEdit = clamped
        pendingSaveJob?.cancel()
        pendingSaveJob = scope.launch {
            delay(300L)
            onEditPersist(wallpaper, clamped)
            pendingSaveItem = null
            pendingSaveEdit = null
        }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            flushPendingEdit()
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        flushPendingEdit()
        onLastSeenChange(sessionItems[pagerState.currentPage])
    }

    fun decideCurrent(decision: Decision) {
        val page = pagerState.currentPage
        val wallpaper = sessionItems[page]
        val currentKey = keyOf(wallpaper)
        val updatedDecisions = decisions.toMutableMap().apply {
            if (currentKey.isNotEmpty()) put(currentKey, decision)
        }
        onDecide(wallpaper, decision)
        val next = SortingLogic.nextIndexAfterDecision(
            currentIndex = page,
            sessionItems = sessionItems,
            filter = activeFilter,
            decisionOf = { item ->
                val itemKey = keyOf(item)
                if (itemKey.isEmpty()) null else updatedDecisions[itemKey]
            },
        )
        if (next != null) {
            scope.launch { pagerState.animateScrollToPage(next) }
        }
    }

    fun triggerUndo() {
        onUndo { restoredFingerprint ->
            if (restoredFingerprint != null) {
                val restoredIndex = sessionItems.indexOfFirst { keyOf(it) == restoredFingerprint }
                if (restoredIndex >= 0) {
                    scope.launch { pagerState.animateScrollToPage(restoredIndex) }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !editing,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val wallpaper = sessionItems[page]
            val itemKey = keyOf(wallpaper)
            val pageEdit = if (itemKey.isNotEmpty()) edits[itemKey] ?: EditState() else EditState()
            var softBlurBitmap by remember(wallpaper.uri) { mutableStateOf<Bitmap?>(null) }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                LaunchedEffect(wallpaper.uri, pageEdit.blur) {
                    softBlurBitmap = if (pageEdit.blur <= 0.01f) {
                        null
                    } else {
                        SoftwareBlur.blurUri(context, wallpaper.uri, pageEdit.blur)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(editing) {
                        if (!editing) {
                            detectTapGestures { controlsVisible = !controlsVisible }
                        }
                    }
                    .pointerInput(page, editing) {
                        if (editing) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val liveKey = keyOf(wallpaper)
                                val latest = if (liveKey.isNotEmpty()) {
                                    edits[liveKey] ?: EditState()
                                } else {
                                    EditState()
                                }
                                val updated = CropMath.applyTransform(
                                    current = latest,
                                    zoomChange = zoom,
                                    panFractionX = pan.x / size.width.coerceAtLeast(1),
                                    panFractionY = pan.y / size.height.coerceAtLeast(1),
                                )
                                updateEditDebounced(wallpaper, updated)
                            }
                        } else {
                            var dragY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dragY = 0f },
                                onVerticalDrag = { _, amount -> dragY += amount },
                                onDragEnd = {
                                    when {
                                        dragY < -140f -> decideCurrent(Decision.KEEP)
                                        dragY > 140f -> decideCurrent(Decision.REJECT)
                                    }
                                },
                            )
                        }
                    },
            ) {
                val imageRequest = remember(wallpaper.uri) {
                    ImageRequest.Builder(context)
                        .data(wallpaper.uri)
                        .crossfade(false)
                        .build()
                }
                val layerModifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pageEdit.scale
                        scaleY = pageEdit.scale
                        translationX = pageEdit.offsetX * size.width
                        translationY = pageEdit.offsetY * size.height
                        if (
                            pageEdit.blur > 0.01f &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ) {
                            val radius = pageEdit.blur * 60f
                            renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                        }
                    }

                val currentSoftBlur = softBlurBitmap
                if (
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                    pageEdit.blur > 0.01f &&
                    currentSoftBlur != null
                ) {
                    Image(
                        bitmap = currentSoftBlur.asImageBitmap(),
                        contentDescription = wallpaper.name,
                        contentScale = ContentScale.Crop,
                        modifier = layerModifier,
                    )
                } else {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = wallpaper.name,
                        contentScale = ContentScale.Crop,
                        modifier = layerModifier,
                    )
                }

                if (pageEdit.dim > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = pageEdit.dim)),
                    )
                }
                DefaultOverlay(
                    mode = overlayMode,
                    gridColumns = gridColumns,
                    bottomReserveDp = bottomReserveDp,
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                ControlButton(
                    text = stringResource(R.string.library_back),
                    onClick = {
                        flushPendingEdit()
                        onClose()
                    },
                    modifier = Modifier.testTag("viewer_back_button"),
                )
                Box(Modifier.weight(1f))
                ControlButton(
                    text = stringResource(
                        if (editing) R.string.editor_done else R.string.editor_edit,
                    ),
                    onClick = {
                        if (editing) flushPendingEdit()
                        editing = !editing
                    },
                    modifier = Modifier.testTag("viewer_edit_button"),
                )
                ControlButton(
                    text = stringResource(
                        when (overlayMode) {
                            OverlayMode.HOME -> R.string.overlay_home
                            OverlayMode.LOCK -> R.string.overlay_lock
                            OverlayMode.NONE -> R.string.overlay_none
                        },
                    ),
                    onClick = {
                        val modes = listOf(
                            OverlayMode.HOME,
                            OverlayMode.LOCK,
                            OverlayMode.NONE,
                        )
                        val next = modes[(modes.indexOf(overlayMode) + 1) % modes.size]
                        onOverlayModeChange(next)
                    },
                    modifier = Modifier.testTag("viewer_overlay_button"),
                )
                if (overlayMode == OverlayMode.HOME) {
                    ControlButton(
                        text = if (gridColumns == 4) "4×5" else "5×6",
                        onClick = {
                            onGridColumnsChange(if (gridColumns == 4) 5 else 4)
                        },
                        modifier = Modifier.testTag("viewer_grid_density_button"),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible || editing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val currentWallpaper = sessionItems[pagerState.currentPage]
            val currentKey = keyOf(currentWallpaper)
            val currentDecision = if (currentKey.isNotEmpty()) decisions[currentKey] else null
            val currentEdit = if (currentKey.isNotEmpty()) edits[currentKey] ?: EditState() else EditState()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .onSizeChanged { intSize ->
                        if (!editing && intSize.height > 0) {
                            val measured = with(density) { intSize.height.toDp().value } + 12f
                            if (measured > bottomReserveDp) {
                                bottomReserveDp = measured
                            }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.library_position,
                        pagerState.currentPage + 1,
                        sessionItems.size,
                    ) + if (currentDecision != null) {
                        " · " + stringResource(currentDecision.labelRes())
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.onOverlay,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.overlayScrim)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                if (editing) {
                    EditPanel(
                        edit = currentEdit,
                        onEditChange = { updateEditDebounced(currentWallpaper, it) },
                        onEditCommit = { flushPendingEdit() },
                        onReset = {
                            pendingSaveJob?.cancel()
                            pendingSaveJob = null
                            pendingSaveItem = null
                            pendingSaveEdit = null
                            val reset = EditState()
                            onEditChange(currentWallpaper, reset)
                            onEditPersist(currentWallpaper, reset)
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
                        containerColor = palette.reject,
                        contentColor = palette.onReject,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("decision_reject_button"),
                        onClick = { decideCurrent(Decision.REJECT) },
                    )
                    DecisionButton(
                        text = stringResource(R.string.decision_maybe),
                        containerColor = palette.maybe,
                        contentColor = palette.onMaybe,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("decision_maybe_button"),
                        onClick = { decideCurrent(Decision.MAYBE) },
                    )
                    DecisionButton(
                        text = stringResource(R.string.decision_keep),
                        containerColor = palette.keep,
                        contentColor = palette.onKeep,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("decision_keep_button"),
                        onClick = { decideCurrent(Decision.KEEP) },
                    )
                }
                if (canUndo) {
                    TextButton(
                        onClick = { triggerUndo() },
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.overlayScrim)
                            .testTag("sorting_undo_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.sorting_undo),
                            color = palette.onOverlay,
                        )
                    }
                }
            }
        }
    }
}
