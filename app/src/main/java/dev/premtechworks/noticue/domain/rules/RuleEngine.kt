package dev.premtechworks.noticue.domain.rules

import android.content.Context
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.domain.model.HideReason
import dev.premtechworks.noticue.domain.model.NotificationTag

/**
 * Table-driven keyword catalog parsed from res/raw/rules_<lang>.txt (SPEC.md F-19, DESIGN.md §7.3).
 */
data class RuleKeywordCatalog(
    val promotionalKeywords: List<String>,
    val otpKeywords: List<String>,
    val transactionKeywords: List<String>,
) {
    companion object {
        fun parse(rawText: String): RuleKeywordCatalog {
            val promos = mutableListOf<String>()
            val otps = mutableListOf<String>()
            val transactions = mutableListOf<String>()
            var currentSection = ""

            rawText.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                when (line.uppercase()) {
                    "[PROMOTIONAL]" -> currentSection = "PROMOTIONAL"
                    "[OTP]" -> currentSection = "OTP"
                    "[TRANSACTION]" -> currentSection = "TRANSACTION"
                    else -> when (currentSection) {
                        "PROMOTIONAL" -> promos.add(line.lowercase())
                        "OTP" -> otps.add(line.lowercase())
                        "TRANSACTION" -> transactions.add(line.lowercase())
                    }
                }
            }
            return RuleKeywordCatalog(
                promotionalKeywords = promos,
                otpKeywords = otps,
                transactionKeywords = transactions,
            )
        }

        fun fromResources(context: Context): RuleKeywordCatalog {
            return runCatching {
                context.resources.openRawResource(R.raw.rules_en).bufferedReader().use { reader ->
                    parse(reader.readText())
                }
            }.getOrElse { fallback() }
        }

        fun fallback(): RuleKeywordCatalog = RuleKeywordCatalog(
            promotionalKeywords = listOf("sale", "discount", "promo code", "coupon", "limited time", "% off"),
            otpKeywords = listOf("otp", "one-time", "verification code", "security code", "passcode"),
            transactionKeywords = listOf("debited", "credited", "charged", "spent", "paid", "payment", "transaction"),
        )
    }
}

/**
 * Pure input model for [RuleEngine] so rules can be evaluated deterministically on the JVM without Android dependencies.
 */
data class RuleEvaluationInput(
    val packageName: String,
    val title: String?,
    val body: String?,
    val platformCategory: String?,
    val isGroupSummary: Boolean,
    val isGroupConversation: Boolean,
    val distinctSenderCount: Int,
    val isClearable: Boolean,
    val isAppSuppressed: Boolean,
    val isContentCategory: Boolean,
    val isPersistent: Boolean = !isClearable,
)

data class RuleEvaluationSettings(
    val hideGroupChats: Boolean = false,
    val hidePromotions: Boolean = false,
    val hideContent: Boolean = false,
)

data class RuleEvaluationResult(
    val tags: Set<NotificationTag>,
    val matchedRuleIds: List<String>,
    val extractedOtpCode: String?,
    val shouldSuppressInShade: Boolean,
    val hideReason: HideReason?,
    val blockedByOngoing: Boolean,
    val useSnooze: Boolean = false,
)

/**
 * Pure deterministic local rule engine (SPEC.md F-07, F-19, F-20; DESIGN.md §7.2, §7.3).
 *
 * - Preference order for tagging: platform category/flags -> resource keyword lists -> derived app category.
 * - Suppression precedence: App rule > Group chat > Promotional > Content.
 * - Persistent/ongoing notifications from user-configured blocked apps use snoozeNotification()
 *   rather than skipping suppression; only OS-protected system alerts (active calls, Android/SystemUI)
 *   or alerts that remain active after a snooze attempt record [RULE_ONGOING_NOT_CANCELLED].
 * - Never throws on malformed input (F-19 AC-19.6).
 */
class RuleEngine(
    private val catalog: RuleKeywordCatalog,
) {
    private val promoMatchers: List<Regex> = catalog.promotionalKeywords.map { compileKeywordRegex(it) }
    private val otpMatchers: List<Regex> = catalog.otpKeywords.map { compileKeywordRegex(it) }
    private val transactionMatchers: List<Regex> = catalog.transactionKeywords.map { compileKeywordRegex(it) }

    fun evaluate(
        input: RuleEvaluationInput,
        settings: RuleEvaluationSettings,
    ): RuleEvaluationResult {
        val tags = linkedSetOf<NotificationTag>()
        val matchedRules = mutableListOf<String>()
        var extractedOtp: String? = null

        val searchableText = buildSearchableSample(input.title, input.body)

        // 1. Promotional rule: platform category first (AC-19.1), then keyword list
        runCatching {
            val platformCat = input.platformCategory?.lowercase()
            if (platformCat == CATEGORY_PROMO || platformCat == CATEGORY_RECOMMENDATION) {
                tags.add(NotificationTag.PROMOTIONAL)
                matchedRules.add(RULE_PLATFORM_PROMO)
            } else if (searchableText.isNotEmpty() && matchesAny(searchableText, promoMatchers)) {
                tags.add(NotificationTag.PROMOTIONAL)
                matchedRules.add(RULE_KEYWORD_PROMO)
            }
        }

        // 2. Group chat rule (AC-19.2, DESIGN.md §7.3)
        runCatching {
            val isMessageCategory = input.platformCategory?.lowercase() == CATEGORY_MESSAGE
            when {
                input.isGroupConversation -> {
                    tags.add(NotificationTag.GROUP_CHAT)
                    matchedRules.add(RULE_GROUP_CHAT_EXTRA)
                }
                input.distinctSenderCount > 1 -> {
                    tags.add(NotificationTag.GROUP_CHAT)
                    matchedRules.add(RULE_GROUP_CHAT_SENDERS)
                }
                isMessageCategory && input.isGroupSummary -> {
                    tags.add(NotificationTag.GROUP_CHAT)
                    matchedRules.add(RULE_GROUP_CHAT_SUMMARY)
                }
            }
        }

        // 3. OTP rule: context keyword + 4-8 digit code (AC-19.3, PR-05)
        runCatching {
            if (searchableText.isNotEmpty() && matchesAny(searchableText, otpMatchers)) {
                val codeMatch = OTP_CODE_REGEX.find(searchableText)
                if (codeMatch != null) {
                    tags.add(NotificationTag.OTP)
                    matchedRules.add(RULE_OTP_CONTEXT_CODE)
                    extractedOtp = codeMatch.value
                }
            }
        }

        // 4. Payment / Transaction rule: currency amount + payment verb (AC-19.4)
        runCatching {
            if (searchableText.isNotEmpty() &&
                CURRENCY_AMOUNT_REGEX.containsMatchIn(searchableText) &&
                matchesAny(searchableText, transactionMatchers)
            ) {
                tags.add(NotificationTag.TRANSACTION)
                matchedRules.add(RULE_PAYMENT_CURRENCY_VERB)
            }
        }

        // 5. Content rule: derived content category (News, Audio, Video, Images)
        runCatching {
            if (input.isContentCategory) {
                tags.add(NotificationTag.CONTENT)
                matchedRules.add(RULE_CONTENT_CATEGORY)
            }
        }

        // 6. Suppression decision (precedence: APP_RULE > GROUP_CHAT > PROMO > CONTENT)
        val matchedHideReason: HideReason? = when {
            input.isAppSuppressed -> HideReason.APP_RULE
            settings.hideGroupChats && NotificationTag.GROUP_CHAT in tags -> HideReason.GROUP_CHAT
            settings.hidePromotions && NotificationTag.PROMOTIONAL in tags -> HideReason.PROMO
            settings.hideContent && NotificationTag.CONTENT in tags -> HideReason.CONTENT
            else -> null
        }

        val isPersistentOrNonClearable = input.isPersistent || !input.isClearable
        val shouldSuppress: Boolean
        val useSnooze: Boolean
        val blockedByOngoing: Boolean
        if (matchedHideReason != null) {
            if (isProtectedSystemAlert(input.packageName, input.platformCategory, isPersistentOrNonClearable)) {
                // OS-protected persistent alerts (active phone calls, core Android/SystemUI VPN/Device Admin)
                shouldSuppress = false
                useSnooze = false
                blockedByOngoing = true
                matchedRules.add(RULE_ONGOING_NOT_CANCELLED)
            } else {
                shouldSuppress = true
                useSnooze = isPersistentOrNonClearable
                blockedByOngoing = false
                matchedRules.add(suppressionRuleId(matchedHideReason))
            }
        } else {
            shouldSuppress = false
            useSnooze = false
            blockedByOngoing = false
        }

        return RuleEvaluationResult(
            tags = tags,
            matchedRuleIds = matchedRules,
            extractedOtpCode = extractedOtp,
            shouldSuppressInShade = shouldSuppress,
            hideReason = if (shouldSuppress) matchedHideReason else null,
            blockedByOngoing = blockedByOngoing,
            useSnooze = useSnooze,
        )
    }

    private fun buildSearchableSample(title: String?, body: String?): String {
        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim()?.take(BODY_SAMPLE_LIMIT).orEmpty()
        return when {
            cleanTitle.isEmpty() -> cleanBody
            cleanBody.isEmpty() -> cleanTitle
            else -> "$cleanTitle\n$cleanBody"
        }
    }

    private fun matchesAny(text: String, matchers: List<Regex>): Boolean {
        return matchers.any { it.containsMatchIn(text) }
    }

    private fun suppressionRuleId(reason: HideReason): String = when (reason) {
        HideReason.APP_RULE -> RULE_SUPPRESS_APP
        HideReason.GROUP_CHAT -> RULE_SUPPRESS_GROUP_CHAT
        HideReason.PROMO -> RULE_SUPPRESS_PROMO
        HideReason.CONTENT -> RULE_SUPPRESS_CONTENT
    }

    companion object {
        private const val BODY_SAMPLE_LIMIT = 512

        // Platform Notification.CATEGORY_* constant values (kept as literals so RuleEngine stays pure JVM)
        const val CATEGORY_PROMO = "promo"
        const val CATEGORY_RECOMMENDATION = "recommendation"
        const val CATEGORY_MESSAGE = "msg"
        const val CATEGORY_CALL = "call"

        // Core OS packages whose persistent alerts (VPN, Device Admin, USB, system UI) cannot be snoozed
        private val PROTECTED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
        )

        fun isProtectedSystemAlert(
            packageName: String,
            platformCategory: String?,
            isPersistent: Boolean,
        ): Boolean {
            if (!isPersistent) return false
            if (platformCategory?.equals(CATEGORY_CALL, ignoreCase = true) == true) return true
            return packageName in PROTECTED_SYSTEM_PACKAGES
        }

        // Stable rule IDs recorded on NotificationRecordEntity (F-19 AC-19.5, F-20 AC-20.3)
        const val RULE_PLATFORM_PROMO = "platform_promo"
        const val RULE_KEYWORD_PROMO = "keyword_promo"
        const val RULE_GROUP_CHAT_EXTRA = "group_chat_extra"
        const val RULE_GROUP_CHAT_SENDERS = "group_chat_senders"
        const val RULE_GROUP_CHAT_SUMMARY = "group_chat_summary"
        const val RULE_OTP_CONTEXT_CODE = "otp_context_code"
        const val RULE_PAYMENT_CURRENCY_VERB = "payment_currency_verb"
        const val RULE_CONTENT_CATEGORY = "content_category"
        const val RULE_SUPPRESS_APP = "suppress_app_rule"
        const val RULE_SUPPRESS_GROUP_CHAT = "suppress_group_chat"
        const val RULE_SUPPRESS_PROMO = "suppress_promo"
        const val RULE_SUPPRESS_CONTENT = "suppress_content"
        const val RULE_ONGOING_NOT_CANCELLED = "ongoing_not_cancelled"

        val SUPPRESSION_RULE_IDS = setOf(
            RULE_SUPPRESS_APP,
            RULE_SUPPRESS_GROUP_CHAT,
            RULE_SUPPRESS_PROMO,
            RULE_SUPPRESS_CONTENT,
        )

        private val OTP_CODE_REGEX = Regex("(?<!\\d)\\d{4,8}(?!\\d)")

        // Matches currency symbol or 3-letter ISO code next to a numeric amount (e.g. $42.50, ₹1,200, INR 500, 25.00 USD)
        private val CURRENCY_AMOUNT_REGEX = Regex(
            pattern = "(?:[\\$€£₹¥]\\s?\\d[\\d,]*(?:\\.\\d{1,2})?|(?:USD|EUR|GBP|INR|AUD|CAD|JPY|CHF|SGD)\\s?\\d[\\d,]*(?:\\.\\d{1,2})?|\\d[\\d,]*(?:\\.\\d{1,2})?\\s?(?:USD|EUR|GBP|INR|AUD|CAD|JPY|CHF|SGD))",
            option = RegexOption.IGNORE_CASE,
        )

        private fun compileKeywordRegex(keyword: String): Regex {
            val escaped = Regex.escape(keyword)
            val prefix = if (keyword.first().isLetterOrDigit()) "\\b" else ""
            val suffix = if (keyword.last().isLetterOrDigit()) "\\b" else ""
            return Regex("$prefix$escaped$suffix", RegexOption.IGNORE_CASE)
        }
    }
}
