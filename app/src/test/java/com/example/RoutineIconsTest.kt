package com.example

import com.example.ui.util.IconCategory
import com.example.ui.util.RoutineIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineIconsTest {

    @Test
    fun allChoices_containsExpandedUniqueCatalogAcrossAllCategories() {
        val choices = RoutineIcons.allChoices
        assertTrue(choices.size >= 48)
        assertEquals(choices.size, choices.map { it.key }.distinct().size)
        IconCategory.entries.forEach { category ->
            assertTrue(
                "Expected category $category to have choices",
                choices.any { it.category == category },
            )
        }
    }

    @Test
    fun resolveAndLabelFor_preserveLegacyKeysAndProvideFallback() {
        val legacyKeys = listOf(
            "child_care",
            "baby_changing_station",
            "water_drop",
            "restaurant",
            "local_cafe",
            "medication",
            "bedtime",
            "directions_walk",
            "fitness_center",
            "laptop_mac",
            "menu_book",
            "self_improvement",
            "cleaning_services",
            "pets",
            "schedule",
        )
        legacyKeys.forEach { key ->
            val resolved = RoutineIcons.resolve(key)
            val expected = RoutineIcons.allChoices.first { it.key == key }.icon
            assertEquals(expected, resolved)
            assertTrue(RoutineIcons.labelFor(key).isNotBlank())
        }

        assertEquals(RoutineIcons.resolve("schedule"), RoutineIcons.resolve("unknown_icon_key"))
        assertEquals("Routine", RoutineIcons.labelFor("unknown_icon_key"))
    }
}
