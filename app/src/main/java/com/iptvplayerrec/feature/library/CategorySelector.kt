package com.iptvplayerrec.feature.library

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.iptvplayerrec.R
import com.iptvplayerrec.data.search.SearchNormalizer
import com.iptvplayerrec.ui.components.placeholderBrush
import com.iptvplayerrec.ui.platform.tvFocusVisual
import com.iptvplayerrec.ui.theme.AppSpacing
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
    categories: List<CategorySelectorItem>,
    selectedId: String?,
    onSelected: (CategorySelectorItem) -> Unit,
    onDismiss: () -> Unit,
    onSelectAll: (() -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(CategorySheetOrder.PROVIDER) }
    val visible = orderCategorySelectorItems(filterCategorySelectorItems(categories, query), order)
    val totalContent = categories.sumOf { it.contentCount }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxHeight(0.92f)) {
            Row(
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
                        stringResource(R.string.category_sheet_summary, categories.size),
                        style = MaterialTheme.typography.bodyMedium,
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
            Row(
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
                if (onSelectAll != null && query.isBlank()) {
                    item(key = "__all__") {
                        CategoryRow(
                            name = stringResource(R.string.all_categories),
                            count = totalContent,
                            selected = selectedId == null,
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
                items(visible, key = { it.id }) { category ->
                    CategoryRow(
                        name = category.name,
                        count = category.contentCount,
                        selected = category.id == selectedId,
                        onClick = { onSelected(category) },
                        leading = {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(placeholderBrush(category.name)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    categoryMonogram(category.name),
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        },
                    )
                }
                if (visible.isEmpty()) {
                    item(key = "__empty__") {
                        Text(
                            stringResource(R.string.no_matching_categories),
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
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

@Composable
private fun CategoryRow(
    name: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().tvFocusVisual(),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(Modifier.width(14.dp))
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
