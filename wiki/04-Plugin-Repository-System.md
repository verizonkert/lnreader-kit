# 04. Plugin Repository System

`PluginRepository` fetches the plugin catalog (`plugins.min.json`) and downloads compiled `.js` plugin scripts.

## Default Repository URL

```text
https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json
```

You can pass any custom LNReader-compatible `plugins.min.json` URL to `kit.fetchPlugins(repoUrl)`.

## `plugins.min.json` Schema

Each entry in `plugins.min.json` maps to `PluginMetadata`:

```json
[
  {
    "id": "allnovel",
    "name": "AllNovel",
    "site": "https://novelfull.com/",
    "lang": "English",
    "version": "2.4.0",
    "url": "https://raw.githubusercontent.com/lnreader/lnreader-plugins/plugins/v3.0.0/.js/src/plugins/english/AllNovel[readnovelfull].js",
    "iconUrl": "https://raw.githubusercontent.com/lnreader/lnreader-plugins/plugins/v3.0.0/public/static/multisrc/readnovelfull/allnovel/icon.png"
  }
]
```

Unknown JSON fields are ignored (`Json { ignoreUnknownKeys = true }`).
