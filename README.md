# Hypixel Mob Highlight (Fabric, client-side) - Minecraft 26.2

Adds a `/highlight` command that outlines mobs through walls using Minecraft's own glow outline.
Nothing is sent to the server; the command is handled entirely on your client.

## Commands

| Command | What it does |
|---|---|
| `/highlight glacite walker` | Highlight every mob whose name tag contains "glacite walker" |
| `/highlight remove <name>` | Stop highlighting that name |
| `/highlight list` | Show what you are highlighting |
| `/highlight clear` | Remove everything |
| `/highlight toggle` | Turn all highlighting on/off without losing your list |
| `/highlight color ff0000` | Change the outline colour (hex RRGGBB) |

Matching is case-insensitive and partial, against the mob's name tag
(for example `[Lv100] Glacite Walker`), so use the name as it appears in-game.
Your list is saved in `config/hypixel-highlight.txt`.

## Commission title

Shows one `... Collector` commission with its item icon: your focused one, or the one closest to done.
Turn on the Commissions widget in `/tablist` first.

| Command | What it does |
|---|---|
| `/commtitle` | Edit GUI: drag to move, scroll to resize, arrows to nudge, R to reset, Esc to save |
| `/commtitle next` | Focus the next collector commission |
| `/commtitle focus umber` | Focus by name (`focus auto` to undo) |
| `/commtitle icon` | Icon left, right or off |
| `/commtitle toggle` | Turn it on/off |
| `/commtitle popup` | Switch between always shown and shown for 4s on progress change |
| `/commtitle color ff0000` | Change the colour (DONE is always green) |

## Claim commission key

Bind **Claim commission** in Options > Controls > Key Binds (unbound by default).
With the Commissions menu open, each press claims the first completed commission.
Press again for the next one. With the **Glacite Mineshaft** menu open (after clicking the portal),
the same key presses the enter button. It does not open either menu for you.

Hypixel treats anything not clearly allowed as disallowed, so use this at your own risk.

## Craft flips

`/craftflip` lists things you can craft from your own items that sell for more than the materials.

- Open each sack, backpack and ender chest page once so the mod can remember it. Open it again after it changes.
  `/craftflip reset` forgets everything (for example after switching profile). Gemstone and rune sacks are not read.
- **Margin**: how much of the sale price is extra profit (0-100%). Red under 10%, yellow under 30%, else green.
- **Gain**: that extra profit for one craft. **Sold/day**: 7-day average demand.
- **Gain/day** assumes you get 10% of daily sales. Click a column title to sort by it (highest first), click again for lowest first.
- Click a flip for its materials; click one you need to buy to open it.
- **Mostly mine** only shows crafts where at least half of the material value is already yours.
- Plain vanilla items (sticks, planks, wool and so on) are not listed.
- Recipe requirements (collections etc.) are shown but not checked.

Data: Hypixel Bazaar API, EliteSkyblock (lowest BIN), [SkyCofl](https://sky.coflnet.com/data) (AH sales),
[NotEnoughUpdates-REPO](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO) recipes
(MIT, Copyright (c) 2020 Moulberry; refresh with `tools/gen_craft.py`).

## SkyBlock XP popup

When you gain SkyBlock XP, a bar slides down from the top with your level on the left, the next on the
right, and fills up. It reads the **SB Level** line in the tab list, so that widget must be on (`/widget`).

`/sbxp` shows a preview. `/sbxp toggle` turns it off until you restart the game.

## Build

This was written against the Fabric 26.2 setup (Mojang names, plugin `net.fabricmc.fabric-loom`),
but it has NOT been compiled, so expect to possibly fix a small error or two.

1. Install the JDK that Fabric's 26.2 template asks for (I believe Java 25; if it is different,
   change `java_version` in `gradle.properties`).
2. You need a Gradle wrapper. Easiest: generate a 26.2 project at https://fabricmc.net/develop/template
   and copy its `gradlew`, `gradlew.bat` and `gradle/` folder into this folder.
   (With Gradle installed you can instead run `gradle wrapper` here.)
3. Run `./gradlew build` (Windows: `gradlew build`). The jar is in `build/libs/`
   (use the one without `-sources`).
4. Put it in `.minecraft/mods` together with Fabric API for 26.2.

If you use the template's own build files instead of mine: the template may split client code into
`src/client/java` and `src/client/resources`. If so, move everything from this project's
`src/main/java` and `src/main/resources` into those client folders.

If Gradle can't resolve a version, copy the current values from https://fabricmc.net/develop.
