package dev.premtechworks.noticue.domain.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * JVM unit tests for [ExportPayloadCodec] (SPEC.md F-37 AC-37.1, AC-37.2, AC-37.4; DESIGN.md §7.7).
 */
class ExportPayloadTest {

    @Test
    fun settingsOnlyExport_roundTripsWithZeroRecordsAndReminders() {
        val envelope = ExportEnvelope(
            exportedAt = 1_750_000_000_000L,
            includeNotifications = false,
            payload = ExportPayloadData(
                settings = ExportSettingsData(
                    captureEnabled = true,
                    hidePromotions = true,
                    retentionDays = 30,
                    digestReminderEnabled = true,
                    digestCustomNote = "Evening check-in",
                ),
                appProfiles = listOf(
                    ExportAppProfileData(
                        packageName = "com.example.mail",
                        label = "Mail",
                        derivedCategory = "EMAIL",
                        isSuppressed = true,
                        firstSeenAt = 1_700_000_000_000L,
                        lastSeenAt = 1_740_000_000_000L,
                    ),
                ),
                groups = listOf(
                    ExportGroupData(
                        name = "Work",
                        isDefault = false,
                        isContentFeed = false,
                        createdAt = 1_710_000_000_000L,
                        memberPackages = listOf("com.example.mail"),
                    ),
                ),
                records = null,
                reminders = null,
            ),
        )

        val encoded = ExportPayloadCodec.encodeToUtf8(envelope)
        val decoded = ExportPayloadCodec.decodeAndValidate(encoded)

        assertTrue(decoded is ExportPayloadValidation.Valid)
        val valid = decoded as ExportPayloadValidation.Valid
        assertEquals(envelope, valid.envelope)
        assertNull(valid.envelope.payload.records)
        assertNull(valid.envelope.payload.reminders)
        assertEquals(0, valid.counts.recordsCount)
        assertEquals(0, valid.counts.remindersCount)
        assertEquals(1, valid.counts.groupsCount)
        assertEquals(1, valid.counts.appRulesCount)
        assertEquals(false, valid.counts.includesNotifications)
    }

    @Test
    fun fullExport_roundTripsNotificationsAndRemindersWithCounts() {
        val envelope = ExportEnvelope(
            exportedAt = 1_750_000_000_000L,
            includeNotifications = true,
            payload = ExportPayloadData(
                settings = ExportSettingsData(),
                appProfiles = listOf(
                    ExportAppProfileData(
                        packageName = "com.example.chat",
                        label = "Chat",
                        derivedCategory = "MESSAGING",
                        isSuppressed = false,
                        firstSeenAt = 1_700_000_000_000L,
                        lastSeenAt = 1_750_000_000_000L,
                    ),
                ),
                groups = emptyList(),
                records = listOf(
                    ExportNotificationRecordData(
                        originalId = 42L,
                        sbnKey = "0|com.example.chat|1|null|10001",
                        packageName = "com.example.chat",
                        appLabel = "Chat",
                        postedAt = 1_749_999_000_000L,
                        capturedAt = 1_749_999_000_100L,
                        updatedAt = 1_749_999_000_100L,
                        title = "Alex",
                        body = "See you at 5 PM",
                        status = "ACTIVE",
                        hiddenFromShade = true,
                        hideReason = "SUPPRESSED_APP",
                        suppressedCount = 1,
                        otpCode = "482910",
                    ),
                ),
                reminders = listOf(
                    ExportReminderData(
                        title = "Reply to Alex",
                        note = "Confirm location",
                        dueAt = 1_750_003_600_000L,
                        state = "PENDING",
                        createdAt = 1_750_000_000_000L,
                        sourceRecordOriginalId = 42L,
                        sourcePackageName = "com.example.chat",
                        sourceAppLabel = "Chat",
                        sourceTitle = "Alex",
                        sourceBody = "See you at 5 PM",
                    ),
                ),
            ),
        )

        val encoded = ExportPayloadCodec.encodeToUtf8(envelope)
        val decoded = ExportPayloadCodec.decodeAndValidate(encoded)

        assertTrue(decoded is ExportPayloadValidation.Valid)
        val valid = decoded as ExportPayloadValidation.Valid
        assertEquals(1, valid.counts.recordsCount)
        assertEquals(1, valid.counts.remindersCount)
        assertEquals(true, valid.counts.includesNotifications)
        assertEquals(42L, valid.envelope.payload.reminders?.first()?.sourceRecordOriginalId)
        assertEquals("482910", valid.envelope.payload.records?.first()?.otpCode)
    }

    @Test
    fun decodeAndValidate_detectsNewerPayloadVersionEvenWithUnknownFields() {
        val futureJson = """
            {
              "format": "noticue-export",
              "version": 3,
              "exportedAt": 1750000000000,
              "includeNotifications": false,
              "futureHeaderFlag": true,
              "payload": { "settings": {} }
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val result = ExportPayloadCodec.decodeAndValidate(futureJson)
        assertEquals(
            ExportPayloadValidation.UnsupportedNewerVersion(
                fileVersion = 3,
                supportedVersion = ExportEnvelope.CURRENT_PAYLOAD_VERSION,
            ),
            result,
        )
    }

    @Test
    fun decodeAndValidate_rejectsInvalidFormatAndInvalidRecordStatus() {
        val wrongFormat = """
            {
              "format": "other-app-export",
              "version": 1,
              "exportedAt": 1750000000000,
              "includeNotifications": false,
              "payload": { "settings": {} }
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        assertEquals(ExportPayloadValidation.InvalidSchema, ExportPayloadCodec.decodeAndValidate(wrongFormat))

        val badRecord = ExportEnvelope(
            exportedAt = 1_750_000_000_000L,
            includeNotifications = true,
            payload = ExportPayloadData(
                settings = ExportSettingsData(),
                records = listOf(
                    ExportNotificationRecordData(
                        originalId = 1L,
                        sbnKey = "k1",
                        packageName = "com.example.app",
                        appLabel = "App",
                        postedAt = 1L,
                        capturedAt = 1L,
                        updatedAt = 1L,
                        status = "UNKNOWN_STATUS",
                    ),
                ),
            ),
        )
        assertEquals(
            ExportPayloadValidation.InvalidSchema,
            ExportPayloadCodec.decodeAndValidate(ExportPayloadCodec.encodeToUtf8(badRecord)),
        )
    }

    @Test
    fun defaultBackupFilename_andByteSizeFormatting() {
        val filename = ExportPayloadCodec.defaultBackupFilename(
            nowMillis = 1_750_000_000_000L, // 2025-06-15T15:06:40Z
            zoneId = ZoneOffset.UTC,
        )
        assertEquals("NotiCue-backup-2025-06-15.ncbak", filename)
        assertEquals("512 B", ExportPayloadCodec.formatByteSize(512L))
        assertTrue(ExportPayloadCodec.formatByteSize(2_048L).endsWith("KB"))
        assertTrue(ExportPayloadCodec.formatByteSize(2L * 1024L * 1024L).endsWith("MB"))
    }
}
