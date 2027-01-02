package az.pdr.wallaudition.live

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.EditStore
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.settings.AppSettings
import az.pdr.wallaudition.settings.AppSettingsStore
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.sorting.ResolvedDecision
import az.pdr.wallaudition.sorting.ResolvedEdit
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.sorting.TargetRules
import az.pdr.wallaudition.tags.TagRules
import az.pdr.wallaudition.tags.TagStore
import az.pdr.wallaudition.tags.WallpaperTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    val selectedTagId: String? = null,
    val target: ScreenTarget = ScreenTarget.SHARED,
    val sharedDecisions: Map<String, Decision> = emptyMap(),
    val targetDecisions: Map<String, Decision> = emptyMap(),
    val sharedEdits: Map<String, EditState> = emptyMap(),
    val targetEdits: Map<String, EditState> = emptyMap(),
    val tags: List<WallpaperTag> = emptyList(),
    val wallpaperTags: Map<String, Set<String>> = emptyMap(),
    val resolvedFingerprints: Map<String, String> = emptyMap(),
    val settings: AppSettings = AppSettings(),
    val dayNightPair: DayNightPair = DayNightPair(),
    val liveSharedDayUri: String = "",
    val liveSharedDayFp: String = "",
    val liveSharedNightUri: String = "",
    val liveSharedNightFp: String = "",
    val isSystemDark: Boolean = false,
    val slideshowStatus: SlideshowStatus = SlideshowStatus.OFF,
    val canUndo: Boolean = false,
    val endedNoticePending: Boolean = false,
) {
    val colorMode: ColorUpdateMode get() = settings.colorMode
    val scrollMode: ScrollMode get() = settings.scrollMode
    val barSettings: FloatingBarSettings get() = settings.bar
    val engineMode: EngineMode get() = settings.engineMode
    val permanentTopContrast: Boolean get() = settings.rotation.autoTopContrast

    val currentWallpaper: Wallpaper?
        get() = items.getOrNull(currentIndex)

    private val activeDayNightSlot: ResolvedDayNightSlot?
        get() = if (settings.engineMode == EngineMode.LIVE_SHARED || settings.engineMode == EngineMode.DAY_NIGHT) {
            val effectivePair = DayNightPair(
                target = ScreenTarget.SHARED,
                dayUri = liveSharedDayUri.ifEmpty { dayNightPair.dayUri },
                dayFingerprint = liveSharedDayFp.ifEmpty { dayNightPair.dayFingerprint },
                dayName = dayNightPair.dayName,
                nightUri = liveSharedNightUri.ifEmpty { dayNightPair.nightUri },
                nightFingerprint = liveSharedNightFp.ifEmpty { dayNightPair.nightFingerprint },
                nightName = dayNightPair.nightName,
            )
            DayNightRules.resolveSlot(pair = effectivePair, isSystemDark = isSystemDark)
        } else {
            null
        }

    val displayUri: Uri?
        get() = activeDayNightSlot?.let { runCatching { Uri.parse(it.uriString) }.getOrNull() }
            ?: currentWallpaper?.uri
            ?: fallbackUri

    val currentKey: String
        get() {
            val slot = activeDayNightSlot
            if (slot != null && slot.fingerprint.isNotEmpty()) return slot.fingerprint
            val item = currentWallpaper ?: return ""
            return resolvedFingerprints[item.uri.toString()] ?: item.fingerprint
        }

    val currentResolvedDecision: ResolvedDecision
        get() = TargetRules.resolveDecision(
            fingerprint = currentKey,
            target = target,
            targetDecisions = targetDecisions,
            sharedDecisions = sharedDecisions,
        )

    val currentDecision: Decision?
        get() = currentResolvedDecision.decision

    val currentResolvedEdit: ResolvedEdit
        get() = TargetRules.resolveEdit(
            fingerprint = currentKey,
            target = target,
            targetEdits = targetEdits,
            sharedEdits = sharedEdits,
        )

    val currentEdit: EditState
        get() = currentResolvedEdit.edit

    val currentTagIds: Set<String>
        get() {
            val key = currentKey
            return if (key.isEmpty()) emptySet() else wallpaperTags[key].orEmpty()
        }

    val canPlaySlideshow: Boolean
        get() = SlideshowRules.canPlay(items.size)
}

/**
 * Unified session coordinator shared by the Compose UI, the live wallpaper
 * engine, the floating bar, and the lock-screen notification.
 * Uses AppSettingsStore as the single source of truth for preferences,
 * supports ScreenTarget inheritance (HOME/LOCK inherit SHARED for display),
 * scoped undo, debounced live edits, preset + custom tags, and configurable
 * slideshow timing with automatic pause/resume rules.
 */
class LiveSessionController private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val sessionPrefs = appContext.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
    private val settingsStore = AppSettingsStore.getInstance(appContext)
    private val repository = LibraryRepository(appContext)
    private val decisionStore = DecisionStore(appContext)
    private val editStore = EditStore(appContext)
    private val tagStore = TagStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var hydrationStarted = false
    private var surfaceVisible = true
    private var pausedByVisibility = false
    private var editSaveJob: Job? = null
    private var slideshowJob: Job? = null

    private val _state = MutableStateFlow(
        LiveSessionState(
            fallbackUri = readLastUri(),
            filter = readLastFilter(),
            selectedTagId = readLastTagId(),
            target = readLastTarget(settingsStore.current.defaultTarget),
            settings = settingsStore.current,
            isSystemDark = readSystemDark(),
        ),
    )
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    init {
        scope.launch {
            settingsStore.settings.collect { latest ->
                val oldInterval = _state.value.settings.slideshow.intervalSeconds
                _state.update { it.copy(settings = latest) }
                if (oldInterval != latest.slideshow.intervalSeconds &&
                    _state.value.slideshowStatus == SlideshowStatus.PLAYING
                ) {
                    restartSlideshowTimer()
                }
            }
        }
    }

    /**
     * Loads the active filter/tag/target list into the live engine WITHOUT
     * starting the floating bar yet, so the system live-wallpaper chooser
     * immediately shows a real wallpaper preview instead of a blank screen.
     */
    fun preparePreview(
        items: List<Wallpaper>,
        startIndex: Int,
        filter: LibraryFilter,
        selectedTagId: String?,
        target: ScreenTarget,
        sharedDecisions: Map<String, Decision>,
        targetDecisions: Map<String, Decision>,
        sharedEdits: Map<String, EditState>,
        targetEdits: Map<String, EditState>,
        tags: List<WallpaperTag>,
        wallpaperTags: Map<String, Set<String>>,
        initialFingerprints: Map<String, String>,
        hasUndo: Boolean,
    ) {
        if (items.isEmpty()) return
        val safeIndex = LiveSessionLogic.wrapIndex(startIndex, items.size)
        val previewItem = items.getOrNull(safeIndex)
        persistSnapshot(
            uri = previewItem?.uri,
            filter = filter,
            tagId = selectedTagId,
            target = target,
            index = safeIndex,
            active = _state.value.isActive,
        )
        _state.update { current ->
            current.copy(
                items = items,
                currentIndex = safeIndex,
                fallbackUri = previewItem?.uri ?: current.fallbackUri,
                filter = filter,
                selectedTagId = selectedTagId,
                target = target,
                sharedDecisions = sharedDecisions.toMap(),
                targetDecisions = if (target == ScreenTarget.SHARED) sharedDecisions.toMap() else targetDecisions.toMap(),
                sharedEdits = sharedEdits.toMap(),
                targetEdits = if (target == ScreenTarget.SHARED) sharedEdits.toMap() else targetEdits.toMap(),
                tags = tags.toList(),
                wallpaperTags = wallpaperTags.toMap(),
                resolvedFingerprints = initialFingerprints.toMap(),
                settings = settingsStore.current,
                canUndo = hasUndo,
            )
        }
    }

    /** Marks that the user tapped "Set wallpaper" and may press Home directly. */
    fun markAwaitingWallpaperApply() {
        sessionPrefs.edit().putBoolean(KEY_AWAITING_APPLY, true).apply()
    }

    fun startSession(
        items: List<Wallpaper>,
        startIndex: Int,
        filter: LibraryFilter,
        selectedTagId: String?,
        target: ScreenTarget,
        sharedDecisions: Map<String, Decision>,
        targetDecisions: Map<String, Decision>,
        sharedEdits: Map<String, EditState>,
        targetEdits: Map<String, EditState>,
        tags: List<WallpaperTag>,
        wallpaperTags: Map<String, Set<String>>,
        initialFingerprints: Map<String, String>,
        hasUndo: Boolean,
    ) {
        if (items.isEmpty()) return
        val wasStaticScheduled = settingsStore.current.rotation.mode == RotationMode.STATIC_SCHEDULE
        if (wasStaticScheduled) {
            RotationScheduler.cancelAll(appContext)
        }
        settingsStore.update {
            it.copy(
                engineMode = EngineMode.AUDITION,
                rotationPausedByAudition = wasStaticScheduled || it.rotationPausedByAudition,
            )
        }
        val safeIndex = LiveSessionLogic.wrapIndex(startIndex, items.size)
        val activeItem = items.getOrNull(safeIndex)
        stopSlideshowInternal(SlideshowStatus.OFF)
        sessionPrefs.edit().putBoolean(KEY_AWAITING_APPLY, false).apply()
        persistSnapshot(
            uri = activeItem?.uri,
            filter = filter,
            tagId = selectedTagId,
            target = target,
            index = safeIndex,
            active = true,
        )
        _state.value = LiveSessionState(
            isActive = true,
            items = items,
            currentIndex = safeIndex,
            fallbackUri = activeItem?.uri,
            filter = filter,
            selectedTagId = selectedTagId,
            target = target,
            sharedDecisions = sharedDecisions.toMap(),
            targetDecisions = if (target == ScreenTarget.SHARED) sharedDecisions.toMap() else targetDecisions.toMap(),
            sharedEdits = sharedEdits.toMap(),
            targetEdits = if (target == ScreenTarget.SHARED) sharedEdits.toMap() else targetEdits.toMap(),
            tags = tags.toList(),
            wallpaperTags = wallpaperTags.toMap(),
            resolvedFingerprints = initialFingerprints.toMap(),
            settings = settingsStore.current,
            dayNightPair = _state.value.dayNightPair,
            isSystemDark = readSystemDark(),
            slideshowStatus = SlideshowStatus.OFF,
            canUndo = hasUndo,
            endedNoticePending = false,
        )
        startSessionService()
    }

    /**
     * Reloads cached wallpapers, target decisions/edits, and tags from SQLite
     * when the live wallpaper service starts in a fresh process.
     */
    fun ensureHydratedFromDisk() {
        if (_state.value.items.isNotEmpty() || hydrationStarted) return
        hydrationStarted = true
        scope.launch {
            val cached = runCatching { repository.loadAllCached() }.getOrDefault(emptyList())
            if (cached.isEmpty()) {
                hydrationStarted = false
                return@launch
            }
            val savedFilter = readLastFilter()
            val savedTagId = readLastTagId()
            val savedTarget = readLastTarget(settingsStore.current.defaultTarget)
            val disk = withContext(Dispatchers.IO) {
                HydratedData(
                    sharedDecisions = decisionStore.loadDecisions(ScreenTarget.SHARED),
                    targetDecisions = if (savedTarget == ScreenTarget.SHARED) emptyMap() else decisionStore.loadDecisions(savedTarget),
                    sharedEdits = editStore.loadAll(ScreenTarget.SHARED),
                    targetEdits = if (savedTarget == ScreenTarget.SHARED) emptyMap() else editStore.loadAll(savedTarget),
                    tags = tagStore.loadTags(),
                    wallpaperTags = tagStore.loadAllAssignments(),
                    dayNightPair = WallAuditionDatabase.getInstance(appContext).loadDayNightPair(ScreenTarget.SHARED),
                    hasUndo = decisionStore.hasUndo(savedTarget),
                )
            }
            val effectiveTargetDecisions = if (savedTarget == ScreenTarget.SHARED) {
                disk.sharedDecisions
            } else {
                disk.targetDecisions
            }
            val effectiveTargetEdits = if (savedTarget == ScreenTarget.SHARED) {
                disk.sharedEdits
            } else {
                disk.targetEdits
            }
            val filtered = TagRules.filterByDecisionAndTag(
                items = cached,
                filter = savedFilter,
                selectedTagId = savedTagId,
                keyOf = { it.fingerprint },
                decisionOf = { item ->
                    TargetRules.resolveDecision(
                        fingerprint = item.fingerprint,
                        target = savedTarget,
                        targetDecisions = effectiveTargetDecisions,
                        sharedDecisions = disk.sharedDecisions,
                    ).decision
                },
                tagsOf = { key -> disk.wallpaperTags[key].orEmpty() },
            ).ifEmpty { cached }

            val lastUriStr = sessionPrefs.getString(KEY_LAST_URI, null)
            val indexByUri = lastUriStr?.let { uriStr ->
                filtered.indexOfFirst { it.uri.toString() == uriStr }
            } ?: -1
            val savedIndex = if (indexByUri >= 0) {
                indexByUri
            } else {
                LiveSessionLogic.wrapIndex(sessionPrefs.getInt(KEY_LAST_INDEX, 0), filtered.size)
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
                    selectedTagId = savedTagId,
                    target = savedTarget,
                    sharedDecisions = disk.sharedDecisions,
                    targetDecisions = effectiveTargetDecisions,
                    sharedEdits = disk.sharedEdits,
                    targetEdits = effectiveTargetEdits,
                    tags = disk.tags,
                    wallpaperTags = disk.wallpaperTags,
                    resolvedFingerprints = resolvedMap,
                    settings = settingsStore.current,
                    dayNightPair = disk.dayNightPair,
                    isSystemDark = readSystemDark(),
                    canUndo = disk.hasUndo,
                )
            }
        }
    }

    /** Refreshes tags & SQLite stores into the live session after changes made in the main app. */
    fun refreshTagsAndStores() {
        val target = _state.value.target
        scope.launch {
            val disk = withContext(Dispatchers.IO) {
                HydratedData(
                    sharedDecisions = decisionStore.loadDecisions(ScreenTarget.SHARED),
                    targetDecisions = if (target == ScreenTarget.SHARED) emptyMap() else decisionStore.loadDecisions(target),
                    sharedEdits = editStore.loadAll(ScreenTarget.SHARED),
                    targetEdits = if (target == ScreenTarget.SHARED) emptyMap() else editStore.loadAll(target),
                    tags = tagStore.loadTags(),
                    wallpaperTags = tagStore.loadAllAssignments(),
                    dayNightPair = WallAuditionDatabase.getInstance(appContext).loadDayNightPair(ScreenTarget.SHARED),
                    hasUndo = decisionStore.hasUndo(target),
                )
            }
            _state.update { current ->
                current.copy(
                    sharedDecisions = disk.sharedDecisions,
                    targetDecisions = if (current.target == ScreenTarget.SHARED) disk.sharedDecisions else disk.targetDecisions,
                    sharedEdits = disk.sharedEdits,
                    targetEdits = if (current.target == ScreenTarget.SHARED) disk.sharedEdits else disk.targetEdits,
                    tags = disk.tags,
                    wallpaperTags = disk.wallpaperTags,
                    dayNightPair = disk.dayNightPair,
                    isSystemDark = readSystemDark(),
                    canUndo = disk.hasUndo,
                )
            }
        }
    }

    fun updateSystemDark(isDark: Boolean) {
        _state.update { current ->
            if (current.isSystemDark == isDark) current else current.copy(isSystemDark = isDark)
        }
    }

    fun saveDayNightPair(pair: DayNightPair) {
        _state.update { it.copy(dayNightPair = pair) }
        scope.launch {
            withContext(Dispatchers.IO) {
                WallAuditionDatabase.getInstance(appContext).saveDayNightPair(pair)
            }
        }
    }

    /** Switches live engine to quiet permanent LIVE_SHARED mode and stops floating bar & static jobs. */
    fun activateDayNightMode(pair: DayNightPair) {
        saveDayNightPair(pair)
        RotationScheduler.cancelAll(appContext)
        settingsStore.update {
            it.copy(
                engineMode = EngineMode.LIVE_SHARED,
                rotation = it.rotation.copy(mode = RotationMode.LIVE_SHARED),
                rotationPausedByAudition = false,
            )
        }
        stopSession(showAndroid14Reminder = false)
        _state.update { it.copy(dayNightPair = pair, isSystemDark = readSystemDark()) }
        refreshLiveSharedSlots()
    }

    fun setRotationMode(mode: RotationMode) {
        when (mode) {
            RotationMode.OFF -> {
                RotationScheduler.cancelAll(appContext)
                settingsStore.update {
                    it.copy(
                        engineMode = EngineMode.AUDITION,
                        rotation = it.rotation.copy(mode = RotationMode.OFF),
                        rotationPausedByAudition = false,
                    )
                }
            }
            RotationMode.STATIC_SCHEDULE -> {
                stopSession(showAndroid14Reminder = false)
                settingsStore.update {
                    it.copy(
                        engineMode = EngineMode.AUDITION,
                        rotation = it.rotation.copy(mode = RotationMode.STATIC_SCHEDULE),
                        rotationPausedByAudition = false,
                    )
                }
                RotationScheduler.sync(appContext, settingsStore.current.rotation)
            }
            RotationMode.LIVE_SHARED -> {
                RotationScheduler.cancelAll(appContext)
                stopSession(showAndroid14Reminder = false)
                settingsStore.update {
                    it.copy(
                        engineMode = EngineMode.LIVE_SHARED,
                        rotation = it.rotation.copy(mode = RotationMode.LIVE_SHARED),
                        rotationPausedByAudition = false,
                    )
                }
                refreshLiveSharedSlots()
            }
        }
    }

    fun resumePausedRotation() {
        settingsStore.update { it.copy(rotationPausedByAudition = false) }
        val config = settingsStore.current.rotation
        if (config.mode == RotationMode.STATIC_SCHEDULE) {
            RotationScheduler.sync(appContext, config)
        }
    }

    fun dismissPausedRotationNotice() {
        settingsStore.update { it.copy(rotationPausedByAudition = false) }
    }

    fun refreshLiveSharedSlots() {
        scope.launch {
            val cfg = settingsStore.current.rotation
            val day = withContext(Dispatchers.IO) {
                RotationExecutor.resolveLiveSharedCandidate(appContext, RotationPeriod.DAY, cfg)
            }
            val night = withContext(Dispatchers.IO) {
                RotationExecutor.resolveLiveSharedCandidate(appContext, RotationPeriod.NIGHT, cfg)
            }
            _state.update {
                it.copy(
                    liveSharedDayUri = day?.uriString.orEmpty(),
                    liveSharedDayFp = day?.fingerprint.orEmpty(),
                    liveSharedNightUri = night?.uriString.orEmpty(),
                    liveSharedNightFp = night?.fingerprint.orEmpty(),
                    isSystemDark = readSystemDark(),
                )
            }
        }
    }

    fun returnToAuditionMode() {
        settingsStore.update {
            it.copy(
                engineMode = EngineMode.AUDITION,
                rotation = if (it.rotation.mode == RotationMode.LIVE_SHARED) {
                    it.rotation.copy(mode = RotationMode.OFF)
                } else {
                    it.rotation
                },
            )
        }
    }

    /**
     * Promotes a prepared preview into an active session when the user applies
     * WallAudition from the system picker and presses Home directly.
     */
    fun activateFromWallpaperServiceIfReady() {
        val eng = settingsStore.current.engineMode
        if (eng == EngineMode.LIVE_SHARED || eng == EngineMode.DAY_NIGHT) {
            refreshLiveSharedSlots()
            return
        }
        val awaiting = sessionPrefs.getBoolean(KEY_AWAITING_APPLY, false)
        val wasActive = sessionPrefs.getBoolean(KEY_SESSION_ACTIVE, false)
        if (!awaiting && !wasActive) return
        if (_state.value.items.isEmpty()) {
            ensureHydratedFromDisk()
            return
        }
        sessionPrefs.edit().putBoolean(KEY_AWAITING_APPLY, false).apply()
        if (!_state.value.isActive) {
            _state.update { it.copy(isActive = true, endedNoticePending = false) }
            sessionPrefs.edit().putBoolean(KEY_SESSION_ACTIVE, true).apply()
        }
        startSessionService()
    }

    fun next() {
        _state.update { current ->
            if (current.items.isEmpty()) return@update current
            val nextIdx = LiveSessionLogic.nextIndex(current.currentIndex, current.items.size)
            val nextUri = current.items.getOrNull(nextIdx)?.uri
            persistSnapshot(nextUri, current.filter, current.selectedTagId, current.target, nextIdx, current.isActive)
            current.copy(currentIndex = nextIdx, fallbackUri = nextUri ?: current.fallbackUri)
        }
        if (_state.value.slideshowStatus == SlideshowStatus.PLAYING) {
            restartSlideshowTimer()
        }
    }

    fun previous() {
        _state.update { current ->
            if (current.items.isEmpty()) return@update current
            val prevIdx = LiveSessionLogic.previousIndex(current.currentIndex, current.items.size)
            val prevUri = current.items.getOrNull(prevIdx)?.uri
            persistSnapshot(prevUri, current.filter, current.selectedTagId, current.target, prevIdx, current.isActive)
            current.copy(currentIndex = prevIdx, fallbackUri = prevUri ?: current.fallbackUri)
        }
        if (_state.value.slideshowStatus == SlideshowStatus.PLAYING) {
            restartSlideshowTimer()
        }
    }

    fun decide(decision: Decision) {
        val snapshot = _state.value
        if (!snapshot.isActive) return
        val wallpaper = snapshot.currentWallpaper ?: return
        val activeTarget = snapshot.target
        val nextIdx = LiveSessionLogic.nextIndex(snapshot.currentIndex, snapshot.items.size)

        val nextSlideshow = SlideshowRules.onDecisionMade(
            current = snapshot.slideshowStatus,
            config = settingsStore.current.slideshow,
        )
        if (nextSlideshow != snapshot.slideshowStatus) {
            pausedByVisibility = false
            stopSlideshowInternal(nextSlideshow)
        }

        scope.launch {
            val resolvedKey = ensureKey(wallpaper)
            val currentState = _state.value
            val previousExplicit = TargetRules.previousExplicitForUndo(
                fingerprint = resolvedKey,
                target = activeTarget,
                targetDecisions = currentState.targetDecisions,
                sharedDecisions = currentState.sharedDecisions,
            )
            _state.update { current ->
                val updatedShared = if (activeTarget == ScreenTarget.SHARED) {
                    current.sharedDecisions.toMutableMap().apply { put(resolvedKey, decision) }
                } else {
                    current.sharedDecisions
                }
                val updatedTarget = current.targetDecisions.toMutableMap().apply {
                    put(resolvedKey, decision)
                }
                val updatedFingerprints = current.resolvedFingerprints.toMutableMap().apply {
                    put(wallpaper.uri.toString(), resolvedKey)
                }
                val targetIndex = if (current.items.size > 1) nextIdx else current.currentIndex
                val targetUri = current.items.getOrNull(targetIndex)?.uri
                persistSnapshot(targetUri, current.filter, current.selectedTagId, activeTarget, targetIndex, current.isActive)
                current.copy(
                    sharedDecisions = updatedShared,
                    targetDecisions = updatedTarget,
                    resolvedFingerprints = updatedFingerprints,
                    canUndo = true,
                    currentIndex = targetIndex,
                    fallbackUri = targetUri ?: current.fallbackUri,
                )
            }
            withContext(Dispatchers.IO) {
                decisionStore.pushUndo(resolvedKey, previousExplicit, activeTarget)
                decisionStore.saveDecision(resolvedKey, decision, activeTarget)
                decisionStore.lastSeenFingerprint = resolvedKey
            }
            if (_state.value.slideshowStatus == SlideshowStatus.PLAYING) {
                restartSlideshowTimer()
            }
        }
    }

    fun undo() {
        val snapshot = _state.value
        if (!snapshot.isActive) return
        val activeTarget = snapshot.target
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val undone = decisionStore.popUndo(activeTarget) ?: return@withContext null
                decisionStore.saveDecision(undone.fingerprint, undone.previous, activeTarget)
                Triple(undone.fingerprint, undone.previous, decisionStore.hasUndo(activeTarget))
            } ?: run {
                _state.update { it.copy(canUndo = false) }
                return@launch
            }
            val (fingerprint, previous, moreUndo) = result
            _state.update { current ->
                val updatedShared = if (activeTarget == ScreenTarget.SHARED) {
                    current.sharedDecisions.toMutableMap().apply {
                        if (previous == null) remove(fingerprint) else put(fingerprint, previous)
                    }
                } else {
                    current.sharedDecisions
                }
                val updatedTarget = current.targetDecisions.toMutableMap().apply {
                    if (previous == null) remove(fingerprint) else put(fingerprint, previous)
                }
                val jumpIndex = current.items.indexOfFirst { item ->
                    val key = current.resolvedFingerprints[item.uri.toString()] ?: item.fingerprint
                    key == fingerprint
                }
                val targetIndex = if (jumpIndex >= 0) jumpIndex else current.currentIndex
                val targetUri = current.items.getOrNull(targetIndex)?.uri
                persistSnapshot(targetUri, current.filter, current.selectedTagId, activeTarget, targetIndex, current.isActive)
                current.copy(
                    sharedDecisions = updatedShared,
                    targetDecisions = updatedTarget,
                    canUndo = moreUndo,
                    currentIndex = targetIndex,
                    fallbackUri = targetUri ?: current.fallbackUri,
                )
            }
        }
    }

    /** Instant RAM update for silky live preview + 300ms debounced SQLite write. */
    fun updateCurrentEdit(edit: EditState) {
        val snapshot = _state.value
        val wallpaper = snapshot.currentWallpaper ?: return
        val activeTarget = snapshot.target
        val clamped = CropMath.clamp(edit)
        val provisionalKey = snapshot.currentKey

        if (provisionalKey.isNotEmpty()) {
            applyEditToState(wallpaper.uri.toString(), provisionalKey, clamped, activeTarget)
        }
        editSaveJob?.cancel()
        editSaveJob = scope.launch {
            val resolvedKey = if (provisionalKey.isNotEmpty()) provisionalKey else ensureKey(wallpaper)
            applyEditToState(wallpaper.uri.toString(), resolvedKey, clamped, activeTarget)
            delay(EDIT_SAVE_DEBOUNCE_MS)
            withContext(Dispatchers.IO) {
                editStore.save(resolvedKey, clamped, activeTarget)
            }
        }
    }

    /** Resets only the active target's edit (HOME/LOCK cleanly returns to SHARED if inherited). */
    fun resetCurrentEdit() {
        val snapshot = _state.value
        val wallpaper = snapshot.currentWallpaper ?: return
        val activeTarget = snapshot.target
        editSaveJob?.cancel()
        scope.launch {
            val resolvedKey = ensureKey(wallpaper)
            applyEditToState(wallpaper.uri.toString(), resolvedKey, EditState(), activeTarget)
            withContext(Dispatchers.IO) {
                editStore.save(resolvedKey, EditState(), activeTarget)
            }
        }
    }

    private fun applyEditToState(
        uriString: String,
        key: String,
        edit: EditState,
        activeTarget: ScreenTarget,
    ) {
        _state.update { current ->
            val updatedShared = if (activeTarget == ScreenTarget.SHARED) {
                current.sharedEdits.toMutableMap().apply {
                    if (edit.isDefault) remove(key) else put(key, edit)
                }
            } else {
                current.sharedEdits
            }
            val updatedTarget = current.targetEdits.toMutableMap().apply {
                if (edit.isDefault) remove(key) else put(key, edit)
            }
            val updatedFingerprints = current.resolvedFingerprints.toMutableMap().apply {
                put(uriString, key)
            }
            current.copy(
                sharedEdits = updatedShared,
                targetEdits = updatedTarget,
                resolvedFingerprints = updatedFingerprints,
            )
        }
    }

    fun toggleTagForCurrent(tagId: String) {
        val snapshot = _state.value
        val wallpaper = snapshot.currentWallpaper ?: return
        scope.launch {
            val key = ensureKey(wallpaper)
            val currentSet = _state.value.wallpaperTags[key].orEmpty()
            val attach = tagId !in currentSet
            val updatedSet = if (attach) currentSet + tagId else currentSet - tagId
            _state.update { current ->
                val map = current.wallpaperTags.toMutableMap().apply {
                    if (updatedSet.isEmpty()) remove(key) else put(key, updatedSet)
                }
                val fps = current.resolvedFingerprints.toMutableMap().apply {
                    put(wallpaper.uri.toString(), key)
                }
                current.copy(wallpaperTags = map, resolvedFingerprints = fps)
            }
            withContext(Dispatchers.IO) {
                tagStore.setTagAttached(key, tagId, attach)
            }
        }
    }

    // ---- Slideshow Controls ----

    fun toggleSlideshow() {
        val current = _state.value
        val next = SlideshowRules.toggle(current.slideshowStatus, current.items.size)
        pausedByVisibility = false
        if (next == SlideshowStatus.PLAYING) {
            _state.update { it.copy(slideshowStatus = SlideshowStatus.PLAYING) }
            restartSlideshowTimer()
        } else {
            stopSlideshowInternal(next)
        }
    }

    fun setSurfaceVisible(visible: Boolean) {
        if (surfaceVisible == visible) return
        surfaceVisible = visible
        val currentStatus = _state.value.slideshowStatus
        if (!visible && currentStatus == SlideshowStatus.PLAYING) {
            pausedByVisibility = true
            stopSlideshowInternal(SlideshowStatus.PAUSED)
        } else if (visible && pausedByVisibility && currentStatus == SlideshowStatus.PAUSED &&
            SlideshowRules.canPlay(_state.value.items.size)
        ) {
            pausedByVisibility = false
            _state.update { it.copy(slideshowStatus = SlideshowStatus.PLAYING) }
            restartSlideshowTimer()
        }
    }

    fun onBarTouched() {
        val current = _state.value.slideshowStatus
        val next = SlideshowRules.onBarTouched(current, settingsStore.current.slideshow)
        if (next != current) {
            pausedByVisibility = false
            stopSlideshowInternal(next)
        }
    }

    fun onDrawerOpened() {
        val current = _state.value.slideshowStatus
        val next = SlideshowRules.onDrawerOpened(current, settingsStore.current.slideshow)
        if (next != current) {
            pausedByVisibility = false
            stopSlideshowInternal(next)
        }
    }

    private fun restartSlideshowTimer() {
        slideshowJob?.cancel()
        if (!_state.value.isActive || !SlideshowRules.canPlay(_state.value.items.size)) {
            stopSlideshowInternal(SlideshowStatus.OFF)
            return
        }
        slideshowJob = scope.launch {
            while (_state.value.slideshowStatus == SlideshowStatus.PLAYING && _state.value.isActive) {
                delay(settingsStore.current.slideshow.intervalMs)
                if (_state.value.slideshowStatus != SlideshowStatus.PLAYING || !_state.value.isActive) break
                _state.update { current ->
                    if (current.items.size <= 1) return@update current
                    val nextIdx = LiveSessionLogic.nextIndex(current.currentIndex, current.items.size)
                    val nextUri = current.items.getOrNull(nextIdx)?.uri
                    persistSnapshot(nextUri, current.filter, current.selectedTagId, current.target, nextIdx, current.isActive)
                    current.copy(currentIndex = nextIdx, fallbackUri = nextUri ?: current.fallbackUri)
                }
            }
        }
    }

    private fun stopSlideshowInternal(targetStatus: SlideshowStatus) {
        slideshowJob?.cancel()
        slideshowJob = null
        _state.update { it.copy(slideshowStatus = targetStatus) }
    }

    // ---- Settings Delegating to Unified AppSettingsStore ----

    fun toggleColorMode() {
        settingsStore.update { current ->
            val next = if (current.colorMode == ColorUpdateMode.FAST) {
                ColorUpdateMode.HONEST
            } else {
                ColorUpdateMode.FAST
            }
            current.copy(colorMode = next)
        }
    }

    fun toggleScrollMode() {
        settingsStore.update { current ->
            val next = if (current.scrollMode == ScrollMode.CENTERED) {
                ScrollMode.SCROLLING
            } else {
                ScrollMode.CENTERED
            }
            current.copy(scrollMode = next)
        }
    }

    fun updateBarOpacity(opacity: Float) {
        settingsStore.update { current ->
            current.copy(bar = current.bar.copy(opacity = opacity).clamped())
        }
    }

    fun cycleBarSize() {
        val sizes = FloatingBarSize.entries
        settingsStore.update { current ->
            val next = sizes[(sizes.indexOf(current.bar.size) + 1) % sizes.size]
            current.copy(bar = current.bar.copy(size = next))
        }
    }

    fun toggleUtilityRow() {
        settingsStore.update { current ->
            current.copy(bar = current.bar.copy(showUtilityRow = !current.bar.showUtilityRow))
        }
    }

    fun toggleHaptics() {
        settingsStore.update { current ->
            current.copy(bar = current.bar.copy(hapticsEnabled = !current.bar.hapticsEnabled))
        }
    }

    fun saveBarPosition(x: Int, y: Int, collapsed: Boolean) {
        settingsStore.update { current ->
            current.copy(
                bar = current.bar.copy(lastX = x, lastY = y, lastCollapsed = collapsed),
            )
        }
    }

    fun stopSession(showAndroid14Reminder: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        stopSlideshowInternal(SlideshowStatus.OFF)
        pausedByVisibility = false
        editSaveJob?.cancel()
        sessionPrefs.edit()
            .putBoolean(KEY_SESSION_ACTIVE, false)
            .putBoolean(KEY_AWAITING_APPLY, false)
            .apply()
        _state.update {
            it.copy(
                isActive = false,
                slideshowStatus = SlideshowStatus.OFF,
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

    private fun persistSnapshot(
        uri: Uri?,
        filter: LibraryFilter,
        tagId: String?,
        target: ScreenTarget,
        index: Int,
        active: Boolean,
    ) {
        sessionPrefs.edit().apply {
            if (uri != null) putString(KEY_LAST_URI, uri.toString())
            putString(KEY_LAST_FILTER, filter.name)
            if (tagId.isNullOrEmpty()) remove(KEY_LAST_TAG_ID) else putString(KEY_LAST_TAG_ID, tagId)
            putString(KEY_LAST_TARGET, target.name)
            putInt(KEY_LAST_INDEX, index.coerceAtLeast(0))
            putBoolean(KEY_SESSION_ACTIVE, active)
        }.apply()
    }

    private fun readLastUri(): Uri? =
        sessionPrefs.getString(KEY_LAST_URI, null)?.let { raw ->
            runCatching { Uri.parse(raw) }.getOrNull()
        }

    private fun readLastFilter(): LibraryFilter =
        runCatching {
            LibraryFilter.valueOf(sessionPrefs.getString(KEY_LAST_FILTER, null) ?: "")
        }.getOrDefault(LibraryFilter.ALL)

    private fun readLastTagId(): String? =
        sessionPrefs.getString(KEY_LAST_TAG_ID, null)?.takeIf { it.isNotEmpty() }

    private fun readLastTarget(fallback: ScreenTarget): ScreenTarget =
        runCatching {
            ScreenTarget.valueOf(sessionPrefs.getString(KEY_LAST_TARGET, null) ?: "")
        }.getOrDefault(fallback)

    private fun readSystemDark(): Boolean =
        (appContext.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private data class HydratedData(
        val sharedDecisions: Map<String, Decision>,
        val targetDecisions: Map<String, Decision>,
        val sharedEdits: Map<String, EditState>,
        val targetEdits: Map<String, EditState>,
        val tags: List<WallpaperTag>,
        val wallpaperTags: Map<String, Set<String>>,
        val dayNightPair: DayNightPair,
        val hasUndo: Boolean,
    )

    companion object {
        private const val SESSION_PREFS = "live_session"
        private const val KEY_LAST_URI = "last_uri"
        private const val KEY_LAST_FILTER = "last_filter"
        private const val KEY_LAST_TAG_ID = "last_tag_id"
        private const val KEY_LAST_TARGET = "last_target"
        private const val KEY_LAST_INDEX = "last_index"
        private const val KEY_SESSION_ACTIVE = "session_active"
        private const val KEY_AWAITING_APPLY = "awaiting_apply"
        private const val EDIT_SAVE_DEBOUNCE_MS = 300L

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
