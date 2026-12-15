package dev.premtechworks.noticue.feature.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.AppIconAvatar
import dev.premtechworks.noticue.core.ui.CardRowDivider
import dev.premtechworks.noticue.core.ui.CountBadge
import dev.premtechworks.noticue.core.ui.GroupedCard
import dev.premtechworks.noticue.domain.insights.InsightAppRow
import dev.premtechworks.noticue.domain.insights.InsightOtherBucket
import dev.premtechworks.noticue.domain.insights.InsightsCalculator
import dev.premtechworks.noticue.domain.insights.InsightsRange
import dev.premtechworks.noticue.domain.insights.InsightsSummary

/**
 * Reusable Material 3 cards and rows for the Insights screen (SPEC.md F-32, F-33, PR-10; DESIGN.md D-14).
 * Renders counts, shares, icons, and app labels only — never notification title or body text.
 */
@Composable
internal fun InsightsOverviewCard(
    rangeLabel: String,
    totalCount: Int,
    totalSuppressedCount: Int,
    appCount: Int,
    modifier: Modifier = Modifier,
) {
    val totalCountLabel = pluralStringResource(
        R.plurals.insights_total_notifications,
        totalCount,
        totalCount,
    )
    val hiddenMetricText = pluralStringResource(
        R.plurals.insights_hidden_times,
        totalSuppressedCount,
        totalSuppressedCount,
    )
    val overviewCd = stringResource(
        R.string.insights_overview_cd,
        rangeLabel,
        totalCountLabel,
        hiddenMetricText,
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = overviewCd
            }
            .testTag("insights_overview_card"),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = rangeLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (appCount > 0) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.insights_app_count,
                            appCount,
                            appCount,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = totalCount.toString(),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("insights_total_count"),
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.insights_notifications_noun,
                        totalCount,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp),
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = hiddenMetricText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("insights_hidden_count"),
                    )
                }
            }
        }
    }
}

/**
 * Top apps horizontal bar chart card (SPEC.md F-33 AC-33.1..AC-33.5; DESIGN.md D-14, §3.8).
 * Automatically falls back to a clean plain-text list above 150% font scale so bars never clip.
 */
@Composable
internal fun InsightsBarChartCard(
    summary: InsightsSummary,
    otherExpanded: Boolean,
    usePlainListFallback: Boolean,
    onToggleOtherExpanded: () -> Unit,
    onOpenApp: (packageName: String, appLabel: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chartPrefix = stringResource(R.string.insights_top_apps_header)
    val otherLabel = stringResource(R.string.insights_other_label)
    val chartSummaryCd = InsightsCalculator.buildChartAccessibilitySummary(
        summary = summary,
        prefix = chartPrefix,
        otherLabel = otherLabel,
    )

    GroupedCard(
        modifier = modifier.testTag("insights_bar_chart_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) {
                    heading()
                    if (chartSummaryCd.isNotBlank()) {
                        contentDescription = chartSummaryCd
                    }
                }
                .testTag("insights_chart_summary"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = chartPrefix,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.insights_chart_tap_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        CardRowDivider()

        summary.topChartRows.forEachIndexed { index, row ->
            InsightBarRow(
                row = row,
                usePlainListFallback = usePlainListFallback,
                onClick = { onOpenApp(row.packageName, row.appLabel) },
                modifier = Modifier.testTag("insights_bar_row_${row.packageName}"),
            )
            val hasMoreAfter = index < summary.topChartRows.lastIndex || summary.otherBucket != null
            if (hasMoreAfter) {
                CardRowDivider()
            }
        }

        val other = summary.otherBucket
        if (other != null) {
            InsightOtherBarRow(
                bucket = other,
                expanded = otherExpanded,
                usePlainListFallback = usePlainListFallback,
                onToggleExpanded = onToggleOtherExpanded,
                onOpenApp = onOpenApp,
            )
        }
    }
}

@Composable
private fun InsightBarRow(
    row: InsightAppRow,
    usePlainListFallback: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hiddenText = pluralStringResource(
        R.plurals.insights_hidden_times,
        row.suppressedCount,
        row.suppressedCount,
    )
    val rowCd = stringResource(
        R.string.insights_app_row_cd,
        row.appLabel,
        row.totalCount,
        row.sharePercent,
        hiddenText,
    )
    val countShareText = stringResource(
        R.string.insights_count_share,
        row.totalCount,
        row.sharePercent,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = rowCd
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconAvatar(
            packageName = row.packageName,
            appLabel = row.appLabel,
            size = 32.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (usePlainListFallback) {
                Text(
                    text = row.appLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (row.suppressedCount > 0) {
                        "$countShareText · $hiddenText"
                    } else {
                        countShareText
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = row.appLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = countShareText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                LinearProgressIndicator(
                    progress = { row.barFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun InsightOtherBarRow(
    bucket: InsightOtherBucket,
    expanded: Boolean,
    usePlainListFallback: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenApp: (packageName: String, appLabel: String) -> Unit,
) {
    val expandedStateText = if (expanded) {
        stringResource(R.string.a11y_state_expanded)
    } else {
        stringResource(R.string.a11y_state_collapsed)
    }
    val otherTitle = pluralStringResource(
        R.plurals.insights_other_apps_title,
        bucket.appCount,
        bucket.appCount,
    )
    val countShareText = stringResource(
        R.string.insights_count_share,
        bucket.totalCount,
        bucket.sharePercent,
    )
    val otherCd = stringResource(
        R.string.insights_other_row_cd,
        otherTitle,
        bucket.totalCount,
        bucket.sharePercent,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable(role = Role.Button, onClick = onToggleExpanded)
                .semantics(mergeDescendants = true) {
                    contentDescription = otherCd
                    stateDescription = expandedStateText
                }
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("insights_other_row"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (usePlainListFallback) {
                    Text(
                        text = otherTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = countShareText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = otherTitle,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = countShareText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { bucket.barFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .testTag("insights_other_expanded_list"),
            ) {
                bucket.apps.forEach { row ->
                    CardRowDivider()
                    InsightRankedAppRow(
                        row = row,
                        onClick = { onOpenApp(row.packageName, row.appLabel) },
                        modifier = Modifier.testTag("insights_other_app_${row.packageName}"),
                    )
                }
            }
        }
    }
}

/**
 * Full ranked list row without bars so long tails remain scannable (DESIGN.md D-14 component 5).
 */
@Composable
internal fun InsightRankedAppRow(
    row: InsightAppRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hiddenLabel = if (row.suppressedCount > 0) {
        pluralStringResource(
            R.plurals.insights_hidden_times,
            row.suppressedCount,
            row.suppressedCount,
        )
    } else {
        stringResource(R.string.insights_not_hidden)
    }
    val rowCd = stringResource(
        R.string.insights_app_row_cd,
        row.appLabel,
        row.totalCount,
        row.sharePercent,
        hiddenLabel,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = rowCd
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconAvatar(
            packageName = row.packageName,
            appLabel = row.appLabel,
            size = 36.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.appLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hiddenLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CountBadge(count = row.totalCount)
            Text(
                text = stringResource(R.string.insights_share_percent, row.sharePercent),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Privacy reassurance footnote explicitly stating counts only, no message content (PR-10, D-14).
 */
@Composable
internal fun InsightsPrivacyFootnote(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp),
        )
        Text(
            text = stringResource(R.string.insights_privacy_footnote),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Skeleton placeholder shown only if initial Insights loading exceeds 300 ms (DESIGN.md §4, D-14).
 */
@Composable
internal fun InsightsChartSkeleton(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("insights_loading_skeleton"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {}
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(4) { idx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.45f)
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.95f - idx * 0.16f)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun insightsRangeLabel(range: InsightsRange): String = when (range) {
    InsightsRange.TODAY -> stringResource(R.string.insights_range_today_full)
    InsightsRange.SEVEN_DAYS -> stringResource(R.string.insights_range_7d_full)
    InsightsRange.THIRTY_DAYS -> stringResource(R.string.insights_range_30d_full)
}

@Composable
internal fun insightsRangeShortLabel(range: InsightsRange): String = when (range) {
    InsightsRange.TODAY -> stringResource(R.string.insights_range_today)
    InsightsRange.SEVEN_DAYS -> stringResource(R.string.insights_range_7d)
    InsightsRange.THIRTY_DAYS -> stringResource(R.string.insights_range_30d)
}
