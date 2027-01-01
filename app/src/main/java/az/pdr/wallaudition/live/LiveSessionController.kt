package az.pdr.wallaudition.live

import android.content.Context
import android.content.Intent
import android.os.Build
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.LibraryFilter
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
    val filter: LibraryFilter = LibraryFilter.ALL,
    val decisions: Map<String, Decision> = emptyMap(),
    val resolvedFingerprints: Map<String, String> = emptyMap(),
    val colorMode: ColorUpdateMode = ColorUpdateMode.FAST,
    val scrollMode: ScrollMode = ScrollMode.CENTERED,
    val canUndo: Boolean = false,
    val endedNoticePending: Boolean = false,
) {
    val currentWallpaper: Wallpaper?
        get() = items.getOrNull(currentIndex)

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
 * floating bar, and the lock-screen notification (keeping future Shizuku
 * integration clean and decoupled).
 */
class LiveSessionController private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("live_session", Context.MODE_PRIVATE)
    private val repository = LibraryRepository(appContext)
    private val decisionStore = DecisionStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(
        LiveSessionState(
            colorMode = readColorMode(),
            scrollMode = readScrollMode(),
        ),
    )
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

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
        _state.value = LiveSessionState(
            isActive = true,
            items = items,
            currentIndex = safeIndex,
            filter = filter,
            decisions = initialDecisions.toMap(),
            resolvedFingerprints = initialFingerprints.toMap(),
            colorMode = readColorMode(),
            scrollMode = readScrollMode(),
            canUndo = hasUndo,
            endedNoticePending = false,
        )
        startSessionService()
    }

    fun next() {
        _state.update { current ->
            if (!current.isActive || current.items.isEmpty()) return@update current
            current.copy(
                currentIndex = LiveSessionLogic.nextIndex(current.currentIndex, current.items.size),
            )
        }
    }

    fun previous() {
        _state.update { current ->
            if (!current.isActive || current.items.isEmpty()) return@update current
            current.copy(
                currentIndex = LiveSessionLogic.previousIndex(current.currentIndex, current.items.size),
            )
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
                current.copy(
                    decisions = updatedMap,
                    resolvedFingerprints = updatedFingerprints,
                    canUndo = true,
                    currentIndex = if (current.items.size > 1) nextIdx else current.currentIndex,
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
                current.copy(
                    decisions = updatedDecisions,
                    canUndo = moreUndo,
                    currentIndex = if (jumpIndex >= 0) jumpIndex else current.currentIndex,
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

    fun stopSession(showAndroid14Reminder: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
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

    private fun readColorMode(): ColorUpdateMode =
        runCatching {
            ColorUpdateMode.valueOf(prefs.getString(KEY_COLOR_MODE, null) ?: "")
        }.getOrDefault(ColorUpdateMode.FAST)

    private fun readScrollMode(): ScrollMode =
        runCatching {
            ScrollMode.valueOf(prefs.getString(KEY_SCROLL_MODE, null) ?: "")
        }.getOrDefault(ScrollMode.CENTERED)

    companion object {
        private const val KEY_COLOR_MODE = "color_mode"
        private const val KEY_SCROLL_MODE = "scroll_mode"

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
