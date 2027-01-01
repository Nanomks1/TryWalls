package az.pdr.wallaudition.sorting

import android.content.Context
import az.pdr.wallaudition.data.WallAuditionDatabase

/**
 * Persists sorting decisions and undo history in SQLite keyed by fast file
 * fingerprint, while keeping small UI preferences in SharedPreferences.
 */
class DecisionStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sorting", Context.MODE_PRIVATE)
    private val db = WallAuditionDatabase.getInstance(appContext)

    fun loadDecisions(target: ScreenTarget = ScreenTarget.SHARED): Map<String, Decision> =
        db.loadDecisions(target)

    fun saveDecision(
        fingerprint: String,
        decision: Decision?,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        db.saveDecision(fingerprint, decision, target)
    }

    fun pushUndo(
        fingerprint: String,
        previous: Decision?,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        db.pushUndo(fingerprint, previous, target)
    }

    fun popUndo(target: ScreenTarget = ScreenTarget.SHARED): UndoItem? =
        db.popUndo(target)

    fun hasUndo(target: ScreenTarget = ScreenTarget.SHARED): Boolean =
        db.hasUndo(target)

    var overlayMode: OverlayMode
        get() = runCatching {
            OverlayMode.valueOf(prefs.getString(KEY_OVERLAY, null) ?: "")
        }.getOrDefault(OverlayMode.HOME)
        set(value) = prefs.edit().putString(KEY_OVERLAY, value.name).apply()

    /** Icon grid columns: 4 (4x5) or 5 (5x6). */
    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLUMNS, 4)
        set(value) = prefs.edit().putInt(KEY_GRID_COLUMNS, value).apply()

    var lastSeenFingerprint: String?
        get() = prefs.getString(KEY_LAST_SEEN_FINGERPRINT, null)
        set(value) = prefs.edit().putString(KEY_LAST_SEEN_FINGERPRINT, value).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDED, value).apply()

    private companion object {
        const val KEY_OVERLAY = "overlay_mode"
        const val KEY_GRID_COLUMNS = "grid_columns"
        const val KEY_LAST_SEEN_FINGERPRINT = "last_seen_fingerprint"
        const val KEY_ONBOARDED = "onboarded"
    }
}
