# 07. Plugin System & Filters

Plugins can declare interactive search/browse filters via `plugin.filters`. `QuickJsLNReaderPlugin` parses them into strongly-typed `PluginFilter` instances keyed by filter ID.

## Supported Filter Types (`FilterType`)

| `FilterType` | JS Value | `PluginFilter` Subclass | `FilterValue` Subclass |
| --- | --- | --- | --- |
| `TEXT_INPUT` | `"Text"` | `PluginFilter.TextInput` | `FilterValue.Text` |
| `PICKER` | `"Picker"` | `PluginFilter.Picker` | `FilterValue.Picker` |
| `CHECKBOX_GROUP` | `"Checkbox"` | `PluginFilter.CheckboxGroup` | `FilterValue.Checkbox` |
| `SWITCH` | `"Switch"` | `PluginFilter.Switch` | `FilterValue.Switch` |
| `EXCLUDABLE_CHECKBOX_GROUP` | `"XCheckbox"` | `PluginFilter.ExcludableCheckboxGroup` | `FilterValue.ExcludableCheckbox` |
| `MULTI_TEXT` | `"MultiText"` | `PluginFilter.MultiText` | `FilterValue.MultiText` |

## Passing Filters to `popularNovels`

When you call `plugin.popularNovels(pageNo, options)`, any filter keys you omit from `options.filters` are automatically populated with their declared default values from `plugin.filters`.
