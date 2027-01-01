package az.pdr.wallaudition.sorting

import android.content.Context
import android.net.Uri

enum class Decision { KEEP, MAYBE, REJECT }

enum class OverlayMode { HOME, LOCK, REAL_HOME, REAL_LOCK, NONE }

enum class DayNightTag { DAY, NIGHT, BOTH }

/**
 * Phase 2 persistence: sorting decisions, overlay choice, and resume point.
 * Keyed by image URI so decisions survive rescans and folder re-picks.
 * Originals are never touched.
 */
class DecisionStore(context: Context) {

    private val prefs = context.getSharedPreferences("sorting", Context.MODE_PRIVATE)

    fun loadDecisions(): Map<String, Decision> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(KEY_DECISION_PREFIX)) return@mapNotNull null
            val decision = runCatching {
                Decision.valueOf(value as String)
            }.getOrNull() ?: return@mapNotNull null
            key.removePrefix(KEY_DECISION_PREFIX) to decision
        }.toMap()

    fun saveDecision(uri: Uri, decision: Decision?) {
        val key = KEY_DECISION_PREFIX + uri.toString()
        prefs.edit().apply {
            if (decision == null) remove(key) else putString(key, decision.name)
        }.apply()
    }

    var overlayMode: OverlayMode
        get() = runCatching {
            OverlayMode.valueOf(prefs.getString(KEY_OVERLAY, null) ?: "")
        }.getOrDefault(OverlayMode.HOME)
        set(value) = prefs.edit().putString(KEY_OVERLAY, value.name).apply()

    /** Icon grid columns: 4 (4x5) or 5 (5x6). */
    var gridColumns: Int
        get() = prefs.getInt(KEY_GRID_COLUMNS, 4)
        set(value) = prefs.edit().putInt(KEY_GRID_COLUMNS, value).apply()

    var lastSeenUri: String?
        get() = prefs.getString(KEY_LAST_SEEN, null)
        set(value) = prefs.edit().putString(KEY_LAST_SEEN, value).apply()

    fun loadTags(): Map<String, DayNightTag> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(KEY_TAG_PREFIX)) return@mapNotNull null
            val tag = runCatching {
                DayNightTag.valueOf(value as String)
            }.getOrNull() ?: return@mapNotNull null
            key.removePrefix(KEY_TAG_PREFIX) to tag
        }.toMap()

    fun saveTag(uri: Uri, tag: DayNightTag?) {
        val key = KEY_TAG_PREFIX + uri.toString()
        prefs.edit().apply {
            if (tag == null) remove(key) else putString(key, tag.name)
        }.apply()
    }

    var onboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDED, value).apply()

    private companion object {
        const val KEY_DECISION_PREFIX = "decision:"
        const val KEY_OVERLAY = "overlay_mode"
        const val KEY_GRID_COLUMNS = "grid_columns"
        const val KEY_LAST_SEEN = "last_seen_uri"
        const val KEY_TAG_PREFIX = "tag:"
        const val KEY_ONBOARDED = "onboarded"
    }
}
