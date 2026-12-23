# Area Miner

A client-side Fabric mod for Minecraft 1.21.11. Select an area, press **Start**, and your player
clears it: block by block, layer by layer, without falling, burning or breaking your tools.

Made by **neko aka 3jjq**.

## Features

**Mining**
- **Free Camera** (off by default): watch from above while it mines. The movement keys, jump, sneak, sprint and the
  mouse fly the camera, up to 64 blocks away. The view returns to your player when mining ends.
- Two corners, a 3D box that is visible through blocks, and live progress.
- Clears from top to bottom with the best tool in your inventory. Tools are put away before they break.
- **Collect Blocks** switch. On: picks up drops and stops safely when the inventory is full. Off: only mines.

**Protection**
- Leaves containers, spawners, beds, furnaces, crafting and enchanting tables, anvils, signs, portals and
  their frames alone, and whatever holds them up. The list is editable.
- Asks before it mines something that looks like a player build.
- Skipped blocks get a red outline, with the reason written on them when you are close.

**Survival**
- Seals lava and water before opening a block next to it.
- Works out the damage of every drop from your health, enchantments and effects. By default it never takes fall damage.
- Bridges gaps straight, diagonally and upwards, using only blocks from your scaffold list.
- If you do fall while it runs, it tries a water bucket or a placed block.
- Eats when needed, digs itself out of gravel, and stops with a reason when there is no safe way on.

**Combat**
- Fights hostile mobs with proper attack timing, keeps away from creepers, approaches or takes cover from
  ranged mobs, and retreats when health is low.
- Never attacks players, pets, villagers or passive mobs.

**Extras that work without the miner**
- **Always Trident** and **Trident Boost** (x1.0 to x10.0): Riptide without water, and stronger. Made for
  your own worlds; other servers may reject it (see below).
- **No Fall Damage** (off by default): falls do not hurt you, in your own worlds and on servers without anti-cheat.
  It only protects the player who has the mod and has switched it on.
- **Tool Break Protection** (on by default): stops you from mining when the tool in your hand has 8 uses left.
- **Leave at Low Health**: set a number of hearts (0.5 to 9.5). When a hit takes you to that or below, you disconnect
  and see when and where. Joining again with low health is fine; only the next hit counts.
- **Leave on Totem Pop**: disconnects at once when your own Totem of Undying is used, and shows when and where.

## Requirements

- Minecraft **1.21.11**, Java 21 or newer
- [Fabric Loader](https://fabricmc.net/use/) 0.18.0 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.11

Baritone is included. You do not need to install it.

## Installation

1. Install Fabric Loader and put Fabric API into your `mods` folder.
2. Download `area-miner-<version>.jar` from the [releases](../../releases) and put it into the same folder.

## Controls

| Key | Action |
|---|---|
| Right Shift | Open the menu |
| End | Stop at once |
| B | Protect the kind of block you look at (press again to undo) |
| V | Free camera on or off |
| Any movement key | Pause and take back control (with the free camera on: fly the camera) |

All keys except movement can be changed under Options > Controls > Area Miner.

1. Look at a block, open the menu, press **Set Corner 1**. With no block in reach, the block you stand in is used.
2. Do the same for **Set Corner 2**.
3. Carry tools, food and a stack or two of cobblestone, then press **Start**.

Settings are stored in `config/area-miner.json`.

## Known limitations

- Survival cannot be guaranteed. Lag, other players, explosions and strong mob groups can still kill you.
- Check the rules of a server before using this there. Many forbid automated mining. The mod does not hide
  itself. Sealing a liquid may click a block face you cannot see, which strict servers can reject.
- "Looks like a player build" is a guess based on block types. Mineshafts and villages trigger it, and a
  build made only of natural stone or dirt does not.
- To reach an enclosed area it digs a way in, which also breaks natural blocks outside the selection.
- Bridges outside the selection are left standing.
- Lakes need enough scaffold blocks. Large bodies of water take a long time.
- It fights in melee only. It does not use bows or shields, and runs from the Warden and the Wither.
- After it stops or finishes, nobody protects your player any more.
- On servers you do not host, only your own client knows about the trident options. A vanilla server accepts up to
  about x2.5 with Riptide III and pulls you back above that. Anti-cheats will notice it, and many servers ban for it.
- On other servers, No Fall Damage reports to the server that you are on the ground while you fall. Anti-cheats
  detect that and many servers ban for it. It does not cover elytra crashes, falls while riding, or a launch straight
  down. On your own server, `/gamerule fall_damage false` is the safer choice and protects everyone.
- With the free camera on, movement keys do not stop the miner. Use End, or press V first. The camera can look into
  the ground, which many servers treat as cheating.
- Leave at Low Health cannot help against a single hit that kills you outright.
- Tool Break Protection covers mining, not fighting.
- A strong Trident Boost can throw you high enough to die from the fall.
- While the mod is installed, chat messages starting with `#` are Baritone commands.

## Building and testing

```
gradlew build
gradlew runTestA runTestB        # in-game tests; see testGroups in build.gradle
gradlew prodTest                 # the release jar in a client outside the development setup
```

## License

[LGPL-3.0](LICENSE). Includes [Baritone](https://github.com/cabaletta/baritone) (LGPL-3.0), unmodified; see
[THIRD_PARTY.md](THIRD_PARTY.md).
