package az.pdr.wallaudition.tags

import android.content.Context
import az.pdr.wallaudition.data.WallAuditionDatabase

/**
 * SQLite-backed store for preset & custom mood tags and wallpaper-to-tag links
 * keyed by fast file fingerprint.
 */
class TagStore(context: Context) {
    private val db = WallAuditionDatabase.getInstance(context.applicationContext)

    fun loadTags(): List<WallpaperTag> = db.loadTags()

    fun loadAllAssignments(): Map<String, Set<String>> = db.loadAllWallpaperTags()

    fun createCustomTag(name: String): WallpaperTag {
        val now = System.currentTimeMillis()
        val tag = WallpaperTag(
            id = TagRules.customTagId(name, now),
            name = name,
            isPreset = false,
            createdAt = now,
        )
        db.createTag(tag)
        return tag
    }

    fun renameCustomTag(tagId: String, newName: String) {
        db.renameTag(tagId, newName)
    }

    fun deleteCustomTag(tagId: String) {
        db.deleteTag(tagId)
    }

    fun setTagAttached(fingerprint: String, tagId: String, attached: Boolean) {
        db.setWallpaperTag(fingerprint, tagId, attached)
    }
}
