package az.pdr.wallaudition.tags

import android.content.Context
import az.pdr.wallaudition.R
import az.pdr.wallaudition.sorting.ScreenTarget

/**
 * Single localization mapper for preset tag IDs and ScreenTarget labels so
 * both Compose UI and the floating overlay stay 100% consistent in EN & AR.
 */
object TagLabelHelper {
    fun tagLabel(context: Context, tag: WallpaperTag): String =
        if (tag.isPreset) {
            when (tag.id) {
                TagRules.PRESET_CALM -> context.getString(R.string.tag_preset_calm)
                TagRules.PRESET_DARK -> context.getString(R.string.tag_preset_dark)
                TagRules.PRESET_NATURE -> context.getString(R.string.tag_preset_nature)
                TagRules.PRESET_GEOMETRIC -> context.getString(R.string.tag_preset_geometric)
                TagRules.PRESET_DAY -> context.getString(R.string.tag_preset_day)
                TagRules.PRESET_NIGHT -> context.getString(R.string.tag_preset_night)
                else -> tag.name
            }
        } else {
            tag.name
        }

    fun targetLabel(context: Context, target: ScreenTarget): String =
        when (target) {
            ScreenTarget.SHARED -> context.getString(R.string.target_shared)
            ScreenTarget.HOME -> context.getString(R.string.target_home)
            ScreenTarget.LOCK -> context.getString(R.string.target_lock)
        }
}
