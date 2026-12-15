package dev.premtechworks.noticue.core.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.core.ui.theme.NotiCueTheme
import dev.premtechworks.noticue.domain.model.HideReason
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.model.NotificationTag
import dev.premtechworks.noticue.domain.rules.RuleEngine
import dev.premtechworks.noticue.feature.search.SearchEngine

/**
 * Shared notification card anatomy (SPEC.md F-07, F-11, F-12, F-13, F-16, F-43; DESIGN.md §4, D-02, D-05, D-06).
 *
 * - Standard mode (showAppHeader = true): 40 dp rounded app icon in a 56 dp leading gutter + card container.
 * - Compact mode (showAppHeader = false): used inside Per-App History Sheet (D-05) without redundant icon/label.
 * - Supports search term highlighting, OTP masking (PR-05), 4-line collapse (6 lines at 200% font scale),
 *   merged TalkBack announcement, and custom accessibility actions for Dismiss and Delete.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationCard(
    item: NotificationItem,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    effectiveStackCount: Int? = item.stackCount,
    showCountBadge: Boolean = true,
    showAppHeader: Boolean = true,
    showRuleDetails: Boolean = false,
    allowOtpRevealAndCopy: Boolean = false,
    highlightTerms: List<String> = emptyList(),
    isHighlightedOutline: Boolean = false,
    onClick: (() -> Unit)? = null,
    onDismissAction: (() -> Unit)? = null,
    onDeleteAction: (() -> Unit)? = null,
    onOtpCopied: ((showInAppConfirmation: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val collapsedMaxLines = if (fontScale >= 1.8f) 6 else 4

    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    var bodyOverflows by remember(item.id, item.body) { mutableStateOf(false) }

    // F-27 AC-27.4 & PR-05: Use remember (NOT rememberSaveable) so leaving and re-entering
    // any screen or sheet always resets the code back to masked.
    val otpDigits = remember(item.otpCode) {
        if (NotificationTag.OTP in item.tags) {
            OtpClipboardHelper.extractDigitsOnly(item.otpCode)
        } else {
            null
        }
    }
    var otpRevealed by remember(item.id, allowOtpRevealAndCopy) { mutableStateOf(false) }

    val relativeTime = remember(item.updatedAt, nowMillis) {
        RelativeTimeFormatter.format(context, item.updatedAt, nowMillis)
    }

    val maskedTitle = remember(item.title, item.otpCode, otpRevealed, allowOtpRevealAndCopy) {
        if (allowOtpRevealAndCopy && otpRevealed) {
            item.title
        } else {
            SearchEngine.maskOtpInText(item.title, item.otpCode)
        }
    }
    val maskedBody = remember(item.body, item.otpCode, otpRevealed, allowOtpRevealAndCopy) {
        if (allowOtpRevealAndCopy && otpRevealed) {
            item.body
        } else {
            SearchEngine.maskOtpInText(item.body, item.otpCode)
        }
    }

    val hiddenReasonText = if (item.hiddenFromShade) {
        hideReasonLabel(item.hideReason)
    } else {
        null
    }

    val badgeCount = if (showCountBadge) effectiveStackCount?.takeIf { it > 0 } else null
    val badgeCd = badgeCount?.let { pluralStringResource(R.plurals.card_stack_badge_cd, it, it) }

    val dismissLabel = stringResource(R.string.action_dismiss)
    val deleteLabel = stringResource(R.string.action_delete)
    val noTitleFallback = stringResource(R.string.card_no_title)
    val unreadFallback = stringResource(R.string.card_unreadable_field)

    val displayTitle = maskedTitle ?: if (maskedBody == null) unreadFallback else noTitleFallback

    // F-11 AC-11.5: Announce as one merged item in natural visual order
    val cardAccessibilityLabel = buildString {
        if (showAppHeader) {
            append(item.appLabel)
            append(", ")
        }
        append(relativeTime)
        if (badgeCd != null) {
            append(", ")
            append(badgeCd)
        }
        if (hiddenReasonText != null) {
            append(", ")
            append(hiddenReasonText)
        }
        append(", ")
        append(displayTitle)
        if (!maskedBody.isNullOrBlank()) {
            append(", ")
            append(maskedBody)
        }
    }

    val expandLabel = stringResource(
        if (expanded) R.string.action_collapse_cd else R.string.action_expand_cd,
    )
    val customA11yActions = buildList {
        if (bodyOverflows || expanded) {
            add(
                CustomAccessibilityAction(label = expandLabel) {
                    expanded = !expanded
                    true
                },
            )
        }
        if (onDismissAction != null && item.status == NotificationStatus.ACTIVE) {
            add(
                CustomAccessibilityAction(label = dismissLabel) {
                    onDismissAction()
                    true
                },
            )
        }
        if (onDeleteAction != null) {
            add(
                CustomAccessibilityAction(label = deleteLabel) {
                    onDeleteAction()
                    true
                },
            )
        }
    }

    val highlightBg = MaterialTheme.colorScheme.primaryContainer
    val highlightFg = MaterialTheme.colorScheme.onPrimaryContainer

    val containerColor = if (isHighlightedOutline) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (isHighlightedOutline) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        NotiCueTheme.surfaceTokens.cardBorder
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = cardAccessibilityLabel
                if (customA11yActions.isNotEmpty()) {
                    customActions = customA11yActions
                }
            }
            .testTag("notification_card_${item.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        if (showAppHeader) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .padding(top = 6.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                AppIconAvatar(
                    packageName = item.packageName,
                    appLabel = item.appLabel,
                    size = 40.dp,
                )
            }
        }

        Card(
            modifier = Modifier
                .weight(1f)
                .animateContentSize(animationSpec = tween(durationMillis = 150))
                .let { base ->
                    if (onClick != null) {
                        base.clickable(role = Role.Button, onClick = onClick)
                    } else {
                        base
                    }
                },
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = containerColor),
            border = border,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                // Header row: App label + relative timestamp grouped on the left; count badge pinned top-right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (badgeCount != null) 8.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showAppHeader) {
                            Text(
                                text = buildHighlightedText(
                                    text = item.appLabel,
                                    terms = highlightTerms,
                                    highlightBg = highlightBg,
                                    highlightFg = highlightFg,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = relativeTime,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    }
                    if (badgeCount != null) {
                        CountBadge(
                            count = badgeCount,
                            modifier = Modifier.testTag("notification_card_badge_${item.id}"),
                        )
                    }
                }

                // Optional hidden marker pill (F-07 AC-07.1)
                if (hiddenReasonText != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    HiddenMarkerChip(label = hiddenReasonText)
                }

                // F-20 AC-20.3: Ongoing / non-clearable notification matched a suppression rule
                if (RuleEngine.RULE_ONGOING_NOT_CANCELLED in item.matchedRuleIds) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.hidden_ongoing_note),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Title (2 lines max)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = buildHighlightedText(
                        text = displayTitle,
                        terms = highlightTerms,
                        highlightBg = highlightBg,
                        highlightFg = highlightFg,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                // Body (4 lines collapsed, 6 lines at 200% scale, expandable in place with bottom-end chevron)
                if (!maskedBody.isNullOrBlank()) {
                    val showExpandControl = bodyOverflows || expanded
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = buildHighlightedText(
                                text = maskedBody,
                                terms = highlightTerms,
                                highlightBg = highlightBg,
                                highlightFg = highlightFg,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { layoutResult ->
                                if (!expanded) {
                                    bodyOverflows = layoutResult.hasVisualOverflow
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = if (showExpandControl) 28.dp else 0.dp),
                        )

                        if (showExpandControl) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = expandLabel,
                                        onClick = { expanded = !expanded },
                                    )
                                    .testTag("expand_card_${item.id}"),
                                contentAlignment = Alignment.BottomEnd,
                            ) {
                                Icon(
                                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = expandLabel,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                // F-27 AC-27.1..AC-27.5 & D-07: Explicit per-record OTP reveal & digits-only copy bar.
                // Shown only in detail/tag sheets when an extractable code exists (AC-27.5).
                if (allowOtpRevealAndCopy && otpDigits != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OtpCodeActionBar(
                        recordId = item.id,
                        otpDigits = otpDigits,
                        revealed = otpRevealed,
                        onToggleReveal = { otpRevealed = !otpRevealed },
                        onCopyDigits = {
                            val result = OtpClipboardHelper.copyOtpCode(context, otpDigits)
                            if (result.copied) {
                                onOtpCopied?.invoke(result.shouldShowInAppConfirmation)
                            }
                        },
                    )
                }

                // F-19 AC-19.5: Plain-language rule explanations shown in detail view
                if (showRuleDetails) {
                    val ruleExplanations = item.matchedRuleIds.mapNotNull { ruleExplanationLabel(it) }
                    if (ruleExplanations.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ruleExplanations.forEach { explanation ->
                                Text(
                                    text = explanation,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OtpCodeActionBar(
    recordId: Long,
    otpDigits: String,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    onCopyDigits: () -> Unit,
) {
    val codeHiddenCd = stringResource(R.string.assistant_code_hidden_cd)
    val revealLabel = stringResource(if (revealed) R.string.assistant_hide else R.string.assistant_reveal)
    val revealCd = stringResource(if (revealed) R.string.assistant_hide_cd else R.string.assistant_reveal_cd)
    val copyLabel = stringResource(R.string.assistant_copy)
    val copyCd = stringResource(R.string.assistant_copy_cd)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("otp_action_bar_$recordId"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Password,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.assistant_code_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (revealed) otpDigits else SearchEngine.OTP_MASK,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .semantics {
                            if (!revealed) {
                                contentDescription = codeHiddenCd
                            }
                        }
                        .testTag("otp_code_value_$recordId"),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onToggleReveal,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = revealCd }
                        .testTag("otp_reveal_button_$recordId"),
                ) {
                    Icon(
                        imageVector = if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = revealLabel)
                }
                FilledTonalButton(
                    onClick = onCopyDigits,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .semantics { contentDescription = copyCd }
                        .testTag("otp_copy_button_$recordId"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = copyLabel)
                }
            }
        }
    }
}

@Composable
private fun ruleExplanationLabel(ruleId: String): String? = when (ruleId) {
    RuleEngine.RULE_PLATFORM_PROMO -> stringResource(R.string.rule_explain_platform_promo)
    RuleEngine.RULE_KEYWORD_PROMO -> stringResource(R.string.rule_explain_keyword_promo)
    RuleEngine.RULE_GROUP_CHAT_EXTRA -> stringResource(R.string.rule_explain_group_chat_extra)
    RuleEngine.RULE_GROUP_CHAT_SENDERS -> stringResource(R.string.rule_explain_group_chat_senders)
    RuleEngine.RULE_GROUP_CHAT_SUMMARY -> stringResource(R.string.rule_explain_group_chat_summary)
    RuleEngine.RULE_OTP_CONTEXT_CODE -> stringResource(R.string.rule_explain_otp)
    RuleEngine.RULE_PAYMENT_CURRENCY_VERB -> stringResource(R.string.rule_explain_payment)
    RuleEngine.RULE_CONTENT_CATEGORY -> stringResource(R.string.rule_explain_content)
    else -> null
}

/**
 * Consistent swipe wrapper across Inbox, Per-App Sheet, and Search (SPEC.md F-16, DESIGN.md D-02):
 * - Swipe start (EndToStart) -> Dismiss (active records only)
 * - Swipe end (StartToEnd) -> Delete
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableNotificationCard(
    item: NotificationItem,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    effectiveStackCount: Int? = item.stackCount,
    showCountBadge: Boolean = true,
    showAppHeader: Boolean = true,
    showRuleDetails: Boolean = false,
    allowOtpRevealAndCopy: Boolean = false,
    highlightTerms: List<String> = emptyList(),
    isHighlightedOutline: Boolean = false,
    resetKey: Int = 0,
    onClick: (() -> Unit)? = null,
    onOtpCopied: ((showInAppConfirmation: Boolean) -> Unit)? = null,
) {
    val canDismiss = item.status == NotificationStatus.ACTIVE
    val swipeState = rememberSwipeToDismissBoxState(
        confirmValueChange = { targetValue ->
            when (targetValue) {
                SwipeToDismissBoxValue.EndToStart -> {
                    if (canDismiss) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                SwipeToDismissBoxValue.StartToEnd -> {
                    onDelete()
                    true
                }
                SwipeToDismissBoxValue.Settled -> true
            }
        },
    )

    // Ensure restored items (via Undo) or recomposed rows always settle cleanly rather than
    // inheriting a previously swiped-out state from SaveableStateHolder.
    LaunchedEffect(item.id, item.status, resetKey) {
        if (swipeState.currentValue != SwipeToDismissBoxValue.Settled) {
            swipeState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }

    SwipeToDismissBox(
        state = swipeState,
        modifier = modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = canDismiss,
        backgroundContent = {
            val direction = swipeState.dismissDirection
            val bgColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.errorContainer
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.secondaryContainer
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            val fgColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.onErrorContainer
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.onSecondaryContainer
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            val alignment = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                SwipeToDismissBoxValue.Settled -> Alignment.Center
            }
            val icon = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> Icons.Outlined.Delete
                SwipeToDismissBoxValue.EndToStart -> Icons.Outlined.Done
                SwipeToDismissBoxValue.Settled -> null
            }
            val label = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> stringResource(R.string.action_delete)
                SwipeToDismissBoxValue.EndToStart -> stringResource(R.string.action_dismiss)
                SwipeToDismissBoxValue.Settled -> null
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.large)
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
                contentAlignment = alignment,
            ) {
                if (icon != null && label != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = fgColor,
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = fgColor,
                        )
                    }
                }
            }
        },
    ) {
        NotificationCard(
            item = item,
            nowMillis = nowMillis,
            effectiveStackCount = effectiveStackCount,
            showCountBadge = showCountBadge,
            showAppHeader = showAppHeader,
            showRuleDetails = showRuleDetails,
            allowOtpRevealAndCopy = allowOtpRevealAndCopy,
            highlightTerms = highlightTerms,
            isHighlightedOutline = isHighlightedOutline,
            onClick = onClick,
            onDismissAction = if (canDismiss) onDismiss else null,
            onDeleteAction = onDelete,
            onOtpCopied = onOtpCopied,
        )
    }
}

@Composable
fun CountBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    val text = if (count > 99) "99+" else count.toString()
    Surface(
        modifier = modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun HiddenMarkerChip(
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.VisibilityOff,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun hideReasonLabel(reason: HideReason?): String = when (reason) {
    HideReason.APP_RULE -> stringResource(R.string.hidden_reason_app)
    HideReason.PROMO -> stringResource(R.string.hidden_reason_promo)
    HideReason.GROUP_CHAT -> stringResource(R.string.hidden_reason_group_chat)
    HideReason.CONTENT -> stringResource(R.string.hidden_reason_content)
    null -> stringResource(R.string.hidden_label)
}

/**
 * Three calm non-shimmer skeleton placeholders shown only when initial load exceeds 300 ms (F-18 AC-18.2, D-02).
 */
@Composable
fun NotificationSkeletonList(
    modifier: Modifier = Modifier,
    showAvatar: Boolean = true,
    count: Int = 3,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(count) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                if (showAvatar) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .padding(top = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                    }
                }
                Card(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = NotiCueTheme.surfaceTokens.cardBorder,
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(16.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.95f)
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inline error surface with stable error code and working retry button (F-18 AC-18.3, DESIGN.md §4).
 * Never exposes exception messages or stack traces.
 */
@Composable
fun NotiCueErrorState(
    errorCode: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 480.dp)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.error_load_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.error_load_body, errorCode),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("error_retry_button"),
        ) {
            Text(text = stringResource(R.string.error_retry))
        }
    }
}

fun buildHighlightedText(
    text: String,
    terms: List<String>,
    highlightBg: Color,
    highlightFg: Color,
): AnnotatedString {
    if (terms.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val ranges = SearchEngine.findHighlightRanges(text, terms)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val style = SpanStyle(
            background = highlightBg,
            color = highlightFg,
            fontWeight = FontWeight.SemiBold,
        )
        for (range in ranges) {
            addStyle(style, start = range.first, end = range.last + 1)
        }
    }
}
