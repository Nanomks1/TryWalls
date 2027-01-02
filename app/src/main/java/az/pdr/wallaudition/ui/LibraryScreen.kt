package az.pdr.wallaudition.ui

import android.net.Uri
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.DuplicateReport
import az.pdr.wallaudition.analysis.ImageAnalyzer
import az.pdr.wallaudition.analysis.SmartFilterRules
import az.pdr.wallaudition.analysis.SmartFilterState
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.backup.BackupDecodeResult
import az.pdr.wallaudition.backup.BackupManager
import az.pdr.wallaudition.backup.BackupPayload
import az.pdr.wallaudition.cleanup.SafFileOperations
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.EditStore
import az.pdr.wallaudition.editor.EditedWallpaperExporter
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.SubfolderInfo
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.live.LivePermissions
import az.pdr.wallaudition.live.LiveSessionController
import az.pdr.wallaudition.settings.AppSettingsStore
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.sorting.SortingLogic
import az.pdr.wallaudition.sorting.TargetRules
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.TagRules
import az.pdr.wallaudition.tags.TagStore
import az.pdr.wallaudition.tags.WallpaperTag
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
    val tagId: String?,
    val target: ScreenTarget,
)

private data class IndexingProgress(
    val done: Int,
    val total: Int,
)

/**
 * Library grid using a fast two-stage SAF scan, unified AppSettingsStore,
 * ScreenTarget inheritance (HOME/LOCK inherit SHARED for display), preset &
 * custom mood tags, combined filter x tag filtering, and SettingsScreen.
 */
@Composable
fun LibraryScreen(
    deepLinkNonce: Int = 0,
    openSettingsRequest: Boolean = false,
    openTagsRequest: Boolean = false,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val repository = remember { LibraryRepository(context) }
    val imageAnalyzer = remember { ImageAnalyzer(context) }
    val store = remember { DecisionStore(context) }
    val editStore = remember { EditStore(context) }
    val tagStore = remember { TagStore(context) }
    val settingsStore = remember { AppSettingsStore.getInstance(context) }
    val appSettings by settingsStore.settings.collectAsState()
    val liveController = remember { LiveSessionController.getInstance(context) }
    val liveState by liveController.state.collectAsState()
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<LibraryState>(LibraryState.Scanning(0)) }
    var session by remember { mutableStateOf<ViewerSession?>(null) }
    var liveSetupSession by remember { mutableStateOf<ViewerSession?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var showCleanup by remember { mutableStateOf(false) }
    var cleanupDuplicateReport by remember { mutableStateOf(DuplicateReport(emptyList(), emptyList())) }
    var showTournament by remember { mutableStateOf(false) }
    var tournamentItems by remember { mutableStateOf<List<Wallpaper>>(emptyList()) }
    var winnerToolsItem by remember { mutableStateOf<Wallpaper?>(null) }
    var winnerBusy by remember { mutableStateOf(false) }
    var showSmartFilters by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var openAddTagInSettings by remember { mutableStateOf(false) }

    var dayNightPair by remember { mutableStateOf(DayNightPair()) }
    var pendingBackupPreview by remember { mutableStateOf<BackupPayload?>(null) }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }
    var backupStatusIsError by remember { mutableStateOf(false) }
    var pendingEditedCopyItem by remember { mutableStateOf<Wallpaper?>(null) }
    var pendingFavoritesRequest by remember { mutableStateOf<Pair<Wallpaper, Boolean>?>(null) }
    var statusBannerMessage by remember { mutableStateOf<String?>(null) }

    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var selectedTagId by remember { mutableStateOf<String?>(null) }
    var smartFilters by remember { mutableStateOf(SmartFilterState()) }
    var activeTarget by remember { mutableStateOf(appSettings.defaultTarget) }
    var canUndo by remember { mutableStateOf(false) }
    var onboarded by remember { mutableStateOf(store.onboarded) }
    var indexingProgress by remember { mutableStateOf<IndexingProgress?>(null) }
    var analysisProgress by remember { mutableStateOf<IndexingProgress?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var nestedFolderWarning by remember { mutableStateOf(false) }

    val folders = remember { mutableStateListOf<WallAuditionDatabase.FolderRecord>() }
    val subfolders = remember { mutableStateListOf<SubfolderInfo>() }
    val inaccessibleRoots = remember { mutableStateListOf<Uri>() }
    val resolvedFingerprints = remember { mutableStateMapOf<String, String>() }
    val analysisMap = remember { mutableStateMapOf<String, WallpaperAnalysis>() }
    val sharedDecisions = remember { mutableStateMapOf<String, Decision>() }
    val targetDecisions = remember { mutableStateMapOf<String, Decision>() }
    val sharedEdits = remember { mutableStateMapOf<String, EditState>() }
    val targetEdits = remember { mutableStateMapOf<String, EditState>() }
    val tags = remember { mutableStateListOf<WallpaperTag>() }
    val wallpaperTags = remember { mutableStateMapOf<String, Set<String>>() }

    fun keyOf(wallpaper: Wallpaper): String =
        resolvedFingerprints[wallpaper.uri.toString()] ?: wallpaper.fingerprint

    suspend fun hydrateStores(target: ScreenTarget) {
        val loaded = withContext(Dispatchers.IO) {
            val sharedDec = store.loadDecisions(ScreenTarget.SHARED)
            val tgtDec = if (target == ScreenTarget.SHARED) sharedDec else store.loadDecisions(target)
            val sharedEd = editStore.loadAll(ScreenTarget.SHARED)
            val tgtEd = if (target == ScreenTarget.SHARED) sharedEd else editStore.loadAll(target)
            val allTags = tagStore.loadTags()
            val allTagLinks = tagStore.loadAllAssignments()
            val pair = WallAuditionDatabase.getInstance(context).loadDayNightPair(ScreenTarget.SHARED)
            val undo = store.hasUndo(target)
            listOf(sharedDec, tgtDec, sharedEd, tgtEd, allTags, allTagLinks, pair, undo)
        }
        @Suppress("UNCHECKED_CAST")
        val sharedDec = loaded[0] as Map<String, Decision>
        @Suppress("UNCHECKED_CAST")
        val tgtDec = loaded[1] as Map<String, Decision>
        @Suppress("UNCHECKED_CAST")
        val sharedEd = loaded[2] as Map<String, EditState>
        @Suppress("UNCHECKED_CAST")
        val tgtEd = loaded[3] as Map<String, EditState>
        @Suppress("UNCHECKED_CAST")
        val allTags = loaded[4] as List<WallpaperTag>
        @Suppress("UNCHECKED_CAST")
        val allTagLinks = loaded[5] as Map<String, Set<String>>
        val loadedPair = loaded[6] as DayNightPair
        val undo = loaded[7] as Boolean

        sharedDecisions.clear(); sharedDecisions.putAll(sharedDec)
        targetDecisions.clear(); targetDecisions.putAll(tgtDec)
        sharedEdits.clear(); sharedEdits.putAll(sharedEd)
        targetEdits.clear(); targetEdits.putAll(tgtEd)
        tags.clear(); tags.addAll(allTags)
        wallpaperTags.clear(); wallpaperTags.putAll(allTagLinks)
        dayNightPair = loadedPair
        canUndo = undo
    }

    suspend fun ensureKey(wallpaper: Wallpaper): String {
        val existing = keyOf(wallpaper)
        if (existing.isNotEmpty()) return existing
        val computed = repository.ensureFingerprint(wallpaper)
        resolvedFingerprints[wallpaper.uri.toString()] = computed
        return computed
    }

    fun createTag(rawName: String, attachTo: Wallpaper? = null) {
        val existingNames = tags.map { TagLabelHelper.tagLabel(context, it) } + tags.map { it.name }
        val validated = TagRules.validateNewName(rawName, existingNames) ?: return
        scope.launch {
            val created = withContext(Dispatchers.IO) { tagStore.createCustomTag(validated) }
            tags.add(created)
            if (attachTo != null) {
                val key = ensureKey(attachTo)
                val updated = wallpaperTags[key].orEmpty() + created.id
                wallpaperTags[key] = updated
                withContext(Dispatchers.IO) { tagStore.setTagAttached(key, created.id, true) }
            }
            liveController.refreshTagsAndStores()
        }
    }

    fun renameTag(tagId: String, rawName: String) {
        val current = tags.find { it.id == tagId } ?: return
        val existingNames = tags.map { TagLabelHelper.tagLabel(context, it) } + tags.map { it.name }
        val validated = TagRules.validateNewName(rawName, existingNames, excludeName = current.name) ?: return
        scope.launch {
            withContext(Dispatchers.IO) { tagStore.renameCustomTag(tagId, validated) }
            val idx = tags.indexOfFirst { it.id == tagId }
            if (idx >= 0) tags[idx] = current.copy(name = validated)
            liveController.refreshTagsAndStores()
        }
    }

    fun deleteTag(tagId: String) {
        scope.launch {
            withContext(Dispatchers.IO) { tagStore.deleteCustomTag(tagId) }
            tags.removeAll { it.id == tagId }
            if (selectedTagId == tagId) selectedTagId = null
            val updatedLinks = wallpaperTags.mapValues { (_, set) -> set - tagId }
                .filterValues { it.isNotEmpty() }
            wallpaperTags.clear()
            wallpaperTags.putAll(updatedLinks)
            liveController.refreshTagsAndStores()
        }
    }

    fun scan(useCacheFirst: Boolean = true) {
        val savedList = repository.savedFolders()
        folders.clear()
        folders.addAll(savedList)
        if (savedList.isEmpty()) {
            subfolders.clear()
            inaccessibleRoots.clear()
            analysisMap.clear()
            indexingProgress = null
            analysisProgress = null
            state = LibraryState.NoFolder
            return
        }
        scanJob?.cancel()
        indexingProgress = null
        analysisProgress = null
        scanJob = scope.launch {
            if (useCacheFirst) {
                val cached = runCatching { repository.loadAllCached() }.getOrDefault(emptyList())
                val cachedAnalysis = runCatching { imageAnalyzer.loadCachedAnalysis() }.getOrDefault(emptyMap())
                if (cached.isNotEmpty()) {
                    cached.forEach { item ->
                        if (item.hasFingerprint) resolvedFingerprints[item.uri.toString()] = item.fingerprint
                        val a = cachedAnalysis[item.uri.toString()]
                        if (a != null && a.sizeBytes == item.sizeBytes && a.lastModified == item.lastModified) {
                            analysisMap[item.uri.toString()] = a.analysis
                        }
                    }
                    state = LibraryState.Ready(cached)
                } else {
                    state = LibraryState.Scanning(0)
                }
            } else {
                resolvedFingerprints.clear()
                state = LibraryState.Scanning(0)
            }
            hydrateStores(activeTarget)
            val result = runCatching {
                repository.scanAllFolders { count ->
                    if (state is LibraryState.Scanning) state = LibraryState.Scanning(count)
                }
            }.getOrNull()
            val scanned = result?.wallpapers.orEmpty()
            subfolders.clear()
            if (result != null) subfolders.addAll(result.subfolders)
            inaccessibleRoots.clear()
            if (result != null) inaccessibleRoots.addAll(result.inaccessibleRoots)

            val freshAnalysis = runCatching { imageAnalyzer.loadCachedAnalysis() }.getOrDefault(emptyMap())
            val liveUris = scanned.mapTo(HashSet()) { it.uri.toString() }
            analysisMap.keys.toList().forEach { if (it !in liveUris) analysisMap.remove(it) }
            scanned.forEach { item ->
                if (item.hasFingerprint) resolvedFingerprints[item.uri.toString()] = item.fingerprint
                val cachedMeta = freshAnalysis[item.uri.toString()]
                if (cachedMeta != null &&
                    cachedMeta.sizeBytes == item.sizeBytes &&
                    cachedMeta.lastModified == item.lastModified
                ) {
                    analysisMap[item.uri.toString()] = cachedMeta.analysis
                } else {
                    analysisMap.remove(item.uri.toString())
                }
            }
            state = if (scanned.isEmpty()) LibraryState.Empty else LibraryState.Ready(scanned)
        }
    }

    LaunchedEffect(Unit) { scan(useCacheFirst = true) }

    // Open Settings or Tags directly when tapped from the floating overlay bar.
    LaunchedEffect(deepLinkNonce, openSettingsRequest, openTagsRequest) {
        if (openSettingsRequest || openTagsRequest) {
            session = null
            liveSetupSession = null
            showSummary = false
            openAddTagInSettings = openTagsRequest
            showSettings = true
            onDeepLinkConsumed()
        }
    }

    // Reload target-scoped decisions & edits whenever the user changes active target.
    LaunchedEffect(activeTarget) {
        hydrateStores(activeTarget)
    }

    // Sync updates from live floating session back into library state.
    LaunchedEffect(
        liveState.sharedDecisions,
        liveState.targetDecisions,
        liveState.sharedEdits,
        liveState.targetEdits,
        liveState.wallpaperTags,
        liveState.resolvedFingerprints,
        liveState.canUndo,
    ) {
        if (liveState.resolvedFingerprints.isNotEmpty()) {
            resolvedFingerprints.putAll(liveState.resolvedFingerprints)
        }
        if (liveState.isActive && liveState.target == activeTarget) {
            sharedDecisions.putAll(liveState.sharedDecisions)
            targetDecisions.clear(); targetDecisions.putAll(liveState.targetDecisions)
            sharedEdits.putAll(liveState.sharedEdits)
            targetEdits.clear(); targetEdits.putAll(liveState.targetEdits)
            wallpaperTags.clear(); wallpaperTags.putAll(liveState.wallpaperTags)
            canUndo = liveState.canUndo
        }
    }

    // Background fingerprinting pauses while viewer, settings, summary, or live session is active.
    val readyState = state as? LibraryState.Ready
    LaunchedEffect(readyState?.wallpapers, session == null, !showSettings, !showSummary, liveState.isActive) {
        if (session != null || showSettings || showSummary || liveState.isActive || readyState == null) {
            return@LaunchedEffect
        }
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

    // Background lightweight image analysis runs after fingerprinting settles and honors user toggle.
    LaunchedEffect(
        readyState?.wallpapers,
        appSettings.autoAnalyzeInBackground,
        session == null,
        !showSettings,
        !showSummary,
        liveState.isActive,
        indexingProgress == null,
    ) {
        if (
            !appSettings.autoAnalyzeInBackground ||
            session != null ||
            showSettings ||
            showSummary ||
            liveState.isActive ||
            indexingProgress != null ||
            readyState == null
        ) {
            return@LaunchedEffect
        }
        val pending = readyState.wallpapers.filter { it.uri.toString() !in analysisMap }
        if (pending.isEmpty()) {
            analysisProgress = null
            return@LaunchedEffect
        }
        val metrics = context.resources.displayMetrics
        val total = readyState.wallpapers.size
        val alreadyDone = total - pending.size
        analysisProgress = IndexingProgress(done = alreadyDone, total = total)
        imageAnalyzer.analyzePending(
            pending = pending,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
        ) { batch, doneBatch, _ ->
            analysisMap.putAll(batch)
            analysisProgress = IndexingProgress(done = alreadyDone + doneBatch, total = total)
        }
        analysisProgress = null
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            if (repository.isNestedOrDuplicateFolder(uri)) {
                nestedFolderWarning = true
            } else {
                nestedFolderWarning = false
                repository.addFolder(uri)
                scan(useCacheFirst = false)
            }
        }
    }

    val writeGrantLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            repository.grantWritePermission(uri)
            scan(useCacheFirst = false)
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { destUri ->
        if (destUri != null) {
            scope.launch {
                val res = BackupManager.exportToUri(context, destUri)
                if (res.isSuccess) {
                    val p = res.getOrThrow()
                    backupStatusIsError = false
                    backupStatusMessage = context.getString(
                        R.string.backup_export_success,
                        p.decisions.size,
                        p.customTagCount,
                    )
                } else {
                    backupStatusIsError = true
                    backupStatusMessage = context.getString(R.string.backup_export_error)
                }
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { srcUri ->
        if (srcUri != null) {
            scope.launch {
                when (val decoded = BackupManager.readAndValidate(context, srcUri)) {
                    is BackupDecodeResult.Success -> {
                        pendingBackupPreview = decoded.payload
                        backupStatusIsError = false
                        backupStatusMessage = null
                    }
                    is BackupDecodeResult.Invalid -> {
                        backupStatusIsError = true
                        backupStatusMessage = context.getString(R.string.backup_invalid_file)
                    }
                }
            }
        }
    }

    fun resolvedEditFor(item: Wallpaper, target: ScreenTarget = activeTarget): EditState =
        TargetRules.resolveEdit(
            fingerprint = keyOf(item),
            target = target,
            targetEdits = if (target == ScreenTarget.SHARED) sharedEdits else targetEdits,
            sharedEdits = sharedEdits,
        ).edit

    fun assignDayNightSlot(item: Wallpaper, isNight: Boolean) {
        scope.launch {
            val fp = ensureKey(item)
            val updated = if (isNight) {
                dayNightPair.copy(
                    nightUri = item.uri.toString(),
                    nightFingerprint = fp,
                    nightName = item.name,
                )
            } else {
                dayNightPair.copy(
                    dayUri = item.uri.toString(),
                    dayFingerprint = fp,
                    dayName = item.name,
                )
            }
            dayNightPair = updated
            liveController.saveDayNightPair(updated)
            statusBannerMessage = context.getString(
                if (isNight) R.string.day_night_assigned_night else R.string.day_night_assigned_day,
                item.name,
            )
        }
    }

    fun executeFavoritesAction(item: Wallpaper, destTreeUri: Uri, moveInsteadOfCopy: Boolean) {
        winnerBusy = true
        scope.launch {
            val ok = SafFileOperations.copyOrMoveToFolder(
                context = context,
                item = item,
                sourceRoots = folders.map { it.uri },
                destTreeUri = destTreeUri,
                moveInsteadOfCopy = moveInsteadOfCopy,
            )
            winnerBusy = false
            winnerToolsItem = null
            statusBannerMessage = context.getString(
                when {
                    ok && moveInsteadOfCopy -> R.string.winner_favorites_moved
                    ok -> R.string.winner_favorites_copied
                    else -> R.string.winner_action_failed
                },
            )
            if (ok && moveInsteadOfCopy) {
                scan(useCacheFirst = false)
            }
        }
    }

    val favoritesFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            repository.grantWritePermission(treeUri)
            settingsStore.update { it.copy(favoritesFolderUri = treeUri.toString()) }
            val pending = pendingFavoritesRequest
            pendingFavoritesRequest = null
            if (pending != null) {
                executeFavoritesAction(pending.first, treeUri, pending.second)
            }
        } else {
            pendingFavoritesRequest = null
        }
    }

    val editedCopyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/jpeg"),
    ) { destUri ->
        val item = pendingEditedCopyItem
        pendingEditedCopyItem = null
        if (destUri != null && item != null) {
            winnerBusy = true
            scope.launch {
                val metrics = context.resources.displayMetrics
                val ok = EditedWallpaperExporter.exportEditedCopyToUri(
                    context = context,
                    sourceUri = item.uri,
                    destUri = destUri,
                    width = metrics.widthPixels,
                    height = metrics.heightPixels,
                    edit = resolvedEditFor(item),
                    mimeType = "image/jpeg",
                )
                winnerBusy = false
                winnerToolsItem = null
                statusBannerMessage = context.getString(
                    if (ok) R.string.winner_save_copy_success else R.string.winner_action_failed,
                )
            }
        }
    }

    fun startSaveEditedCopy(item: Wallpaper) {
        pendingEditedCopyItem = item
        editedCopyLauncher.launch(EditedWallpaperExporter.suggestedCopyName(item.name, "image/jpeg"))
    }

    fun applyWinnerStatic(item: Wallpaper, target: ScreenTarget) {
        winnerBusy = true
        scope.launch {
            val metrics = context.resources.displayMetrics
            val key = ensureKey(item)
            val sharedEd = sharedEdits[key] ?: EditState()
            val homeEd = withContext(Dispatchers.IO) { editStore.loadAll(ScreenTarget.HOME)[key] } ?: sharedEd
            val lockEd = withContext(Dispatchers.IO) { editStore.loadAll(ScreenTarget.LOCK)[key] } ?: sharedEd
            val ok = EditedWallpaperExporter.applyStaticWinner(
                context = context,
                uri = item.uri,
                width = metrics.widthPixels,
                height = metrics.heightPixels,
                target = target,
                homeEdit = homeEd,
                lockEdit = lockEd,
            )
            winnerBusy = false
            winnerToolsItem = null
            statusBannerMessage = context.getString(
                if (ok) R.string.winner_apply_success else R.string.winner_action_failed,
            )
        }
    }

    BackHandler(enabled = session != null) { session = null }
    BackHandler(enabled = liveSetupSession != null) { liveSetupSession = null }
    BackHandler(enabled = showCleanup) { showCleanup = false }
    BackHandler(enabled = showTournament && session == null) { showTournament = false }
    BackHandler(enabled = showSummary && !showCleanup && session == null) { showSummary = false }
    BackHandler(enabled = showSettings) { showSettings = false; openAddTagInSettings = false }
    BackHandler(enabled = showSearch && !showSettings && !showSummary && !showCleanup && !showTournament && session == null) {
        showSearch = false
    }

    if (!onboarded) {
        OnboardingScreen(onDone = {
            store.onboarded = true
            onboarded = true
        })
        return
    }

    if (showSettings) {
        val allLibraryWallpapers = (state as? LibraryState.Ready)?.wallpapers.orEmpty()
        val availableUris = remember(allLibraryWallpapers) {
            allLibraryWallpapers.mapTo(HashSet()) { it.uri.toString() }
        }
        SettingsScreen(
            settings = appSettings,
            folders = folders.toList(),
            inaccessibleRoots = inaccessibleRoots.toList(),
            subfolders = subfolders.toList(),
            nestedFolderWarning = nestedFolderWarning,
            tags = tags.toList(),
            wallpaperTags = wallpaperTags.toMap(),
            openAddTagImmediately = openAddTagInSettings,
            onDismissNestedWarning = { nestedFolderWarning = false },
            onAddFolder = { picker.launch(null) },
            onRemoveFolder = { uri ->
                repository.removeFolder(uri)
                nestedFolderWarning = false
                scan(useCacheFirst = false)
            },
            onToggleSubfolderExcluded = { sub, excluded ->
                repository.setSubfolderExcluded(sub.rootUri, sub.subfolderId, sub.displayName, excluded)
                scan(useCacheFirst = false)
            },
            onUpdateSettings = { transform -> settingsStore.update(transform) },
            onResetBarPosition = { settingsStore.resetBarPosition() },
            onResetDefaults = { settingsStore.resetToDefaults() },
            onCreateTag = { name -> createTag(name) },
            onRenameTag = { id, name -> renameTag(id, name) },
            onDeleteTag = { id -> deleteTag(id) },
            dayNightPair = dayNightPair,
            availableWallpaperUris = availableUris,
            backupPendingPreview = pendingBackupPreview,
            backupStatusMessage = backupStatusMessage,
            backupStatusIsError = backupStatusIsError,
            onClearDaySlot = {
                val updated = dayNightPair.copy(dayUri = "", dayFingerprint = "", dayName = "")
                dayNightPair = updated
                liveController.saveDayNightPair(updated)
            },
            onClearNightSlot = {
                val updated = dayNightPair.copy(nightUri = "", nightFingerprint = "", nightName = "")
                dayNightPair = updated
                liveController.saveDayNightPair(updated)
            },
            onActivateDayNight = {
                liveController.activateDayNightMode(dayNightPair)
                LivePermissions.openLiveWallpaperChooser(context)
            },
            onReturnToAudition = {
                liveController.returnToAuditionMode()
            },
            onExportBackup = {
                backupExportLauncher.launch("wallaudition_backup.json")
            },
            onPickBackupToImport = {
                backupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onConfirmBackupImport = { replaceExisting ->
                val payload = pendingBackupPreview ?: return@SettingsScreen
                pendingBackupPreview = null
                scope.launch {
                    val uriByFp = buildMap {
                        allLibraryWallpapers.forEach { wp ->
                            val fp = keyOf(wp)
                            if (fp.isNotEmpty()) put(fp, wp.uri.toString())
                        }
                    }
                    val res = BackupManager.applyImport(context, payload, replaceExisting, uriByFp)
                    if (res.isSuccess) {
                        hydrateStores(activeTarget)
                        liveController.refreshTagsAndStores()
                        backupStatusIsError = false
                        backupStatusMessage = context.getString(
                            if (replaceExisting) R.string.backup_import_replaced else R.string.backup_import_merged,
                        )
                    } else {
                        backupStatusIsError = true
                        backupStatusMessage = context.getString(R.string.backup_invalid_file)
                    }
                }
            },
            onDismissBackupPreview = { pendingBackupPreview = null },
            onClose = {
                showSettings = false
                openAddTagInSettings = false
                liveController.refreshTagsAndStores()
            },
        )
        return
    }

    winnerToolsItem?.let { targetItem ->
        WinnerToolsDialog(
            wallpaper = targetItem,
            analysis = analysisMap[targetItem.uri.toString()],
            favoritesFolderUri = appSettings.favoritesFolderUri,
            isBusy = winnerBusy,
            onApplyStatic = { applyTarget -> applyWinnerStatic(targetItem, applyTarget) },
            onSaveEditedCopy = { startSaveEditedCopy(targetItem) },
            onCopyOrMoveToFavorites = { moveInstead ->
                val savedUriStr = appSettings.favoritesFolderUri
                val savedUri = savedUriStr.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (savedUri == null || !SafFileOperations.hasWritePermission(context, savedUri)) {
                    pendingFavoritesRequest = targetItem to moveInstead
                    favoritesFolderLauncher.launch(null)
                } else {
                    executeFavoritesAction(targetItem, savedUri, moveInstead)
                }
            },
            onPickFavoritesFolder = {
                pendingFavoritesRequest = null
                favoritesFolderLauncher.launch(null)
            },
            onShare = {
                EditedWallpaperExporter.shareWallpaper(
                    context = context,
                    uri = targetItem.uri,
                    mimeType = targetItem.mimeType,
                    title = targetItem.name,
                )
            },
            onSetAsDay = {
                assignDayNightSlot(targetItem, isNight = false)
                winnerToolsItem = null
            },
            onSetAsNight = {
                assignDayNightSlot(targetItem, isNight = true)
                winnerToolsItem = null
            },
            onDismiss = { winnerToolsItem = null },
        )
    }

    if (showCleanup) {
        val currentWallpapers = (state as? LibraryState.Ready)?.wallpapers.orEmpty()
        CleanupScreen(
            wallpapers = currentWallpapers,
            roots = folders.map { it.uri },
            keyOf = ::keyOf,
            decisionOf = { item ->
                TargetRules.resolveDecision(
                    fingerprint = keyOf(item),
                    target = activeTarget,
                    targetDecisions = targetDecisions,
                    sharedDecisions = sharedDecisions,
                ).decision
            },
            duplicateReport = cleanupDuplicateReport,
            onRequestWritePermission = { writeGrantLauncher.launch(null) },
            onFilesChanged = { scan(useCacheFirst = false) },
            onClose = { showCleanup = false },
        )
        return
    }

    if (showTournament && session == null) {
        TournamentScreen(
            contestants = tournamentItems,
            editOf = { item -> resolvedEditFor(item) },
            gridColumns = appSettings.defaultGridColumns,
            onOpenWinnerTools = { winnerToolsItem = it },
            onSetAsDay = { assignDayNightSlot(it, isNight = false) },
            onSetAsNight = { assignDayNightSlot(it, isNight = true) },
            onSaveEditedCopy = { startSaveEditedCopy(it) },
            onShare = { wp ->
                EditedWallpaperExporter.shareWallpaper(context, wp.uri, wp.mimeType, wp.name)
            },
            onClose = { showTournament = false },
        )
        return
    }

    if (showSummary && session == null) {
        val currentWallpapers = (state as? LibraryState.Ready)?.wallpapers.orEmpty()
        SummaryDuplicatesScreen(
            wallpapers = currentWallpapers,
            keyOf = ::keyOf,
            decisionOf = { item ->
                TargetRules.resolveDecision(
                    fingerprint = keyOf(item),
                    target = activeTarget,
                    targetDecisions = targetDecisions,
                    sharedDecisions = sharedDecisions,
                ).decision
            },
            analysisMap = analysisMap.toMap(),
            sensitivity = appSettings.similaritySensitivity,
            onOpenGroupInViewer = { groupItems, idx ->
                session = ViewerSession(
                    items = groupItems,
                    startIndex = idx,
                    filter = LibraryFilter.ALL,
                    tagId = null,
                    target = activeTarget,
                )
            },
            onOpenCleanup = { report ->
                cleanupDuplicateReport = report
                showCleanup = true
            },
            onClose = { showSummary = false },
        )
        return
    }

    val pendingLiveSetup = liveSetupSession
    if (pendingLiveSetup != null) {
        val tagLabel = pendingLiveSetup.tagId?.let { id ->
            tags.find { it.id == id }?.let { TagLabelHelper.tagLabel(context, it) }
        }
        val filterSummary = buildString {
            append(stringResource(pendingLiveSetup.filter.labelRes()))
            if (tagLabel != null) {
                append(" · ")
                append(tagLabel)
            }
            if (smartFilters.activeFacetCount > 0) {
                append(" · ")
                append(stringResource(R.string.smart_filters_button_count, smartFilters.activeFacetCount))
            }
            if (smartFilters.searchQuery.isNotBlank()) {
                append(" · \"")
                append(smartFilters.searchQuery.trim())
                append('"')
            }
        }
        LiveSessionSetupScreen(
            itemCount = pendingLiveSetup.items.size,
            filterSummary = filterSummary,
            selectedTarget = pendingLiveSetup.target,
            onSelectTarget = { newTarget ->
                activeTarget = newTarget
                liveSetupSession = pendingLiveSetup.copy(target = newTarget)
            },
            onPreparePreview = { chosenTarget ->
                scope.launch {
                    hydrateStores(chosenTarget)
                    liveController.preparePreview(
                        items = pendingLiveSetup.items,
                        startIndex = pendingLiveSetup.startIndex,
                        filter = pendingLiveSetup.filter,
                        selectedTagId = pendingLiveSetup.tagId,
                        target = chosenTarget,
                        sharedDecisions = sharedDecisions.toMap(),
                        targetDecisions = targetDecisions.toMap(),
                        sharedEdits = sharedEdits.toMap(),
                        targetEdits = targetEdits.toMap(),
                        tags = tags.toList(),
                        wallpaperTags = wallpaperTags.toMap(),
                        initialFingerprints = resolvedFingerprints.toMap(),
                        hasUndo = canUndo,
                    )
                }
            },
            onBeforeWallpaperChooser = { chosenTarget ->
                liveController.preparePreview(
                    items = pendingLiveSetup.items,
                    startIndex = pendingLiveSetup.startIndex,
                    filter = pendingLiveSetup.filter,
                    selectedTagId = pendingLiveSetup.tagId,
                    target = chosenTarget,
                    sharedDecisions = sharedDecisions.toMap(),
                    targetDecisions = targetDecisions.toMap(),
                    sharedEdits = sharedEdits.toMap(),
                    targetEdits = targetEdits.toMap(),
                    tags = tags.toList(),
                    wallpaperTags = wallpaperTags.toMap(),
                    initialFingerprints = resolvedFingerprints.toMap(),
                    hasUndo = canUndo,
                )
                liveController.markAwaitingWallpaperApply()
            },
            onStartSession = { chosenTarget ->
                liveController.startSession(
                    items = pendingLiveSetup.items,
                    startIndex = pendingLiveSetup.startIndex,
                    filter = pendingLiveSetup.filter,
                    selectedTagId = pendingLiveSetup.tagId,
                    target = chosenTarget,
                    sharedDecisions = sharedDecisions.toMap(),
                    targetDecisions = targetDecisions.toMap(),
                    sharedEdits = sharedEdits.toMap(),
                    targetEdits = targetEdits.toMap(),
                    tags = tags.toList(),
                    wallpaperTags = wallpaperTags.toMap(),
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
        val sessTarget = activeSession.target
        SortingPagerScreen(
            sessionItems = activeSession.items,
            startIndex = activeSession.startIndex,
            activeFilter = activeSession.filter,
            target = sessTarget,
            keyOf = ::keyOf,
            sharedDecisions = sharedDecisions,
            targetDecisions = targetDecisions,
            sharedEdits = sharedEdits,
            targetEdits = targetEdits,
            tags = tags.toList(),
            wallpaperTags = wallpaperTags,
            analysisMap = analysisMap,
            overlayMode = appSettings.defaultOverlayMode,
            gridColumns = appSettings.defaultGridColumns,
            canUndo = canUndo,
            onOverlayModeChange = { mode -> settingsStore.update { it.copy(defaultOverlayMode = mode) } },
            onGridColumnsChange = { cols -> settingsStore.update { it.copy(defaultGridColumns = cols) } },
            onLastSeenChange = { wallpaper ->
                scope.launch {
                    val key = ensureKey(wallpaper)
                    store.lastSeenFingerprint = key
                }
            },
            onDecide = { wallpaper, decision ->
                scope.launch {
                    val key = ensureKey(wallpaper)
                    val previousExplicit = TargetRules.previousExplicitForUndo(
                        fingerprint = key,
                        target = sessTarget,
                        targetDecisions = targetDecisions,
                        sharedDecisions = sharedDecisions,
                    )
                    if (sessTarget == ScreenTarget.SHARED) sharedDecisions[key] = decision
                    targetDecisions[key] = decision
                    canUndo = true
                    withContext(Dispatchers.IO) {
                        store.pushUndo(key, previousExplicit, sessTarget)
                        store.saveDecision(key, decision, sessTarget)
                    }
                }
            },
            onUndo = { onRestored ->
                scope.launch {
                    val restored = withContext(Dispatchers.IO) {
                        val undone = store.popUndo(sessTarget) ?: return@withContext null
                        store.saveDecision(undone.fingerprint, undone.previous, sessTarget)
                        Triple(undone.fingerprint, undone.previous, store.hasUndo(sessTarget))
                    }
                    if (restored == null) {
                        canUndo = false
                        onRestored(null)
                    } else {
                        val (fp, prev, moreUndo) = restored
                        if (sessTarget == ScreenTarget.SHARED) {
                            if (prev == null) sharedDecisions.remove(fp) else sharedDecisions[fp] = prev
                        }
                        if (prev == null) targetDecisions.remove(fp) else targetDecisions[fp] = prev
                        canUndo = moreUndo
                        onRestored(fp)
                    }
                }
            },
            onEditChange = { wallpaper, newEdit ->
                val existing = keyOf(wallpaper)
                if (existing.isNotEmpty()) {
                    if (sessTarget == ScreenTarget.SHARED) {
                        if (newEdit.isDefault) sharedEdits.remove(existing) else sharedEdits[existing] = newEdit
                    }
                    if (newEdit.isDefault) targetEdits.remove(existing) else targetEdits[existing] = newEdit
                } else {
                    scope.launch {
                        val resolved = ensureKey(wallpaper)
                        if (sessTarget == ScreenTarget.SHARED) {
                            if (newEdit.isDefault) sharedEdits.remove(resolved) else sharedEdits[resolved] = newEdit
                        }
                        if (newEdit.isDefault) targetEdits.remove(resolved) else targetEdits[resolved] = newEdit
                    }
                }
            },
            onEditPersist = { wallpaper, newEdit ->
                scope.launch {
                    val resolved = ensureKey(wallpaper)
                    withContext(Dispatchers.IO) { editStore.save(resolved, newEdit, sessTarget) }
                }
            },
            onToggleTag = { wallpaper, tagId ->
                scope.launch {
                    val key = ensureKey(wallpaper)
                    val cur = wallpaperTags[key].orEmpty()
                    val attach = tagId !in cur
                    val next = if (attach) cur + tagId else cur - tagId
                    if (next.isEmpty()) wallpaperTags.remove(key) else wallpaperTags[key] = next
                    withContext(Dispatchers.IO) { tagStore.setTagAttached(key, tagId, attach) }
                }
            },
            onCreateTag = { name, wallpaper -> createTag(name, attachTo = wallpaper) },
            onOpenWinnerTools = { wallpaper -> winnerToolsItem = wallpaper },
            onClose = { session = null },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            IconButton(
                onClick = { showSettings = true },
                modifier = Modifier.testTag("library_settings_button"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.settings_title),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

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
                fun resolvedOf(item: Wallpaper) = TargetRules.resolveDecision(
                    fingerprint = keyOf(item),
                    target = activeTarget,
                    targetDecisions = targetDecisions,
                    sharedDecisions = sharedDecisions,
                )
                val decidedCount = wallpapers.count { resolvedOf(it).decision != null }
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
                    if (indexingProgress != null) {
                        Text(
                            text = stringResource(
                                R.string.library_indexing_progress,
                                indexingProgress!!.done,
                                indexingProgress!!.total,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (analysisProgress != null) {
                        Text(
                            text = stringResource(
                                R.string.analysis_progress_label,
                                analysisProgress!!.done,
                                analysisProgress!!.total,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                val barProgress = indexingProgress ?: analysisProgress
                barProgress?.let { progress ->
                    val fraction = if (progress.total > 0) (progress.done.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // ScreenTarget selector (SHARED / HOME / LOCK)
                TargetSelectorRow(
                    selected = activeTarget,
                    onSelect = { activeTarget = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )

                val visible = SmartFilterRules.filter(
                    items = wallpapers,
                    filter = filter,
                    selectedTagId = selectedTagId,
                    smart = smartFilters,
                    nameOf = { it.name },
                    keyOf = ::keyOf,
                    decisionOf = { resolvedOf(it).decision },
                    tagsOf = { key -> wallpaperTags[key].orEmpty() },
                    analysisOf = { item -> analysisMap[item.uri.toString()] },
                )

                statusBannerMessage?.let { msg ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { statusBannerMessage = null },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.live_dismiss))
                            }
                        }
                    }
                }

                if (showSmartFilters) {
                    SmartFiltersDialog(
                        state = smartFilters,
                        matchCount = visible.size,
                        analyzedCount = analysisMap.size.coerceAtMost(wallpapers.size),
                        totalCount = wallpapers.size,
                        onChange = { smartFilters = it },
                        onClear = { smartFilters = smartFilters.cleared() },
                        onDismiss = { showSmartFilters = false },
                    )
                }

                if (liveState.endedNoticePending) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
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
                    decisionOf = { resolvedOf(it).decision },
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (visible.isNotEmpty()) {
                        item {
                            AssistChip(
                                onClick = {
                                    val liveStart = if (
                                        filter == LibraryFilter.ALL &&
                                        selectedTagId == null &&
                                        !smartFilters.hasAnyActive &&
                                        resumeIndex >= 0
                                    ) {
                                        resumeIndex
                                    } else {
                                        0
                                    }
                                    liveSetupSession = ViewerSession(
                                        items = visible,
                                        startIndex = liveStart,
                                        filter = filter,
                                        tagId = selectedTagId,
                                        target = activeTarget,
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
                                        tagId = null,
                                        target = activeTarget,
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
                        FilterChip(
                            selected = smartFilters.activeFacetCount > 0,
                            onClick = { showSmartFilters = true },
                            label = {
                                Text(
                                    if (smartFilters.activeFacetCount > 0) {
                                        stringResource(R.string.smart_filters_button_count, smartFilters.activeFacetCount)
                                    } else {
                                        stringResource(R.string.smart_filters_button)
                                    },
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("smart_filters_button"),
                        )
                    }
                    item {
                        FilterChip(
                            selected = showSearch || smartFilters.searchQuery.isNotBlank(),
                            onClick = { showSearch = !showSearch },
                            label = { Text(stringResource(R.string.search_action)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("search_toggle_button"),
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { showSummary = true },
                            label = { Text(stringResource(R.string.summary_button)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("summary_button"),
                        )
                    }
                    if (visible.size >= 2) {
                        item {
                            AssistChip(
                                onClick = {
                                    tournamentItems = visible
                                    showTournament = true
                                },
                                label = { Text(stringResource(R.string.tournament_button)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tournament_button"),
                            )
                        }
                    }
                }
                if (showSearch || smartFilters.searchQuery.isNotBlank()) {
                    OutlinedTextField(
                        value = smartFilters.searchQuery,
                        onValueChange = { q -> smartFilters = smartFilters.copy(searchQuery = q) },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        trailingIcon = {
                            if (smartFilters.searchQuery.isNotEmpty()) {
                                TextButton(
                                    onClick = { smartFilters = smartFilters.copy(searchQuery = "") },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.smart_filters_clear))
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("search_input_field"),
                    )
                }
                if (smartFilters.hasAnyActive) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.smart_filters_active_bar, visible.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(
                            onClick = {
                                smartFilters = smartFilters.cleared()
                                showSearch = false
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("active_filters_clear_button"),
                        ) {
                            Text(stringResource(R.string.smart_filters_clear))
                        }
                    }
                }
                // Decision filter row
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(LibraryFilter.entries) { entry ->
                        val count = when (entry) {
                            LibraryFilter.ALL -> wallpapers.size
                            LibraryFilter.UNDECIDED -> wallpapers.size - decidedCount
                            LibraryFilter.KEEP -> wallpapers.count { resolvedOf(it).decision == Decision.KEEP }
                            LibraryFilter.MAYBE -> wallpapers.count { resolvedOf(it).decision == Decision.MAYBE }
                            LibraryFilter.REJECT -> wallpapers.count { resolvedOf(it).decision == Decision.REJECT }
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
                // Mood tag filter row
                if (tags.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            FilterChip(
                                selected = selectedTagId == null,
                                onClick = { selectedTagId = null },
                                label = { Text(stringResource(R.string.tags_filter_all)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tag_filter_all"),
                            )
                        }
                        items(tags, key = { it.id }) { tag ->
                            FilterChip(
                                selected = selectedTagId == tag.id,
                                onClick = { selectedTagId = if (selectedTagId == tag.id) null else tag.id },
                                label = { Text(TagLabelHelper.tagLabel(context, tag)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tag_filter_${tag.id}"),
                            )
                        }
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
                            val resolved = resolvedOf(wallpaper)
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
                                            tagId = selectedTagId,
                                            target = activeTarget,
                                        )
                                    },
                            ) {
                                AsyncImage(
                                    model = thumbRequest,
                                    contentDescription = wallpaper.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                val itemAnalysis = analysisMap[wallpaper.uri.toString()]
                                if (itemAnalysis != null && (itemAnalysis.isLowQuality || itemAnalysis.needsTopDim)) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiary),
                                    )
                                }
                                resolved.decision?.let { dec ->
                                    val label = stringResource(dec.labelRes()) +
                                        if (resolved.isInherited) " ·" else ""
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = dec.contentColor(),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(dec.containerColor())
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
