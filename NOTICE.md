# Notice

Voxelyn Carry is a **modified version** of **Carry On** by Tschipp and Purplicious_Cow.

- Original work: Carry On, <https://github.com/Tschipp/CarryOn>, branch `26.4`, commit
  `4d657adfd72f60e9b28761c87693a83644a52625`.
- Original copyright: Copyright (C) 2024 Tschipp.
- Original licence: GNU Lesser General Public License, version 3 (the upstream source headers say version 3 or,
  at your option, any later version). The full texts are in `LICENSE` and `COPYING.LESSER` (LGPL v3, the same text) and `COPYING` (GPL v3, which
  the LGPL refers to).
- Modifications: Copyright (C) 2026 the Voxelyn Carry contributors, under the same licence.

Voxelyn Carry is not Carry On, is not made or endorsed by its authors, and they don't support it. Please don't
take questions or bug reports about Voxelyn Carry to them.

## What was changed

Changed in 2026. Each source file's header names the Carry On class it comes from and what was changed in it.

- Rewritten for the Voxelyn mod loader and its API (`net.voxelyn.api`). All Mixins, the Fabric/NeoForge/Forge
  platform layers and the multi-loader build were removed; nothing reaches into the game with Mixin or reflection.
- The carried state is a Voxelyn player attachment (saved with the player, synced to clients that can see them)
  instead of a mixin-added entity data field. Clients are no longer sent a carried block's block entity data.
- Picking up is sneak + right-click with empty hands, checked on the server. The rebindable carry key and its
  packets were removed.
- The slowdown is a movement speed attribute modifier instead of a hidden Slowness effect.
- Keeping the hands empty and the hotbar slot fixed is done by a server tick check instead of inventory Mixins.
- Settings are Voxelyn config files with new names (allow/deny lists). The default lists were cut down to vanilla
  blocks and entities and common tags.
- Added permission nodes, per-block and per-entity permissions, and the `/carry place|clear|info` admin commands
  (replacing `/carryon`).
- Rendering was rewritten on Voxelyn's player render layer, render state, model pose and first-person hand hooks.
- Left out: carrying other players, pickup scripts and custom pickup conditions, config model and render
  overrides, GameStages support, the Cloth Config/ModMenu screen, and the IMC/API for other mods.
- New: the tests under `src/gametest` and `tests/`, and this project's build files and documentation.

## Art, sounds and translations

None of Carry On's assets are included. Its logo was left out (its licence is not stated separately), it has no
sound or texture files, and its translations were not copied: the only language file here is a new `en_us.json`
written for this mod's own settings.
