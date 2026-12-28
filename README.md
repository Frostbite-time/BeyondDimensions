<div align="center">

<img src="docs/images/blocks.png" alt="Beyond Dimensions machines under cherry trees" width="100%">

# Beyond Dimensions

A storage mod for Minecraft. Store everything and access it from anywhere.

[![CurseForge downloads](https://img.shields.io/curseforge/dt/1222890?logo=curseforge&label=CurseForge&color=F16436)](https://www.curseforge.com/projects/1222890)
[![Discord](https://img.shields.io/badge/Discord-join-5865F2?logo=discord&logoColor=white)](https://discord.gg/AgnbJXeEXK)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**English** | [简体中文](README.zh-CN.md)

</div>

## About

Beyond Dimensions adds the **Dimensional Network**: a storage system you can open anywhere with a hotkey, without keeping
any chunks loaded. Share it with friends and connect it to pipes, machines and other logistics mods.

## Features

<img src="docs/images/en/terminal.png" align="right" width="320" alt="The crafting terminal holding energy, fluids, chemicals, mana, source and items">

<sub>The pictures were taken on Minecraft 1.21.1. Mana and source are not available on 26.4 yet.</sub>

### One network for everything

- Items, fluids and Forge Energy, plus chemicals when Mekanism is installed. Mana, source and warden souls need Botania,
  Ars Nouveau or Industrial Foregoing Souls, which have no Minecraft 26.4 version yet.
- Room for more than two billion kinds of resources and up to 2⁶³−1 of each.
- The screens work with containers: click a storage slot with a bucket, tank or other container to fill or empty it.

### A terminal for large collections

- Press <kbd>Y</kbd> anywhere to open your network.
- Search by name or pinyin, or by mod `@`, tag `#`, tooltip `$`, resource ID `*`, resource type `~`, durability `%<50`
  and extra data `&`. Leave things out with `-` and allow alternatives with `|`.
- Make your own category tabs with icons, search rules and hand-picked resources.
- Sort by name, amount, mod, creative tab, stack size, first stored or last changed.
- Craft in the built-in grid, with recipe transfer from JEI, and from EMI on the Minecraft versions that have it.
- In survival, middle-click a block with an empty hand to take a stack of it from the network; sneak and middle-click
  to put the stack in your hand into the network.

<br clear="right">

### Machines

<p align="center">
  <img src="docs/images/en/machines.png" alt="A Network Furnace mid-smelt and the Energy Network screen" width="100%">
</p>

| Block | What it does |
| --- | --- |
| Dimensional Network Pathway | Opens the whole network to pipes, hoppers and other mods' storage |
| Dimensional Network Energy Pathway | Does the same for Forge Energy, with a live flow graph, and can push energy out |
| Network Interface | Pulls resources out of the network, or takes them in from outside |
| Network Pump | Pulls resources from neighboring containers into the network |
| Network Hopper | Collects dropped items, XP orbs and fluids |
| Network Furnace, Blast Furnace and Smoker | Smelters that take inputs and fuel straight from the network |
| Stock Emitter | Emits a redstone signal while a resource in the network is above or below a threshold |
| Network Terminal | Opens the network with a crafting grid |
| Network Controller | Manages a network's members and permissions |

Machines have filters, per-side input and output settings and redstone control. The **Machine Configuration Talisman**
copies and pastes their settings in a few clicks.

### Tools

| Item | What it does |
| --- | --- |
| Portable Network Terminal | Your terminal, in the inventory or a Curios slot |
| Network Magnet | Collects dropped items, XP orbs and fluids |
| Network Feeder | Feeds you automatically |
| Network Restocker | Restocks your inventory automatically |
| XP Rod | Stores and returns experience, or keeps you at a set level |

### Shared networks

Each network has an owner, managers and members. Bind a **Member Connector** or **Manager Connector** to your network
and give it to another player; using it brings them in. A player in several networks picks a primary one in the network
switcher.

### Color schemes

<p align="center">
  <img src="docs/images/en/schemes.png" alt="The terminal in Beyond Dimensions Casing, Dark and Light" width="100%">
</p>

The default scheme is Beyond Dimensions Casing. Use the palette button in the top right of the window to switch
to Dark or Light, or to adjust individual colors. Resource packs can add more schemes.

## Getting started

1. Craft an **Unstable Space-Time Fragment** from a Nether Star, four Diamonds and four TNT.
2. Keep it in your inventory. After about an hour it becomes a **Stable Space-Time Fragment**.
3. Craft a **Dimensional Network Generator** and use it to create your network.
4. Press <kbd>Y</kbd> to open the network.
5. Every ten minutes the network produces a **Shattered Space-Time Crystal**. Smelt crystals into **Space-Time Ingots**
   and craft them into **Stable Space-Time Frames**, which the mod's blocks and tools are made from.

## Compatibility

On Minecraft 26.4 the mod works with Applied Energistics 2, Mekanism, Curios, JEI and Jade. The other mods in this table
have no 26.4 version yet; they work on the versions of Minecraft they support.

Worlds from the 26.x versions load directly. Networks and machines of a Minecraft 1.21.1 world last saved with 0.9 are
imported when it first starts on 26.4, but not if the world was opened on another 26.x version before. In that case,
bound items and old machines have to be bound again. Back up the world first: a network that can't be read is skipped
and named in the log, and trying again needs that backup. The [changelog](docs/CHANGELOG.md) has the details.

| Mod | What Beyond Dimensions adds |
| --- | --- |
| Applied Energistics 2 | The Dimensional ME Storage Cell puts a network into an ME system, with far better performance than a storage bus |
| Refined Storage | The RS Dimensional Pathway connects a network to an RS system |
| Mekanism | Chemical storage |
| Create | The Schematic Interface supplies Schematicannons from the network |
| Botania | Mana storage |
| Ars Nouveau | Source storage |
| Industrial Foregoing Souls | Warden soul storage |
| Just Enough Characters | Search uses its pinyin matching when it is installed |

## Installation

Download the file for your Minecraft version from [CurseForge](https://www.curseforge.com/projects/1222890); its file
page lists the dependencies it needs. Versions with the CompixelUI interface also need:

- [CompixelUI](https://www.curseforge.com/projects/1715758), the library its screens are built with;
- Kotlin: install [Kotlin for Forge](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge) (or another
  compatible Kotlin runtime mod).

### Supported versions

| Minecraft | Loader | Branch | Status |
| --- | --- | --- | --- |
| 26.4 | NeoForge | this branch | Active |
| 26.3 | NeoForge | [`26.3`](https://github.com/Frostbite-time/BeyondDimensions/tree/26.3) | Active |
| 26.2 | NeoForge | [`26.2`](https://github.com/Frostbite-time/BeyondDimensions/tree/26.2) | Active |
| 26.1 | NeoForge | [`26.1`](https://github.com/Frostbite-time/BeyondDimensions/tree/26.1) | Active |
| 1.21.11 | NeoForge | [`1.21.11`](https://github.com/Frostbite-time/BeyondDimensions/tree/1.21.11) | No longer updated |
| 1.21.1 | NeoForge | [`1.21.1`](https://github.com/Frostbite-time/BeyondDimensions/tree/1.21.1) | Active |
| 1.20.1 | Forge | [`1.20.1`](https://github.com/Frostbite-time/BeyondDimensions/tree/1.20.1) | Fix backports only |
| 1.12.2 | Forge | [`1.12.2`](https://github.com/Frostbite-time/BeyondDimensions/tree/1.12.2) | No longer updated |

## Guides

For modpacks and servers:

- [KubeJS](docs/en/kubejs.md): limit networks, add starting contents and build upgrade progressions with scripts
  (KubeJS has no 26.4 version yet)
- [Storage rules](docs/en/storage-rules.md): refuse, convert and otherwise handle resources as they enter or leave a
  network
- [Color schemes](docs/en/color-schemes.md): customize the screens' colors and export them as a resource pack
- [Commands and configuration](docs/en/commands.md)

For add-on developers:

- [Networks and storage](docs/en/networks.md): find networks, store and take resources, listen to events and keep
  custom data on a network
- [Resource types](docs/en/resource-types.md): store a new kind of resource
- [Machine settings](docs/en/machines.md): settings that save, sync and work with the Machine Configuration Talisman
- [Screens](docs/en/screens.md): pages and storage side panels on Beyond Dimensions' screens, server actions and slot clicks

## For developers

[![Maven](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fmaven.wintercogs.com%2Freleases%2Fcom%2Fwintercogs%2Fbeyonddimensions%2Fbeyonddimensions-26.4.1-neoforge%2Fmaven-metadata.xml&label=maven)](https://maven.wintercogs.com/releases/com/wintercogs/beyonddimensions/beyonddimensions-26.4.1-neoforge/maven-metadata.xml)

Beyond Dimensions is published to the wintercogs Maven repository. Add it like this:

```groovy
repositories {
    google()
    maven { url = 'https://maven.wintercogs.com/releases' }
}

dependencies {
    implementation "com.wintercogs.beyonddimensions:beyonddimensions-26.4.1-neoforge:${beyond_dimensions_version}"

    // Development runs also need the Kotlin libraries on the classpath
    runtimeOnly "org.jetbrains.kotlin:kotlin-stdlib:2.4.10"
    runtimeOnly "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.10.2"
    runtimeOnly "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3"
}
```

## Contributing

Report bugs in the [issue tracker](https://github.com/Frostbite-time/BeyondDimensions/issues). Pull requests are
welcome; please read [CONTRIBUTING.md](docs/CONTRIBUTING.md) first.

## License

Beyond Dimensions is released under the [MIT License](LICENSE). Third-party notices are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
