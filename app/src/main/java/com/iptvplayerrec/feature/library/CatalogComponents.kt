package com.iptvplayerrec.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iptvplayerrec.R
import com.iptvplayerrec.data.repository.ChannelSortOrder
import com.iptvplayerrec.ui.components.ChannelLogo
import com.iptvplayerrec.ui.components.OverlayIconSurface
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.tvFocusVisual
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.theme.RecTvColors
import com.iptvplayerrec.ui.theme.TvDimensions

/** A fixed filter shown before the provider categories ("All", "Favorites", "Recently added"). */
internal data class QuickFilter(
    val key: String,
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

/**
 * Shared catalog frame for live TV, movies and series.
 * TV: a permanent category column on the left plus a one-line toolbar.
 * Phone: a header, a search field and a horizontally scrolling strip of filters and categories.
 */
@Composable
internal fun CatalogLayout(
    icon: ImageVector,
    title: String,
    countText: String,
    search: String,
    searchLabel: String,
    onSearchChange: (String) -> Unit,
    quickFilters: List<QuickFilter>,
    categories: List<CategorySelectorItem>,
    selectedCategoryId: String?,
    onCategorySelected: (String) -> Unit,
    channelSort: ChannelSortOrder?,
    onToggleSort: () -> Unit,
    modifier: Modifier = Modifier,
    banner: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    var categorySheetOpen by rememberSaveable { mutableStateOf(false) }
    val clearCategory = quickFilters.firstOrNull { it.key == "all" }?.onClick
    if (isTv) {
        Row(modifier.fillMaxSize()) {
            TvCategoryRail(
                quickFilters = quickFilters,
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                onCategorySelected = onCategorySelected,
            )
            Column(Modifier.weight(1f).fillMaxHeight()) {
                TvCatalogToolbar(icon, title, countText, search, searchLabel, onSearchChange) {
                    channelSort?.let { SortChip(it, onToggleSort) }
                }
                banner()
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = AppSpacing.screen, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        countText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                channelSort?.let { SortChip(it, onToggleSort) }
            }
            CatalogSearchField(
                value = search,
                label = searchLabel,
                onValueChange = onSearchChange,
                modifier = Modifier.padding(horizontal = AppSpacing.screen),
            )
            PhoneFilterBar(
                quickFilters = quickFilters,
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                onOpenCategories = { categorySheetOpen = true },
                onClearCategory = clearCategory,
            )
            banner()
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
    if (categorySheetOpen) {
        CategorySelectorSheet(
            categories = categories,
            selectedId = selectedCategoryId,
            onSelected = {
                onCategorySelected(it.id)
                categorySheetOpen = false
            },
            onSelectAll = clearCategory?.let { clear ->
                {
                    clear()
                    categorySheetOpen = false
                }
            },
            onDismiss = { categorySheetOpen = false },
        )
    }
}

@Composable
private fun SortChip(sort: ChannelSortOrder, onToggle: () -> Unit) {
    AssistChip(
        onClick = onToggle,
        modifier = Modifier.tvFocusVisual(),
        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = null, modifier = Modifier.size(18.dp)) },
        label = {
            Text(
                stringResource(
                    if (sort == ChannelSortOrder.PROVIDER) R.string.sort_provider else R.string.sort_alphabetical,
                ),
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = null,
    )
}

/**
 * Phone filters: the few fixed filters as chips, then one wide category button that opens
 * the full category picker. Providers ship hundreds of categories, so they never go in a strip.
 */
@Composable
private fun PhoneFilterBar(
    quickFilters: List<QuickFilter>,
    categories: List<CategorySelectorItem>,
    selectedCategoryId: String?,
    onOpenCategories: () -> Unit,
    onClearCategory: (() -> Unit)?,
) {
    val selected = categories.firstOrNull { it.id == selectedCategoryId }
    Column(
        Modifier.padding(horizontal = AppSpacing.screen, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            quickFilters.forEach { StripChip(it.label, it.selected, it.onClick) }
        }
        Surface(
            onClick = onOpenCategories,
            shape = RoundedCornerShape(16.dp),
            color = if (selected != null) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (selected != null) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(listOf(RecTvColors.VioletDeep, RecTvColors.Pink.copy(alpha = 0.8f))),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Category,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.category_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                    )
                    Text(
                        selected?.name ?: stringResource(R.string.all_categories_count, categories.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selected != null && onClearCategory != null) {
                    IconButton(onClick = onClearCategory) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.clear_category))
                    }
                } else {
                    Icon(
                        Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StripChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        border = null,
    )
}

@Composable
private fun TvCategoryRail(
    quickFilters: List<QuickFilter>,
    categories: List<CategorySelectorItem>,
    selectedCategoryId: String?,
    onCategorySelected: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .width(TvDimensions.categoryRailWidth)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(quickFilters, key = { "quick-${it.key}" }) { filter ->
            RailItem(filter.label, null, filter.selected, filter.onClick)
        }
        if (categories.isNotEmpty()) {
            item(key = "rail-divider") {
                Column {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.categories).uppercase(),
                        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(categories, key = { "category-${it.id}" }) { category ->
            RailItem(category.name, category.contentCount, category.id == selectedCategoryId) {
                onCategorySelected(category.id)
            }
        }
    }
}

@Composable
private fun RailItem(label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.tvFocusVisual().fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
            count?.let {
                Text(
                    it.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Single-row catalog header for TV: the phone header, search field and filter rows would
 * otherwise consume more than half of a 540dp-tall screen before any content is visible.
 */
@Composable
private fun TvCatalogToolbar(
    icon: ImageVector,
    title: String,
    countText: String,
    search: String,
    searchLabel: String,
    onSearchChange: (String) -> Unit,
    actions: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.screen, vertical = AppSpacing.card),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(
                countText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        CatalogSearchField(
            value = search,
            label = searchLabel,
            onValueChange = onSearchChange,
            modifier = Modifier.widthIn(max = TvDimensions.searchFieldMaxWidth).weight(1f, fill = false),
        )
        actions()
    }
}

@Composable
internal fun CatalogSearchField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(label) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.clear_search))
                }
            }
        },
        singleLine = true,
        modifier = modifier.tvFocusVisual().fillMaxWidth(),
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
internal fun CatalogFavoriteButton(isFavorite: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.tvFocusVisual()) {
        Icon(
            imageVector = if (isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = stringResource(
                if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites,
            ),
            tint = if (isFavorite) RecTvColors.Pink else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Favorite toggle drawn over poster artwork. */
@Composable
internal fun PosterFavoriteButton(isFavorite: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.size(40.dp)) {
        OverlayIconSurface {
            Icon(
                imageVector = if (isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(
                    if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites,
                ),
                tint = if (isFavorite) RecTvColors.Pink else androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** One live channel in a catalog list: logo, name, now/next programme and a favorite toggle. */
@Composable
internal fun LiveChannelRow(
    name: String,
    logoUrl: String?,
    isFavorite: Boolean,
    currentProgram: String?,
    currentRange: String?,
    progress: Float?,
    nextProgram: String?,
    fallbackSubtitle: String?,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    Surface(
        onClick = onOpen,
        modifier = Modifier.tvFocusVisual().fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(logoUrl, name, size = 60.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (currentProgram != null) {
                    Text(
                        listOfNotNull(currentProgram, currentRange).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    progress?.let {
                        LinearProgressIndicator(
                            progress = { it },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(CircleShape),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                    nextProgram?.let {
                        Text(
                            it,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                } else if (fallbackSubtitle != null) {
                    Text(
                        fallbackSubtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (!isTv) {
                CatalogFavoriteButton(isFavorite, onFavorite)
            } else if (isFavorite) {
                Icon(
                    Icons.Outlined.Favorite,
                    contentDescription = stringResource(R.string.favorites),
                    tint = RecTvColors.Pink,
                    modifier = Modifier.padding(horizontal = 8.dp).size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun CatalogEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(AppSpacing.section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(
            title,
            modifier = Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            description,
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = 16.dp)) { Text(action) }
        }
    }
}

@Composable
internal fun CatalogLoadingBlock(modifier: Modifier = Modifier) {
    Box(
        modifier.height(80.dp).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    )
}
