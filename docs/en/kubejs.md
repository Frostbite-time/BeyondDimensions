# KubeJS

[简体中文](../zh-CN/kubejs.md) · [All guides](../../README.md#guides)

With [KubeJS](https://kubejs.com), scripts can limit how much a network holds, add starting contents, make upgrade items
and customize [storage rules](storage-rules.md). These scripts usually go in `kubejs/server_scripts`.

## Common classes

| Class | Use |
| --- | --- |
| `DimensionsNet` | Networks: find a player's network, create one. See [Networks and storage](networks.md) |
| `UnifiedStorage` | The storage of a network |
| `Tx` | Storage transaction handle (`Tx.commitVoid` / `Tx.commit` / `Tx.simulate`) |
| `ItemStackKey`, `FluidStackKey`, `EnergyStackKey` | Resource keys |
| `KeyAmount` | A key with an amount, returned by `extract` and storage lookups |
| `UnifiedStorageRules`, `InsertPlan`, `ExtractPlan` | [Storage rules](storage-rules.md) |

A key names one kind of resource, components included, without an amount:

```js
new ItemStackKey(Item.of('minecraft:diamond'))
new FluidStackKey(Fluid.of('minecraft:water'))
EnergyStackKey.INSTANCE
```

## Limit and fill new networks

A new network holds up to 2,147,483,647 kinds of resources and up to 9,223,372,036,854,775,807 of each, and scripts can
limit both. The `DimensionsNetEvent$Created` event fires after a network is created, whether by the Dimensional Network
Generator, a command or another mod:

```js
const NetCreated = Java.loadClass('com.wintercogs.beyonddimensions.api.event.dimensionnet.DimensionsNetEvent$Created')

// New networks hold 64 kinds of resources, 100,000 of each, and start with some bread
NativeEvents.onEvent(NetCreated, event => {
  const storage = event.getNet().getUnifiedStorage()
  storage.setSlotMaxSize(64)
  storage.setSlotCapacity(100000)
  Tx.commitVoid(tx => storage.insert(new ItemStackKey(Item.of('minecraft:bread')), 32, tx))
})
```

## Upgrades

`getSlotMaxSize()` and `getSlotCapacity()` read the current limits:

```js
// A Nether Star adds 64 kinds and ten times the amount to the player's primary network
ItemEvents.rightClicked('minecraft:nether_star', event => {
  const net = DimensionsNet.getPrimaryNetFromPlayer(event.player)
  if (net == null) return
  const storage = net.getUnifiedStorage()
  storage.setSlotMaxSize(storage.getSlotMaxSize() + 64)
  storage.setSlotCapacity(storage.getSlotCapacity() * 10)
  event.item.shrink(1)
})
```

## Storage rules

`UnifiedStorageRules` works as described in [Storage rules](storage-rules.md):

```js
// Storing a diamond costs 1,000 FE
UnifiedStorageRules.insert('kubejs:diamond_fee', new ItemStackKey(Item.of('minecraft:diamond')),
  request => InsertPlan.store().take(EnergyStackKey.INSTANCE, 1000))
```

Scripts can't remove other mods' rules. To override one, register yours before it by passing
`UnifiedStorageRules.before('<its id>')` as a fourth argument; `UnifiedStorageRules.insertIds()` and `extractIds()` list
the rules in order.
