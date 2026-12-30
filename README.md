# Voxelyn Carry

Pick up chests, furnaces, spawners and other blocks **with everything inside them**, and animals and other mobs,
carry them in your arms and put them down somewhere else. A mod for the [Voxelyn](../inecraft-modapi) mod loader,
Minecraft Java 26.4.1. Needed on the server; clients that have it see what players carry.

**Credit:** this is a modified version of [Carry On](https://github.com/Tschipp/CarryOn) by Tschipp and
Purplicious_Cow, rewritten for Voxelyn. It is a separate mod with its own name and id, and it is not made, endorsed
or supported by Carry On's authors: please don't ask them about it. See [NOTICE.md](NOTICE.md) for what was changed.

**Licence:** GNU Lesser General Public License version 3 (`LGPL-3.0-only`), the licence Carry On is published
under: [LICENSE](LICENSE) (the LGPL v3 text, also as [COPYING.LESSER](COPYING.LESSER)) and [COPYING](COPYING) (the GPL v3 it builds on). The files that come from Carry On keep its licence
header, which also allows any later version of the LGPL. This mod stays open source under that licence; the source
of every released jar is this repository.

![A player carrying a chest](screenshots/03-chest-third-person-front.png)
![A player carrying a pig](screenshots/08-pig-third-person-front.png)

## Playing

- **Pick up:** sneak and right-click a block or a mob with both hands empty (the off hand
  too). If it can't be picked up, a message above your hotbar says why.
- **Put down:** right-click where it should go. A mob can also be put on top of another mob.
- While you carry something you walk slower (heavier loads, such as full chests and big animals, slow you more),
  your hands stay empty, your hotbar slot stays where it was and you can't open containers, break blocks or attack.
- If you die, what you carry is put down where you fell, or at the nearest place you may build if that spot is
  protected; with no such place within 15 blocks a block drops as an item with its contents (unless the keepInventory
  game rule is on). It stays with you when you log out and through server restarts.

By default: only blocks that hold data (chests, barrels, furnaces, spawners, signs...) can be carried, hostile mobs
only in creative mode, and nothing bigger than 1.5 blocks wide or 2.5 tall. Beds, doors, portals and a few other
blocks are on the deny list. Command, structure and jigsaw blocks, and command block and spawner minecarts, can only
be picked up by operators in creative mode, the players the game itself lets break and place them.

## Permissions

| Node | Default | What it allows |
|------|---------|----------------|
| `carry.pickup.block` | everyone | Picking up blocks |
| `carry.pickup.entity` | everyone | Picking up mobs |
| `carry.block.<namespace>.<name>` | everyone | One kind of block, e.g. deny `carry.block.minecraft.spawner` |
| `carry.entity.<namespace>.<name>` | everyone | One kind of mob, e.g. deny `carry.entity.minecraft.villager` |
| `carry.stack` | everyone | Putting a carried mob on top of another |
| `carry.bypass.lists` | nobody | Ignoring the allow and deny lists |
| `carry.bypass.limits` | nobody | Hostile mobs, big mobs and unbreakable blocks, as in creative mode |
| `carry.admin` | operators | `/carry place [players]`, `/carry clear [players]`, `/carry info <player>` |

Protection mods: a pick-up is an ordinary "use block" or "use entity" click. If another mod cancels the click
(a claim, a region), nothing is picked up.

## Settings

`serverconfig/carry-server.toml` in the world folder: reach, what can be picked up, weight, whether carriers can
hit things, stacking, and the allow/deny lists (ids, `*` wildcards such as `minecraft:*_bed`, and `#tags`).
Datapacks can also add to the block and entity tags `carry:deny` and `carry:allow`, and the entity tags
`carry:stack_deny` and `carry:stack_allow`. `config/carry-client.toml`: how the load is drawn.

## Compared with Carry On

The same: pick up and put down with all data kept, mobs and stacking, weight, the pick-up rules and limits, the
allow/deny lists, drop on death, and how the load is held and drawn in first and third person.

Different or missing:

- Sneak + right-click instead of a rebindable carry key.
- A speed modifier instead of the Slowness effect (no effect icon; the field of view doesn't change).
- No carrying other players.
- No pickup scripts or custom pickup conditions, no per-block model and render overrides from the config, no
  GameStages support, no in-game settings screen, no API for other mods.
- Only English text (there is very little: the settings' names).
- New: permission nodes, `/carry` admin commands, and clients are not sent the contents of a carried block.

## Building

Needs JDK 25 and a checkout of Voxelyn (which sets up the game from Mojang; no game files are in this repository).

```
gradlew build -PvoxelynDir=<path to the Voxelyn checkout>      # build/libs/voxelyn-carry-<version>.jar
gradlew runGameTest -PvoxelynDir=...                            # in-game tests with a mock player
gradlew runClient -PvoxelynDir=...                              # a development client with the mod
```

`voxelynDir` defaults to `../inecraft-modapi`. The Voxelyn checkout must have `CameraEvents.RenderHand.packedLight()`
(added together with this mod).

`tests/integration.ps1 -VoxelynDir <path>` runs the mod on a real dedicated server with bot players (pick up and put
down a chest keeping its contents, death, mobs, permissions, a protection mod); the top of the file says what to
build first. `tests/screenshots.txt` is a script for Voxelyn's dev client that took the pictures in `screenshots/`.

## Problems and questions

Report them to whoever gave you this mod, or in this repository. Not to Carry On.
