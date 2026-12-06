package com.recthor.torchplayer.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.search.SearchNormalizer
import com.recthor.torchplayer.ui.components.placeholderBrush
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TorchColors
import java.util.Locale

internal data class CategorySelectorItem(
    val id: String,
    val name: String,
    val contentCount: Int,
)

internal fun filterCategorySelectorItems(
    items: List<CategorySelectorItem>,
    query: String,
): List<CategorySelectorItem> {
    val normalizedQuery = SearchNormalizer.normalize(query)
    if (normalizedQuery.isBlank()) return items
    return items.filter { SearchNormalizer.normalize(it.name).contains(normalizedQuery) }
}

/** Categories split for display: pinned first (in pin order), then the rest; hidden ones apart. */
internal data class ArrangedCategories(
    val visible: List<CategorySelectorItem> = emptyList(),
    val hidden: List<CategorySelectorItem> = emptyList(),
    val pinnedIds: Set<String> = emptySet(),
)

internal fun arrangeCategories(
    items: List<CategorySelectorItem>,
    pinned: List<String>,
    hidden: Set<String>,
): ArrangedCategories {
    val shown = items.filterNot { it.id in hidden }
    val byId = shown.associateBy { it.id }
    val pinnedItems = pinned.mapNotNull { byId[it] }
    val pinnedIds = pinnedItems.mapTo(LinkedHashSet()) { it.id }
    return ArrangedCategories(
        visible = pinnedItems + shown.filterNot { it.id in pinnedIds },
        hidden = items.filter { it.id in hidden },
        pinnedIds = pinnedIds,
    )
}

internal enum class CategorySheetOrder { PROVIDER, ALPHABETICAL, LARGEST }

internal fun orderCategorySelectorItems(
    items: List<CategorySelectorItem>,
    order: CategorySheetOrder,
): List<CategorySelectorItem> = when (order) {
    CategorySheetOrder.PROVIDER -> items
    CategorySheetOrder.ALPHABETICAL -> items.sortedBy { SearchNormalizer.normalize(it.name) }
    CategorySheetOrder.LARGEST -> items.sortedByDescending { it.contentCount }
}

/**
 * When the category list hits its end, leftover upward drag/fling would otherwise be handed
 * to the bottom sheet, which then fights the list and jitters. Swallow it here; downward
 * leftovers still reach the sheet so swipe-to-dismiss keeps working from the top.
 */
private val KeepListEndScrollInList = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f) available.copy(x = 0f) else Offset.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (available.y < 0f) available.copy(x = 0f) else Velocity.Zero
}

/** First letter of a category name, ignoring leading symbols such as "|TR| " or "★". */
private fun categoryMonogram(name: String): String =
    name.firstOrNull { it.isLetterOrDigit() }?.toString()?.uppercase(Locale.forLanguageTag("tr-TR")) ?: "#"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategorySelectorSheet(
    categories: ArrangedCategories,
    selectedId: String?,
    onSelected: (CategorySelectorItem) -> Unit,
    onDismiss: () -> Unit,
    onSelectAll: (() -> Unit)? = null,
    onTogglePinned: (String) -> Unit = {},
    onSetHidden: (String, Boolean) -> Unit = { _, _ -> },
) {
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(CategorySheetOrder.PROVIDER) }
    var hiddenExpanded by rememberSaveable { mutableStateOf(false) }
    val searching = query.isNotBlank()
    val pinned = if (searching) emptyList() else categories.visible.filter { it.id in categories.pinnedIds }
    val others = orderCategorySelectorItems(
        filterCategorySelectorItems(
            if (searching) categories.visible else categories.visible.filterNot { it.id in categories.pinnedIds },
            query,
        ),
        order,
    )
    val totalContent = categories.visible.sumOf { it.contentCount }

    @Composable
    fun CategoryEntry(category: CategorySelectorItem) {
        val isPinned = category.id in categories.pinnedIds
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            CategoryRow(
                name = category.name,
                count = category.contentCount,
                selected = category.id == selectedId,
                pinned = isPinned,
                onClick = { onSelected(category) },
                onLongClick = { menuOpen = true },
                leading = { CategoryMonogram(category.name) },
            )
            CategoryActionsMenu(
                expanded = menuOpen,
                pinned = isPinned,
                onDismiss = { menuOpen = false },
                onTogglePinned = { onTogglePinned(category.id) },
                onHide = { onSetHidden(category.id, true) },
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxHeight(0.92f)) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().padding(start = AppSpacing.screen, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.select_category),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.category_sheet_summary, categories.visible.size) + " · " +
                            stringResource(R.string.category_long_press_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close))
                }
            }
            CatalogSearchField(
                value = query,
                label = stringResource(R.string.search_categories),
                onValueChange = { query = it },
                modifier = Modifier.padding(horizontal = AppSpacing.screen, vertical = 10.dp),
            )
            androidx.compose.foundation.layout.Row(
                Modifier.padding(horizontal = AppSpacing.screen),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrderChip(stringResource(R.string.category_order_provider), order == CategorySheetOrder.PROVIDER) {
                    order = CategorySheetOrder.PROVIDER
                }
                OrderChip(stringResource(R.string.category_order_alphabetical), order == CategorySheetOrder.ALPHABETICAL) {
                    order = CategorySheetOrder.ALPHABETICAL
                }
                OrderChip(stringResource(R.string.category_order_largest), order == CategorySheetOrder.LARGEST) {
                    order = CategorySheetOrder.LARGEST
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).nestedScroll(KeepListEndScrollInList),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onSelectAll != null && !searching) {
                    item(key = "__all__") {
                        CategoryRow(
                            name = stringResource(R.string.all_categories),
                            count = totalContent,
                            selected = selectedId == null,
                            pinned = false,
                            onClick = onSelectAll,
                            leading = {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Outlined.Apps,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            },
                        )
                    }
                }
                if (pinned.isNotEmpty()) {
                    item(key = "__pinned_header__") { SheetSectionLabel(stringResource(R.string.pinned_categories)) }
                    items(pinned, key = { "pinned-${it.id}" }) { CategoryEntry(it) }
                    item(key = "__others_header__") { SheetSectionLabel(stringResource(R.string.other_categories)) }
                }
                items(others, key = { it.id }) { CategoryEntry(it) }
                if (others.isEmpty() && pinned.isEmpty()) {
                    item(key = "__empty__") {
                        Text(
                            stringResource(R.string.no_matching_categories),
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (categories.hidden.isNotEmpty() && !searching) {
                    item(key = "__hidden_header__") {
                        TextButton(
                            onClick = { hiddenExpanded = !hiddenExpanded },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Icon(
                                if (hiddenExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.hidden_categories_count, categories.hidden.size))
                        }
                    }
                    if (hiddenExpanded) {
                        items(categories.hidden, key = { "hidden-${it.id}" }) { category ->
                            androidx.compose.foundation.layout.Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.alpha(0.45f)) { CategoryMonogram(category.name) }
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    category.name,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = { onSetHidden(category.id, false) }) {
                                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.unhide_category))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text.uppercase(),
        modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CategoryMonogram(name: String) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(placeholderBrush(name)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            categoryMonogram(name),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun OrderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        border = null,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryRow(
    name: String,
    count: Int,
    selected: Boolean,
    pinned: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusVisual()
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(Modifier.width(14.dp))
            if (pinned) {
                Icon(
                    Icons.Filled.PushPin,
                    contentDescription = stringResource(R.string.pinned),
                    tint = TorchColors.Gold,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(10.dp))
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = stringResource(R.string.selected),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Surface(
                shape = CircleShape,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    count.toString(),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
