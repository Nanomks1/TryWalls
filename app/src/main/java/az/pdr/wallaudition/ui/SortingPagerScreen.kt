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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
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
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.SoftwareBlur
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.OverlayMode
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.sorting.SortingLogic
import az.pdr.wallaudition.sorting.TargetRules
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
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
    target: ScreenTarget,
    keyOf: (Wallpaper) -> String,
    sharedDecisions: Map<String, Decision>,
    targetDecisions: Map<String, Decision>,
    sharedEdits: Map<String, EditState>,
    targetEdits: Map<String, EditState>,
    tags: List<WallpaperTag>,
    wallpaperTags: Map<String, Set<String>>,
    analysisMap: Map<String, WallpaperAnalysis> = emptyMap(),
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
    onToggleTag: (Wallpaper, String) -> Unit,
    onCreateTag: (String, Wallpaper) -> Unit,
    onOpenWinnerTools: ((Wallpaper) -> Unit)? = null,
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
    var showTagPicker by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var bottomReserveDp by remember(overlayMode, gridColumns) {
        mutableStateOf(OverlayLayoutMath.BOTTOM_RESERVE_DP)
    }
    var pendingSaveJob by remember { mutableStateOf<Job?>(null) }
    var pendingSaveItem by remember { mutableStateOf<Wallpaper?>(null) }
    var pendingSaveEdit by remember { mutableStateOf<EditState?>(null) }

    fun resolvedDecisionOf(wallpaper: Wallpaper) = TargetRules.resolveDecision(
        fingerprint = keyOf(wallpaper),
        target = target,
        targetDecisions = targetDecisions,
        sharedDecisions = sharedDecisions,
    )

    fun resolvedEditOf(wallpaper: Wallpaper) = TargetRules.resolveEdit(
        fingerprint = keyOf(wallpaper),
        target = target,
        targetEdits = targetEdits,
        sharedEdits = sharedEdits,
    )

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
        val updatedTargetDecisions = targetDecisions.toMutableMap().apply {
            if (currentKey.isNotEmpty()) put(currentKey, decision)
        }
        val updatedShared = if (target == ScreenTarget.SHARED) updatedTargetDecisions else sharedDecisions
        onDecide(wallpaper, decision)
        val next = SortingLogic.nextIndexAfterDecision(
            currentIndex = page,
            sessionItems = sessionItems,
            filter = activeFilter,
            decisionOf = { item ->
                TargetRules.resolveDecision(
                    fingerprint = keyOf(item),
                    target = target,
                    targetDecisions = updatedTargetDecisions,
                    sharedDecisions = updatedShared,
                ).decision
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

    if (showTagPicker) {
        val currentWallpaper = sessionItems[pagerState.currentPage]
        val currentKey = keyOf(currentWallpaper)
        TagPickerDialog(
            tags = tags,
            activeTagIds = if (currentKey.isEmpty()) emptySet() else wallpaperTags[currentKey].orEmpty(),
            onToggleTag = { tagId -> onToggleTag(currentWallpaper, tagId) },
            onAddCustomTag = { name -> onCreateTag(name, currentWallpaper) },
            onDismiss = { showTagPicker = false },
        )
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
            val pageEdit = resolvedEditOf(wallpaper).edit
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
                                val latest = resolvedEditOf(wallpaper).edit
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
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    text = stringResource(R.string.tags_title),
                    onClick = { showTagPicker = true },
                    modifier = Modifier.testTag("viewer_tags_button"),
                )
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
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.overlayScrim)
                            .testTag("viewer_overflow_button"),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.viewer_more_options),
                            tint = palette.onOverlay,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = palette.overlayPanel,
                    ) {
                        if (onOpenWinnerTools != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.winner_tools_title),
                                        color = palette.onOverlay,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    flushPendingEdit()
                                    onOpenWinnerTools(sessionItems[pagerState.currentPage])
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("viewer_winner_tools_button"),
                            )
                            HorizontalDivider(color = palette.onOverlay.copy(alpha = 0.14f))
                        }
                        val overlayLabel = stringResource(
                            when (overlayMode) {
                                OverlayMode.HOME -> R.string.overlay_home
                                OverlayMode.LOCK -> R.string.overlay_lock
                                OverlayMode.NONE -> R.string.overlay_none
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.viewer_menu_overlay, overlayLabel),
                                    color = palette.onOverlay,
                                )
                            },
                            onClick = {
                                val modes = listOf(OverlayMode.HOME, OverlayMode.LOCK, OverlayMode.NONE)
                                val next = modes[(modes.indexOf(overlayMode) + 1) % modes.size]
                                onOverlayModeChange(next)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("viewer_overlay_button"),
                        )
                        if (overlayMode == OverlayMode.HOME) {
                            val densityLabel = if (gridColumns == 4) "4×5" else "5×6"
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.viewer_menu_density, densityLabel),
                                        color = palette.onOverlay,
                                    )
                                },
                                onClick = {
                                    onGridColumnsChange(if (gridColumns == 4) 5 else 4)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("viewer_grid_density_button"),
                            )
                        }
                    }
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
            val resolvedDecision = resolvedDecisionOf(currentWallpaper)
            val resolvedEdit = resolvedEditOf(currentWallpaper)
            val currentKey = keyOf(currentWallpaper)
            val tagCount = if (currentKey.isEmpty()) 0 else wallpaperTags[currentKey].orEmpty().size
            val targetName = TagLabelHelper.targetLabel(context, target)
            val decisionText = resolvedDecision.decision?.let { dec ->
                val base = stringResource(dec.labelRes())
                val suffix = if (resolvedDecision.isInherited) {
                    " (${stringResource(R.string.target_inherited_badge)})"
                } else {
                    ""
                }
                " · $base$suffix"
            } ?: ""
            val tagText = if (tagCount > 0) " · #$tagCount" else ""

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .onSizeChanged { intSize ->
                        if (!editing && intSize.height > 0) {
                            val measured = with(density) { intSize.height.toDp().value } + 12f
                            bottomReserveDp = measured.coerceAtLeast(OverlayLayoutMath.BOTTOM_RESERVE_DP)
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.library_position,
                        pagerState.currentPage + 1,
                        sessionItems.size,
                    ) + " · $targetName$decisionText$tagText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.onOverlay,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.overlayScrim)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                val currentAnalysis = analysisMap[currentWallpaper.uri.toString()]
                val showLowQuality = currentAnalysis?.isLowQuality == true
                val showTopBright = currentAnalysis?.needsTopDim == true
                val canApplyDim = currentAnalysis != null &&
                    currentAnalysis.needsTopDim &&
                    resolvedEdit.edit.dim < currentAnalysis.suggestedDim - 0.01f
                if (currentAnalysis != null && (showLowQuality || showTopBright)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.overlayScrim)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        val hintText = buildString {
                            if (showLowQuality) append(stringResource(R.string.viewer_low_quality_hint))
                            if (showLowQuality && showTopBright) append(" · ")
                            if (showTopBright) append(stringResource(R.string.viewer_top_bright_hint))
                        }
                        Text(
                            text = hintText,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.onOverlay,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (canApplyDim) {
                            val pct = (currentAnalysis.suggestedDim * 100f).toInt()
                            TextButton(
                                onClick = {
                                    updateEditDebounced(
                                        currentWallpaper,
                                        resolvedEdit.edit.copy(dim = currentAnalysis.suggestedDim),
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("viewer_apply_dim_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.viewer_apply_dim, pct),
                                    color = palette.accentOnOverlay,
                                )
                            }
                        }
                    }
                }
                if (editing) {
                    EditPanel(
                        edit = resolvedEdit.edit,
                        isInherited = resolvedEdit.isInherited,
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
