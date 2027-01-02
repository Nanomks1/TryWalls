package az.pdr.wallaudition.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import az.pdr.wallaudition.analysis.ColorFamily
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.backup.BackupDecisionEntry
import az.pdr.wallaudition.backup.BackupEditEntry
import az.pdr.wallaudition.backup.BackupPayload
import az.pdr.wallaudition.backup.BackupTagEntry
import az.pdr.wallaudition.backup.BackupTagLink
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.live.DayNightRules
import az.pdr.wallaudition.live.RotationConfig
import az.pdr.wallaudition.live.RotationPeriod
import az.pdr.wallaudition.live.RotationPicker
import az.pdr.wallaudition.live.RotationSlotRule
import az.pdr.wallaudition.live.RotationSourceType
import az.pdr.wallaudition.live.TagMatchMode
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.sorting.SortingLogic
import az.pdr.wallaudition.sorting.UndoItem
import az.pdr.wallaudition.tags.TagRules
import az.pdr.wallaudition.tags.WallpaperTag

/**
 * Built-in Android SQLite store (zero extra runtime dependencies).
 * Decisions, edits, and undo history are keyed by partial file fingerprint
 * so they survive folder re-picks, renames, and moves. The wallpapers table
 * uses URI as primary key so byte-identical duplicates in the same folder
 * both stay visible for future duplicate detection.
 *
 * Rows newly discovered by the fast metadata scan start with an empty
 * fingerprint ('') and are populated quietly in the background or on demand.
 */
class WallAuditionDatabase private constructor(
    context: Context,
) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE folders (
                uri TEXT PRIMARY KEY,
                display_name TEXT,
                excluded INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE wallpapers (
                uri TEXT PRIMARY KEY,
                fingerprint TEXT NOT NULL,
                folder_uri TEXT NOT NULL,
                name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                last_modified INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX idx_wallpapers_folder ON wallpapers(folder_uri)",
        )
        db.execSQL(
            "CREATE INDEX idx_wallpapers_fingerprint ON wallpapers(fingerprint)",
        )
        db.execSQL(
            """
            CREATE TABLE decisions (
                fingerprint TEXT NOT NULL,
                target TEXT NOT NULL DEFAULT 'SHARED',
                decision TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (fingerprint, target)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE edits (
                fingerprint TEXT NOT NULL,
                target TEXT NOT NULL DEFAULT 'SHARED',
                scale REAL NOT NULL,
                offset_x REAL NOT NULL,
                offset_y REAL NOT NULL,
                dim REAL NOT NULL,
                blur REAL NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (fingerprint, target)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE undo_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fingerprint TEXT NOT NULL,
                target TEXT NOT NULL DEFAULT 'SHARED',
                previous_decision TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        createTagTables(db)
        createAnalysisAndExclusionTables(db)
        createDayNightTable(db)
        createRotationSlotsTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTagTables(db)
        }
        if (oldVersion < 3) {
            createAnalysisAndExclusionTables(db)
        }
        if (oldVersion < 4) {
            createDayNightTable(db)
        }
        if (oldVersion < 5) {
            createRotationSlotsTable(db)
            migrateLegacyDayNightToRotationSlots(db)
        }
    }

    private fun createTagTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS tags (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                is_preset INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS wallpaper_tags (
                fingerprint TEXT NOT NULL,
                tag_id TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (fingerprint, tag_id)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_wallpaper_tags_tag ON wallpaper_tags(tag_id)",
        )
        val now = System.currentTimeMillis()
        for (presetId in TagRules.PRESET_IDS) {
            val values = ContentValues().apply {
                put("id", presetId)
                put("name", presetId)
                put("is_preset", 1)
                put("created_at", now)
            }
            db.insertWithOnConflict("tags", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun createAnalysisAndExclusionTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS excluded_subfolders (
                root_uri TEXT NOT NULL,
                subfolder_id TEXT NOT NULL,
                display_name TEXT NOT NULL,
                excluded INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY (root_uri, subfolder_id)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS wallpaper_analysis (
                uri TEXT PRIMARY KEY,
                size_bytes INTEGER NOT NULL,
                last_modified INTEGER NOT NULL,
                width INTEGER NOT NULL,
                height INTEGER NOT NULL,
                brightness REAL NOT NULL,
                color_family TEXT NOT NULL,
                top_brightness REAL NOT NULL,
                top_std_dev REAL NOT NULL,
                suggested_dim REAL NOT NULL,
                d_hash INTEGER NOT NULL,
                d_hash_variance REAL NOT NULL,
                is_low_quality INTEGER NOT NULL,
                analysis_version INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createDayNightTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS day_night_pairs (
                target TEXT PRIMARY KEY,
                day_uri TEXT NOT NULL DEFAULT '',
                day_fingerprint TEXT NOT NULL DEFAULT '',
                day_name TEXT NOT NULL DEFAULT '',
                night_uri TEXT NOT NULL DEFAULT '',
                night_fingerprint TEXT NOT NULL DEFAULT '',
                night_name TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createRotationSlotsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS rotation_slots (
                slot_key TEXT PRIMARY KEY,
                target TEXT NOT NULL,
                period TEXT NOT NULL,
                source_type TEXT NOT NULL,
                single_uri TEXT NOT NULL DEFAULT '',
                single_fingerprint TEXT NOT NULL DEFAULT '',
                single_name TEXT NOT NULL DEFAULT '',
                tag_ids_csv TEXT NOT NULL DEFAULT '',
                tag_match_mode TEXT NOT NULL DEFAULT 'ANY',
                subfolder_root_uri TEXT NOT NULL DEFAULT '',
                subfolder_id TEXT NOT NULL DEFAULT '',
                subfolder_name TEXT NOT NULL DEFAULT '',
                last_applied_uri TEXT NOT NULL DEFAULT '',
                last_applied_signature TEXT NOT NULL DEFAULT '',
                recent_history_csv TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun migrateLegacyDayNightToRotationSlots(db: SQLiteDatabase) {
        runCatching {
            db.rawQuery(
                "SELECT day_uri, day_fingerprint, day_name, night_uri, night_fingerprint, night_name FROM day_night_pairs WHERE target = 'SHARED' LIMIT 1",
                null,
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@use
                val now = System.currentTimeMillis()
                val dayUri = cursor.getString(0).orEmpty()
                val dayFp = cursor.getString(1).orEmpty()
                val dayName = cursor.getString(2).orEmpty()
                val nightUri = cursor.getString(3).orEmpty()
                val nightFp = cursor.getString(4).orEmpty()
                val nightName = cursor.getString(5).orEmpty()
                if (dayUri.isNotEmpty()) {
                    val vals = ContentValues().apply {
                        put("slot_key", RotationPicker.slotKey(ScreenTarget.HOME, RotationPeriod.DAY))
                        put("target", ScreenTarget.HOME.name)
                        put("period", RotationPeriod.DAY.name)
                        put("source_type", RotationSourceType.SINGLE_IMAGE.name)
                        put("single_uri", dayUri)
                        put("single_fingerprint", dayFp)
                        put("single_name", dayName)
                        put("updated_at", now)
                    }
                    db.insertWithOnConflict("rotation_slots", null, vals, SQLiteDatabase.CONFLICT_IGNORE)
                }
                if (nightUri.isNotEmpty()) {
                    val vals = ContentValues().apply {
                        put("slot_key", RotationPicker.slotKey(ScreenTarget.HOME, RotationPeriod.NIGHT))
                        put("target", ScreenTarget.HOME.name)
                        put("period", RotationPeriod.NIGHT.name)
                        put("source_type", RotationSourceType.SINGLE_IMAGE.name)
                        put("single_uri", nightUri)
                        put("single_fingerprint", nightFp)
                        put("single_name", nightName)
                        put("updated_at", now)
                    }
                    db.insertWithOnConflict("rotation_slots", null, vals, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
        }
    }

    fun upsertFolder(uri: Uri, displayName: String? = null) {
        val values = ContentValues().apply {
            put("uri", uri.toString())
            put("display_name", displayName)
            put("excluded", 0)
            put("added_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "folders",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun loadCachedFingerprints(folderUri: Uri): Map<String, CachedFileMeta> {
        val result = mutableMapOf<String, CachedFileMeta>()
        readableDatabase.rawQuery(
            "SELECT uri, fingerprint, size_bytes, last_modified FROM wallpapers WHERE folder_uri = ?",
            arrayOf(folderUri.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getString(0)] = CachedFileMeta(
                    fingerprint = cursor.getString(1),
                    sizeBytes = cursor.getLong(2),
                    lastModified = cursor.getLong(3),
                )
            }
        }
        return result
    }

    fun loadWallpapers(folderUri: Uri): List<Wallpaper> {
        val list = mutableListOf<Wallpaper>()
        readableDatabase.rawQuery(
            """
            SELECT uri, name, fingerprint, mime_type, size_bytes, last_modified
            FROM wallpapers
            WHERE folder_uri = ?
            ORDER BY LOWER(name) ASC
            """.trimIndent(),
            arrayOf(folderUri.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    Wallpaper(
                        uri = Uri.parse(cursor.getString(0)),
                        name = cursor.getString(1),
                        fingerprint = cursor.getString(2),
                        mimeType = cursor.getString(3),
                        sizeBytes = cursor.getLong(4),
                        lastModified = cursor.getLong(5),
                    ),
                )
            }
        }
        return list
    }

    fun loadFolders(): List<FolderRecord> {
        val list = mutableListOf<FolderRecord>()
        readableDatabase.rawQuery(
            "SELECT uri, display_name, excluded, added_at FROM folders WHERE excluded = 0 ORDER BY added_at ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    FolderRecord(
                        uri = Uri.parse(cursor.getString(0)),
                        displayName = cursor.getString(1) ?: "",
                        addedAt = cursor.getLong(3),
                    ),
                )
            }
        }
        return list
    }

    fun removeFolder(folderUri: Uri) {
        val key = folderUri.toString()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("wallpapers", "folder_uri = ?", arrayOf(key))
            db.delete("excluded_subfolders", "root_uri = ?", arrayOf(key))
            db.delete("folders", "uri = ?", arrayOf(key))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadAllWallpapers(): List<Wallpaper> {
        val list = mutableListOf<Wallpaper>()
        readableDatabase.rawQuery(
            """
            SELECT w.uri, w.name, w.fingerprint, w.mime_type, w.size_bytes, w.last_modified
            FROM wallpapers w
            INNER JOIN folders f ON f.uri = w.folder_uri AND f.excluded = 0
            ORDER BY LOWER(w.name) ASC
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    Wallpaper(
                        uri = Uri.parse(cursor.getString(0)),
                        name = cursor.getString(1),
                        fingerprint = cursor.getString(2),
                        mimeType = cursor.getString(3),
                        sizeBytes = cursor.getLong(4),
                        lastModified = cursor.getLong(5),
                    ),
                )
            }
        }
        return list
    }

    fun loadExcludedSubfolderIds(rootUri: Uri): Set<String> {
        val set = mutableSetOf<String>()
        readableDatabase.rawQuery(
            "SELECT subfolder_id FROM excluded_subfolders WHERE root_uri = ? AND excluded = 1",
            arrayOf(rootUri.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) set.add(cursor.getString(0))
        }
        return set
    }

    fun setSubfolderExcluded(rootUri: Uri, subfolderId: String, displayName: String, excluded: Boolean) {
        val values = ContentValues().apply {
            put("root_uri", rootUri.toString())
            put("subfolder_id", subfolderId)
            put("display_name", displayName)
            put("excluded", if (excluded) 1 else 0)
        }
        writableDatabase.insertWithOnConflict(
            "excluded_subfolders",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun loadAllAnalysis(minVersion: Int = WallpaperAnalysis.CURRENT_VERSION): Map<String, CachedAnalysis> {
        val result = mutableMapOf<String, CachedAnalysis>()
        readableDatabase.rawQuery(
            """
            SELECT uri, size_bytes, last_modified, width, height, brightness, color_family,
                   top_brightness, top_std_dev, suggested_dim, d_hash, d_hash_variance,
                   is_low_quality, analysis_version
            FROM wallpaper_analysis
            WHERE analysis_version >= ?
            """.trimIndent(),
            arrayOf(minVersion.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val uriStr = cursor.getString(0)
                val color = runCatching { ColorFamily.valueOf(cursor.getString(6)) }
                    .getOrDefault(ColorFamily.NEUTRAL)
                result[uriStr] = CachedAnalysis(
                    sizeBytes = cursor.getLong(1),
                    lastModified = cursor.getLong(2),
                    analysis = WallpaperAnalysis(
                        uriString = uriStr,
                        width = cursor.getInt(3),
                        height = cursor.getInt(4),
                        brightness = cursor.getFloat(5),
                        colorFamily = color,
                        topBrightness = cursor.getFloat(7),
                        topStdDev = cursor.getFloat(8),
                        suggestedDim = cursor.getFloat(9),
                        dHash = cursor.getLong(10),
                        dHashVariance = cursor.getFloat(11),
                        isLowQuality = cursor.getInt(12) != 0,
                        analysisVersion = cursor.getInt(13),
                    ),
                )
            }
        }
        return result
    }

    fun saveAnalysisBatch(entries: List<Pair<Wallpaper, WallpaperAnalysis>>) {
        if (entries.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((item, meta) in entries) {
                val values = ContentValues().apply {
                    put("uri", meta.uriString)
                    put("size_bytes", item.sizeBytes)
                    put("last_modified", item.lastModified)
                    put("width", meta.width)
                    put("height", meta.height)
                    put("brightness", meta.brightness)
                    put("color_family", meta.colorFamily.name)
                    put("top_brightness", meta.topBrightness)
                    put("top_std_dev", meta.topStdDev)
                    put("suggested_dim", meta.suggestedDim)
                    put("d_hash", meta.dHash)
                    put("d_hash_variance", meta.dHashVariance)
                    put("is_low_quality", if (meta.isLowQuality) 1 else 0)
                    put("analysis_version", meta.analysisVersion)
                    put("updated_at", now)
                }
                db.insertWithOnConflict(
                    "wallpaper_analysis",
                    null,
                    values,
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceFolderWallpapers(folderUri: Uri, wallpapers: List<Wallpaper>) {
        val now = System.currentTimeMillis()
        val folderKey = folderUri.toString()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("wallpapers", "folder_uri = ?", arrayOf(folderKey))
            for (item in wallpapers) {
                val values = ContentValues().apply {
                    put("uri", item.uri.toString())
                    put("fingerprint", item.fingerprint)
                    put("folder_uri", folderKey)
                    put("name", item.name)
                    put("mime_type", item.mimeType)
                    put("size_bytes", item.sizeBytes)
                    put("last_modified", item.lastModified)
                    put("updated_at", now)
                }
                db.insertWithOnConflict(
                    "wallpapers",
                    null,
                    values,
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updateFingerprints(updates: Map<String, String>) {
        if (updates.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((uriString, fingerprint) in updates) {
                val values = ContentValues().apply {
                    put("fingerprint", fingerprint)
                    put("updated_at", now)
                }
                db.update("wallpapers", values, "uri = ?", arrayOf(uriString))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadDecisions(target: ScreenTarget = ScreenTarget.SHARED): Map<String, Decision> {
        val map = mutableMapOf<String, Decision>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, decision FROM decisions WHERE target = ? AND fingerprint != ''",
            arrayOf(target.name),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val fingerprint = cursor.getString(0)
                val decision = runCatching { Decision.valueOf(cursor.getString(1)) }.getOrNull()
                if (decision != null) {
                    map[fingerprint] = decision
                }
            }
        }
        return map
    }

    fun saveDecision(
        fingerprint: String,
        decision: Decision?,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        if (fingerprint.isEmpty()) return
        val db = writableDatabase
        if (decision == null) {
            db.delete(
                "decisions",
                "fingerprint = ? AND target = ?",
                arrayOf(fingerprint, target.name),
            )
        } else {
            val values = ContentValues().apply {
                put("fingerprint", fingerprint)
                put("target", target.name)
                put("decision", decision.name)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict(
                "decisions",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    fun loadEdits(target: ScreenTarget = ScreenTarget.SHARED): Map<String, EditState> {
        val map = mutableMapOf<String, EditState>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, scale, offset_x, offset_y, dim, blur FROM edits WHERE target = ? AND fingerprint != ''",
            arrayOf(target.name),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val fingerprint = cursor.getString(0)
                val state = CropMath.clamp(
                    EditState(
                        scale = cursor.getFloat(1),
                        offsetX = cursor.getFloat(2),
                        offsetY = cursor.getFloat(3),
                        dim = cursor.getFloat(4),
                        blur = cursor.getFloat(5),
                    ),
                )
                if (!state.isDefault) {
                    map[fingerprint] = state
                }
            }
        }
        return map
    }

    fun saveEdit(
        fingerprint: String,
        rawEdit: EditState,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        if (fingerprint.isEmpty()) return
        val edit = CropMath.clamp(rawEdit)
        val db = writableDatabase
        if (edit.isDefault) {
            db.delete(
                "edits",
                "fingerprint = ? AND target = ?",
                arrayOf(fingerprint, target.name),
            )
            return
        }
        val values = ContentValues().apply {
            put("fingerprint", fingerprint)
            put("target", target.name)
            put("scale", edit.scale)
            put("offset_x", edit.offsetX)
            put("offset_y", edit.offsetY)
            put("dim", edit.dim)
            put("blur", edit.blur)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(
            "edits",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun pushUndo(
        fingerprint: String,
        previous: Decision?,
        target: ScreenTarget = ScreenTarget.SHARED,
    ) {
        if (fingerprint.isEmpty()) return
        val db = writableDatabase
        val values = ContentValues().apply {
            put("fingerprint", fingerprint)
            put("target", target.name)
            put("previous_decision", previous?.name)
            put("created_at", System.currentTimeMillis())
        }
        db.insert("undo_history", null, values)
        db.execSQL(
            """
            DELETE FROM undo_history
            WHERE target = ?
              AND id NOT IN (
                  SELECT id FROM undo_history
                  WHERE target = ?
                  ORDER BY id DESC
                  LIMIT ?
              )
            """.trimIndent(),
            arrayOf(target.name, target.name, SortingLogic.MAX_UNDO_HISTORY.toString()),
        )
    }

    fun popUndo(target: ScreenTarget = ScreenTarget.SHARED): UndoItem? {
        val db = writableDatabase
        val item = db.rawQuery(
            """
            SELECT id, fingerprint, previous_decision, created_at
            FROM undo_history
            WHERE target = ?
            ORDER BY id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(target.name),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val previousName = if (cursor.isNull(2)) null else cursor.getString(2)
            UndoItem(
                id = cursor.getLong(0),
                fingerprint = cursor.getString(1),
                previous = previousName?.let { runCatching { Decision.valueOf(it) }.getOrNull() },
                createdAt = cursor.getLong(3),
            )
        } ?: return null

        db.delete("undo_history", "id = ?", arrayOf(item.id.toString()))
        return item
    }

    fun hasUndo(target: ScreenTarget = ScreenTarget.SHARED): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM undo_history WHERE target = ? LIMIT 1",
            arrayOf(target.name),
        ).use { it.moveToFirst() }

    fun loadTags(): List<WallpaperTag> {
        val result = mutableListOf<WallpaperTag>()
        readableDatabase.rawQuery(
            "SELECT id, name, is_preset, created_at FROM tags ORDER BY is_preset DESC, created_at ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    WallpaperTag(
                        id = cursor.getString(0),
                        name = cursor.getString(1),
                        isPreset = cursor.getInt(2) != 0,
                        createdAt = cursor.getLong(3),
                    ),
                )
            }
        }
        return result
    }

    fun createTag(tag: WallpaperTag) {
        val values = ContentValues().apply {
            put("id", tag.id)
            put("name", tag.name)
            put("is_preset", if (tag.isPreset) 1 else 0)
            put("created_at", tag.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("tags", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun renameTag(tagId: String, newName: String) {
        val values = ContentValues().apply {
            put("name", newName)
        }
        writableDatabase.update("tags", values, "id = ? AND is_preset = 0", arrayOf(tagId))
    }

    fun deleteTag(tagId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("wallpaper_tags", "tag_id = ?", arrayOf(tagId))
            db.delete("tags", "id = ? AND is_preset = 0", arrayOf(tagId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadAllWallpaperTags(): Map<String, Set<String>> {
        val result = mutableMapOf<String, MutableSet<String>>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, tag_id FROM wallpaper_tags WHERE fingerprint != ''",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val fp = cursor.getString(0)
                val tagId = cursor.getString(1)
                result.getOrPut(fp) { mutableSetOf() }.add(tagId)
            }
        }
        return result
    }

    fun setWallpaperTag(fingerprint: String, tagId: String, attached: Boolean) {
        if (fingerprint.isEmpty() || tagId.isEmpty()) return
        val db = writableDatabase
        if (attached) {
            val values = ContentValues().apply {
                put("fingerprint", fingerprint)
                put("tag_id", tagId)
                put("created_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict(
                "wallpaper_tags",
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE,
            )
        } else {
            db.delete(
                "wallpaper_tags",
                "fingerprint = ? AND tag_id = ?",
                arrayOf(fingerprint, tagId),
            )
        }
    }

    /** Removes archived/deleted/moved URIs from scan cache without touching fingerprint decisions/tags. */
    fun removeWallpapersByUris(uriStrings: Collection<String>) {
        if (uriStrings.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (uriStr in uriStrings) {
                db.delete("wallpapers", "uri = ?", arrayOf(uriStr))
                db.delete("wallpaper_analysis", "uri = ?", arrayOf(uriStr))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadDayNightPair(target: ScreenTarget = ScreenTarget.SHARED): DayNightPair {
        readableDatabase.rawQuery(
            """
            SELECT target, day_uri, day_fingerprint, day_name, night_uri, night_fingerprint, night_name
            FROM day_night_pairs
            WHERE target = ?
            """.trimIndent(),
            arrayOf(target.name),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return DayNightPair(target = target)
            return DayNightPair(
                target = target,
                dayUri = cursor.getString(1),
                dayFingerprint = cursor.getString(2),
                dayName = cursor.getString(3),
                nightUri = cursor.getString(4),
                nightFingerprint = cursor.getString(5),
                nightName = cursor.getString(6),
            )
        }
    }

    fun loadAllDayNightPairs(): List<DayNightPair> {
        val list = mutableListOf<DayNightPair>()
        readableDatabase.rawQuery(
            """
            SELECT target, day_uri, day_fingerprint, day_name, night_uri, night_fingerprint, night_name
            FROM day_night_pairs
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val target = runCatching { ScreenTarget.valueOf(cursor.getString(0)) }
                    .getOrDefault(ScreenTarget.SHARED)
                val pair = DayNightPair(
                    target = target,
                    dayUri = cursor.getString(1),
                    dayFingerprint = cursor.getString(2),
                    dayName = cursor.getString(3),
                    nightUri = cursor.getString(4),
                    nightFingerprint = cursor.getString(5),
                    nightName = cursor.getString(6),
                )
                if (!pair.isEmpty) list.add(pair)
            }
        }
        return list
    }

    fun saveDayNightPair(pair: DayNightPair) {
        val db = writableDatabase
        if (pair.isEmpty) {
            db.delete("day_night_pairs", "target = ?", arrayOf(pair.target.name))
            return
        }
        val values = ContentValues().apply {
            put("target", pair.target.name)
            put("day_uri", pair.dayUri)
            put("day_fingerprint", pair.dayFingerprint)
            put("day_name", pair.dayName)
            put("night_uri", pair.nightUri)
            put("night_fingerprint", pair.nightFingerprint)
            put("night_name", pair.nightName)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("day_night_pairs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadAllRotationSlots(): Map<String, RotationSlotRule> {
        val result = RotationPicker.defaultRules().toMutableMap()
        readableDatabase.rawQuery(
            """
            SELECT slot_key, target, period, source_type, single_uri, single_fingerprint, single_name,
                   tag_ids_csv, tag_match_mode, subfolder_root_uri, subfolder_id, subfolder_name,
                   last_applied_uri, last_applied_signature, recent_history_csv, updated_at
            FROM rotation_slots
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val target = runCatching { ScreenTarget.valueOf(cursor.getString(1)) }.getOrNull() ?: continue
                val period = runCatching { RotationPeriod.valueOf(cursor.getString(2)) }.getOrNull() ?: continue
                val sourceType = runCatching { RotationSourceType.valueOf(cursor.getString(3)) }
                    .getOrDefault(
                        if (target == ScreenTarget.LOCK) RotationSourceType.FOLLOW_HOME
                        else RotationSourceType.SINGLE_IMAGE,
                    )
                val tagIds = cursor.getString(7).orEmpty()
                    .split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                val matchMode = runCatching { TagMatchMode.valueOf(cursor.getString(8)) }
                    .getOrDefault(TagMatchMode.ANY)
                val history = cursor.getString(14).orEmpty()
                    .split('\n')
                    .filter { it.isNotEmpty() }
                val rule = RotationSlotRule(
                    target = target,
                    period = period,
                    sourceType = sourceType,
                    singleUri = cursor.getString(4).orEmpty(),
                    singleFingerprint = cursor.getString(5).orEmpty(),
                    singleName = cursor.getString(6).orEmpty(),
                    tagIds = tagIds,
                    tagMatchMode = matchMode,
                    subfolderRootUri = cursor.getString(9).orEmpty(),
                    subfolderId = cursor.getString(10).orEmpty(),
                    subfolderName = cursor.getString(11).orEmpty(),
                    lastAppliedUri = cursor.getString(12).orEmpty(),
                    lastAppliedSignature = cursor.getString(13).orEmpty(),
                    recentHistory = history,
                    updatedAt = cursor.getLong(15),
                )
                result[rule.slotKey] = rule
            }
        }
        return result
    }

    fun saveRotationSlot(rule: RotationSlotRule) {
        val values = ContentValues().apply {
            put("slot_key", rule.slotKey)
            put("target", rule.target.name)
            put("period", rule.period.name)
            put("source_type", rule.sourceType.name)
            put("single_uri", rule.singleUri)
            put("single_fingerprint", rule.singleFingerprint)
            put("single_name", rule.singleName)
            put("tag_ids_csv", rule.tagIds.joinToString("\n"))
            put("tag_match_mode", rule.tagMatchMode.name)
            put("subfolder_root_uri", rule.subfolderRootUri)
            put("subfolder_id", rule.subfolderId)
            put("subfolder_name", rule.subfolderName)
            put("last_applied_uri", rule.lastAppliedUri)
            put("last_applied_signature", rule.lastAppliedSignature)
            put("recent_history_csv", rule.recentHistory.joinToString("\n"))
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("rotation_slots", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun updateRotationSlotProgress(
        slotKey: String,
        lastAppliedUri: String,
        lastAppliedSignature: String,
        recentHistory: List<String>,
    ) {
        val values = ContentValues().apply {
            put("last_applied_uri", lastAppliedUri)
            put("last_applied_signature", lastAppliedSignature)
            put("recent_history_csv", recentHistory.joinToString("\n"))
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("rotation_slots", values, "slot_key = ?", arrayOf(slotKey))
    }

    fun loadAllExcludedSubfolderRecords(): List<SubfolderRecord> {
        val list = mutableListOf<SubfolderRecord>()
        readableDatabase.rawQuery(
            "SELECT root_uri, subfolder_id, display_name, excluded FROM excluded_subfolders ORDER BY LOWER(display_name) ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    SubfolderRecord(
                        rootUri = cursor.getString(0),
                        subfolderId = cursor.getString(1),
                        displayName = cursor.getString(2),
                        excluded = cursor.getInt(3) != 0,
                    ),
                )
            }
        }
        return list
    }

    fun exportBackupPayload(rotationConfig: RotationConfig? = null): BackupPayload {
        val decisions = mutableListOf<BackupDecisionEntry>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, target, decision FROM decisions WHERE fingerprint != ''",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val fp = cursor.getString(0)
                val target = runCatching { ScreenTarget.valueOf(cursor.getString(1)) }.getOrNull() ?: continue
                val dec = runCatching { Decision.valueOf(cursor.getString(2)) }.getOrNull() ?: continue
                decisions.add(BackupDecisionEntry(fp, target, dec))
            }
        }

        val edits = mutableListOf<BackupEditEntry>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, target, scale, offset_x, offset_y, dim, blur FROM edits WHERE fingerprint != ''",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val fp = cursor.getString(0)
                val target = runCatching { ScreenTarget.valueOf(cursor.getString(1)) }.getOrNull() ?: continue
                val state = CropMath.clamp(
                    EditState(
                        scale = cursor.getFloat(2),
                        offsetX = cursor.getFloat(3),
                        offsetY = cursor.getFloat(4),
                        dim = cursor.getFloat(5),
                        blur = cursor.getFloat(6),
                    ),
                )
                if (!state.isDefault) edits.add(BackupEditEntry(fp, target, state))
            }
        }

        val tags = loadTags().map { BackupTagEntry(it.id, it.name, it.isPreset) }
        val tagLinks = mutableListOf<BackupTagLink>()
        readableDatabase.rawQuery(
            "SELECT fingerprint, tag_id FROM wallpaper_tags WHERE fingerprint != ''",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tagLinks.add(BackupTagLink(cursor.getString(0), cursor.getString(1)))
            }
        }

        return BackupPayload(
            decisions = decisions,
            edits = edits,
            tags = tags,
            wallpaperTags = tagLinks,
            dayNightPairs = loadAllDayNightPairs(),
            rotationConfig = rotationConfig,
            rotationSlotRules = loadAllRotationSlots().values.toList(),
        )
    }

    /**
     * Imports a validated backup atomically in ONE SQLite transaction.
     * - On Replace, preserves the 6 built-in preset tags (`is_preset = 1`).
     * - Re-links Day/Night pairs and v2 rotation slot rules by fingerprint/subfolder name.
     */
    fun importBackupPayload(
        payload: BackupPayload,
        replaceExisting: Boolean,
        uriByFingerprint: Map<String, String>,
        subfolderByName: Map<String, Pair<String, String>> = emptyMap(),
    ) {
        val now = System.currentTimeMillis()
        val conflictMode = if (replaceExisting) {
            SQLiteDatabase.CONFLICT_REPLACE
        } else {
            SQLiteDatabase.CONFLICT_IGNORE
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (replaceExisting) {
                db.delete("decisions", null, null)
                db.delete("edits", null, null)
                db.delete("undo_history", null, null)
                db.delete("wallpaper_tags", null, null)
                db.delete("tags", "is_preset = 0", null)
                db.delete("day_night_pairs", null, null)
                db.delete("rotation_slots", null, null)
            }
            for (tag in payload.tags) {
                if (tag.isPreset) continue
                val values = ContentValues().apply {
                    put("id", tag.id)
                    put("name", tag.name)
                    put("is_preset", 0)
                    put("created_at", now)
                }
                db.insertWithOnConflict("tags", null, values, conflictMode)
            }
            for (d in payload.decisions) {
                val values = ContentValues().apply {
                    put("fingerprint", d.fingerprint)
                    put("target", d.target.name)
                    put("decision", d.decision.name)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("decisions", null, values, conflictMode)
            }
            for (e in payload.edits) {
                val c = CropMath.clamp(e.edit)
                if (c.isDefault) continue
                val values = ContentValues().apply {
                    put("fingerprint", e.fingerprint)
                    put("target", e.target.name)
                    put("scale", c.scale)
                    put("offset_x", c.offsetX)
                    put("offset_y", c.offsetY)
                    put("dim", c.dim)
                    put("blur", c.blur)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("edits", null, values, conflictMode)
            }
            for (link in payload.wallpaperTags) {
                val values = ContentValues().apply {
                    put("fingerprint", link.fingerprint)
                    put("tag_id", link.tagId)
                    put("created_at", now)
                }
                db.insertWithOnConflict("wallpaper_tags", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            for (pair in payload.dayNightPairs) {
                val relinked = DayNightRules.relinkPairByFingerprint(pair, uriByFingerprint)
                val values = ContentValues().apply {
                    put("target", relinked.target.name)
                    put("day_uri", relinked.dayUri)
                    put("day_fingerprint", relinked.dayFingerprint)
                    put("day_name", relinked.dayName)
                    put("night_uri", relinked.nightUri)
                    put("night_fingerprint", relinked.nightFingerprint)
                    put("night_name", relinked.nightName)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("day_night_pairs", null, values, conflictMode)
            }
            for (rule in payload.rotationSlotRules) {
                val relinked = RotationPicker.relinkRule(rule, uriByFingerprint, subfolderByName)
                val values = ContentValues().apply {
                    put("slot_key", relinked.slotKey)
                    put("target", relinked.target.name)
                    put("period", relinked.period.name)
                    put("source_type", relinked.sourceType.name)
                    put("single_uri", relinked.singleUri)
                    put("single_fingerprint", relinked.singleFingerprint)
                    put("single_name", relinked.singleName)
                    put("tag_ids_csv", relinked.tagIds.joinToString("\n"))
                    put("tag_match_mode", relinked.tagMatchMode.name)
                    put("subfolder_root_uri", relinked.subfolderRootUri)
                    put("subfolder_id", relinked.subfolderId)
                    put("subfolder_name", relinked.subfolderName)
                    put("last_applied_uri", "")
                    put("last_applied_signature", "")
                    put("recent_history_csv", "")
                    put("updated_at", now)
                }
                db.insertWithOnConflict("rotation_slots", null, values, conflictMode)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    data class CachedFileMeta(
        val fingerprint: String,
        val sizeBytes: Long,
        val lastModified: Long,
    )

    data class FolderRecord(
        val uri: Uri,
        val displayName: String,
        val addedAt: Long,
    )

    data class CachedAnalysis(
        val sizeBytes: Long,
        val lastModified: Long,
        val analysis: WallpaperAnalysis,
    )

    data class SubfolderRecord(
        val rootUri: String,
        val subfolderId: String,
        val displayName: String,
        val excluded: Boolean,
    )

    companion object {
        private const val DATABASE_NAME = "wallaudition.db"
        private const val DATABASE_VERSION = 5

        @Volatile
        private var instance: WallAuditionDatabase? = null

        fun getInstance(context: Context): WallAuditionDatabase =
            instance ?: synchronized(this) {
                instance ?: WallAuditionDatabase(context.applicationContext).also {
                    instance = it
                }
            }
    }
}
