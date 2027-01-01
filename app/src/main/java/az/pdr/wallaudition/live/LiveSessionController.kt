package az.pdr.wallaudition.live

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.SortingLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LiveSessionState(
    val isActive: Boolean = false,
    val items: List<Wallpaper> = emptyList(),
    val currentIndex: Int = 0,
    val fallbackUri: Uri? = null,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val decisions: Map<String, Decision> = emptyMap(),
    val resolvedFingerprints: Map<String, String> = emptyMap(),
    val colorMode: ColorUpdateMode = LiveSessionLogic.DEFAULT_COLOR_MODE,
    val scrollMode: ScrollMode = ScrollMode.CENTERED,
    val barSettings: FloatingBarSettings = FloatingBarSettings(),
    val canUndo: Boolean = false,
    val endedNoticePending: Boolean = false,
) {
    val currentWallpaper: Wallpaper?
        get() = items.getOrNull(currentIndex)

    val displayUri: Uri?
        get() = currentWallpaper?.uri ?: fallbackUri

    val currentKey: String
        get() {
            val item = currentWallpaper ?: return ""
            return resolvedFingerprints[item.uri.toString()] ?: item.fingerprint
        }

    val currentDecision: Decision?
        get() {
            val key = currentKey
            return if (key.isEmpty()) null else decisions[key]
        }
}

/**
 * Unified isolated session command coordinator shared by the app UI, the
 * live wallpaper engine, the floating bar, and the lock-screen notification.
 * Persists the current preview/session pointer so the wallpaper engine never
 * falls back to an unexplained black screen in the system chooser or after
 * process restarts.
 */
class LiveSessionController private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("live_session", Context.MODE_PRIVATE)
    private val repository = LibraryRepository(appContext)
    private val decisionStore = DecisionStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var hydrationStarted = false

    private val _state = MutableStateFlow(
        LiveSessionState(
            fallbackUri = readLastUri(),
            filter = readLastFilter(),
            colorMode = readColorMode(),
            scrollMode = readScrollMode(),
            barSettings = readBarSettings(),
        ),
    )
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    /**
     * Loads the active filter list into the live engine WITHOUT starting the
     * floating bar yet, so the system live-wallpaper chooser immediately shows
     * a real wallpaper preview instead of a blank dark screen.
     */
    fun preparePreview(
        items: List<Wallpaper>,
        startIndex: Int,
        filter: LibraryFilter,
        initialDecisions: Map<String, Decision>,
        initialFingerprints: Map<String, String>,
        hasUndo: Boolean,
    ) {
        if (items.isEmpty()) return
        val safeIndex = LiveSessionLogic.wrapIndex(startIndex, items.size)
        val previewItem = items.getOrNull(safeIndex)
        persistSnapshot(
            uri = previewItem?.uri,
            filter = filter,
            index = safeIndex,
            active = _state.value.isActive,
        )
        _state.update { current ->
            current.copy(
                items = items,
                currentIndex = safeIndex,
                fallbackUri = previewItem?.uri ?: current.fallbackUri,
                filter = filter,
                decisions = initialDecisions.toMap(),
                resolvedFingerprints = initialFingerprints.toMap(),
                colorMode = readColorMode(),
                scrollMode = readScrollMode(),
                canUndo = hasUndo,
            )
        }
    }

    /** Marks that the user tapped "Set wallpaper" and may press Home directly. */
    fun markAwaitingWallpaperApply() {
        prefs.edit().putBoolean(KEY_AWAITING_APPLY, true).apply()
    }

    fun startSession(
        items: List<Wallpaper>,
        startIndex: Int,
        filter: LibraryFilter,
        initialDecisions: Map<String, Decision>,
        initialFingerprints: Map<String, String>,
        hasUndo: Boolean,
    ) {
        if (items.isEmpty()) return
        val safeIndex = LiveSessionLogic.wrapIndex(startIndex, items.size)
        val activeItem = items.getOrNull(safeIndex)
        prefs.edit().putBoolean(KEY_AWAITING_APPLY, false).apply()
        persistSnapshot(
            uri = activeItem?.uri,
            filter = filter,
            index = safeIndex,
            active = true,
        )
        _state.value = LiveSessionState(
            isActive = true,
            items = items,
            currentIndex = safeIndex,
            fallbackUri = activeItem?.uri,
            filter = filter,
            decisions = initialDecisions.toMap(),
            resolvedFingerprints = initialFingerprints.toMap(),
            colorMode = readColorMode(),
            scrollMode = readScrollMode(),
            barSettings = readBarSettings(),
            canUndo = hasUndo,
            endedNoticePending = false,
        )
        startSessionService()
    }

    /**
     * Reloads cached wallpapers and saved decisions from disk when the live
     * wallpaper service starts in a fresh process (or before the user opens
     * the setup screen).
     */
    fun ensureHydratedFromDisk() {
        if (_state.value.items.isNotEmpty() || hydrationStarted) return
        hydrationStarted = true
        scope.launch {
            val folder = repository.savedFolder() ?: run {
                hydrationStarted = false
                return@launch
            }
            val cached = runCatching { repository.loadCached(folder) }.getOrDefault(emptyList())
            if (cached.isEmpty()) {
                hydrationStarted = false
                return@launch
            }
            val (loadedDecisions, hasUndo) = withContext(Dispatchers.IO) {
                decisionStore.loadDecisions() to decisionStore.hasUndo()
            }
            val savedFilter = readLastFilter()
            val filtered = SortingLogic.filterItems(
                items = cached,
                filter = savedFilter,
                decisionOf = { item ->
                    if (item.fingerprint.isEmpty()) null else loadedDecisions[item.fingerprint]
                },
            ).ifEmpty { cached }

            val lastUriStr = prefs.getString(KEY_LAST_URI, null)
            val indexByUri = lastUriStr?.let { uriStr ->
                filtered.indexOfFirst { it.uri.toString() == uriStr }
            } ?: -1
            val savedIndex = if (indexByUri >= 0) {
                indexByUri
            } else {
                LiveSessionLogic.wrapIndex(prefs.getInt(KEY_LAST_INDEX, 0), filtered.size)
            }
            val currentUri = filtered.getOrNull(savedIndex)?.uri
            val resolvedMap = buildMap {
                cached.forEach { if (it.hasFingerprint) put(it.uri.toString(), it.fingerprint) }
            }
            _state.update { current ->
                if (current.items.isNotEmpty()) return@update current
                current.copy(
                    items = filtered,
                    currentIndex = savedIndex.coerceAtLeast(0),
                    fallbackUri = currentUri ?: current.fallbackUri,
                    filter = savedFilter,
                    decisions = loadedDecisions,
                    resolvedFingerprints = resolvedMap,
                    canUndo = hasUndo,
                )
            }
        }
    }

    /**
     * If the user applied WallAudition from the system wallpaper chooser and
     * pressed Home directly without returning to the app, promote the preview
     * into an active session and attempt to launch the floating bar service.
     */
    fun activateFromWallpaperServiceIfReady() {
        val awaiting = prefs.getBoolean(KEY_AWAITING_APPLY, false)
        val wasActive = prefs.getBoolean(KEY_SESSION_ACTIVE, false)
        if (!awaiting && !wasActive) return
        if (_state.value.items.isEmpty()) {
            ensureHydratedFromDisk()
            return
        }
        prefs.edit().putBoolean(KEY_AWAITING_APPLY, false).apply()
        if (!_state.value.isActive) {
            _state.update { it.copy(isActive = true, endedNoticePending = false) }
            prefs.edit().putBoolean(KEY_SESSION_ACTIVE, true).apply()
        }
        startSessionService()
    }

    fun next() {
        _state.update { current ->
            if (current.items.isEmpty()) return@update current
            val nextIdx = LiveSessionLogic.nextIndex(current.currentIndex, current.items.size)
            val nextUri = current.items.getOrNull(nextIdx)?.uri
            persistSnapshot(nextUri, current.filter, nextIdx, current.isActive)
            current.copy(currentIndex = nextIdx, fallbackUri = nextUri ?: current.fallbackUri)
        }
    }

    fun previous() {
        _state.update { current ->
            if (current.items.isEmpty()) return@update current
            val prevIdx = LiveSessionLogic.previousIndex(current.currentIndex, current.items.size)
            val prevUri = current.items.getOrNull(prevIdx)?.uri
            persistSnapshot(prevUri, current.filter, prevIdx, current.isActive)
            current.copy(currentIndex = prevIdx, fallbackUri = prevUri ?: current.fallbackUri)
        }
    }

    fun decide(decision: Decision) {
        val snapshot = _state.value
        if (!snapshot.isActive) return
        val wallpaper = snapshot.currentWallpaper ?: return
        val nextIdx = LiveSessionLogic.nextIndex(snapshot.currentIndex, snapshot.items.size)

        scope.launch {
            val resolvedKey = ensureKey(wallpaper)
            val previous = _state.value.decisions[resolvedKey]
            _state.update { current ->
                val updatedMap = current.decisions.toMutableMap().apply {
                    put(resolvedKey, decision)
                }
                val updatedFingerprints = current.resolvedFingerprints.toMutableMap().apply {
                    put(wallpaper.uri.toString(), resolvedKey)
                }
                val targetIndex = if (current.items.size > 1) nextIdx else current.currentIndex
                val targetUri = current.items.getOrNull(targetIndex)?.uri
                persistSnapshot(targetUri, current.filter, targetIndex, current.isActive)
                current.copy(
                    decisions = updatedMap,
                    resolvedFingerprints = updatedFingerprints,
                    canUndo = true,
                    currentIndex = targetIndex,
                    fallbackUri = targetUri ?: current.fallbackUri,
                )
            }
            withContext(Dispatchers.IO) {
                decisionStore.pushUndo(resolvedKey, previous)
                decisionStore.saveDecision(resolvedKey, decision)
                decisionStore.lastSeenFingerprint = resolvedKey
            }
        }
    }

    fun undo() {
        if (!_state.value.isActive) return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val undone = decisionStore.popUndo() ?: return@withContext null
                decisionStore.saveDecision(undone.fingerprint, undone.previous)
                Triple(undone.fingerprint, undone.previous, decisionStore.hasUndo())
            } ?: run {
                _state.update { it.copy(canUndo = false) }
                return@launch
            }
            val (fingerprint, previous, moreUndo) = result
            _state.update { current ->
                val updatedDecisions = current.decisions.toMutableMap().apply {
                    if (previous == null) remove(fingerprint) else put(fingerprint, previous)
                }
                val jumpIndex = current.items.indexOfFirst { item ->
                    val key = current.resolvedFingerprints[item.uri.toString()] ?: item.fingerprint
                    key == fingerprint
                }
                val targetIndex = if (jumpIndex >= 0) jumpIndex else current.currentIndex
                val targetUri = current.items.getOrNull(targetIndex)?.uri
                persistSnapshot(targetUri, current.filter, targetIndex, current.isActive)
                current.copy(
                    decisions = updatedDecisions,
                    canUndo = moreUndo,
                    currentIndex = targetIndex,
                    fallbackUri = targetUri ?: current.fallbackUri,
                )
            }
        }
    }

    fun toggleColorMode() {
        val nextMode = if (_state.value.colorMode == ColorUpdateMode.FAST) {
            ColorUpdateMode.HONEST
        } else {
            ColorUpdateMode.FAST
        }
        prefs.edit().putString(KEY_COLOR_MODE, nextMode.name).apply()
        _state.update { it.copy(colorMode = nextMode) }
    }

    fun toggleScrollMode() {
        val nextMode = if (_state.value.scrollMode == ScrollMode.CENTERED) {
            ScrollMode.SCROLLING
        } else {
            ScrollMode.CENTERED
        }
        prefs.edit().putString(KEY_SCROLL_MODE, nextMode.name).apply()
        _state.update { it.copy(scrollMode = nextMode) }
    }

    fun updateBarOpacity(opacity: Float) {
        updateBarSettings { it.copy(opacity = opacity).clamped() }
    }

    fun cycleBarSize() {
        val sizes = FloatingBarSize.entries
        updateBarSettings { current ->
            val next = sizes[(sizes.indexOf(current.size) + 1) % sizes.size]
            current.copy(size = next)
        }
    }

    fun toggleUtilityRow() {
        updateBarSettings { it.copy(showUtilityRow = !it.showUtilityRow) }
    }

    fun toggleHaptics() {
        updateBarSettings { it.copy(hapticsEnabled = !it.hapticsEnabled) }
    }

    fun saveBarPosition(x: Int, y: Int, collapsed: Boolean) {
        val updated = _state.value.barSettings.copy(
            lastX = x,
            lastY = y,
            lastCollapsed = collapsed,
        )
        persistBarSettings(updated)
        _state.update { it.copy(barSettings = updated) }
    }

    private fun updateBarSettings(transform: (FloatingBarSettings) -> FloatingBarSettings) {
        val updated = transform(_state.value.barSettings).clamped()
        persistBarSettings(updated)
        _state.update { it.copy(barSettings = updated) }
    }

    fun stopSession(showAndroid14Reminder: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        prefs.edit()
            .putBoolean(KEY_SESSION_ACTIVE, false)
            .putBoolean(KEY_AWAITING_APPLY, false)
            .apply()
        _state.update {
            it.copy(
                isActive = false,
                endedNoticePending = showAndroid14Reminder,
            )
        }
        val stopIntent = Intent(appContext, FloatingSessionService::class.java)
            .setAction(FloatingSessionService.ACTION_STOP)
        runCatching { appContext.stopService(stopIntent) }
    }

    fun dismissEndedNotice() {
        _state.update { it.copy(endedNoticePending = false) }
    }

    private suspend fun ensureKey(wallpaper: Wallpaper): String {
        val cached = _state.value.resolvedFingerprints[wallpaper.uri.toString()] ?: wallpaper.fingerprint
        if (cached.isNotEmpty()) return cached
        return repository.ensureFingerprint(wallpaper)
    }

    private fun startSessionService() {
        val intent = Intent(appContext, FloatingSessionService::class.java)
            .setAction(FloatingSessionService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { appContext.startForegroundService(intent) }
        } else {
            runCatching { appContext.startService(intent) }
        }
    }

    private fun persistSnapshot(uri: Uri?, filter: LibraryFilter, index: Int, active: Boolean) {
        prefs.edit().apply {
            if (uri != null) putString(KEY_LAST_URI, uri.toString())
            putString(KEY_LAST_FILTER, filter.name)
            putInt(KEY_LAST_INDEX, index.coerceAtLeast(0))
            putBoolean(KEY_SESSION_ACTIVE, active)
        }.apply()
    }

    private fun readLastUri(): Uri? =
        prefs.getString(KEY_LAST_URI, null)?.let { raw ->
            runCatching { Uri.parse(raw) }.getOrNull()
        }

    private fun readLastFilter(): LibraryFilter =
        runCatching {
            LibraryFilter.valueOf(prefs.getString(KEY_LAST_FILTER, null) ?: "")
        }.getOrDefault(LibraryFilter.ALL)

    private fun persistBarSettings(settings: FloatingBarSettings) {
        prefs.edit()
            .putFloat(KEY_BAR_OPACITY, settings.opacity)
            .putString(KEY_BAR_SIZE, settings.size.name)
            .putBoolean(KEY_BAR_UTILITY_ROW, settings.showUtilityRow)
            .putBoolean(KEY_BAR_HAPTICS, settings.hapticsEnabled)
            .putInt(KEY_BAR_LAST_X, settings.lastX)
            .putInt(KEY_BAR_LAST_Y, settings.lastY)
            .putBoolean(KEY_BAR_LAST_COLLAPSED, settings.lastCollapsed)
            .apply()
    }

    private fun readBarSettings(): FloatingBarSettings {
        val size = runCatching {
            FloatingBarSize.valueOf(prefs.getString(KEY_BAR_SIZE, null) ?: "")
        }.getOrDefault(FloatingBarSize.NORMAL)
        return FloatingBarSettings(
            opacity = prefs.getFloat(KEY_BAR_OPACITY, FloatingBarSettings.DEFAULT_OPACITY),
            size = size,
            showUtilityRow = prefs.getBoolean(KEY_BAR_UTILITY_ROW, true),
            hapticsEnabled = prefs.getBoolean(KEY_BAR_HAPTICS, true),
            lastX = prefs.getInt(KEY_BAR_LAST_X, -1),
            lastY = prefs.getInt(KEY_BAR_LAST_Y, -1),
            lastCollapsed = prefs.getBoolean(KEY_BAR_LAST_COLLAPSED, false),
        ).clamped()
    }

    private fun readColorMode(): ColorUpdateMode =
        runCatching {
            ColorUpdateMode.valueOf(prefs.getString(KEY_COLOR_MODE, null) ?: "")
        }.getOrDefault(LiveSessionLogic.DEFAULT_COLOR_MODE)

    private fun readScrollMode(): ScrollMode =
        runCatching {
            ScrollMode.valueOf(prefs.getString(KEY_SCROLL_MODE, null) ?: "")
        }.getOrDefault(ScrollMode.CENTERED)

    companion object {
        // v2 key upgrades existing installs to the new Honest default while preserving future toggles.
        private const val KEY_COLOR_MODE = "color_mode_v2"
        private const val KEY_SCROLL_MODE = "scroll_mode"
        private const val KEY_LAST_URI = "last_uri"
        private const val KEY_LAST_FILTER = "last_filter"
        private const val KEY_LAST_INDEX = "last_index"
        private const val KEY_SESSION_ACTIVE = "session_active"
        private const val KEY_AWAITING_APPLY = "awaiting_apply"
        private const val KEY_BAR_OPACITY = "bar_opacity"
        private const val KEY_BAR_SIZE = "bar_size"
        private const val KEY_BAR_UTILITY_ROW = "bar_utility_row"
        private const val KEY_BAR_HAPTICS = "bar_haptics"
        private const val KEY_BAR_LAST_X = "bar_last_x"
        private const val KEY_BAR_LAST_Y = "bar_last_y"
        private const val KEY_BAR_LAST_COLLAPSED = "bar_last_collapsed"

        @Volatile
        private var instance: LiveSessionController? = null

        fun getInstance(context: Context): LiveSessionController =
            instance ?: synchronized(this) {
                instance ?: LiveSessionController(context.applicationContext).also {
                    instance = it
                }
            }
    }
}

