package az.pdr.wallaudition.backup

import android.content.Context
import android.net.Uri
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.settings.AppSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates safe offline JSON backup export/import via system document pickers.
 * Validates the file completely before starting an atomic SQLite transaction.
 */
object BackupManager {
    suspend fun exportToUri(context: Context, destUri: Uri): Result<BackupPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rotConfig = AppSettingsStore.getInstance(context).current.rotation
                val payload = WallAuditionDatabase.getInstance(context).exportBackupPayload(rotConfig)
                val json = BackupJsonCodec.encode(payload)
                context.contentResolver.openOutputStream(destUri, "w")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: error("Could not open backup destination")
                payload
            }
        }

    suspend fun readAndValidate(context: Context, srcUri: Uri): BackupDecodeResult =
        withContext(Dispatchers.IO) {
            val raw = runCatching {
                context.contentResolver.openInputStream(srcUri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }.getOrNull() ?: return@withContext BackupDecodeResult.Invalid("Could not read file")
            BackupJsonCodec.decode(raw)
        }

    suspend fun applyImport(
        context: Context,
        payload: BackupPayload,
        replaceExisting: Boolean,
        uriByFingerprint: Map<String, String>,
        subfolderByName: Map<String, Pair<String, String>> = emptyMap(),
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            WallAuditionDatabase.getInstance(context).importBackupPayload(
                payload = payload,
                replaceExisting = replaceExisting,
                uriByFingerprint = uriByFingerprint,
                subfolderByName = subfolderByName,
            )
            payload.rotationConfig?.let { imported ->
                AppSettingsStore.getInstance(context).update { current ->
                    current.copy(rotation = imported.clamped())
                }
            }
            Unit
        }
    }
}
