package az.pdr.wallaudition.live

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.net.Uri
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.editor.EditStore
import az.pdr.wallaudition.editor.EditedWallpaperExporter
import az.pdr.wallaudition.library.LibraryRepository
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.settings.AppSettingsStore
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.DecisionStore
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.sorting.TargetRules
import az.pdr.wallaudition.tags.TagStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SlotMatchSummary(
    val matchCount: Int,
    val missingSingleFile: Boolean = false,
    val previewUri: String = "",
)

data class RotationApplyOutcome(
    val homeApplied: Boolean = false,
    val lockApplied: Boolean = false,
    val homeSkippedSame: Boolean = false,
    val lockSkippedSame: Boolean = false,
    val homeNoMatch: Boolean = false,
    val lockNoMatch: Boolean = false,
    val appliedHomeName: String = "",
    val appliedLockName: String = "",
)

/**
 * Executes static separate Home/Lock wallpaper rotations using SAF directly
 * (including excluded subfolders that aren't stored in the main wallpapers table),
 * honoring rejection filters, saved edits, non-repeating history, and opt-in
 * adaptive top-strip contrast scrim.
 */
object RotationExecutor {
    suspend fun countMatchesForSlot(
        context: Context,
        rule: RotationSlotRule,
        config: RotationConfig,
    ): SlotMatchSummary = withContext(Dispatchers.IO) {
        val db = WallAuditionDatabase.getInstance(context)
        val repository = LibraryRepository(context)
        val decisionsShared = db.loadDecisions(ScreenTarget.SHARED)
        val decisionsTarget = db.loadDecisions(rule.target)
        val tagLinks = db.loadAllWallpaperTags()
        val library = db.loadAllWallpapers()

        if (rule.sourceType == RotationSourceType.SINGLE_IMAGE) {
            if (rule.singleUri.isEmpty()) return@withContext SlotMatchSummary(0)
            val libraryMatch = library.firstOrNull {
                it.uri.toString() == rule.singleUri ||
                    (rule.singleFingerprint.isNotEmpty() && it.fingerprint == rule.singleFingerprint)
            }
            if (libraryMatch != null) {
                return@withContext SlotMatchSummary(
                    matchCount = 1,
                    missingSingleFile = false,
                    previewUri = libraryMatch.uri.toString(),
                )
            }
            val exists = runCatching {
                context.contentResolver.openInputStream(Uri.parse(rule.singleUri))?.use { true } ?: false
            }.getOrDefault(false)
            return@withContext SlotMatchSummary(
                matchCount = if (exists) 1 else 0,
                missingSingleFile = !exists,
                previewUri = if (exists) rule.singleUri else "",
            )
        }

        val candidates = resolveCandidates(
            repository = repository,
            library = library,
            rule = rule,
            decisionsShared = decisionsShared,
            decisionsTarget = decisionsTarget,
            tagLinks = tagLinks,
            excludeRejected = config.excludeRejected,
            keepOnly = config.keepOnly,
        )
        SlotMatchSummary(
            matchCount = candidates.size,
            previewUri = candidates.firstOrNull { it.uriString == rule.lastAppliedUri }?.uriString
                ?: candidates.firstOrNull()?.uriString.orEmpty(),
        )
    }

    suspend fun rotateCurrentPeriod(
        context: Context,
        force: Boolean = false,
        onlyTarget: ScreenTarget? = null,
        applier: WallpaperApplier = SystemWallpaperApplier(context),
    ): RotationApplyOutcome = withContext(Dispatchers.IO) {
        val settings = AppSettingsStore.getInstance(context).current
        val config = settings.rotation
        if (config.mode != RotationMode.STATIC_SCHEDULE && !force) {
            return@withContext RotationApplyOutcome()
        }
        val period = DayNightWindowMath.currentPeriod(
            nowMillis = System.currentTimeMillis(),
            dayStartMinute = config.dayStartMinuteOfDay,
            nightStartMinute = config.nightStartMinuteOfDay,
        )
        rotateForPeriod(
            context = context,
            period = period,
            config = config,
            force = force,
            onlyTarget = onlyTarget,
            applier = applier,
        )
    }

    suspend fun rotateForPeriod(
        context: Context,
        period: RotationPeriod,
        config: RotationConfig,
        force: Boolean,
        onlyTarget: ScreenTarget? = null,
        applier: WallpaperApplier = SystemWallpaperApplier(context),
    ): RotationApplyOutcome = withContext(Dispatchers.IO) {
        val db = WallAuditionDatabase.getInstance(context)
        val repository = LibraryRepository(context)
        val decisionStore = DecisionStore(context)
        val editStore = EditStore(context)
        val tagStore = TagStore(context)

        val rules = db.loadAllRotationSlots()
        val library = db.loadAllWallpapers()
        val sharedDecisions = decisionStore.loadDecisions(ScreenTarget.SHARED)
        val homeDecisions = decisionStore.loadDecisions(ScreenTarget.HOME)
        val lockDecisions = decisionStore.loadDecisions(ScreenTarget.LOCK)
        val sharedEdits = editStore.loadAll(ScreenTarget.SHARED)
        val homeEdits = editStore.loadAll(ScreenTarget.HOME)
        val lockEdits = editStore.loadAll(ScreenTarget.LOCK)
        val tagLinks = tagStore.loadAllAssignments()

        val metrics = context.resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(360)
        val screenH = metrics.heightPixels.coerceAtLeast(640)

        var homeApplied = false
        var lockApplied = false
        var homeSkipped = false
        var lockSkipped = false
        var homeNoMatch = false
        var lockNoMatch = false
        var homeName = ""
        var lockName = ""

        val targets = when (onlyTarget) {
            ScreenTarget.HOME -> listOf(ScreenTarget.HOME)
            ScreenTarget.LOCK -> listOf(ScreenTarget.LOCK)
            else -> listOf(ScreenTarget.HOME, ScreenTarget.LOCK)
        }

        // Cache chosen Home pick if Lock follows Home on the same pass so both show the same image.
        var homeChosen: RotationCandidate? = null
        var homeEffectiveRuleKey: String? = null

        for (target in targets) {
            val effectiveRule = RotationPicker.effectiveRule(
                target = target,
                period = period,
                rules = rules,
                mergeHomeAndLock = config.mergeHomeAndLock,
            )
            val ownRule = rules[RotationPicker.slotKey(target, period)]
                ?: RotationSlotRule(target, period)
            val followingHome = target == ScreenTarget.LOCK &&
                (config.mergeHomeAndLock || ownRule.sourceType == RotationSourceType.FOLLOW_HOME)

            val picked: RotationPickResult? = if (followingHome && homeChosen != null && homeEffectiveRuleKey == effectiveRule.slotKey) {
                RotationPickResult(homeChosen, ownRule.recentHistory)
            } else {
                val targetDecs = if (target == ScreenTarget.LOCK && !followingHome) lockDecisions else homeDecisions
                val candidates = resolveCandidates(
                    repository = repository,
                    library = library,
                    rule = effectiveRule,
                    decisionsShared = sharedDecisions,
                    decisionsTarget = targetDecs,
                    tagLinks = tagLinks,
                    excludeRejected = config.excludeRejected,
                    keepOnly = config.keepOnly,
                )
                RotationPicker.pickNext(
                    candidates = candidates,
                    order = config.order,
                    lastAppliedUri = ownRule.lastAppliedUri,
                    recentHistory = ownRule.recentHistory,
                )
            }

            if (picked == null) {
                if (target == ScreenTarget.HOME) homeNoMatch = true else lockNoMatch = true
                continue
            }

            val candidate = picked.candidate
            if (target == ScreenTarget.HOME) {
                homeChosen = candidate
                homeEffectiveRuleKey = effectiveRule.slotKey
            }

            val edit = if (config.applySavedEdits && candidate.fingerprint.isNotEmpty()) {
                val targetEdits = if (target == ScreenTarget.LOCK) lockEdits else homeEdits
                TargetRules.resolveEdit(
                    fingerprint = candidate.fingerprint,
                    target = target,
                    targetEdits = targetEdits,
                    sharedEdits = sharedEdits,
                ).edit
            } else {
                EditState()
            }
            val editSig = "${edit.scale}:${edit.offsetX}:${edit.offsetY}:${edit.dim}:${edit.blur}"
            val provisionalSig = RotationPicker.buildApplySignature(
                uriString = candidate.uriString,
                editSignature = editSig,
                scrimApplied = config.autoTopContrast,
            )

            if (!force && ownRule.lastAppliedSignature == provisionalSig) {
                if (target == ScreenTarget.HOME) {
                    homeSkipped = true
                    homeName = candidate.name
                } else {
                    lockSkipped = true
                    lockName = candidate.name
                }
                continue
            }

            val rendered = EditedWallpaperExporter.renderEditedBitmap(
                context = context,
                uri = Uri.parse(candidate.uriString),
                width = screenW,
                height = screenH,
                edit = CropMath.clamp(edit),
            )
            if (rendered == null) {
                if (target == ScreenTarget.HOME) homeNoMatch = true else lockNoMatch = true
                continue
            }

            val scrimDrawn = if (config.autoTopContrast) {
                val stats = TopStripBitmapHelper.computeStats(rendered)
                if (stats.needsAdaptiveScrim) {
                    TopStripBitmapHelper.drawAdaptiveTopScrim(Canvas(rendered))
                    true
                } else {
                    false
                }
            } else {
                false
            }

            val flag = if (target == ScreenTarget.LOCK) {
                WallpaperManager.FLAG_LOCK
            } else {
                WallpaperManager.FLAG_SYSTEM
            }
            val ok = try {
                applier.apply(rendered, flag)
            } finally {
                rendered.recycle()
            }

            if (ok) {
                val finalSig = RotationPicker.buildApplySignature(
                    uriString = candidate.uriString,
                    editSignature = editSig,
                    scrimApplied = scrimDrawn,
                )
                val updated = ownRule.copy(
                    lastAppliedUri = candidate.uriString,
                    lastAppliedSignature = finalSig,
                    recentHistory = picked.updatedHistory,
                )
                db.saveRotationSlot(updated)
                if (target == ScreenTarget.HOME) {
                    homeApplied = true
                    homeName = candidate.name
                } else {
                    lockApplied = true
                    lockName = candidate.name
                }
            }
        }

        RotationApplyOutcome(
            homeApplied = homeApplied,
            lockApplied = lockApplied,
            homeSkippedSame = homeSkipped,
            lockSkippedSame = lockSkipped,
            homeNoMatch = homeNoMatch,
            lockNoMatch = lockNoMatch,
            appliedHomeName = homeName,
            appliedLockName = lockName,
        )
    }

    /** Picks a single candidate URI for LIVE_SHARED mode from the Home rule for the given period. */
    suspend fun resolveLiveSharedCandidate(
        context: Context,
        period: RotationPeriod,
        config: RotationConfig,
    ): RotationCandidate? = withContext(Dispatchers.IO) {
        val db = WallAuditionDatabase.getInstance(context)
        val rules = db.loadAllRotationSlots()
        val homeRule = rules[RotationPicker.slotKey(ScreenTarget.HOME, period)]
            ?: return@withContext null
        val library = db.loadAllWallpapers()
        val candidates = resolveCandidates(
            repository = LibraryRepository(context),
            library = library,
            rule = homeRule,
            decisionsShared = db.loadDecisions(ScreenTarget.SHARED),
            decisionsTarget = db.loadDecisions(ScreenTarget.HOME),
            tagLinks = db.loadAllWallpaperTags(),
            excludeRejected = config.excludeRejected,
            keepOnly = config.keepOnly,
        )
        candidates.firstOrNull { it.uriString == homeRule.lastAppliedUri }
            ?: candidates.firstOrNull()
    }

    private suspend fun resolveCandidates(
        repository: LibraryRepository,
        library: List<Wallpaper>,
        rule: RotationSlotRule,
        decisionsShared: Map<String, Decision>,
        decisionsTarget: Map<String, Decision>,
        tagLinks: Map<String, Set<String>>,
        excludeRejected: Boolean,
        keepOnly: Boolean,
    ): List<RotationCandidate> {
        fun toCandidate(wp: Wallpaper): RotationCandidate {
            val dec = TargetRules.resolveDecision(
                fingerprint = wp.fingerprint,
                target = rule.target,
                targetDecisions = decisionsTarget,
                sharedDecisions = decisionsShared,
            ).decision
            val tags = if (wp.fingerprint.isEmpty()) emptySet() else tagLinks[wp.fingerprint].orEmpty()
            return RotationCandidate(
                uriString = wp.uri.toString(),
                fingerprint = wp.fingerprint,
                name = wp.name,
                decision = dec,
                tagIds = tags,
            )
        }

        return when (rule.sourceType) {
            RotationSourceType.SUBFOLDER -> {
                if (rule.subfolderRootUri.isEmpty() || rule.subfolderId.isEmpty()) {
                    emptyList()
                } else {
                    val scanned = repository.scanSubfolderImages(
                        rootUri = Uri.parse(rule.subfolderRootUri),
                        subfolderId = rule.subfolderId,
                    )
                    RotationPicker.applyProtectionFilters(
                        candidates = scanned.map(::toCandidate),
                        excludeRejected = excludeRejected,
                        keepOnly = keepOnly,
                    )
                }
            }
            RotationSourceType.SINGLE_IMAGE,
            RotationSourceType.TAGS -> {
                val mapped = library.map(::toCandidate)
                RotationPicker.filterLibraryCandidates(
                    rule = rule,
                    libraryCandidates = mapped,
                    excludeRejected = excludeRejected,
                    keepOnly = keepOnly,
                )
            }
            RotationSourceType.FOLLOW_HOME -> emptyList()
        }
    }
}
