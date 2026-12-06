package com.iptvplayerrec.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test

class CategorySelectorLogicTest {
    private val categories = listOf(
        CategorySelectorItem("42", "Spor", 10),
        CategorySelectorItem("7", "Üç Kız Kardeş", 3),
        CategorySelectorItem("99", "Haber", 20),
    )

    @Test
    fun `category search is Turkish insensitive and preserves provider order stable ids`() {
        assertEquals(listOf("7"), filterCategorySelectorItems(categories, "uc kiz").map { it.id })
        assertEquals(listOf("42", "7", "99"), filterCategorySelectorItems(categories, "").map { it.id })
        assertEquals("42", categories.first().id)
    }

    @Test
    fun `category sheet orders by provider, name or size`() {
        assertEquals(listOf("42", "7", "99"), orderCategorySelectorItems(categories, CategorySheetOrder.PROVIDER).map { it.id })
        assertEquals(listOf("99", "42", "7"), orderCategorySelectorItems(categories, CategorySheetOrder.ALPHABETICAL).map { it.id })
        assertEquals(listOf("99", "42", "7"), orderCategorySelectorItems(categories, CategorySheetOrder.LARGEST).map { it.id })
    }
}
