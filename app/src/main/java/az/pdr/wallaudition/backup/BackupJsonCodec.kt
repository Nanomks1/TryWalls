package az.pdr.wallaudition.backup

import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.tags.WallpaperTag

data class BackupDecisionEntry(
    val fingerprint: String,
    val target: ScreenTarget,
    val decision: Decision,
)

data class BackupEditEntry(
    val fingerprint: String,
    val target: ScreenTarget,
    val edit: EditState,
)

data class BackupTagEntry(
    val id: String,
    val name: String,
    val isPreset: Boolean,
)

data class BackupTagLink(
    val fingerprint: String,
    val tagId: String,
)

data class BackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val decisions: List<BackupDecisionEntry> = emptyList(),
    val edits: List<BackupEditEntry> = emptyList(),
    val tags: List<BackupTagEntry> = emptyList(),
    val wallpaperTags: List<BackupTagLink> = emptyList(),
    val dayNightPairs: List<DayNightPair> = emptyList(),
) {
    val customTagCount: Int get() = tags.count { !it.isPreset }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val APP_SIGNATURE = "WallAuditionBackup"
    }
}

sealed interface BackupDecodeResult {
    data class Success(val payload: BackupPayload) : BackupDecodeResult
    data class Invalid(val reason: String) : BackupDecodeResult
}

/**
 * Pure-Kotlin JSON codec (zero extra dependencies, 100% JVM-testable) for
 * WallAudition backup/restore files. Strictly validates signature and schema
 * version before returning a payload so malformed files never harm SQLite.
 */
object BackupJsonCodec {
    fun encode(payload: BackupPayload): String = buildString {
        append('{')
        writeKey("format"); writeString(BackupPayload.APP_SIGNATURE); append(',')
        writeKey("schemaVersion"); append(payload.schemaVersion); append(',')
        writeKey("exportedAtMillis"); append(payload.exportedAtMillis); append(',')

        writeKey("decisions"); append('[')
        payload.decisions.forEachIndexed { idx, d ->
            if (idx > 0) append(',')
            append('{')
            writeKey("fp"); writeString(d.fingerprint); append(',')
            writeKey("target"); writeString(d.target.name); append(',')
            writeKey("decision"); writeString(d.decision.name)
            append('}')
        }
        append("],")

        writeKey("edits"); append('[')
        payload.edits.forEachIndexed { idx, e ->
            if (idx > 0) append(',')
            val c = CropMath.clamp(e.edit)
            append('{')
            writeKey("fp"); writeString(e.fingerprint); append(',')
            writeKey("target"); writeString(e.target.name); append(',')
            writeKey("scale"); append(c.scale); append(',')
            writeKey("offsetX"); append(c.offsetX); append(',')
            writeKey("offsetY"); append(c.offsetY); append(',')
            writeKey("dim"); append(c.dim); append(',')
            writeKey("blur"); append(c.blur)
            append('}')
        }
        append("],")

        writeKey("tags"); append('[')
        payload.tags.forEachIndexed { idx, t ->
            if (idx > 0) append(',')
            append('{')
            writeKey("id"); writeString(t.id); append(',')
            writeKey("name"); writeString(t.name); append(',')
            writeKey("isPreset"); append(t.isPreset)
            append('}')
        }
        append("],")

        writeKey("wallpaperTags"); append('[')
        payload.wallpaperTags.forEachIndexed { idx, link ->
            if (idx > 0) append(',')
            append('{')
            writeKey("fp"); writeString(link.fingerprint); append(',')
            writeKey("tagId"); writeString(link.tagId)
            append('}')
        }
        append("],")

        writeKey("dayNightPairs"); append('[')
        payload.dayNightPairs.forEachIndexed { idx, p ->
            if (idx > 0) append(',')
            append('{')
            writeKey("target"); writeString(p.target.name); append(',')
            writeKey("dayUri"); writeString(p.dayUri); append(',')
            writeKey("dayFp"); writeString(p.dayFingerprint); append(',')
            writeKey("dayName"); writeString(p.dayName); append(',')
            writeKey("nightUri"); writeString(p.nightUri); append(',')
            writeKey("nightFp"); writeString(p.nightFingerprint); append(',')
            writeKey("nightName"); writeString(p.nightName)
            append('}')
        }
        append(']')
        append('}')
    }

    fun decode(rawJson: String): BackupDecodeResult {
        val root = runCatching { MiniJsonParser(rawJson).parseValue() }.getOrElse {
            return BackupDecodeResult.Invalid("Malformed JSON")
        } as? Map<*, *> ?: return BackupDecodeResult.Invalid("Root is not an object")

        if (root["format"] != BackupPayload.APP_SIGNATURE) {
            return BackupDecodeResult.Invalid("Not a WallAudition backup file")
        }
        val schema = (root["schemaVersion"] as? Number)?.toInt()
            ?: return BackupDecodeResult.Invalid("Missing schemaVersion")
        if (schema !in 1..BackupPayload.CURRENT_SCHEMA_VERSION) {
            return BackupDecodeResult.Invalid("Unsupported schema version: $schema")
        }

        val exportedAt = (root["exportedAtMillis"] as? Number)?.toLong() ?: 0L

        val decisions = (root["decisions"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val fp = (m["fp"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val target = runCatching { ScreenTarget.valueOf(m["target"] as? String ?: "") }.getOrNull()
                ?: return@mapNotNull null
            val decision = runCatching { Decision.valueOf(m["decision"] as? String ?: "") }.getOrNull()
                ?: return@mapNotNull null
            BackupDecisionEntry(fp, target, decision)
        }.orEmpty()

        val edits = (root["edits"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val fp = (m["fp"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val target = runCatching { ScreenTarget.valueOf(m["target"] as? String ?: "") }.getOrNull()
                ?: return@mapNotNull null
            val edit = CropMath.clamp(
                EditState(
                    scale = (m["scale"] as? Number)?.toFloat() ?: 1f,
                    offsetX = (m["offsetX"] as? Number)?.toFloat() ?: 0f,
                    offsetY = (m["offsetY"] as? Number)?.toFloat() ?: 0f,
                    dim = (m["dim"] as? Number)?.toFloat() ?: 0f,
                    blur = (m["blur"] as? Number)?.toFloat() ?: 0f,
                ),
            )
            if (edit.isDefault) null else BackupEditEntry(fp, target, edit)
        }.orEmpty()

        val tags = (root["tags"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val id = (m["id"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val isPreset = (m["isPreset"] as? Boolean) ?: false
            BackupTagEntry(id, name, isPreset)
        }.orEmpty()

        val tagLinks = (root["wallpaperTags"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val fp = (m["fp"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val tagId = (m["tagId"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            BackupTagLink(fp, tagId)
        }.orEmpty()

        val pairs = (root["dayNightPairs"] as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val target = runCatching { ScreenTarget.valueOf(m["target"] as? String ?: "") }
                .getOrDefault(ScreenTarget.SHARED)
            DayNightPair(
                target = target,
                dayUri = (m["dayUri"] as? String).orEmpty(),
                dayFingerprint = (m["dayFp"] as? String).orEmpty(),
                dayName = (m["dayName"] as? String).orEmpty(),
                nightUri = (m["nightUri"] as? String).orEmpty(),
                nightFingerprint = (m["nightFp"] as? String).orEmpty(),
                nightName = (m["nightName"] as? String).orEmpty(),
            ).takeUnless { it.isEmpty }
        }.orEmpty()

        return BackupDecodeResult.Success(
            BackupPayload(
                schemaVersion = schema,
                exportedAtMillis = exportedAt,
                decisions = decisions,
                edits = edits,
                tags = tags,
                wallpaperTags = tagLinks,
                dayNightPairs = pairs,
            ),
        )
    }

    fun tagToEntry(tag: WallpaperTag): BackupTagEntry =
        BackupTagEntry(id = tag.id, name = tag.name, isPreset = tag.isPreset)

    private fun StringBuilder.writeKey(key: String) {
        writeString(key)
        append(':')
    }

    private fun StringBuilder.writeString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch < ' ') {
                        append("\\u%04x".format(ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }
}

/** Compact recursive-descent JSON parser (RFC 8259) with zero external dependencies. */
private class MiniJsonParser(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) error("Unexpected EOF")
        return when (input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> consumeLiteral("true", true)
            'f' -> consumeLiteral("false", false)
            'n' -> consumeLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected char '${input[pos]}' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        expect('{')
        skipWhitespace()
        val map = linkedMapOf<String, Any?>()
        if (peek('}')) { pos++; return map }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek('}') -> { pos++; return map }
                else -> error("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        skipWhitespace()
        val list = mutableListOf<Any?>()
        if (peek(']')) { pos++; return list }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek(']') -> { pos++; return list }
                else -> error("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= input.length) error("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> out.append(esc)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) error("Bad unicode escape")
                            val code = input.substring(pos, pos + 4).toInt(16)
                            out.append(code.toChar())
                            pos += 4
                        }
                        else -> error("Invalid escape \\$esc")
                    }
                }
                else -> out.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = pos
        if (peek('-')) pos++
        while (pos < input.length && input[pos] in '0'..'9') pos++
        var isFloat = false
        if (peek('.')) {
            isFloat = true
            pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (peek('e') || peek('E')) {
            isFloat = true
            pos++
            if (peek('+') || peek('-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val token = input.substring(start, pos)
        return if (isFloat) token.toDouble() else token.toLong()
    }

    private fun consumeLiteral(lit: String, value: Any?): Any? {
        if (!input.startsWith(lit, pos)) error("Expected $lit at $pos")
        pos += lit.length
        return value
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] <= ' ') pos++
    }

    private fun peek(ch: Char): Boolean = pos < input.length && input[pos] == ch

    private fun expect(ch: Char) {
        if (!peek(ch)) error("Expected '$ch' at $pos")
        pos++
    }
}
