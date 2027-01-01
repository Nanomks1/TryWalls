package az.pdr.wallaudition.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.library.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ultra-light background analyzer (2 workers, <= 64px single-pass decode):
 * - Reads EXIF rotation first so Portrait/Landscape and top-strip contrast
 *   always reflect how the wallpaper actually displays on the phone.
 * - Extracts brightness, color family, top contrast + suggested dim, dHash,
 *   variance, and quality check from ONE tiny thumbnail decode.
 * - Flushes to SQLite in small batches keyed by URI + (sizeBytes, lastModified).
 */
class ImageAnalyzer(context: Context) {
    private val appContext = context.applicationContext
    private val db = WallAuditionDatabase.getInstance(appContext)

    suspend fun loadCachedAnalysis(): Map<String, WallAuditionDatabase.CachedAnalysis> =
        withContext(Dispatchers.IO) {
            db.loadAllAnalysis(WallpaperAnalysis.CURRENT_VERSION)
        }

    suspend fun analyzePending(
        pending: List<Wallpaper>,
        screenWidth: Int,
        screenHeight: Int,
        onBatchAnalyzed: (batch: Map<String, WallpaperAnalysis>, doneCount: Int, totalCount: Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (pending.isEmpty()) return@withContext
        val total = pending.size
        val semaphore = Semaphore(ANALYSIS_PARALLELISM)
        val bufferLock = Mutex()
        val dbBuffer = mutableListOf<Pair<Wallpaper, WallpaperAnalysis>>()
        val uiBuffer = mutableMapOf<String, WallpaperAnalysis>()
        var doneCount = 0

        coroutineScope {
            pending.map { item ->
                async {
                    semaphore.withPermit {
                        val result = analyzeOne(item.uri, screenWidth, screenHeight)
                        var flushDb: List<Pair<Wallpaper, WallpaperAnalysis>>? = null
                        var flushUi: Map<String, WallpaperAnalysis>? = null
                        var flushDone = 0
                        bufferLock.withLock {
                            doneCount++
                            if (result != null) {
                                dbBuffer.add(item to result)
                                uiBuffer[item.uri.toString()] = result
                            }
                            if (dbBuffer.size >= BATCH_SIZE || doneCount == total) {
                                flushDb = dbBuffer.toList()
                                flushUi = uiBuffer.toMap()
                                dbBuffer.clear()
                                uiBuffer.clear()
                                flushDone = doneCount
                            }
                        }
                        val readyDb = flushDb
                        val readyUi = flushUi
                        if (readyDb != null && readyUi != null) {
                            db.saveAnalysisBatch(readyDb)
                            withContext(Dispatchers.Main) {
                                onBatchAnalyzed(readyUi, flushDone, total)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun analyzeOne(
        uri: Uri,
        screenWidth: Int,
        screenHeight: Int,
    ): WallpaperAnalysis? {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val ok = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }.isSuccess
        if (!ok || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val exifDeg = readExifRotation(uri)
        val (correctedW, correctedH) = ImageMetrics.correctedDimensions(
            rawWidth = bounds.outWidth,
            rawHeight = bounds.outHeight,
            exifDegrees = exifDeg,
        )

        val longestRaw = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longestRaw / (sample * 2) >= TARGET_SAMPLE_SIDE) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return null

        val scaled = scaleToMaxSide(decoded, TARGET_SAMPLE_SIDE)
        if (scaled !== decoded) decoded.recycle()

        val oriented = if (exifDeg != 0) {
            val matrix = Matrix().apply { postRotate(exifDeg.toFloat()) }
            Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true).also {
                if (it !== scaled) scaled.recycle()
            }
        } else {
            scaled
        }

        return try {
            val w = oriented.width
            val h = oriented.height
            val pixels = IntArray(w * h)
            oriented.getPixels(pixels, 0, w, 0, 0, w, h)
            ImageMetrics.analyzePixels(
                uriString = uri.toString(),
                argbPixels = pixels,
                sampleW = w,
                sampleH = h,
                correctedWidth = correctedW,
                correctedHeight = correctedH,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
            )
        } finally {
            oriented.recycle()
        }
    }

    private fun scaleToMaxSide(source: Bitmap, maxSide: Int): Bitmap {
        val longest = max(source.width, source.height).coerceAtLeast(1)
        if (longest <= maxSide) return source
        val ratio = maxSide.toFloat() / longest.toFloat()
        val w = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (source.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun readExifRotation(uri: Uri): Int {
        val orientation = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }

    private companion object {
        const val ANALYSIS_PARALLELISM = 2
        const val BATCH_SIZE = 20
        const val TARGET_SAMPLE_SIDE = 64
    }
}
