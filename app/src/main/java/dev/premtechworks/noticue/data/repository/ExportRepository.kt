package dev.premtechworks.noticue.data.repository

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import dev.premtechworks.noticue.core.crypto.BackupDecryptResult
import dev.premtechworks.noticue.core.crypto.BackupEnvelopeCrypto
import dev.premtechworks.noticue.core.crypto.BackupHeaderInspection
import dev.premtechworks.noticue.core.crypto.FieldCipher
import dev.premtechworks.noticue.core.logging.NotiCueLog
import dev.premtechworks.noticue.data.db.AppGroupEntity
import dev.premtechworks.noticue.data.db.AppGroupMembershipEntity
import dev.premtechworks.noticue.data.db.AppProfileEntity
import dev.premtechworks.noticue.data.db.NotificationRecordEntity
import dev.premtechworks.noticue.data.db.ReminderEntity
import dev.premtechworks.noticue.data.db.ResettableDatabaseManager
import dev.premtechworks.noticue.data.preferences.AppPalette
import dev.premtechworks.noticue.data.preferences.SettingsRepository
import dev.premtechworks.noticue.data.preferences.ThemeMode
import dev.premtechworks.noticue.data.preferences.UserSettings
import dev.premtechworks.noticue.domain.export.ExportAppProfileData
import dev.premtechworks.noticue.domain.export.ExportEnvelope
import dev.premtechworks.noticue.domain.export.ExportGroupData
import dev.premtechworks.noticue.domain.export.ExportNotificationRecordData
import dev.premtechworks.noticue.domain.export.ExportPayloadCodec
import dev.premtechworks.noticue.domain.export.ExportPayloadData
import dev.premtechworks.noticue.domain.export.ExportPayloadValidation
import dev.premtechworks.noticue.domain.export.ExportReminderData
import dev.premtechworks.noticue.domain.export.ExportRestoreCounts
import dev.premtechworks.noticue.domain.export.ExportSettingsData
import dev.premtechworks.noticue.domain.reminders.DigestIntervalType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.Arrays

enum class ExportWorkPhase {
    ENCRYPTING,
    WRITING_FILE,
}

data class FallbackBackupFile(
    val uri: Uri,
    val displayName: String,
    val locationLabel: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
)

sealed interface ExportOutcome {
    data class Success(
        val exportedAtMillis: Long,
        val bytesWritten: Long,
        val counts: ExportRestoreCounts,
        val savedLocationLabel: String? = null,
    ) : ExportOutcome

    data object EncryptionFailed : ExportOutcome
    data object WriteFailed : ExportOutcome
}

sealed interface ImportFileInspection {
    data class ReadyForPassphrase(val rawBytes: ByteArray) : ImportFileInspection
    data class UnsupportedNewerVersion(val fileVersion: Int, val supportedVersion: Int) : ImportFileInspection
    data object InvalidFormat : ImportFileInspection
    data object FileTooLarge : ImportFileInspection
    data object ReadFailed : ImportFileInspection
}

sealed interface ImportUnlockOutcome {
    data class ReadyToApply(
        val envelope: ExportEnvelope,
        val counts: ExportRestoreCounts,
    ) : ImportUnlockOutcome

    data object WrongPassphrase : ImportUnlockOutcome
    data class UnsupportedNewerVersion(val fileVersion: Int, val supportedVersion: Int) : ImportUnlockOutcome
    data object InvalidSchema : ImportUnlockOutcome
}

sealed interface RestoreApplyOutcome {
    data class Success(val counts: ExportRestoreCounts) : RestoreApplyOutcome
    data object DatabaseWriteFailed : RestoreApplyOutcome
}

/**
 * Coordinates user-initiated encrypted export and transactional restore via Android's
 * Storage Access Framework (SPEC.md F-37, PR-03, PR-06, AC-44.2; DESIGN.md §7.7, D-13).
 *
 * - Never exports Android Keystore keys or wrapped DEKs (PR-03).
 * - Never logs passphrases, keys, or decrypted notification content (PR-11).
 * - Applies all database mutations in a single Room transaction so any failure leaves local data
 *   untouched (AC-37.3, AC-37.4).
 */
class ExportRepository(
    context: Context,
    private val databaseManager: ResettableDatabaseManager,
    private val settingsRepository: SettingsRepository,
    private val fieldCipher: FieldCipher,
    private val notificationRepository: NotificationRepository,
    private val reminderRepository: ReminderRepository,
    private val digestReminderManager: DigestReminderManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val appContext = context.applicationContext

    /**
     * Builds an encrypted backup snapshot and writes it to the SAF [destinationUri].
     * Caller-supplied [passphraseChars] is zeroed out before returning.
     */
    suspend fun exportToUri(
        destinationUri: Uri,
        includeNotifications: Boolean,
        passphraseChars: CharArray,
        nowMillis: Long = System.currentTimeMillis(),
        onPhaseChanged: (ExportWorkPhase) -> Unit = {},
    ): ExportOutcome = exportInternal(
        includeNotifications = includeNotifications,
        passphraseChars = passphraseChars,
        nowMillis = nowMillis,
        onPhaseChanged = onPhaseChanged,
        writeEncryptedBytes = { encryptedBytes ->
            if (writeBytesToSafUri(destinationUri, encryptedBytes)) {
                WriteResult.Written(savedLocationLabel = null)
            } else {
                WriteResult.Failed
            }
        },
    )

    /**
     * Zero-permission fallback export used only when a device/emulator throws
     * [android.content.ActivityNotFoundException] for SAF `ACTION_CREATE_DOCUMENT`.
     * Writes to `MediaStore.Downloads` on API 29+ (or app-external storage on API 26–28)
     * without requiring any storage permission (SPEC.md F-37, §5.2; DESIGN.md §7.7).
     */
    suspend fun exportToFallbackStorage(
        suggestedFilename: String,
        includeNotifications: Boolean,
        passphraseChars: CharArray,
        nowMillis: Long = System.currentTimeMillis(),
        onPhaseChanged: (ExportWorkPhase) -> Unit = {},
    ): ExportOutcome = exportInternal(
        includeNotifications = includeNotifications,
        passphraseChars = passphraseChars,
        nowMillis = nowMillis,
        onPhaseChanged = onPhaseChanged,
        writeEncryptedBytes = { encryptedBytes ->
            val savedPath = writeBytesToFallbackStorage(suggestedFilename, encryptedBytes)
            if (savedPath != null) {
                WriteResult.Written(savedLocationLabel = savedPath)
            } else {
                WriteResult.Failed
            }
        },
    )

    /**
     * Lists `.ncbak` / `.enc` backup files accessible without storage permissions via
     * `MediaStore.Downloads` (API 29+) and app-owned external storage directories.
     * Used only as a fallback when SAF `ACTION_OPEN_DOCUMENT` throws `ActivityNotFoundException`.
     */
    suspend fun listFallbackBackupFiles(): List<FallbackBackupFile> = withContext(ioDispatcher) {
        val discovered = ArrayList<FallbackBackupFile>()
        val seenKeys = HashSet<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                )
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("%.ncbak%", "%.enc%")
                val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"

                appContext.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

                    while (cursor.moveToNext() && discovered.size < MAX_FALLBACK_LIST_ITEMS) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: continue
                        val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                        val modifiedMillis = cursor.getLong(modifiedCol).coerceAtLeast(0L) * 1_000L
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        if (seenKeys.add(uri.toString())) {
                            discovered.add(
                                FallbackBackupFile(
                                    uri = uri,
                                    displayName = name,
                                    locationLabel = FALLBACK_DOWNLOADS_LABEL,
                                    sizeBytes = size,
                                    modifiedAtMillis = modifiedMillis,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val appDirs = listOfNotNull(
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            appContext.getExternalFilesDir(null),
            appContext.filesDir,
        ).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

        for (dir in appDirs) {
            val files = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (file in files) {
                if (!file.isFile) continue
                val lower = file.name.lowercase()
                if (!lower.contains(".ncbak") && !lower.contains(".enc")) continue
                val uri = Uri.fromFile(file)
                if (seenKeys.add(uri.toString())) {
                    discovered.add(
                        FallbackBackupFile(
                            uri = uri,
                            displayName = file.name,
                            locationLabel = FALLBACK_APP_FILES_LABEL,
                            sizeBytes = file.length().coerceAtLeast(0L),
                            modifiedAtMillis = file.lastModified().coerceAtLeast(0L),
                        ),
                    )
                }
            }
        }

        discovered
            .sortedByDescending { it.modifiedAtMillis }
            .take(MAX_FALLBACK_LIST_ITEMS)
    }

    private suspend fun exportInternal(
        includeNotifications: Boolean,
        passphraseChars: CharArray,
        nowMillis: Long,
        onPhaseChanged: (ExportWorkPhase) -> Unit,
        writeEncryptedBytes: suspend (ByteArray) -> WriteResult,
    ): ExportOutcome {
        val passphraseCopy = passphraseChars.copyOf()
        Arrays.fill(passphraseChars, '\u0000')

        var plaintextJson: ByteArray? = null
        try {
            onPhaseChanged(ExportWorkPhase.ENCRYPTING)

            val (envelope, counts) = withContext(ioDispatcher) {
                buildSnapshot(includeNotifications = includeNotifications, exportedAtMillis = nowMillis)
            }

            val encryptedBytes = withContext(cryptoDispatcher) {
                val jsonBytes = ExportPayloadCodec.encodeToUtf8(envelope)
                plaintextJson = jsonBytes
                BackupEnvelopeCrypto.encrypt(
                    plaintext = jsonBytes,
                    passphrase = passphraseCopy,
                )
            }

            onPhaseChanged(ExportWorkPhase.WRITING_FILE)

            val writeResult = withContext(ioDispatcher) {
                writeEncryptedBytes(encryptedBytes)
            }
            if (writeResult !is WriteResult.Written) {
                return ExportOutcome.WriteFailed
            }

            val byteCount = encryptedBytes.size.toLong()
            withContext(ioDispatcher) {
                settingsRepository.setLastExportMetadata(
                    exportedAtMillis = nowMillis,
                    bytes = byteCount,
                )
            }

            NotiCueLog.d(
                TAG,
                "Encrypted export completed (bytes=$byteCount, includeNotifications=$includeNotifications, fallback=${writeResult.savedLocationLabel != null})",
            )
            return ExportOutcome.Success(
                exportedAtMillis = nowMillis,
                bytesWritten = byteCount,
                counts = counts,
                savedLocationLabel = writeResult.savedLocationLabel,
            )
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Encrypted export failed during encryption step")
            return ExportOutcome.EncryptionFailed
        } finally {
            Arrays.fill(passphraseCopy, '\u0000')
            plaintextJson?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    /**
     * Reads the selected SAF file with a strict size bound and validates the binary header
     * before requesting a passphrase so invalid files and newer versions fail fast (AC-37.4).
     */
    suspend fun inspectImportUri(sourceUri: Uri): ImportFileInspection = withContext(ioDispatcher) {
        val bytes = readBytesBounded(sourceUri) ?: return@withContext ImportFileInspection.ReadFailed
        if (bytes.size > BackupEnvelopeCrypto.MAX_IMPORT_FILE_BYTES) {
            return@withContext ImportFileInspection.FileTooLarge
        }
        when (val header = BackupEnvelopeCrypto.inspectHeader(bytes)) {
            is BackupHeaderInspection.Supported -> ImportFileInspection.ReadyForPassphrase(bytes)
            is BackupHeaderInspection.UnsupportedNewerVersion -> {
                ImportFileInspection.UnsupportedNewerVersion(
                    fileVersion = header.fileVersion,
                    supportedVersion = header.supportedVersion,
                )
            }
            BackupHeaderInspection.InvalidFormat -> ImportFileInspection.InvalidFormat
        }
    }

    /**
     * Decrypts [rawBytes] with [passphraseChars] and validates the inner JSON schema without
     * modifying the database or settings (AC-37.3, AC-37.4).
     */
    suspend fun unlockImportPayload(
        rawBytes: ByteArray,
        passphraseChars: CharArray,
    ): ImportUnlockOutcome {
        val passphraseCopy = passphraseChars.copyOf()
        Arrays.fill(passphraseChars, '\u0000')

        var plaintext: ByteArray? = null
        return try {
            withContext(cryptoDispatcher) {
                when (val decrypted = BackupEnvelopeCrypto.decrypt(rawBytes, passphraseCopy)) {
                    is BackupDecryptResult.Success -> {
                        plaintext = decrypted.plaintext
                        when (val validated = ExportPayloadCodec.decodeAndValidate(decrypted.plaintext)) {
                            is ExportPayloadValidation.Valid -> {
                                ImportUnlockOutcome.ReadyToApply(
                                    envelope = validated.envelope,
                                    counts = validated.counts,
                                )
                            }
                            is ExportPayloadValidation.UnsupportedNewerVersion -> {
                                ImportUnlockOutcome.UnsupportedNewerVersion(
                                    fileVersion = validated.fileVersion,
                                    supportedVersion = validated.supportedVersion,
                                )
                            }
                            ExportPayloadValidation.InvalidSchema -> ImportUnlockOutcome.InvalidSchema
                        }
                    }
                    BackupDecryptResult.WrongPassphraseOrTampered -> ImportUnlockOutcome.WrongPassphrase
                    is BackupDecryptResult.UnsupportedNewerVersion -> {
                        ImportUnlockOutcome.UnsupportedNewerVersion(
                            fileVersion = decrypted.fileVersion,
                            supportedVersion = decrypted.supportedVersion,
                        )
                    }
                    BackupDecryptResult.InvalidFormat -> ImportUnlockOutcome.InvalidSchema
                }
            }
        } finally {
            Arrays.fill(passphraseCopy, '\u0000')
            plaintext?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    /**
     * Transactionally applies a validated [envelope] to Room and DataStore.
     * Pre-encrypts all sensitive fields with this device's Android Keystore FieldCipher before
     * entering the SQLite transaction; any failure rolls back completely (AC-37.2, AC-37.4).
     */
    suspend fun applyRestoredEnvelope(
        envelope: ExportEnvelope,
    ): RestoreApplyOutcome = withContext(ioDispatcher) {
        try {
            val payload = envelope.payload

            // Pre-encrypt portable plaintext fields on CPU dispatcher before starting DB transaction
            val prepared = withContext(cryptoDispatcher) {
                val encryptedDigestNote = payload.settings.digestCustomNote
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { fieldCipher.encrypt(it) }

                val encryptedRecords: List<Pair<Long, NotificationRecordEntity>>? =
                    if (envelope.includeNotifications && payload.records != null) {
                        payload.records.map { rec ->
                            rec.originalId to NotificationRecordEntity(
                                id = 0L,
                                sbnKey = rec.sbnKey,
                                packageName = rec.packageName,
                                appLabel = rec.appLabel,
                                postedAt = rec.postedAt,
                                capturedAt = rec.capturedAt,
                                updatedAt = rec.updatedAt,
                                encryptedTitle = fieldCipher.encrypt(rec.title),
                                encryptedBody = fieldCipher.encrypt(rec.body),
                                stackCount = rec.stackCount,
                                isGroupSummary = rec.isGroupSummary,
                                groupKey = rec.groupKey,
                                platformCategory = rec.platformCategory,
                                status = rec.status,
                                dismissedAt = rec.dismissedAt,
                                removedReason = rec.removedReason,
                                hiddenFromShade = rec.hiddenFromShade,
                                hideReason = rec.hideReason,
                                suppressedCount = rec.suppressedCount.coerceAtLeast(0),
                                isClearable = rec.isClearable,
                                encryptedOtpCode = fieldCipher.encrypt(rec.otpCode),
                                tagsCsv = rec.tagsCsv,
                                matchedRuleIdsCsv = rec.matchedRuleIdsCsv,
                            )
                        }
                    } else {
                        null
                    }

                val encryptedReminders: List<Pair<Long?, ReminderEntity>>? =
                    if (envelope.includeNotifications && payload.reminders != null) {
                        payload.reminders.mapNotNull { rem ->
                            val encTitle = fieldCipher.encrypt(rem.title) ?: return@mapNotNull null
                            rem.sourceRecordOriginalId to ReminderEntity(
                                id = 0L,
                                encryptedTitle = encTitle,
                                encryptedNote = fieldCipher.encrypt(rem.note),
                                dueAt = rem.dueAt,
                                state = rem.state,
                                createdAt = rem.createdAt,
                                firedAt = rem.firedAt,
                                sourceRecordId = null, // remapped inside transaction
                                sourcePackageName = rem.sourcePackageName,
                                sourceAppLabel = rem.sourceAppLabel,
                                encryptedSourceTitle = fieldCipher.encrypt(rem.sourceTitle),
                                encryptedSourceBody = fieldCipher.encrypt(rem.sourceBody),
                            )
                        }
                    } else {
                        null
                    }

                PreparedRestore(
                    encryptedDigestNote = encryptedDigestNote,
                    profiles = payload.appProfiles.map { profile ->
                        AppProfileEntity(
                            packageName = profile.packageName,
                            label = profile.label,
                            derivedCategory = profile.derivedCategory,
                            isSuppressed = profile.isSuppressed,
                            isContent = profile.isContent,
                            firstSeenAt = profile.firstSeenAt,
                            lastSeenAt = profile.lastSeenAt,
                            hasGroupOverride = profile.hasGroupOverride,
                        )
                    },
                    groups = payload.groups,
                    records = encryptedRecords,
                    reminders = encryptedReminders,
                )
            }

            if (envelope.includeNotifications) {
                reminderRepository.cancelAllWorkAndNotifications()
            }

            val db = databaseManager.ensureOpen()
            var restoredRecordsCount = 0
            var restoredRemindersCount = 0
            var restoredGroupsCount = 0

            db.withTransaction {
                val profileDao = db.appProfileDao()
                val groupDao = db.appGroupDao()
                val notificationDao = db.notificationDao()
                val reminderDao = db.reminderDao()

                // 1. Replace app profiles (per-app rules + category overrides)
                profileDao.deleteAll()
                if (prepared.profiles.isNotEmpty()) {
                    profileDao.upsertAll(prepared.profiles)
                }

                // 2. Replace groups & memberships (unique by name)
                groupDao.deleteAllGroups()
                val seenGroupNames = HashSet<String>(prepared.groups.size)
                for (group in prepared.groups) {
                    val trimmedName = group.name.trim()
                    if (trimmedName.isEmpty() || !seenGroupNames.add(trimmedName.lowercase())) continue
                    val insertedGroupId = groupDao.insertGroup(
                        AppGroupEntity(
                            id = 0L,
                            name = trimmedName,
                            isDefault = group.isDefault,
                            isContentFeed = group.isContentFeed,
                            createdAt = group.createdAt,
                        ),
                    )
                    restoredGroupsCount++
                    val memberships = group.memberPackages
                        .asSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .map { pkg -> AppGroupMembershipEntity(groupId = insertedGroupId, packageName = pkg) }
                        .toList()
                    if (memberships.isNotEmpty()) {
                        groupDao.insertMemberships(memberships)
                    }
                }

                // 3. Replace notifications & reminders ONLY when includeNotifications is true (AC-37.1)
                if (envelope.includeNotifications && prepared.records != null) {
                    reminderDao.deleteAll()
                    notificationDao.deleteAll()

                    val oldToNewRecordId = HashMap<Long, Long>(prepared.records.size)
                    for ((oldId, entity) in prepared.records) {
                        val newId = notificationDao.insert(entity)
                        oldToNewRecordId[oldId] = newId
                        restoredRecordsCount++
                    }

                    prepared.reminders?.forEach { (oldSourceId, entity) ->
                        val remappedSourceId = oldSourceId?.let { oldToNewRecordId[it] }
                        reminderDao.insert(entity.copy(sourceRecordId = remappedSourceId))
                        restoredRemindersCount++
                    }
                }
            }

            // 4. Only after Room transaction commits, apply portable DataStore preferences
            val s = payload.settings
            settingsRepository.applyRestoredSettings(
                captureEnabled = s.captureEnabled,
                autoDismissEnabled = s.autoDismissEnabled,
                autoDismissDays = s.autoDismissDays,
                autoDeleteEnabled = s.autoDeleteEnabled,
                retentionDays = s.retentionDays,
                historyLimitEnabled = s.historyLimitEnabled,
                historyLimit = s.historyLimit,
                hideGroupChats = s.hideGroupChats,
                hidePromotions = s.hidePromotions,
                hideContent = s.hideContent,
                themeMode = runCatching { ThemeMode.valueOf(s.themeMode) }.getOrDefault(ThemeMode.SYSTEM),
                dynamicColor = s.dynamicColor,
                palette = runCatching { AppPalette.valueOf(s.palette) }.getOrDefault(AppPalette.DEFAULT),
                isAmoledMode = s.isAmoledMode,
                assistantEnabled = s.assistantEnabled,
                autoCopyOtp = s.autoCopyOtp,
                digestReminderEnabled = s.digestReminderEnabled,
                digestIntervalType = runCatching { DigestIntervalType.valueOf(s.digestIntervalType) }
                    .getOrDefault(DigestIntervalType.DAILY),
                digestHour = s.digestHour,
                digestMinute = s.digestMinute,
                digestWeeklyDayOfWeek = s.digestWeeklyDayOfWeek,
                digestCustomIntervalMinutes = s.digestCustomIntervalMinutes,
                digestCustomStartAtMillis = s.digestCustomStartAtMillis,
                digestCustomNoteEncrypted = prepared.encryptedDigestNote,
            )

            // 5. Refresh caches and reschedule WorkManager jobs cleanly
            notificationRepository.clearInMemoryCaches()
            reminderRepository.clearInMemoryCaches()
            reminderRepository.reconcilePendingReminders()
            digestReminderManager.ensureScheduledIfEnabled()

            val counts = ExportRestoreCounts(
                recordsCount = restoredRecordsCount,
                groupsCount = restoredGroupsCount,
                appRulesCount = prepared.profiles.size,
                remindersCount = restoredRemindersCount,
                includesNotifications = envelope.includeNotifications,
                exportedAtMillis = envelope.exportedAt,
            )
            NotiCueLog.d(
                TAG,
                "Transactional restore completed (records=$restoredRecordsCount, groups=$restoredGroupsCount, rules=${prepared.profiles.size}, reminders=$restoredRemindersCount)",
            )
            RestoreApplyOutcome.Success(counts)
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Transactional restore failed; database rolled back")
            RestoreApplyOutcome.DatabaseWriteFailed
        }
    }

    private suspend fun buildSnapshot(
        includeNotifications: Boolean,
        exportedAtMillis: Long,
    ): Pair<ExportEnvelope, ExportRestoreCounts> {
        val settings = settingsRepository.settingsFlow.first()
        val db = databaseManager.currentOrNull()

        val profiles = db?.appProfileDao()?.findAllOnce().orEmpty().map { entity ->
            ExportAppProfileData(
                packageName = entity.packageName,
                label = entity.label,
                derivedCategory = entity.derivedCategory,
                isSuppressed = entity.isSuppressed,
                isContent = entity.isContent,
                firstSeenAt = entity.firstSeenAt,
                lastSeenAt = entity.lastSeenAt,
                hasGroupOverride = entity.hasGroupOverride,
            )
        }

        val membershipsByGroup = db?.appGroupDao()?.getAllMembershipsOnce()
            .orEmpty()
            .groupBy { it.groupId }
        val groups = db?.appGroupDao()?.getAllGroupsOnce().orEmpty().map { group ->
            ExportGroupData(
                name = group.name,
                isDefault = group.isDefault,
                isContentFeed = group.isContentFeed,
                createdAt = group.createdAt,
                memberPackages = membershipsByGroup[group.id].orEmpty().map { it.packageName },
            )
        }

        val records: List<ExportNotificationRecordData>?
        val reminders: List<ExportReminderData>?
        if (includeNotifications && db != null) {
            val rawRecords = db.notificationDao().findAllOnce()
            val rawReminders = db.reminderDao().findAllOnce()
            records = withContext(cryptoDispatcher) {
                rawRecords.map { entity ->
                    ExportNotificationRecordData(
                        originalId = entity.id,
                        sbnKey = entity.sbnKey,
                        packageName = entity.packageName,
                        appLabel = entity.appLabel,
                        postedAt = entity.postedAt,
                        capturedAt = entity.capturedAt,
                        updatedAt = entity.updatedAt,
                        title = safeDecrypt(entity.encryptedTitle),
                        body = safeDecrypt(entity.encryptedBody),
                        stackCount = entity.stackCount,
                        isGroupSummary = entity.isGroupSummary,
                        groupKey = entity.groupKey,
                        platformCategory = entity.platformCategory,
                        status = entity.status,
                        dismissedAt = entity.dismissedAt,
                        removedReason = entity.removedReason,
                        hiddenFromShade = entity.hiddenFromShade,
                        hideReason = entity.hideReason,
                        suppressedCount = entity.suppressedCount,
                        isClearable = entity.isClearable,
                        otpCode = safeDecrypt(entity.encryptedOtpCode),
                        tagsCsv = entity.tagsCsv,
                        matchedRuleIdsCsv = entity.matchedRuleIdsCsv,
                    )
                }
            }
            reminders = withContext(cryptoDispatcher) {
                rawReminders.mapNotNull { entity ->
                    val decryptedTitle = safeDecrypt(entity.encryptedTitle)
                        ?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    ExportReminderData(
                        title = decryptedTitle,
                        note = safeDecrypt(entity.encryptedNote),
                        dueAt = entity.dueAt,
                        state = entity.state,
                        createdAt = entity.createdAt,
                        firedAt = entity.firedAt,
                        sourceRecordOriginalId = entity.sourceRecordId,
                        sourcePackageName = entity.sourcePackageName,
                        sourceAppLabel = entity.sourceAppLabel,
                        sourceTitle = safeDecrypt(entity.encryptedSourceTitle),
                        sourceBody = safeDecrypt(entity.encryptedSourceBody),
                    )
                }
            }
        } else {
            records = null
            reminders = null
        }

        val exportSettings = toExportSettings(settings)
        val envelope = ExportEnvelope(
            format = ExportEnvelope.FORMAT_ID,
            version = ExportEnvelope.CURRENT_PAYLOAD_VERSION,
            exportedAt = exportedAtMillis,
            includeNotifications = includeNotifications,
            payload = ExportPayloadData(
                settings = exportSettings,
                appProfiles = profiles,
                groups = groups,
                records = records,
                reminders = reminders,
            ),
        )
        val counts = ExportRestoreCounts(
            recordsCount = records?.size ?: 0,
            groupsCount = groups.size,
            appRulesCount = profiles.size,
            remindersCount = reminders?.size ?: 0,
            includesNotifications = includeNotifications,
            exportedAtMillis = exportedAtMillis,
        )
        return envelope to counts
    }

    private fun toExportSettings(settings: UserSettings): ExportSettingsData {
        val digestNotePlaintext = settings.digestCustomNoteEncrypted?.let { safeDecrypt(it) }
        return ExportSettingsData(
            captureEnabled = settings.captureEnabled,
            autoDismissEnabled = settings.autoDismissEnabled,
            autoDismissDays = settings.autoDismissDays,
            autoDeleteEnabled = settings.autoDeleteEnabled,
            retentionDays = settings.retentionDays,
            historyLimitEnabled = settings.historyLimitEnabled,
            historyLimit = settings.historyLimit,
            hideGroupChats = settings.hideGroupChats,
            hidePromotions = settings.hidePromotions,
            hideContent = settings.hideContent,
            themeMode = settings.themeMode.name,
            dynamicColor = settings.dynamicColor,
            palette = settings.palette.name,
            isAmoledMode = settings.isAmoledMode,
            assistantEnabled = settings.assistantEnabled,
            autoCopyOtp = settings.autoCopyOtp,
            digestReminderEnabled = settings.digestReminderEnabled,
            digestIntervalType = settings.digestIntervalType.name,
            digestHour = settings.digestHour,
            digestMinute = settings.digestMinute,
            digestWeeklyDayOfWeek = settings.digestWeeklyDayOfWeek,
            digestCustomIntervalMinutes = settings.digestCustomIntervalMinutes,
            digestCustomStartAtMillis = settings.digestCustomStartAtMillis,
            digestCustomNote = digestNotePlaintext,
        )
    }

    private fun writeBytesToSafUri(uri: Uri, bytes: ByteArray): Boolean {
        return try {
            val stream = runCatching { appContext.contentResolver.openOutputStream(uri, "wt") }
                .getOrNull()
                ?: appContext.contentResolver.openOutputStream(uri)
                ?: return false
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            true
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Failed writing encrypted export stream")
            false
        }
    }

    private fun writeBytesToFallbackStorage(
        suggestedFilename: String,
        bytes: ByteArray,
    ): String? {
        val safeFilename = suggestedFilename.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { ExportPayloadCodec.defaultBackupFilename() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mediaStorePath = writeToMediaStoreDownloads(safeFilename, bytes)
            if (mediaStorePath != null) {
                return mediaStorePath
            }
        }

        return writeToAppExternalFallback(safeFilename, bytes)
    }

    private fun writeToMediaStoreDownloads(
        filename: String,
        bytes: ByteArray,
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null

        return try {
            val stream = resolver.openOutputStream(itemUri) ?: throw IllegalStateException("Null MediaStore stream")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            val completeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, completeValues, null, null)

            val actualName = queryDisplayName(itemUri) ?: filename
            "$FALLBACK_DOWNLOADS_LABEL/$actualName"
        } catch (_: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            NotiCueLog.w(TAG, "Failed writing fallback backup to MediaStore.Downloads")
            null
        }
    }

    private fun writeToAppExternalFallback(
        filename: String,
        bytes: ByteArray,
    ): String? {
        return try {
            val baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                ?: appContext.getExternalFilesDir(null)
                ?: appContext.filesDir
            if (!baseDir.exists()) {
                baseDir.mkdirs()
            }
            val targetFile = resolveUniqueFile(baseDir, filename)
            targetFile.writeBytes(bytes)
            "$FALLBACK_APP_FILES_LABEL/${targetFile.name}"
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Failed writing fallback backup to app storage")
            null
        }
    }

    private fun resolveUniqueFile(dir: File, filename: String): File {
        val candidate = File(dir, filename)
        if (!candidate.exists()) return candidate
        val dotIndex = filename.lastIndexOf('.')
        val stem = if (dotIndex > 0) filename.substring(0, dotIndex) else filename
        val ext = if (dotIndex > 0) filename.substring(dotIndex) else ""
        for (index in 1..999) {
            val numbered = File(dir, "$stem ($index)$ext")
            if (!numbered.exists()) return numbered
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private fun readBytesBounded(uri: Uri): ByteArray? {
        return try {
            val stream = if (uri.scheme == "file") {
                openOwnedAppFileStream(uri) ?: return null
            } else {
                appContext.contentResolver.openInputStream(uri) ?: return null
            }
            stream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                val limit = BackupEnvelopeCrypto.MAX_IMPORT_FILE_BYTES + 1
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total >= limit) {
                        return ByteArray(limit)
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            NotiCueLog.w(TAG, "Failed reading import file stream")
            null
        }
    }

    private fun openOwnedAppFileStream(uri: Uri): FileInputStream? {
        val rawPath = uri.path ?: return null
        val candidate = runCatching { File(rawPath).canonicalFile }.getOrNull() ?: return null
        val allowedRoots = listOfNotNull(
            appContext.getExternalFilesDir(null)?.let { runCatching { it.canonicalPath }.getOrNull() },
            runCatching { appContext.filesDir.canonicalPath }.getOrNull(),
        )
        val isOwned = allowedRoots.any { root ->
            candidate.path == root || candidate.path.startsWith("$root${File.separator}")
        }
        return if (isOwned && candidate.isFile) FileInputStream(candidate) else null
    }

    private fun safeDecrypt(ciphertext: String?): String? {
        if (ciphertext == null) return null
        return runCatching { fieldCipher.decrypt(ciphertext) }.getOrNull()
    }

    private sealed interface WriteResult {
        data class Written(val savedLocationLabel: String?) : WriteResult
        data object Failed : WriteResult
    }

    private data class PreparedRestore(
        val encryptedDigestNote: String?,
        val profiles: List<AppProfileEntity>,
        val groups: List<ExportGroupData>,
        val records: List<Pair<Long, NotificationRecordEntity>>?,
        val reminders: List<Pair<Long?, ReminderEntity>>?,
    )

    companion object {
        private const val TAG = "ExportRepository"
        private const val FALLBACK_DOWNLOADS_LABEL = "Downloads"
        private const val FALLBACK_APP_FILES_LABEL = "App files"
        private const val MAX_FALLBACK_LIST_ITEMS = 50
    }
}
