package az.pdr.wallaudition.settings

import android.content.Context
import az.pdr.wallaudition.analysis.SimilaritySensitivity
import az.pdr.wallaudition.live.ColorUpdateMode
import az.pdr.wallaudition.live.EngineMode
import az.pdr.wallaudition.live.FloatingBarSettings
import az.pdr.wallaudition.live.FloatingBarSize
import az.pdr.wallaudition.live.LiveSessionLogic
import az.pdr.wallaudition.live.RotationConfig
import az.pdr.wallaudition.live.RotationMode
import az.pdr.wallaudition.live.RotationOrder
import az.pdr.wallaudition.live.ScrollMode
import az.pdr.wallaudition.live.SlideshowConfig
import az.pdr.wallaudition.sorting.OverlayMode
import az.pdr.wallaudition.sorting.ScreenTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single unified snapshot of all user-configurable preferences across the
 * library viewer, live wallpaper engine, slideshow, floating bar, and
 * permanent auto-rotation scheduler.
 */
data class AppSettings(
    val defaultTarget: ScreenTarget = ScreenTarget.SHARED,
    val colorMode: ColorUpdateMode = LiveSessionLogic.DEFAULT_COLOR_MODE,
    val scrollMode: ScrollMode = ScrollMode.CENTERED,
    val slideshow: SlideshowConfig = SlideshowConfig(),
    val bar: FloatingBarSettings = FloatingBarSettings(),
    val defaultOverlayMode: OverlayMode = OverlayMode.HOME,
    val defaultGridColumns: Int = 4,
    val similaritySensitivity: SimilaritySensitivity = SimilaritySensitivity.BALANCED,
    val autoAnalyzeInBackground: Boolean = true,
    val engineMode: EngineMode = EngineMode.AUDITION,
    val permanentTopContrast: Boolean = false,
    val favoritesFolderUri: String = "",
    val rotation: RotationConfig = RotationConfig(),
    val rotationPausedByAudition: Boolean = false,
)

/**
 * Unified SharedPreferences-backed settings store broadcasting changes live
 * to Compose screens, FloatingSessionService, and WallAuditionWallpaperService.
 * Seamlessly migrates existing preferences from legacy "live_session",
 * "sorting", and Phase 5 DAY_NIGHT mode values so zero user choices are lost.
 */
class AppSettingsStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyLivePrefs = appContext.getSharedPreferences("live_session", Context.MODE_PRIVATE)
    private val legacySortingPrefs = appContext.getSharedPreferences("sorting", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadInitial())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    fun update(transform: (AppSettings) -> AppSettings) {
        val raw = transform(_settings.value)
        val normalizedEngine = if (raw.engineMode == EngineMode.DAY_NIGHT) {
            EngineMode.LIVE_SHARED
        } else {
            raw.engineMode
        }
        val clamped = raw.copy(
            slideshow = raw.slideshow.clamped(),
            bar = raw.bar.clamped(),
            defaultGridColumns = if (raw.defaultGridColumns == 5) 5 else 4,
            engineMode = normalizedEngine,
            rotation = raw.rotation.clamped(),
            permanentTopContrast = raw.rotation.autoTopContrast,
        )
        persist(clamped)
        _settings.value = clamped
    }

    fun resetBarPosition() {
        update { it.copy(bar = it.bar.copy(lastX = -1, lastY = -1, lastCollapsed = false)) }
    }

    fun resetToDefaults() {
        val defaults = AppSettings()
        persist(defaults)
        _settings.value = defaults
    }

    private fun loadInitial(): AppSettings {
        if (!prefs.getBoolean(KEY_MIGRATED_V1, false)) {
            val migrated = readLegacy()
            persist(migrated)
            prefs.edit().putBoolean(KEY_MIGRATED_V1, true).apply()
            return migrated
        }
        val defaultTarget = runCatching {
            ScreenTarget.valueOf(prefs.getString(KEY_DEFAULT_TARGET, null) ?: "")
        }.getOrDefault(ScreenTarget.SHARED)
        val colorMode = runCatching {
            ColorUpdateMode.valueOf(prefs.getString(KEY_COLOR_MODE, null) ?: "")
        }.getOrDefault(LiveSessionLogic.DEFAULT_COLOR_MODE)
        val scrollMode = runCatching {
            ScrollMode.valueOf(prefs.getString(KEY_SCROLL_MODE, null) ?: "")
        }.getOrDefault(ScrollMode.CENTERED)
        val barSize = runCatching {
            FloatingBarSize.valueOf(prefs.getString(KEY_BAR_SIZE, null) ?: "")
        }.getOrDefault(FloatingBarSize.NORMAL)
        val overlayMode = runCatching {
            OverlayMode.valueOf(prefs.getString(KEY_OVERLAY_MODE, null) ?: "")
        }.getOrDefault(OverlayMode.HOME)
        val sensitivity = runCatching {
            SimilaritySensitivity.valueOf(prefs.getString(KEY_SIMILARITY_SENSITIVITY, null) ?: "")
        }.getOrDefault(SimilaritySensitivity.BALANCED)

        val rawEngineMode = runCatching {
            EngineMode.valueOf(prefs.getString(KEY_ENGINE_MODE, null) ?: "")
        }.getOrDefault(EngineMode.AUDITION)
        val engineMode = if (rawEngineMode == EngineMode.DAY_NIGHT) EngineMode.LIVE_SHARED else rawEngineMode

        val legacyContrast = prefs.getBoolean(KEY_PERMANENT_TOP_CONTRAST, false)
        val defaultRotMode = if (engineMode == EngineMode.LIVE_SHARED) RotationMode.LIVE_SHARED else RotationMode.OFF
        val rotMode = runCatching {
            RotationMode.valueOf(prefs.getString(KEY_ROTATION_MODE, null) ?: "")
        }.getOrDefault(defaultRotMode)
        val rotOrder = runCatching {
            RotationOrder.valueOf(prefs.getString(KEY_ROTATION_ORDER, null) ?: "")
        }.getOrDefault(RotationOrder.SHUFFLE_NO_REPEAT)

        val rotation = RotationConfig(
            mode = rotMode,
            intervalMinutes = prefs.getInt(KEY_ROTATION_INTERVAL_MIN, RotationConfig.DEFAULT_INTERVAL_MINUTES),
            order = rotOrder,
            dayStartMinuteOfDay = prefs.getInt(KEY_ROTATION_DAY_START_MIN, RotationConfig.DEFAULT_DAY_START_MINUTES),
            nightStartMinuteOfDay = prefs.getInt(KEY_ROTATION_NIGHT_START_MIN, RotationConfig.DEFAULT_NIGHT_START_MINUTES),
            excludeRejected = prefs.getBoolean(KEY_ROTATION_EXCLUDE_REJECTED, true),
            keepOnly = prefs.getBoolean(KEY_ROTATION_KEEP_ONLY, false),
            applySavedEdits = prefs.getBoolean(KEY_ROTATION_APPLY_EDITS, true),
            mergeHomeAndLock = prefs.getBoolean(KEY_ROTATION_MERGE_HOME_LOCK, false),
            autoTopContrast = prefs.getBoolean(KEY_ROTATION_AUTO_TOP_CONTRAST, legacyContrast),
        ).clamped()

        val loaded = AppSettings(
            defaultTarget = defaultTarget,
            colorMode = colorMode,
            scrollMode = scrollMode,
            slideshow = SlideshowConfig(
                intervalSeconds = prefs.getInt(KEY_SLIDESHOW_SEC, SlideshowConfig.DEFAULT_INTERVAL_SECONDS),
                pauseOnBarTouch = prefs.getBoolean(KEY_SLIDESHOW_PAUSE_TOUCH, true),
                pauseOnEdit = prefs.getBoolean(KEY_SLIDESHOW_PAUSE_EDIT, true),
                pauseOnDecision = prefs.getBoolean(KEY_SLIDESHOW_PAUSE_DECISION, false),
            ).clamped(),
            bar = FloatingBarSettings(
                opacity = prefs.getFloat(KEY_BAR_OPACITY, FloatingBarSettings.DEFAULT_OPACITY),
                size = barSize,
                showUtilityRow = prefs.getBoolean(KEY_BAR_UTILITY_ROW, true),
                hapticsEnabled = prefs.getBoolean(KEY_BAR_HAPTICS, true),
                lastX = prefs.getInt(KEY_BAR_LAST_X, -1),
                lastY = prefs.getInt(KEY_BAR_LAST_Y, -1),
                lastCollapsed = prefs.getBoolean(KEY_BAR_LAST_COLLAPSED, false),
            ).clamped(),
            defaultOverlayMode = overlayMode,
            defaultGridColumns = if (prefs.getInt(KEY_GRID_COLUMNS, 4) == 5) 5 else 4,
            similaritySensitivity = sensitivity,
            autoAnalyzeInBackground = prefs.getBoolean(KEY_AUTO_ANALYZE, true),
            engineMode = engineMode,
            permanentTopContrast = rotation.autoTopContrast,
            favoritesFolderUri = prefs.getString(KEY_FAVORITES_FOLDER_URI, null).orEmpty(),
            rotation = rotation,
            rotationPausedByAudition = prefs.getBoolean(KEY_ROTATION_PAUSED_BY_AUDITION, false),
        )
        if (rawEngineMode == EngineMode.DAY_NIGHT || !prefs.contains(KEY_ROTATION_MODE)) {
            persist(loaded)
        }
        return loaded
    }

    private fun readLegacy(): AppSettings {
        val colorMode = runCatching {
            ColorUpdateMode.valueOf(legacyLivePrefs.getString("color_mode_v2", null) ?: "")
        }.getOrDefault(LiveSessionLogic.DEFAULT_COLOR_MODE)
        val scrollMode = runCatching {
            ScrollMode.valueOf(legacyLivePrefs.getString("scroll_mode", null) ?: "")
        }.getOrDefault(ScrollMode.CENTERED)
        val barSize = runCatching {
            FloatingBarSize.valueOf(legacyLivePrefs.getString("bar_size", null) ?: "")
        }.getOrDefault(FloatingBarSize.NORMAL)
        val overlayMode = runCatching {
            OverlayMode.valueOf(legacySortingPrefs.getString("overlay_mode", null) ?: "")
        }.getOrDefault(OverlayMode.HOME)
        val gridColumns = if (legacySortingPrefs.getInt("grid_columns", 4) == 5) 5 else 4

        return AppSettings(
            defaultTarget = ScreenTarget.SHARED,
            colorMode = colorMode,
            scrollMode = scrollMode,
            slideshow = SlideshowConfig(),
            bar = FloatingBarSettings(
                opacity = legacyLivePrefs.getFloat("bar_opacity", FloatingBarSettings.DEFAULT_OPACITY),
                size = barSize,
                showUtilityRow = legacyLivePrefs.getBoolean("bar_utility_row", true),
                hapticsEnabled = legacyLivePrefs.getBoolean("bar_haptics", true),
                lastX = legacyLivePrefs.getInt("bar_last_x", -1),
                lastY = legacyLivePrefs.getInt("bar_last_y", -1),
                lastCollapsed = legacyLivePrefs.getBoolean("bar_last_collapsed", false),
            ).clamped(),
            defaultOverlayMode = overlayMode,
            defaultGridColumns = gridColumns,
        )
    }

    private fun persist(s: AppSettings) {
        prefs.edit()
            .putString(KEY_DEFAULT_TARGET, s.defaultTarget.name)
            .putString(KEY_COLOR_MODE, s.colorMode.name)
            .putString(KEY_SCROLL_MODE, s.scrollMode.name)
            .putInt(KEY_SLIDESHOW_SEC, s.slideshow.intervalSeconds)
            .putBoolean(KEY_SLIDESHOW_PAUSE_TOUCH, s.slideshow.pauseOnBarTouch)
            .putBoolean(KEY_SLIDESHOW_PAUSE_EDIT, s.slideshow.pauseOnEdit)
            .putBoolean(KEY_SLIDESHOW_PAUSE_DECISION, s.slideshow.pauseOnDecision)
            .putFloat(KEY_BAR_OPACITY, s.bar.opacity)
            .putString(KEY_BAR_SIZE, s.bar.size.name)
            .putBoolean(KEY_BAR_UTILITY_ROW, s.bar.showUtilityRow)
            .putBoolean(KEY_BAR_HAPTICS, s.bar.hapticsEnabled)
            .putInt(KEY_BAR_LAST_X, s.bar.lastX)
            .putInt(KEY_BAR_LAST_Y, s.bar.lastY)
            .putBoolean(KEY_BAR_LAST_COLLAPSED, s.bar.lastCollapsed)
            .putString(KEY_OVERLAY_MODE, s.defaultOverlayMode.name)
            .putInt(KEY_GRID_COLUMNS, s.defaultGridColumns)
            .putString(KEY_SIMILARITY_SENSITIVITY, s.similaritySensitivity.name)
            .putBoolean(KEY_AUTO_ANALYZE, s.autoAnalyzeInBackground)
            .putString(KEY_ENGINE_MODE, s.engineMode.name)
            .putBoolean(KEY_PERMANENT_TOP_CONTRAST, s.rotation.autoTopContrast)
            .putString(KEY_FAVORITES_FOLDER_URI, s.favoritesFolderUri)
            .putString(KEY_ROTATION_MODE, s.rotation.mode.name)
            .putInt(KEY_ROTATION_INTERVAL_MIN, s.rotation.intervalMinutes)
            .putString(KEY_ROTATION_ORDER, s.rotation.order.name)
            .putInt(KEY_ROTATION_DAY_START_MIN, s.rotation.dayStartMinuteOfDay)
            .putInt(KEY_ROTATION_NIGHT_START_MIN, s.rotation.nightStartMinuteOfDay)
            .putBoolean(KEY_ROTATION_EXCLUDE_REJECTED, s.rotation.excludeRejected)
            .putBoolean(KEY_ROTATION_KEEP_ONLY, s.rotation.keepOnly)
            .putBoolean(KEY_ROTATION_APPLY_EDITS, s.rotation.applySavedEdits)
            .putBoolean(KEY_ROTATION_MERGE_HOME_LOCK, s.rotation.mergeHomeAndLock)
            .putBoolean(KEY_ROTATION_AUTO_TOP_CONTRAST, s.rotation.autoTopContrast)
            .putBoolean(KEY_ROTATION_PAUSED_BY_AUDITION, s.rotationPausedByAudition)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "app_settings"
        private const val KEY_MIGRATED_V1 = "migrated_v1"
        private const val KEY_DEFAULT_TARGET = "default_target"
        private const val KEY_COLOR_MODE = "color_mode"
        private const val KEY_SCROLL_MODE = "scroll_mode"
        private const val KEY_SLIDESHOW_SEC = "slideshow_interval_sec"
        private const val KEY_SLIDESHOW_PAUSE_TOUCH = "slideshow_pause_touch"
        private const val KEY_SLIDESHOW_PAUSE_EDIT = "slideshow_pause_edit"
        private const val KEY_SLIDESHOW_PAUSE_DECISION = "slideshow_pause_decision"
        private const val KEY_BAR_OPACITY = "bar_opacity"
        private const val KEY_BAR_SIZE = "bar_size"
        private const val KEY_BAR_UTILITY_ROW = "bar_utility_row"
        private const val KEY_BAR_HAPTICS = "bar_haptics"
        private const val KEY_BAR_LAST_X = "bar_last_x"
        private const val KEY_BAR_LAST_Y = "bar_last_y"
        private const val KEY_BAR_LAST_COLLAPSED = "bar_last_collapsed"
        private const val KEY_OVERLAY_MODE = "overlay_mode"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_SIMILARITY_SENSITIVITY = "similarity_sensitivity"
        private const val KEY_AUTO_ANALYZE = "auto_analyze_bg"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_PERMANENT_TOP_CONTRAST = "permanent_top_contrast"
        private const val KEY_FAVORITES_FOLDER_URI = "favorites_folder_uri"
        private const val KEY_ROTATION_MODE = "rotation_mode"
        private const val KEY_ROTATION_INTERVAL_MIN = "rotation_interval_min"
        private const val KEY_ROTATION_ORDER = "rotation_order"
        private const val KEY_ROTATION_DAY_START_MIN = "rotation_day_start_min"
        private const val KEY_ROTATION_NIGHT_START_MIN = "rotation_night_start_min"
        private const val KEY_ROTATION_EXCLUDE_REJECTED = "rotation_exclude_rejected"
        private const val KEY_ROTATION_KEEP_ONLY = "rotation_keep_only"
        private const val KEY_ROTATION_APPLY_EDITS = "rotation_apply_edits"
        private const val KEY_ROTATION_MERGE_HOME_LOCK = "rotation_merge_home_lock"
        private const val KEY_ROTATION_AUTO_TOP_CONTRAST = "rotation_auto_top_contrast"
        private const val KEY_ROTATION_PAUSED_BY_AUDITION = "rotation_paused_by_audition"

        @Volatile
        private var instance: AppSettingsStore? = null

        fun getInstance(context: Context): AppSettingsStore =
            instance ?: synchronized(this) {
                instance ?: AppSettingsStore(context.applicationContext).also {
                    instance = it
                }
            }
    }
}
