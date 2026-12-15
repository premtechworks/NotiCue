package dev.premtechworks.noticue.domain.export

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class ExportEnvelope(
    val format: String = FORMAT_ID,
    val version: Int = CURRENT_PAYLOAD_VERSION,
    val exportedAt: Long,
    val includeNotifications: Boolean,
    val payload: ExportPayloadData,
) {
    companion object {
        const val FORMAT_ID = "noticue-export"
        const val CURRENT_PAYLOAD_VERSION = 1
    }
}

@Serializable
data class ExportPayloadData(
    val settings: ExportSettingsData,
    val appProfiles: List<ExportAppProfileData> = emptyList(),
    val groups: List<ExportGroupData> = emptyList(),
    val records: List<ExportNotificationRecordData>? = null,
    val reminders: List<ExportReminderData>? = null,
)

/**
 * Portable user preferences snapshot.
 * Excludes device-local state such as Keystore keys (PR-03), onboarding flag, appLockEnabled
 * (prevents locking out a device without biometrics/PIN enrolled), and export history metadata.
 */
@Serializable
data class ExportSettingsData(
    val captureEnabled: Boolean = true,
    val autoDismissEnabled: Boolean = true,
    val autoDismissDays: Int = 7,
    val autoDeleteEnabled: Boolean = true,
    val retentionDays: Int = 14,
    val historyLimitEnabled: Boolean = true,
    val historyLimit: Int = 2000,
    val hideGroupChats: Boolean = false,
    val hidePromotions: Boolean = false,
    val hideContent: Boolean = false,
    val themeMode: String = "SYSTEM",
    val dynamicColor: Boolean = true,
    val palette: String = "DEFAULT",
    val isAmoledMode: Boolean = false,
    val assistantEnabled: Boolean = true,
    val autoCopyOtp: Boolean = false,
    val digestReminderEnabled: Boolean = false,
    val digestIntervalType: String = "DAILY",
    val digestHour: Int = 20,
    val digestMinute: Int = 0,
    val digestWeeklyDayOfWeek: Int = 7,
    val digestCustomIntervalMinutes: Int = 60,
    val digestCustomStartAtMillis: Long? = null,
    val digestCustomNote: String? = null,
)

@Serializable
data class ExportAppProfileData(
    val packageName: String,
    val label: String,
    val derivedCategory: String,
    val isSuppressed: Boolean = false,
    val isContent: Boolean = false,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val hasGroupOverride: Boolean = false,
)

@Serializable
data class ExportGroupData(
    val name: String,
    val isDefault: Boolean = false,
    val isContentFeed: Boolean = false,
    val createdAt: Long,
    val memberPackages: List<String> = emptyList(),
)

@Serializable
data class ExportNotificationRecordData(
    val originalId: Long,
    val sbnKey: String,
    val packageName: String,
    val appLabel: String,
    val postedAt: Long,
    val capturedAt: Long,
    val updatedAt: Long,
    val title: String? = null,
    val body: String? = null,
    val stackCount: Int? = null,
    val isGroupSummary: Boolean = false,
    val groupKey: String? = null,
    val platformCategory: String? = null,
    val status: String = "ACTIVE",
    val dismissedAt: Long? = null,
    val removedReason: Int? = null,
    val hiddenFromShade: Boolean = false,
    val hideReason: String? = null,
    val suppressedCount: Int = 0,
    val isClearable: Boolean = true,
    val otpCode: String? = null,
    val tagsCsv: String = "",
    val matchedRuleIdsCsv: String = "",
)

@Serializable
data class ExportReminderData(
    val title: String,
    val note: String? = null,
    val dueAt: Long,
    val state: String = "PENDING",
    val createdAt: Long,
    val firedAt: Long? = null,
    val sourceRecordOriginalId: Long? = null,
    val sourcePackageName: String? = null,
    val sourceAppLabel: String? = null,
    val sourceTitle: String? = null,
    val sourceBody: String? = null,
)

data class ExportRestoreCounts(
    val recordsCount: Int,
    val groupsCount: Int,
    val appRulesCount: Int,
    val remindersCount: Int,
    val includesNotifications: Boolean,
    val exportedAtMillis: Long,
)

sealed interface ExportPayloadValidation {
    data class Valid(val envelope: ExportEnvelope, val counts: ExportRestoreCounts) : ExportPayloadValidation
    data class UnsupportedNewerVersion(val fileVersion: Int, val supportedVersion: Int) : ExportPayloadValidation
    data object InvalidSchema : ExportPayloadValidation
}

/**
 * Pure JSON codec, strict schema validator, and formatting helpers for encrypted Export & Restore
 * (SPEC.md F-37 AC-37.1..AC-37.6; DESIGN.md §7.7, D-13).
 */
object ExportPayloadCodec {

    private val VALID_RECORD_STATUSES = setOf("ACTIVE", "DISMISSED")
    private val VALID_REMINDER_STATES = setOf("PENDING", "FIRED", "MISSED", "CANCELLED")
    private const val MAX_GROUPS = 500
    private const val MAX_PROFILES = 5_000
    private const val MAX_RECORDS = 100_000
    private const val MAX_REMINDERS = 5_000

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = false
    }

    fun encodeToUtf8(envelope: ExportEnvelope): ByteArray {
        return json.encodeToString(ExportEnvelope.serializer(), envelope)
            .toByteArray(Charsets.UTF_8)
    }

    fun decodeAndValidate(utf8Bytes: ByteArray): ExportPayloadValidation {
        val text = try {
            utf8Bytes.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            return ExportPayloadValidation.InvalidSchema
        }

        val envelope = try {
            json.decodeFromString(ExportEnvelope.serializer(), text)
        } catch (_: Exception) {
            // Check if a newer payload version added unknown fields before giving up
            val lenientVersion = extractFormatVersionLeniently(text)
            if (lenientVersion != null && lenientVersion > ExportEnvelope.CURRENT_PAYLOAD_VERSION) {
                return ExportPayloadValidation.UnsupportedNewerVersion(
                    fileVersion = lenientVersion,
                    supportedVersion = ExportEnvelope.CURRENT_PAYLOAD_VERSION,
                )
            }
            return ExportPayloadValidation.InvalidSchema
        }

        if (envelope.format != ExportEnvelope.FORMAT_ID) {
            return ExportPayloadValidation.InvalidSchema
        }
        if (envelope.version <= 0) {
            return ExportPayloadValidation.InvalidSchema
        }
        if (envelope.version > ExportEnvelope.CURRENT_PAYLOAD_VERSION) {
            return ExportPayloadValidation.UnsupportedNewerVersion(
                fileVersion = envelope.version,
                supportedVersion = ExportEnvelope.CURRENT_PAYLOAD_VERSION,
            )
        }

        val payload = envelope.payload
        if (payload.groups.size > MAX_GROUPS ||
            payload.appProfiles.size > MAX_PROFILES ||
            (payload.records?.size ?: 0) > MAX_RECORDS ||
            (payload.reminders?.size ?: 0) > MAX_REMINDERS
        ) {
            return ExportPayloadValidation.InvalidSchema
        }

        if (payload.appProfiles.any { it.packageName.isBlank() || it.label.isBlank() }) {
            return ExportPayloadValidation.InvalidSchema
        }
        if (payload.groups.any { it.name.isBlank() || it.memberPackages.any { pkg -> pkg.isBlank() } }) {
            return ExportPayloadValidation.InvalidSchema
        }
        if (payload.records != null) {
            val invalidRecord = payload.records.any { rec ->
                rec.packageName.isBlank() ||
                    rec.sbnKey.isBlank() ||
                    rec.status !in VALID_RECORD_STATUSES
            }
            if (invalidRecord) return ExportPayloadValidation.InvalidSchema
        }
        if (payload.reminders != null) {
            val invalidReminder = payload.reminders.any { rem ->
                rem.title.isBlank() || rem.state !in VALID_REMINDER_STATES
            }
            if (invalidReminder) return ExportPayloadValidation.InvalidSchema
        }

        val counts = ExportRestoreCounts(
            recordsCount = if (envelope.includeNotifications) payload.records?.size ?: 0 else 0,
            groupsCount = payload.groups.size,
            appRulesCount = payload.appProfiles.size,
            remindersCount = if (envelope.includeNotifications) payload.reminders?.size ?: 0 else 0,
            includesNotifications = envelope.includeNotifications,
            exportedAtMillis = envelope.exportedAt,
        )
        return ExportPayloadValidation.Valid(envelope = envelope, counts = counts)
    }

    /**
     * Generates the pre-filled default backup filename: `NotiCue-backup-YYYY-MM-DD.ncbak` (D-13).
     */
    fun defaultBackupFilename(
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateStr = Instant.ofEpochMilli(nowMillis)
            .atZone(zoneId)
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
        return "NotiCue-backup-$dateStr.ncbak"
    }

    fun formatByteSize(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        return when {
            bytes < 1_024L -> "$bytes B"
            bytes < 1_024L * 1_024L -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1_024.0)
            else -> String.format(Locale.getDefault(), "%.2f MB", bytes / (1_024.0 * 1_024.0))
        }
    }

    fun formatExportTimestamp(
        timestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zoneId)
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a", locale)
        return zoned.format(formatter)
    }

    @Serializable
    private data class LenientHeaderProbe(
        val format: String? = null,
        val version: Int? = null,
    )

    private val lenientJson = Json { ignoreUnknownKeys = true }

    private fun extractFormatVersionLeniently(text: String): Int? {
        val probe = runCatching {
            lenientJson.decodeFromString(LenientHeaderProbe.serializer(), text)
        }.getOrNull() ?: return null
        return if (probe.format == ExportEnvelope.FORMAT_ID) probe.version else null
    }
}
