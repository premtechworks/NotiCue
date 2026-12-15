package dev.premtechworks.noticue.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.premtechworks.noticue.R
import dev.premtechworks.noticue.core.ui.NotiCueEmptyState
import dev.premtechworks.noticue.core.ui.NotiCueModalBottomSheet
import dev.premtechworks.noticue.domain.model.NotificationTag

/**
 * Single compact horizontal filter bar directly beneath the Search input field
 * (SPEC.md F-25, F-26; DESIGN.md D-06).
 *
 * - Chip 1: "Filters" (or "Filters (N)") opening the full filter bottom sheet.
 * - Chip 2: "Status" dropdown chip (shows active status + inline clear icon when filtered).
 * - Chip 3: "Category" dropdown chip (shows active category + inline clear icon when filtered).
 * - Optional active smart-type chip when a Quick filter / Smart type is selected.
 * - Trailing "Clear all" text button shown only when at least one filter is active.
 */
@Composable
internal fun SearchFilterBar(
    scope: SearchScope,
    selectedSmartTag: NotificationTag?,
    selectedGroup: String?,
    availableGroups: List<String>,
    activeFilterCount: Int,
    onOpenFiltersSheet: () -> Unit,
    onSelectScope: (SearchScope) -> Unit,
    onSelectSmartTag: (NotificationTag?) -> Unit,
    onSelectGroup: (String?) -> Unit,
    onClearAllFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var statusMenuExpanded by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }

    val statusActive = scope != SearchScope.ALL
    val statusChipLabel = if (statusActive) {
        scopeLabel(scope)
    } else {
        stringResource(R.string.search_filter_status)
    }

    val categoryActive = selectedGroup != null
    val categoryChipLabel = selectedGroup ?: stringResource(R.string.search_filter_category)

    val filtersLabel = if (activeFilterCount > 0) {
        stringResource(R.string.search_filter_trigger_count, activeFilterCount)
    } else {
        stringResource(R.string.search_filter_trigger)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("search_filter_bar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Chip 1: All Filters trigger
        FilterChip(
            selected = activeFilterCount > 0,
            onClick = onOpenFiltersSheet,
            label = { Text(text = filtersLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            modifier = Modifier.testTag("search_filters_trigger"),
        )

        // Chip 2: Status dropdown chip
        Box {
            FilterChip(
                selected = statusActive,
                onClick = { statusMenuExpanded = true },
                label = { Text(text = statusChipLabel) },
                trailingIcon = {
                    if (statusActive) {
                        ChipClearIcon(
                            contentDescription = stringResource(
                                R.string.search_filter_clear_chip_cd,
                                statusChipLabel,
                            ),
                            onClick = { onSelectScope(SearchScope.ALL) },
                            testTag = "search_filter_status_clear",
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
                modifier = Modifier.testTag("search_filter_status_chip"),
            )
            DropdownMenu(
                expanded = statusMenuExpanded,
                onDismissRequest = { statusMenuExpanded = false },
            ) {
                SearchScope.entries.forEach { option ->
                    val optionLabel = scopeLabel(option)
                    DropdownMenuItem(
                        text = { Text(text = optionLabel) },
                        trailingIcon = if (scope == option) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            statusMenuExpanded = false
                            onSelectScope(option)
                        },
                        modifier = Modifier.testTag("search_scope_${option.name.lowercase()}"),
                    )
                }
            }
        }

        // Chip 3: Category dropdown chip (when groups exist)
        if (availableGroups.isNotEmpty()) {
            Box {
                FilterChip(
                    selected = categoryActive,
                    onClick = { categoryMenuExpanded = true },
                    label = { Text(text = categoryChipLabel) },
                    trailingIcon = {
                        if (categoryActive) {
                            ChipClearIcon(
                                contentDescription = stringResource(
                                    R.string.search_filter_clear_chip_cd,
                                    categoryChipLabel,
                                ),
                                onClick = { onSelectGroup(null) },
                                testTag = "search_filter_category_clear",
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                    modifier = Modifier.testTag("search_filter_category_chip"),
                )
                DropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.filter_all)) },
                        trailingIcon = if (selectedGroup == null) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            categoryMenuExpanded = false
                            onSelectGroup(null)
                        },
                        modifier = Modifier.testTag("search_group_all"),
                    )
                    availableGroups.forEach { groupName ->
                        DropdownMenuItem(
                            text = { Text(text = groupName) },
                            trailingIcon = if (selectedGroup == groupName) {
                                {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                categoryMenuExpanded = false
                                onSelectGroup(groupName)
                            },
                            modifier = Modifier.testTag("search_group_$groupName"),
                        )
                    }
                }
            }
        }

        // Active smart-type chip (shown inline when a smart filter is active so it's 1-tap removable)
        if (selectedSmartTag != null) {
            val smartName = tagSheetDisplayName(selectedSmartTag)
            FilterChip(
                selected = true,
                onClick = { onSelectSmartTag(null) },
                label = { Text(text = smartName) },
                leadingIcon = {
                    Icon(
                        imageVector = tagSheetIcon(selectedSmartTag),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(
                            R.string.search_filter_clear_chip_cd,
                            smartName,
                        ),
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.testTag("search_filter_smart_chip"),
            )
        }

        // Trailing "Clear all" text button only when at least one filter is active
        if (activeFilterCount > 0) {
            TextButton(
                onClick = onClearAllFilters,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("search_filter_clear_all"),
            ) {
                Text(text = stringResource(R.string.search_filter_clear_all))
            }
        }
    }
}

@Composable
private fun ChipClearIcon(
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * Full Search Filters modal bottom sheet triggered by the "Filters" chip.
 * Contains Status segmented buttons, Smart types chips, Categories chips, and Reset/Apply footer.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SearchFiltersBottomSheet(
    currentScope: SearchScope,
    currentSmartTag: NotificationTag?,
    currentGroup: String?,
    availableGroups: List<String>,
    tagShortcuts: List<TagShortcutCount>,
    onApply: (SearchScope, NotificationTag?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draftScope by remember(currentScope) { mutableStateOf(currentScope) }
    var draftSmartTag by remember(currentSmartTag) { mutableStateOf(currentSmartTag) }
    var draftGroup by remember(currentGroup) { mutableStateOf(currentGroup) }

    NotiCueModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = stringResource(R.string.search_filter_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // Status section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.search_filter_section_status),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    val scopes = SearchScope.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        scopes.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = draftScope == option,
                                onClick = { draftScope = option },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = scopes.size,
                                ),
                                modifier = Modifier.testTag(
                                    "search_sheet_scope_${option.name.lowercase()}",
                                ),
                            ) {
                                Text(text = scopeLabel(option))
                            }
                        }
                    }
                }

                // Smart types section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.search_filter_section_smart_types),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        tagShortcuts.forEach { shortcut ->
                            val name = tagSheetDisplayName(shortcut.tag)
                            val isSelected = draftSmartTag == shortcut.tag
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    draftSmartTag = if (isSelected) null else shortcut.tag
                                },
                                label = {
                                    Text(
                                        text = stringResource(
                                            R.string.search_tag_chip_label,
                                            name,
                                            shortcut.count,
                                        ),
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = tagSheetIcon(shortcut.tag),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                modifier = Modifier.testTag(
                                    "search_sheet_smart_${shortcut.tag.name.lowercase()}",
                                ),
                            )
                        }
                    }
                }

                // Categories section
                if (availableGroups.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.search_filter_section_categories),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { heading() },
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = draftGroup == null,
                                onClick = { draftGroup = null },
                                label = { Text(text = stringResource(R.string.filter_all)) },
                                modifier = Modifier.testTag("search_sheet_group_all"),
                            )
                            availableGroups.forEach { groupName ->
                                FilterChip(
                                    selected = draftGroup == groupName,
                                    onClick = { draftGroup = groupName },
                                    label = { Text(text = groupName) },
                                    modifier = Modifier.testTag("search_sheet_group_$groupName"),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(12.dp))

            val hasDraftFilters = draftScope != SearchScope.ALL ||
                draftSmartTag != null ||
                draftGroup != null

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        draftScope = SearchScope.ALL
                        draftSmartTag = null
                        draftGroup = null
                    },
                    enabled = hasDraftFilters,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("search_sheet_reset"),
                ) {
                    Text(text = stringResource(R.string.search_filter_reset))
                }
                Button(
                    onClick = {
                        onApply(draftScope, draftSmartTag, draftGroup)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("search_sheet_apply"),
                ) {
                    Text(text = stringResource(R.string.search_filter_apply))
                }
            }
        }
    }
}

/**
 * Search initial empty state with a wrapped "Quick filters" shortcut section above
 * the "Search local history" guidance block.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchQuickFiltersEmptyState(
    tagShortcuts: List<TagShortcutCount>,
    onSelectQuickFilter: (NotificationTag) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.search_quick_filters_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .semantics { heading() }
                .testTag("search_quick_filters_heading"),
        )
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_quick_filters_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tagShortcuts.forEach { shortcut ->
                val name = tagSheetDisplayName(shortcut.tag)
                val icon = tagSheetIcon(shortcut.tag)
                AssistChip(
                    onClick = { onSelectQuickFilter(shortcut.tag) },
                    enabled = shortcut.count > 0,
                    label = {
                        Text(
                            text = stringResource(
                                R.string.search_tag_chip_label,
                                name,
                                shortcut.count,
                            ),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.testTag("search_tag_${shortcut.tag.name.lowercase()}"),
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            NotiCueEmptyState(
                icon = Icons.Outlined.Search,
                title = stringResource(R.string.search_initial_title),
                body = stringResource(R.string.search_initial_body),
            )
        }
    }
}

@Composable
internal fun scopeLabel(scope: SearchScope): String = when (scope) {
    SearchScope.ALL -> stringResource(R.string.search_scope_all)
    SearchScope.ACTIVE -> stringResource(R.string.search_scope_active)
    SearchScope.DISMISSED -> stringResource(R.string.search_scope_dismissed)
}
