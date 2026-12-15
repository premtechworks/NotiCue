package dev.premtechworks.noticue.service

import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import dev.premtechworks.noticue.BuildConfig
import dev.premtechworks.noticue.data.repository.CapturedNotificationDraft
import dev.premtechworks.noticue.feature.debug.DebugNotificationPoster
import java.util.concurrent.ConcurrentHashMap

/**
 * Immutable allowlisted snapshot captured synchronously on the listener callback thread
 * before handing off to CapturePipeline on Dispatchers.IO (SPEC.md PR-09, PR-10, F-01, F-02).
 */
data class RawNotificationSnapshot(
    val sbnKey: String,
    val packageName: String,
    val channelId: String?,
    val postedAt: Long,
    val title: String?,
    val body: String?,
    val stackCount: Int?,
    val isGroupSummary: Boolean,
    val groupKey: String?,
    val platformCategory: String?,
    val isClearable: Boolean,
    val isPersistent: Boolean,
    val isGroupConversation: Boolean,
    val distinctSenderCount: Int,
) {
    val hasUserVisibleText: Boolean
        get() = !title.isNullOrBlank() || !body.isNullOrBlank()
}

data class ResolvedAppMetadata(
    val label: String,
    val derivedCategory: String,
    val isContentCategory: Boolean,
)

/**
 * Extracts only allowlisted text/metadata fields from StatusBarNotification (PR-09, PR-10)
 * and resolves app labels/categories lazily with caching (PR-13, F-23, DESIGN.md §7.4).
 */
class NotificationExtractor(
    private val context: Context,
) {
    private val appMetadataCache = ConcurrentHashMap<String, ResolvedAppMetadata>()

    fun extractSnapshot(sbn: StatusBarNotification): RawNotificationSnapshot? {
        val packageName = sbn.packageName ?: return null
        val notification = sbn.notification ?: return null
        val channelId = notification.channelId

        // F-02 AC-02.1: Never capture NotiCue's own notifications in release builds.
        // In debug builds only, permit our dedicated debug test channel for emulator testing (owner decision #5).
        if (packageName == context.packageName) {
            val allowDebugTest = BuildConfig.DEBUG && channelId == DebugNotificationPoster.DEBUG_CHANNEL_ID
            if (!allowDebugTest) return null
        }

        val extras = notification.extras
        val title = extractTitle(extras)
        val messagingInfo = extractMessagingInfo(notification)
        val body = extractBody(extras, messagingInfo.combinedText)

        // F-02 AC-02.2: Keep blank-text snapshots (hasUserVisibleText == false) so CapturePipeline
        // never creates empty history records while still suppressing suppressed-app shade clutter
        // (e.g. custom RemoteViews shortcut bars or empty group summary shells).
        val stackCount = notification.number.takeIf { it > 0 }
        val flags = notification.flags
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isPersistent = sbn.isOngoing ||
            (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_NO_CLEAR) != 0
        val isClearable = sbn.isClearable && !isPersistent

        return RawNotificationSnapshot(
            sbnKey = sbn.key,
            packageName = packageName,
            channelId = channelId,
            postedAt = sbn.postTime,
            title = title,
            body = body,
            stackCount = stackCount,
            isGroupSummary = isGroupSummary,
            groupKey = sbn.groupKey,
            platformCategory = notification.category,
            isClearable = isClearable,
            isPersistent = isPersistent,
            isGroupConversation = messagingInfo.isGroupConversation,
            distinctSenderCount = messagingInfo.distinctSenderCount,
        )
    }

    fun toDraft(snapshot: RawNotificationSnapshot): CapturedNotificationDraft {
        val meta = resolveAppMetadata(snapshot.packageName)
        return CapturedNotificationDraft(
            sbnKey = snapshot.sbnKey,
            packageName = snapshot.packageName,
            appLabel = meta.label,
            derivedCategory = meta.derivedCategory,
            isContentCategory = meta.isContentCategory,
            postedAt = snapshot.postedAt,
            title = snapshot.title,
            body = snapshot.body,
            stackCount = snapshot.stackCount,
            isGroupSummary = snapshot.isGroupSummary,
            groupKey = snapshot.groupKey,
            platformCategory = snapshot.platformCategory,
            isClearable = snapshot.isClearable,
            isPersistent = snapshot.isPersistent,
        )
    }

    fun resolveAppMetadata(packageName: String): ResolvedAppMetadata {
        appMetadataCache[packageName]?.let { return it }
        return try {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            val label = pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
            val (categoryName, isContent) = mapPlatformCategory(appInfo.category)
            ResolvedAppMetadata(
                label = label,
                derivedCategory = categoryName,
                isContentCategory = isContent,
            ).also { appMetadataCache[packageName] = it }
        } catch (_: PackageManager.NameNotFoundException) {
            ResolvedAppMetadata(
                label = packageName,
                derivedCategory = "Other",
                isContentCategory = false,
            )
        } catch (_: SecurityException) {
            ResolvedAppMetadata(
                label = packageName,
                derivedCategory = "Other",
                isContentCategory = false,
            )
        }
    }

    private fun extractTitle(extras: android.os.Bundle?): String? {
        if (extras == null) return null
        val candidates = listOf(
            Notification.EXTRA_CONVERSATION_TITLE,
            Notification.EXTRA_TITLE_BIG,
            Notification.EXTRA_TITLE,
        )
        for (key in candidates) {
            val value = extras.getCharSequence(key)?.toString()?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    private fun extractBody(extras: android.os.Bundle?, messagingText: String?): String? {
        if (!messagingText.isNullOrBlank()) return messagingText
        if (extras == null) return null

        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        if (!bigText.isNullOrEmpty()) return bigText

        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (!text.isNullOrEmpty()) return text

        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
            ?.joinToString("\n")
        if (!lines.isNullOrEmpty()) return lines

        return extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private data class MessagingExtract(
        val combinedText: String?,
        val isGroupConversation: Boolean,
        val distinctSenderCount: Int,
    )

    private fun extractMessagingInfo(notification: Notification): MessagingExtract {
        val style = try {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        } catch (_: Exception) {
            null
        } ?: return MessagingExtract(
            combinedText = null,
            isGroupConversation = notification.extras?.getBoolean(
                NotificationCompat.EXTRA_IS_GROUP_CONVERSATION,
                false,
            ) == true,
            distinctSenderCount = 0,
        )

        val messages = style.messages
        val senders = mutableSetOf<String>()
        val formattedLines = messages.takeLast(6).mapNotNull { msg ->
            val text = msg.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val sender = msg.person?.name?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            if (sender != null) {
                senders.add(sender)
                "$sender: $text"
            } else {
                text
            }
        }
        return MessagingExtract(
            combinedText = formattedLines.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            isGroupConversation = style.isGroupConversation,
            distinctSenderCount = senders.size,
        )
    }

    companion object {
        /**
         * Platform ApplicationInfo.category mapping table (SPEC.md F-23, DESIGN.md §7.4).
         */
        fun mapPlatformCategory(category: Int): Pair<String, Boolean> {
            return when (category) {
                ApplicationInfo.CATEGORY_SOCIAL -> "Social" to false
                ApplicationInfo.CATEGORY_NEWS -> "News" to true
                ApplicationInfo.CATEGORY_AUDIO -> "Audio" to true
                ApplicationInfo.CATEGORY_VIDEO -> "Video" to true
                ApplicationInfo.CATEGORY_IMAGE -> "Images" to true
                ApplicationInfo.CATEGORY_GAME -> "Games" to false
                ApplicationInfo.CATEGORY_MAPS -> "Maps" to false
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity" to false
                else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    category == ApplicationInfo.CATEGORY_ACCESSIBILITY
                ) {
                    "Accessibility" to false
                } else {
                    "Other" to false
                }
            }
        }
    }
}
