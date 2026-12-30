package com.lnreader.kit.model

import kotlinx.serialization.Serializable

/**
 * Setting types supported by `plugin.pluginSettings` in `LNReader/lnreader`.
 */
enum class PluginSettingType(val jsValue: String) {
    TEXT("Text"),
    SWITCH("Switch"),
    SELECT("Select"),
    CHECKBOX_GROUP("CheckboxGroup");

    companion object {
        fun fromJsValue(value: String?): PluginSettingType =
            entries.firstOrNull { it.jsValue.equals(value, ignoreCase = true) } ?: TEXT
    }
}

@Serializable
data class SettingOption(
    val label: String,
    val value: String,
)

/**
 * Strongly-typed representation of a plugin setting declared in `plugin.pluginSettings`.
 */
sealed interface PluginSetting {
    val key: String
    val label: String
    val type: PluginSettingType

    data class Text(
        override val key: String,
        override val label: String,
        val defaultValue: String = "",
    ) : PluginSetting {
        override val type: PluginSettingType = PluginSettingType.TEXT
    }

    data class Switch(
        override val key: String,
        override val label: String,
        val defaultValue: Boolean = false,
    ) : PluginSetting {
        override val type: PluginSettingType = PluginSettingType.SWITCH
    }

    data class Select(
        override val key: String,
        override val label: String,
        val defaultValue: String = "",
        val options: List<SettingOption> = emptyList(),
    ) : PluginSetting {
        override val type: PluginSettingType = PluginSettingType.SELECT
    }

    data class CheckboxGroup(
        override val key: String,
        override val label: String,
        val defaultValue: List<String> = emptyList(),
        val options: List<SettingOption> = emptyList(),
    ) : PluginSetting {
        override val type: PluginSettingType = PluginSettingType.CHECKBOX_GROUP
    }
}
