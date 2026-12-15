package dev.premtechworks.noticue.domain.rules

import dev.premtechworks.noticue.domain.model.HideReason
import dev.premtechworks.noticue.domain.model.NotificationTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Deterministic JVM unit tests for [RuleEngine] and [RuleKeywordCatalog]
 * covering SPEC.md F-07, F-19 (AC-19.1..AC-19.6), and F-20 (AC-20.1..AC-20.4).
 */
class RuleEngineTest {

    private lateinit var catalog: RuleKeywordCatalog
    private lateinit var engine: RuleEngine

    @Before
    fun setUp() {
        val rulesFile = listOf(
            File("src/main/res/raw/rules_en.txt"),
            File("app/src/main/res/raw/rules_en.txt"),
        ).firstOrNull { it.exists() }
        catalog = if (rulesFile != null) {
            RuleKeywordCatalog.parse(rulesFile.readText())
        } else {
            RuleKeywordCatalog.fallback()
        }
        engine = RuleEngine(catalog)
    }

    @Test
    fun F19_catalogParse_ignoresCommentsAndNormalizesSections() {
        val raw = """
            # Comment line
            
            [PROMOTIONAL]
            Flash Sale
            % Off
            
            [OTP]
            Verification Code
            
            [TRANSACTION]
            Debited
        """.trimIndent()

        val parsed = RuleKeywordCatalog.parse(raw)
        assertEquals(listOf("flash sale", "% off"), parsed.promotionalKeywords)
        assertEquals(listOf("verification code"), parsed.otpKeywords)
        assertEquals(listOf("debited"), parsed.transactionKeywords)
    }

    @Test
    fun F19_bundledRulesEnResource_isNonEmptyForAllSections() {
        assertTrue("Expected promotional keywords in rules_en.txt", catalog.promotionalKeywords.isNotEmpty())
        assertTrue("Expected OTP keywords in rules_en.txt", catalog.otpKeywords.isNotEmpty())
        assertTrue("Expected transaction keywords in rules_en.txt", catalog.transactionKeywords.isNotEmpty())
    }

    @Test
    fun F19_AC19_1_promotionalDetectedViaPlatformCategoryBeforeKeywords() {
        val result = engine.evaluate(
            input = baseInput(
                title = "New arrival",
                body = "Check out what is new today.",
                platformCategory = RuleEngine.CATEGORY_PROMO,
            ),
            settings = RuleEvaluationSettings(hidePromotions = true),
        )

        assertTrue(NotificationTag.PROMOTIONAL in result.tags)
        assertTrue(RuleEngine.RULE_PLATFORM_PROMO in result.matchedRuleIds)
        assertFalse(RuleEngine.RULE_KEYWORD_PROMO in result.matchedRuleIds)
        assertTrue(result.shouldSuppressInShade)
        assertEquals(HideReason.PROMO, result.hideReason)
    }

    @Test
    fun F19_AC19_1_promotionalKeywordRespectsWordBoundaries() {
        val positive = engine.evaluate(
            input = baseInput(
                title = "Weekend Flash Sale!",
                body = "Get 40% off sitewide with promo code SAVE40.",
            ),
            settings = RuleEvaluationSettings(hidePromotions = true),
        )
        assertTrue(NotificationTag.PROMOTIONAL in positive.tags)
        assertTrue(RuleEngine.RULE_KEYWORD_PROMO in positive.matchedRuleIds)
        assertTrue(positive.shouldSuppressInShade)
        assertEquals(HideReason.PROMO, positive.hideReason)

        // Substring false positive check: "wholesale" contains "sale" but must NOT match \bsale\b
        val negative = engine.evaluate(
            input = baseInput(
                title = "Order update",
                body = "Your wholesale supplier confirmed delivery for Monday.",
            ),
            settings = RuleEvaluationSettings(hidePromotions = true),
        )
        assertFalse(NotificationTag.PROMOTIONAL in negative.tags)
        assertFalse(negative.shouldSuppressInShade)
        assertNull(negative.hideReason)
    }

    @Test
    fun F19_AC19_1_bodySampleStopsAt512Characters() {
        val padding = "a ".repeat(260) // 520 chars before keyword
        val result = engine.evaluate(
            input = baseInput(
                title = "Regular update",
                body = "${padding}flash sale",
            ),
            settings = RuleEvaluationSettings(hidePromotions = true),
        )
        assertFalse("Keywords past 512 chars must not trigger promo rule", NotificationTag.PROMOTIONAL in result.tags)
    }

    @Test
    fun F19_AC19_2_groupChatDetectedFromExtraSendersOrSummary_butNotOneToOne() {
        val byExtra = engine.evaluate(
            input = baseInput(
                title = "Weekend Hiking",
                body = "Sam: See you at 8am",
                platformCategory = RuleEngine.CATEGORY_MESSAGE,
                isGroupConversation = true,
            ),
            settings = RuleEvaluationSettings(hideGroupChats = true),
        )
        assertTrue(NotificationTag.GROUP_CHAT in byExtra.tags)
        assertTrue(RuleEngine.RULE_GROUP_CHAT_EXTRA in byExtra.matchedRuleIds)
        assertTrue(byExtra.shouldSuppressInShade)
        assertEquals(HideReason.GROUP_CHAT, byExtra.hideReason)

        val bySenders = engine.evaluate(
            input = baseInput(
                title = "Team Chat",
                body = "Multiple messages",
                distinctSenderCount = 3,
            ),
            settings = RuleEvaluationSettings(hideGroupChats = true),
        )
        assertTrue(NotificationTag.GROUP_CHAT in bySenders.tags)
        assertTrue(RuleEngine.RULE_GROUP_CHAT_SENDERS in bySenders.matchedRuleIds)

        val bySummary = engine.evaluate(
            input = baseInput(
                title = "Messages",
                body = "4 new messages",
                platformCategory = RuleEngine.CATEGORY_MESSAGE,
                isGroupSummary = true,
            ),
            settings = RuleEvaluationSettings(hideGroupChats = true),
        )
        assertTrue(NotificationTag.GROUP_CHAT in bySummary.tags)
        assertTrue(RuleEngine.RULE_GROUP_CHAT_SUMMARY in bySummary.matchedRuleIds)

        // 1:1 direct message must NOT be tagged as group chat
        val directMessage = engine.evaluate(
            input = baseInput(
                title = "Alex",
                body = "Are we still on for lunch?",
                platformCategory = RuleEngine.CATEGORY_MESSAGE,
                isGroupConversation = false,
                distinctSenderCount = 1,
                isGroupSummary = false,
            ),
            settings = RuleEvaluationSettings(hideGroupChats = true),
        )
        assertFalse(NotificationTag.GROUP_CHAT in directMessage.tags)
        assertFalse(directMessage.shouldSuppressInShade)
    }

    @Test
    fun F19_AC19_3_otpExtractedOnlyWithContextKeywordAnd4To8Digits() {
        val valid = engine.evaluate(
            input = baseInput(
                title = "Sign-in verification code",
                body = "Use 482913 to verify your account. Do not share this code.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertTrue(NotificationTag.OTP in valid.tags)
        assertTrue(RuleEngine.RULE_OTP_CONTEXT_CODE in valid.matchedRuleIds)
        assertEquals("482913", valid.extractedOtpCode)

        // Digits without OTP context keyword
        val noContext = engine.evaluate(
            input = baseInput(
                title = "Package tracking",
                body = "Box 482913 arrived at the front porch.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertFalse(NotificationTag.OTP in noContext.tags)
        assertNull(noContext.extractedOtpCode)

        // Too short (3 digits) or too long (9 digits)
        val invalidLength = engine.evaluate(
            input = baseInput(
                title = "Your OTP code",
                body = "Short 123 or reference 123456789.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertFalse(NotificationTag.OTP in invalidLength.tags)
        assertNull(invalidLength.extractedOtpCode)
    }

    @Test
    fun F19_AC19_4_paymentRequiresCurrencyAmountAndPaymentVerb() {
        val validSymbol = engine.evaluate(
            input = baseInput(
                title = "Card alert",
                body = "Your card ending 4242 was debited $48.50 at Metro Market.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertTrue(NotificationTag.TRANSACTION in validSymbol.tags)
        assertTrue(RuleEngine.RULE_PAYMENT_CURRENCY_VERB in validSymbol.matchedRuleIds)

        val validIso = engine.evaluate(
            input = baseInput(
                title = "Bank transfer",
                body = "INR 1,250.00 credited to your savings account.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertTrue(NotificationTag.TRANSACTION in validIso.tags)

        val noCurrency = engine.evaluate(
            input = baseInput(
                title = "Payment reminder",
                body = "Your monthly payment is due tomorrow.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertFalse(NotificationTag.TRANSACTION in noCurrency.tags)

        val noVerb = engine.evaluate(
            input = baseInput(
                title = "Weather & travel",
                body = "Tickets start at $25 this spring.",
            ),
            settings = RuleEvaluationSettings(),
        )
        assertFalse(NotificationTag.TRANSACTION in noVerb.tags)
    }

    @Test
    fun F20_suppressionPrecedence_appRuleBeatsGroupChatBeatsPromoBeatsContent() {
        val allMatchInput = baseInput(
            title = "Flash Sale group alert",
            body = "Limited time discount!",
            isGroupConversation = true,
            isAppSuppressed = true,
            isContentCategory = true,
        )
        val allEnabled = RuleEvaluationSettings(
            hideGroupChats = true,
            hidePromotions = true,
            hideContent = true,
        )

        // 1. App rule wins over everything
        val appWins = engine.evaluate(allMatchInput, allEnabled)
        assertEquals(HideReason.APP_RULE, appWins.hideReason)
        assertTrue(RuleEngine.RULE_SUPPRESS_APP in appWins.matchedRuleIds)

        // 2. Group chat wins when app rule is off
        val groupWins = engine.evaluate(allMatchInput.copy(isAppSuppressed = false), allEnabled)
        assertEquals(HideReason.GROUP_CHAT, groupWins.hideReason)
        assertTrue(RuleEngine.RULE_SUPPRESS_GROUP_CHAT in groupWins.matchedRuleIds)

        // 3. Promo wins when app rule and group chat are off
        val promoWins = engine.evaluate(
            allMatchInput.copy(isAppSuppressed = false, isGroupConversation = false),
            allEnabled,
        )
        assertEquals(HideReason.PROMO, promoWins.hideReason)
        assertTrue(RuleEngine.RULE_SUPPRESS_PROMO in promoWins.matchedRuleIds)

        // 4. Content wins when only content applies
        val contentWins = engine.evaluate(
            baseInput(title = "Breaking news", body = "Morning briefing", isContentCategory = true),
            allEnabled,
        )
        assertEquals(HideReason.CONTENT, contentWins.hideReason)
        assertTrue(RuleEngine.RULE_SUPPRESS_CONTENT in contentWins.matchedRuleIds)
    }

    @Test
    fun F20_persistentAppNotificationUsesSnoozeWhenSuppressed() {
        val result = engine.evaluate(
            input = baseInput(
                packageName = "com.naukri.app",
                title = "Job alerts active",
                body = "50% more profile views today",
                isClearable = false,
                isPersistent = true,
                isAppSuppressed = true,
            ),
            settings = RuleEvaluationSettings(hidePromotions = true),
        )

        assertTrue("Non-protected persistent app notifications should be suppressed via snooze", result.shouldSuppressInShade)
        assertTrue("Persistent notifications must use snoozeNotification fallback", result.useSnooze)
        assertEquals(HideReason.APP_RULE, result.hideReason)
        assertFalse(result.blockedByOngoing)
        assertFalse(RuleEngine.RULE_ONGOING_NOT_CANCELLED in result.matchedRuleIds)
    }

    @Test
    fun F20_AC20_3_protectedSystemOngoingAlertIsNotSnoozedAndRecordsIndicator() {
        val callResult = engine.evaluate(
            input = baseInput(
                packageName = "com.google.android.dialer",
                title = "Ongoing call",
                body = "01:24",
                platformCategory = RuleEngine.CATEGORY_CALL,
                isClearable = false,
                isPersistent = true,
                isAppSuppressed = true,
            ),
            settings = RuleEvaluationSettings(),
        )

        assertFalse("Ongoing call must never be suppressed", callResult.shouldSuppressInShade)
        assertFalse(callResult.useSnooze)
        assertNull(callResult.hideReason)
        assertTrue(callResult.blockedByOngoing)
        assertTrue(RuleEngine.RULE_ONGOING_NOT_CANCELLED in callResult.matchedRuleIds)

        val systemUiResult = engine.evaluate(
            input = baseInput(
                packageName = "com.android.systemui",
                title = "VPN activated",
                body = "Connected to Work VPN",
                isClearable = false,
                isPersistent = true,
                isAppSuppressed = true,
            ),
            settings = RuleEvaluationSettings(),
        )

        assertFalse("Core system ongoing alert must not be suppressed", systemUiResult.shouldSuppressInShade)
        assertFalse(systemUiResult.useSnooze)
        assertNull(systemUiResult.hideReason)
        assertTrue(systemUiResult.blockedByOngoing)
        assertTrue(RuleEngine.RULE_ONGOING_NOT_CANCELLED in systemUiResult.matchedRuleIds)
    }

    @Test
    fun F19_AC19_6_malformedEmptyAndNullInputsNeverThrow() {
        val result = engine.evaluate(
            input = baseInput(
                title = null,
                body = null,
                platformCategory = "",
            ),
            settings = RuleEvaluationSettings(
                hideGroupChats = true,
                hidePromotions = true,
                hideContent = true,
            ),
        )
        assertTrue(result.tags.isEmpty())
        assertFalse(result.shouldSuppressInShade)
        assertNull(result.extractedOtpCode)
    }

    private fun baseInput(
        packageName: String = "com.example.app",
        title: String? = "Title",
        body: String? = "Body",
        platformCategory: String? = null,
        isGroupSummary: Boolean = false,
        isGroupConversation: Boolean = false,
        distinctSenderCount: Int = 0,
        isClearable: Boolean = true,
        isPersistent: Boolean = !isClearable,
        isAppSuppressed: Boolean = false,
        isContentCategory: Boolean = false,
    ) = RuleEvaluationInput(
        packageName = packageName,
        title = title,
        body = body,
        platformCategory = platformCategory,
        isGroupSummary = isGroupSummary,
        isGroupConversation = isGroupConversation,
        distinctSenderCount = distinctSenderCount,
        isClearable = isClearable,
        isPersistent = isPersistent,
        isAppSuppressed = isAppSuppressed,
        isContentCategory = isContentCategory,
    )
}
