package com.iptvplayerrec.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.iptvplayerrec.R
import com.iptvplayerrec.data.search.SearchNormalizer
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.platform.tvFocusVisual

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategorySelectorSheet(
    categories: List<CategorySelectorItem>,
    selectedId: String?,
    onSelected: (CategorySelectorItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = filterCategorySelectorItems(categories, query)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column {
            Text(
                stringResource(R.string.select_category),
                modifier = Modifier.padding(horizontal = AppSpacing.screen, vertical = AppSpacing.compact),
                style = MaterialTheme.typography.titleLarge,
            )
            CatalogSearchField(
                value = query,
                label = stringResource(R.string.search_categories),
                onValueChange = { query = it },
                modifier = Modifier.padding(horizontal = AppSpacing.screen),
            )
            LazyColumn(
                contentPadding = PaddingValues(vertical = AppSpacing.compact),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
            ) {
                items(filtered, key = { it.id }) { category ->
                    ListItem(
                        headlineContent = {
                            Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(stringResource(R.string.category_content_count, category.contentCount))
                        },
                        trailingContent = {
                            if (category.id == selectedId) {
                                Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.selected))
                            }
                        },
                        modifier = Modifier
                            .tvFocusVisual()
                            .fillMaxWidth()
                            .clickable { onSelected(category) },
                    )
                }
            }
        }
    }
}
