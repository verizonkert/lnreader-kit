package com.lnreader.kit.model

import kotlinx.serialization.Serializable

/**
 * Filter types matching `@libs/filterInputs` (`FilterTypes`).
 */
enum class FilterType(val jsValue: String) {
    TEXT_INPUT("Text"),
    PICKER("Picker"),
    CHECKBOX_GROUP("Checkbox"),
    SWITCH("Switch"),
    EXCLUDABLE_CHECKBOX_GROUP("XCheckbox"),
    MULTI_TEXT("MultiText");

    companion object {
        fun fromJsValue(value: String?): FilterType? =
            entries.firstOrNull { it.jsValue.equals(value, ignoreCase = true) }
    }
}

@Serializable
data class FilterOption(
    val label: String,
    val value: String,
)

/**
 * Strongly-typed representation of an LNReader plugin filter definition.
 */
sealed interface PluginFilter {
    val key: String
    val label: String
    val type: FilterType

    data class TextInput(
        override val key: String,
        override val label: String,
        val defaultValue: String = "",
        val autocomplete: Boolean = false,
    ) : PluginFilter {
        override val type: FilterType = FilterType.TEXT_INPUT
    }

    data class Picker(
        override val key: String,
        override val label: String,
        val defaultValue: String = "",
        val options: List<FilterOption> = emptyList(),
    ) : PluginFilter {
        override val type: FilterType = FilterType.PICKER
    }

    data class CheckboxGroup(
        override val key: String,
        override val label: String,
        val defaultValue: List<String> = emptyList(),
        val options: List<FilterOption> = emptyList(),
    ) : PluginFilter {
        override val type: FilterType = FilterType.CHECKBOX_GROUP
    }

    data class Switch(
        override val key: String,
        override val label: String,
        val defaultValue: Boolean = false,
    ) : PluginFilter {
        override val type: FilterType = FilterType.SWITCH
    }

    data class ExcludableCheckboxGroup(
        override val key: String,
        override val label: String,
        val defaultInclude: List<String> = emptyList(),
        val defaultExclude: List<String> = emptyList(),
        val options: List<FilterOption> = emptyList(),
    ) : PluginFilter {
        override val type: FilterType = FilterType.EXCLUDABLE_CHECKBOX_GROUP
    }

    data class MultiText(
        override val key: String,
        override val label: String,
        val defaultValue: List<String> = emptyList(),
        val autocomplete: Boolean = false,
    ) : PluginFilter {
        override val type: FilterType = FilterType.MULTI_TEXT
    }
}

/**
 * User-selected value passed to `popularNovels` for a given filter key.
 */
sealed interface FilterValue {
    val type: FilterType

    data class Text(val value: String) : FilterValue {
        override val type: FilterType = FilterType.TEXT_INPUT
    }

    data class Picker(val value: String) : FilterValue {
        override val type: FilterType = FilterType.PICKER
    }

    data class Switch(val value: Boolean) : FilterValue {
        override val type: FilterType = FilterType.SWITCH
    }

    data class Checkbox(val value: List<String>) : FilterValue {
        override val type: FilterType = FilterType.CHECKBOX_GROUP
    }

    data class ExcludableCheckbox(
        val include: List<String> = emptyList(),
        val exclude: List<String> = emptyList(),
    ) : FilterValue {
        override val type: FilterType = FilterType.EXCLUDABLE_CHECKBOX_GROUP
    }

    data class MultiText(val value: List<String>) : FilterValue {
        override val type: FilterType = FilterType.MULTI_TEXT
    }
}

/**
 * Options passed to [com.lnreader.kit.LNReaderPlugin.popularNovels].
 */
data class PopularNovelsOptions(
    val showLatestNovels: Boolean = false,
    val filters: Map<String, FilterValue> = emptyMap(),
)
