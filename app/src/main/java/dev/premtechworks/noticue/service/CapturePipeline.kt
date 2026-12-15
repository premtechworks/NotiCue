package dev.premtechworks.noticue.service

import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.core.clipboard.OtpClipboardWriter
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.repository.NotificationRepository
import dev.premtechworks.noticue.domain.rules.RuleEngine
import dev.premtechworks.noticue.domain.rules.RuleEvaluationInput
import dev.premtechworks.noticue.domain.rules.RuleEvaluationSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference

/**
 * Observable engine diagnostics (DESIGN.md D-19, §11; PR-11: counts and timestamps only, never content).
 */
data class EngineDiagnostics(
    val isListenerConnected: Boolean = false,
    val droppedEvents: Int = 0,
    val lastCapturedAt: Long? = null,
    val lastWriteErrorCode: String? = null,
)

sealed interface CaptureEvent {
    data class Posted(val snapshot: RawNotificationSnapshot) : CaptureEvent
    data class Removed(val sbnKey: String, val reason: Int) : CaptureEvent
    data class ScanActiveShade(val targetPackages: Set<String>?) : CaptureEvent
    data class ReleaseSnoozed(val targetPackages: Set<String>?) : CaptureEvent
}

interface ShadeSuppressor {
    /** Cancels a standard clearable (or Android 14+ dismissible ongoing) notification from the shade. */
    fun cancel(sbnKey: String): Boolean

    /**
     * Snoozes a persistent/ongoing notification for [durationMillis] (API 26+).
     * Returns true if the snooze call succeeded without throwing.
     */
    fun snooze(sbnKey: String, durationMillis: Long): Boolean

    /**
     * Checks whether [sbnKey] is still present in activeNotifications after a suppression attempt.
     * Returns null if listener state is unavailable.
     */
    fun isStillActive(sbnKey: String): Boolean?

    /**
     * Returns snapshots of currently active notifications in the shade for startup/rule-change sweeps.
     */
    fun activeSnapshots(): List<RawNotificationSnapshot> = emptyList()

    /**
     * Returns snapshots of notifications currently held in Android's system snooze queue (API 26+).
     */
    fun snoozedSnapshots(): List<RawNotificationSnapshot> = emptyList()

    /**
     * Checks whether [sbnKey] is still held in Android's system snooze queue (API 26+).
     */
    fun isSnoozed(sbnKey: String): Boolean? = null
}

/**
 * Bounded, sequential background pipeline decoupling NotificationListenerService main-thread
 * callbacks from deterministic rule evaluation, Room + Keystore AES-GCM writes, and shade suppression
 * (SPEC.md F-01, F-02, F-03, F-05, F-06, F-07, F-19, F-20, F-21, F-44; DESIGN.md §7.2).
 */
class CapturePipeline(
    private val repository: NotificationRepository,
    private val settingsRepository: SettingsRepository,
    private val extractor: NotificationExtractor,
    private val ruleEngine: RuleEngine,
    private val otpClipboardWriter: OtpClipboardWriter = OtpClipboardWriter { false },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val verifyDelayMillis: Long = SNOOZE_VERIFY_DELAY_MS,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    // Bounded in-memory queue (capacity 256, DESIGN.md §7.2). Cleared automatically on process death (PR-02).
    private val eventChannel = Channel<CaptureEvent>(
        capacity = CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )

    // Keys explicitly cancelled or snoozed by NotiCue's own suppression rules (F-06 AC-06.2, F-20).
    private val selfCancelledKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val shadeSuppressorRef = AtomicReference<ShadeSuppressor?>(null)

    private val _diagnostics = MutableStateFlow(EngineDiagnostics())
    val diagnostics: StateFlow<EngineDiagnostics> = _diagnostics.asStateFlow()

    init {
        scope.launch {
            for (event in eventChannel) {
                processEvent(event)
            }
        }
    }

    fun onListenerConnected(suppressor: ShadeSuppressor) {
        shadeSuppressorRef.set(suppressor)
        _diagnostics.update { it.copy(isListenerConnected = true) }
        NotiCueLog.d(TAG, "Listener connected")
    }

    fun onListenerDisconnected() {
        shadeSuppressorRef.set(null)
        _diagnostics.update { it.copy(isListenerConnected = false) }
        NotiCueLog.d(TAG, "Listener disconnected")
    }

    fun markSelfCancelled(sbnKey: String) {
        selfCancelledKeys.add(sbnKey)
    }

    fun clearLastError() {
        _diagnostics.update { it.copy(lastWriteErrorCode = null) }
    }

    fun resetDiagnostics() {
        selfCancelledKeys.clear()
        _diagnostics.update {
            it.copy(
                droppedEvents = 0,
                lastCapturedAt = null,
                lastWriteErrorCode = null,
            )
        }
    }

    fun enqueuePosted(snapshot: RawNotificationSnapshot) {
        enqueue(CaptureEvent.Posted(snapshot))
    }

    fun enqueueRemoved(sbnKey: String, reason: Int) {
        enqueue(CaptureEvent.Removed(sbnKey, reason))
    }

    /**
     * Scans currently active notifications in the system shade and suppresses any matching
     * suppressed-app rules. When [targetPackages] is non-null (triggered on an app-rule toggle),
     * only those packages are swept from the shade and existing stored records are never altered
     * (SPEC.md F-21 AC-21.5).
     */
    fun enqueueActiveShadeScan(targetPackages: Set<String>? = null) {
        enqueue(CaptureEvent.ScanActiveShade(targetPackages))
    }

    /**
     * Releases notifications held in Android's system SnoozeHelper (persisted across reboots and
     * listener disconnects) for apps that are allowed/excluded, blank-text custom-view widgets,
     * or all snoozed notifications when capture is turned off.
     */
    fun enqueueReleaseSnoozed(targetPackages: Set<String>? = null) {
        enqueue(CaptureEvent.ReleaseSnoozed(targetPackages))
    }

    private fun enqueue(event: CaptureEvent) {
        val result = eventChannel.trySend(event)
        if (result.isFailure) {
            eventChannel.tryReceive()
            eventChannel.trySend(event)
            _diagnostics.update { it.copy(droppedEvents = it.droppedEvents + 1) }
            NotiCueLog.w(TAG, "Capture queue overflow; dropped oldest event")
        }
    }

    private suspend fun processEvent(event: CaptureEvent) {
        when (event) {
            is CaptureEvent.Posted -> handlePosted(event.snapshot)
            is CaptureEvent.Removed -> handleRemoved(event.sbnKey, event.reason)
            is CaptureEvent.ScanActiveShade -> handleActiveShadeScan(event.targetPackages)
            is CaptureEvent.ReleaseSnoozed -> handleReleaseSnoozed(event.targetPackages)
        }
    }

    private suspend fun handlePosted(snapshot: RawNotificationSnapshot) {
        try {
            val settings = settingsRepository.settingsFlow.first()
            if (!settings.onboardingCompleted || !settings.captureEnabled) {
                return
            }

            val existingProfile = repository.getAppProfile(snapshot.packageName)

            // F-02 AC-02.2: Never create history records for notifications with no user-visible
            // text, and NEVER snooze or cancel persistent blank-text custom-view widgets (such as
            // shortcut bars). Only clearable empty group-summary shells from suppressed apps are
            // cancelled so orphaned group headers do not linger in the shade.
            if (!snapshot.hasUserVisibleText) {
                if (shouldSuppressBlankSnapshot(snapshot, isAppSuppressed = existingProfile?.isSuppressed == true)) {
                    val suppressor = shadeSuppressorRef.get()
                    if (suppressor != null) {
                        suppressInShade(
                            suppressor = suppressor,
                            sbnKey = snapshot.sbnKey,
                            useSnooze = false,
                            recordId = null,
                            fallbackRules = emptyList(),
                        )
                    }
                }
                return
            }

            val baseDraft = extractor.toDraft(snapshot)

            // Step 4 & 5 (DESIGN.md §7.2): Deterministic rule tagging and suppression decision.
            val evaluation = ruleEngine.evaluate(
                input = RuleEvaluationInput(
                    packageName = snapshot.packageName,
                    title = baseDraft.title,
                    body = baseDraft.body,
                    platformCategory = snapshot.platformCategory,
                    isGroupSummary = snapshot.isGroupSummary,
                    isGroupConversation = snapshot.isGroupConversation,
                    distinctSenderCount = snapshot.distinctSenderCount,
                    isClearable = snapshot.isClearable,
                    isAppSuppressed = existingProfile?.isSuppressed ?: false,
                    isContentCategory = existingProfile?.isContent ?: baseDraft.isContentCategory,
                    isPersistent = snapshot.isPersistent,
                ),
                settings = RuleEvaluationSettings(
                    hideGroupChats = settings.hideGroupChats,
                    hidePromotions = settings.hidePromotions,
                    hideContent = settings.hideContent,
                ),
            )

            val enrichedDraft = baseDraft.copy(
                hiddenFromShade = evaluation.shouldSuppressInShade,
                hideReason = evaluation.hideReason,
                otpCode = evaluation.extractedOtpCode,
                tags = evaluation.tags,
                matchedRuleIds = evaluation.matchedRuleIds,
            )

            // Step 6 (DESIGN.md §7.2): Persist BEFORE cancel/snooze so suppressed alerts are never lost.
            // Step 8 (F-08 AC-08.2): Enforce configured history limit immediately when enabled.
            val now = System.currentTimeMillis()
            val effectiveLimit = if (settings.historyLimitEnabled) settings.historyLimit else null
            val recordId = repository.recordPosted(
                draft = enrichedDraft,
                nowMillis = now,
                historyLimit = effectiveLimit,
            )

            // Step 7 (F-20, F-06 AC-06.2): Suppress from system shade.
            // Standard clearable alerts use cancelNotification(); persistent/ongoing alerts use
            // a multi-step snooze (24h -> 2h) + Android 14+ cancelNotification() fallback.
            if (evaluation.shouldSuppressInShade) {
                val suppressor = shadeSuppressorRef.get()
                if (suppressor != null) {
                    val fallbackRules = buildList {
                        addAll(evaluation.matchedRuleIds.filterNot { it in RuleEngine.SUPPRESSION_RULE_IDS })
                        if (RuleEngine.RULE_ONGOING_NOT_CANCELLED !in this) {
                            add(RuleEngine.RULE_ONGOING_NOT_CANCELLED)
                        }
                    }
                    suppressInShade(
                        suppressor = suppressor,
                        sbnKey = snapshot.sbnKey,
                        useSnooze = evaluation.useSnooze,
                        recordId = recordId,
                        fallbackRules = fallbackRules,
                    )

                    // Also clean up any orphaned blank-text group summary shell for the same
                    // suppressed app/group so empty summary headers don't linger in the shade.
                    if (existingProfile?.isSuppressed == true) {
                        suppressOrphanedGroupSummaries(suppressor, snapshot)
                    }
                }
            }

            // Step 8 (F-28, PR-12): Opt-in automatic OTP copy when both Assistant and Auto-copy are ON.
            if (OtpClipboardHelper.shouldAutoCopy(
                    assistantEnabled = settings.assistantEnabled,
                    autoCopyOtp = settings.autoCopyOtp,
                    rawOtpCode = enrichedDraft.otpCode,
                )
            ) {
                val digits = OtpClipboardHelper.extractDigitsOnly(enrichedDraft.otpCode)
                if (digits != null) {
                    runCatching { otpClipboardWriter.copyOtpDigits(digits) }
                }
            }

            _diagnostics.update {
                it.copy(
                    lastCapturedAt = now,
                    lastWriteErrorCode = null,
                )
            }
        } catch (_: Exception) {
            // F-05 AC-05.3 / F-44 / PR-11: Never crash listener, never log notification content.
            NotiCueLog.w(TAG, "Database write failure during capture")
            _diagnostics.update { it.copy(lastWriteErrorCode = ERROR_DB_WRITE) }
        }
    }

    private suspend fun handleActiveShadeScan(targetPackages: Set<String>?) {
        try {
            val settings = settingsRepository.settingsFlow.first()
            if (!settings.onboardingCompleted || !settings.captureEnabled) {
                return
            }
            val suppressor = shadeSuppressorRef.get() ?: return
            val snapshots = runCatching { suppressor.activeSnapshots() }.getOrDefault(emptyList())
            for (snapshot in snapshots) {
                if (targetPackages != null && snapshot.packageName !in targetPackages) continue
                val existingProfile = repository.getAppProfile(snapshot.packageName)
                if (existingProfile?.isSuppressed != true) continue

                if (!snapshot.hasUserVisibleText) {
                    if (shouldSuppressBlankSnapshot(snapshot, isAppSuppressed = true)) {
                        suppressInShade(
                            suppressor = suppressor,
                            sbnKey = snapshot.sbnKey,
                            useSnooze = false,
                            recordId = null,
                            fallbackRules = emptyList(),
                        )
                    }
                    continue
                }

                val isPersistentOrNonClearable = snapshot.isPersistent || !snapshot.isClearable
                if (RuleEngine.isProtectedSystemAlert(
                        packageName = snapshot.packageName,
                        platformCategory = snapshot.platformCategory,
                        isPersistent = isPersistentOrNonClearable,
                    )
                ) {
                    continue
                }

                // On listener connect/reconnect (targetPackages == null), persist/deduplicate
                // active persistent notifications with text through handlePosted; for non-persistent
                // already-active alerts or rule-toggle sweeps (F-21 AC-21.5), suppress directly
                // in the shade without mutating historical DB rows.
                if (targetPackages == null && snapshot.isPersistent) {
                    handlePosted(snapshot)
                } else {
                    suppressInShade(
                        suppressor = suppressor,
                        sbnKey = snapshot.sbnKey,
                        useSnooze = isPersistentOrNonClearable,
                        recordId = null,
                        fallbackRules = emptyList(),
                    )
                }
            }
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Active shade scan skipped")
        }
    }

    private suspend fun handleReleaseSnoozed(targetPackages: Set<String>?) {
        try {
            val settings = settingsRepository.settingsFlow.first()
            val captureActive = settings.onboardingCompleted && settings.captureEnabled
            val suppressor = shadeSuppressorRef.get() ?: return
            val snoozed = runCatching { suppressor.snoozedSnapshots() }.getOrDefault(emptyList())
            for (snapshot in snoozed) {
                if (targetPackages != null && snapshot.packageName !in targetPackages) continue
                val isAppSuppressed = repository.getAppProfile(snapshot.packageName)?.isSuppressed == true
                val shouldRelease = when {
                    !captureActive -> true
                    !isAppSuppressed -> true
                    !snapshot.hasUserVisibleText -> true
                    else -> false
                }
                if (!shouldRelease) continue

                val key = snapshot.sbnKey
                scope.launch {
                    executeReleaseSnoozed(
                        suppressor = suppressor,
                        sbnKey = key,
                        verifyDelayMillis = verifyDelayMillis,
                    )
                }
            }
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Release snoozed scan skipped")
        }
    }

    private fun suppressInShade(
        suppressor: ShadeSuppressor,
        sbnKey: String,
        useSnooze: Boolean,
        recordId: Long?,
        fallbackRules: List<String>,
    ) {
        markSelfCancelled(sbnKey)
        if (!useSnooze) {
            val cancelled = runCatching { suppressor.cancel(sbnKey) }.getOrDefault(false)
            if (!cancelled) {
                selfCancelledKeys.remove(sbnKey)
            }
            return
        }

        // Launch multi-step persistent suppression asynchronously so the sequential capture queue
        // is never stalled while verifying whether the OEM/OS hid the notification.
        scope.launch {
            val hidden = executePersistentSuppression(
                suppressor = suppressor,
                sbnKey = sbnKey,
                verifyDelayMillis = verifyDelayMillis,
            )
            if (!hidden) {
                selfCancelledKeys.remove(sbnKey)
                if (recordId != null) {
                    runCatching {
                        repository.markOngoingCannotHide(recordId, fallbackRules)
                    }
                }
            }
        }
    }

    private fun suppressOrphanedGroupSummaries(
        suppressor: ShadeSuppressor,
        suppressedChild: RawNotificationSnapshot,
    ) {
        val active = runCatching { suppressor.activeSnapshots() }.getOrDefault(emptyList())
        for (candidate in active) {
            if (candidate.sbnKey == suppressedChild.sbnKey) continue
            if (candidate.packageName != suppressedChild.packageName) continue
            if (!candidate.isGroupSummary) continue
            val sameGroup = suppressedChild.groupKey == null ||
                candidate.groupKey == null ||
                candidate.groupKey == suppressedChild.groupKey
            if (!sameGroup) continue
            val isPersistentOrNonClearable = candidate.isPersistent || !candidate.isClearable
            if (!candidate.hasUserVisibleText && isPersistentOrNonClearable) continue
            if (RuleEngine.isProtectedSystemAlert(
                    packageName = candidate.packageName,
                    platformCategory = candidate.platformCategory,
                    isPersistent = isPersistentOrNonClearable,
                )
            ) {
                continue
            }
            suppressInShade(
                suppressor = suppressor,
                sbnKey = candidate.sbnKey,
                useSnooze = isPersistentOrNonClearable,
                recordId = null,
                fallbackRules = emptyList(),
            )
        }
    }

    private suspend fun handleRemoved(sbnKey: String, reason: Int) {
        try {
            // F-06 AC-06.2: Keep NotiCue-suppressed (cancelled or snoozed) records ACTIVE + hidden.
            val wasSelfCancelled = selfCancelledKeys.remove(sbnKey)
            if (wasSelfCancelled || reason == REASON_SNOOZED) {
                return
            }

            repository.recordExternalRemoval(
                sbnKey = sbnKey,
                removedReason = reason,
            )
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Database update failure during removal")
            _diagnostics.update { it.copy(lastWriteErrorCode = ERROR_DB_WRITE) }
        }
    }

    companion object {
        private const val TAG = "CapturePipeline"
        private const val CHANNEL_CAPACITY = 256
        const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L // 24 hours
        const val FALLBACK_SNOOZE_DURATION_MS = 2L * 60L * 60L * 1000L // 2 hours (standard OEM bucket)
        const val UNSNOOZE_DURATION_MS = 100L // Near-immediate wake for OS-snoozed alerts
        private const val SNOOZE_VERIFY_DELAY_MS = 400L
        /** Matches NotificationListenerService.REASON_SNOOZED (API 26+). */
        private const val REASON_SNOOZED = 18
        const val ERROR_DB_WRITE = "E-DB-WRITE"

        /**
         * Blank-text notifications (e.g. custom RemoteViews shortcut bars like Notification
         * Shortcuts) are interactive shade utilities and MUST NOT be suppressed or snoozed.
         * Only clearable, non-persistent empty group-summary shells from suppressed apps may
         * be cancelled so orphaned group headers do not linger after child alerts are hidden.
         */
        internal fun shouldSuppressBlankSnapshot(
            snapshot: RawNotificationSnapshot,
            isAppSuppressed: Boolean,
        ): Boolean {
            if (!isAppSuppressed || snapshot.hasUserVisibleText) return false
            if (!snapshot.isGroupSummary) return false
            if (snapshot.isPersistent || !snapshot.isClearable) return false
            return !RuleEngine.isProtectedSystemAlert(
                packageName = snapshot.packageName,
                platformCategory = snapshot.platformCategory,
                isPersistent = false,
            )
        }

        /**
         * Releases a notification trapped in Android's system SnoozeHelper (which persists across
         * reboots and listener disconnects):
         * 1. First attempts a near-immediate [UNSNOOZE_DURATION_MS] snooze update so builds that
         *    support timer shortening wake and repost the notification directly.
         * 2. If the notification remains in [ShadeSuppressor.isSnoozed], calls [ShadeSuppressor.cancel]
         *    so Android clears its persisted SnoozeHelper policy entry and stops swallowing the
         *    app's notification on repost or reboot.
         */
        internal suspend fun executeReleaseSnoozed(
            suppressor: ShadeSuppressor,
            sbnKey: String,
            verifyDelayMillis: Long = SNOOZE_VERIFY_DELAY_MS,
        ): Boolean {
            val shortened = runCatching {
                suppressor.snooze(sbnKey, UNSNOOZE_DURATION_MS)
            }.getOrDefault(false)
            if (shortened) {
                if (verifyDelayMillis > 0L) {
                    delay(verifyDelayMillis)
                }
                if (runCatching { suppressor.isSnoozed(sbnKey) }.getOrNull() == false) {
                    return true
                }
            }
            val cleared = runCatching { suppressor.cancel(sbnKey) }.getOrDefault(false)
            if (!cleared) return false
            if (verifyDelayMillis > 0L) {
                delay(verifyDelayMillis)
            }
            return runCatching { suppressor.isSnoozed(sbnKey) }.getOrNull() != true
        }

        /**
         * Multi-step persistent/ongoing notification suppression strategy:
         * 1. Try 24-hour snoozeNotification().
         * 2. If rejected or still active (common on OEM ROMs capping snooze duration), retry with
         *    standard 2-hour snoozeNotification().
         * 3. If still active (e.g. system snoozing disabled on Android 14+ where third-party
         *    foreground-service notifications are dismissible), fall back to cancelNotification().
         *
         * Returns true if any step removed the notification from activeNotifications (or succeeded
         * when activeNotifications verification is unavailable).
         */
        internal suspend fun executePersistentSuppression(
            suppressor: ShadeSuppressor,
            sbnKey: String,
            verifyDelayMillis: Long = SNOOZE_VERIFY_DELAY_MS,
        ): Boolean {
            if (attemptAndVerify(verifyDelayMillis, suppressor, sbnKey) {
                    suppressor.snooze(sbnKey, SNOOZE_DURATION_MS)
                }
            ) {
                return true
            }
            if (attemptAndVerify(verifyDelayMillis, suppressor, sbnKey) {
                    suppressor.snooze(sbnKey, FALLBACK_SNOOZE_DURATION_MS)
                }
            ) {
                return true
            }
            return attemptAndVerify(verifyDelayMillis, suppressor, sbnKey) {
                suppressor.cancel(sbnKey)
            }
        }

        private suspend fun attemptAndVerify(
            verifyDelayMillis: Long,
            suppressor: ShadeSuppressor,
            sbnKey: String,
            action: () -> Boolean,
        ): Boolean {
            val invoked = runCatching { action() }.getOrDefault(false)
            if (!invoked) return false
            if (verifyDelayMillis > 0L) {
                delay(verifyDelayMillis)
            }
            return runCatching { suppressor.isStillActive(sbnKey) }.getOrNull() != true
        }
    }
}
