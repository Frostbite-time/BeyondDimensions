# Color schemes

[简体中文](../zh-CN/color-schemes.md) · [All guides](../../README.md#guides)

Beyond Dimensions' screens take their colors from [CompixelUI color schemes](https://github.com/Frostbite-time/CompixelUI/blob/main/docs/en/themes.md)
under the namespace `beyonddimensions`. Players pick a scheme and change any color with the palette button on each
window. Resource packs and modpacks add or change schemes with JSON files; CompixelUI's guide explains the format, and
this page lists what is particular to Beyond Dimensions.

## Schemes

| ID | Scheme |
| --- | --- |
| `casing` | Beyond Dimensions Casing, the default |
| `default` | Dark |
| `light` | Light |

![The terminal in Beyond Dimensions Casing, Dark and Light](../images/en/schemes.png)

CompixelUI provides Dark and Light. Beyond Dimensions defines Casing in
`assets/beyonddimensions/compixel/schemes/casing.json`. The file `assets/beyonddimensions/compixel/schemes.json`
sets the default scheme and display order. A resource pack can override a file or add a new one such as
`deep_sea.json` in the schemes directory.

```json
{
  "format": 1,
  "name": "Deep Sea",
  "extends": "casing",
  "colors": {
    "panel": "#16324A",
    "indicator": "#4FD1C5"
  }
}
```

## Color names

The scheme files bundled with your version, the JSON files under `assets/beyonddimensions/compixel/schemes/` in the
mod's jar, show the color names and how the built-in schemes set them; copy one as a starting point. The in-game
editor lists every color, so you can also adjust the colors there and export them as a resource pack.
