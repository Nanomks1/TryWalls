package az.pdr.wallaudition.livewallpaper

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri

enum class TextColorMode { AUTO, DARK, LIGHT }

enum class Slot { HOME_DAY, HOME_NIGHT, LOCK_DAY, LOCK_NIGHT }

/**
 * Phase 5 day/night pair: four images (home/lock x day/night), each with a
 * forced text color. Stored as persisted URIs; originals never modified.
 */
class DayNightStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("day_night", Context.MODE_PRIVATE)

    fun image(slot: Slot): Uri? =
        prefs.getString("image:${slot.name}", null)?.let(Uri::parse)

    fun setImage(slot: Slot, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        prefs.edit().putString("image:${slot.name}", uri.toString()).apply()
    }

    fun textColor(slot: Slot): TextColorMode = runCatching {
        TextColorMode.valueOf(prefs.getString("text:${slot.name}", null) ?: "")
    }.getOrDefault(TextColorMode.AUTO)

    fun setTextColor(slot: Slot, mode: TextColorMode) {
        prefs.edit().putString("text:${slot.name}", mode.name).apply()
    }

    fun slotFor(isLock: Boolean, isNight: Boolean): Slot = when {
        isLock && isNight -> Slot.LOCK_NIGHT
        isLock -> Slot.LOCK_DAY
        isNight -> Slot.HOME_NIGHT
        else -> Slot.HOME_DAY
    }

    /** Falls back across slots so a partial pair still shows something sane. */
    /** The slot actually shown, after fallback across a partial pair. */
    fun effectiveSlot(isLock: Boolean, isNight: Boolean): Slot {
        val order = listOf(
            slotFor(isLock, isNight),
            slotFor(isLock, !isNight),
            slotFor(!isLock, isNight),
            slotFor(!isLock, !isNight),
        )
        return order.firstOrNull { image(it) != null }
            ?: slotFor(isLock, isNight)
    }

    fun imageFor(isLock: Boolean, isNight: Boolean): Uri? =
        image(effectiveSlot(isLock, isNight))

    fun isComplete(): Boolean = Slot.entries.all { image(it) != null }
}

fun Context.isNightMode(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
