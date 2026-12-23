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

## Forge flips

`/forgeflip` opens a material-list style window of forge recipes, best profit/h first.

- Click a flip to show or hide its materials. Bazaar items use the instant buy price, others the lowest BIN (`[AH]`).
- Click a material to run `/bz <material>` or `/ahs <material>` (needs a Booster Cookie).
- **Profit/h** is profit for one forge slot divided by the forge time.
- **Bonus** is the total profit from one forge, **Time** is how long it takes.
- **Quick Forge 20** button: turn it on if you have the perk maxed (30% shorter forge time).
- The sell button switches Bazaar results between sell offer and instant sell (1.25% tax).
- Auction House results assume selling at the lowest BIN, minus listing fee and claim tax.

Bazaar prices come from `api.hypixel.net`, lowest BIN from `moulberry.codes` (used by NotEnoughUpdates).
Recipes are from [NotEnoughUpdates-REPO](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO)
(MIT, Copyright (c) 2020 Moulberry). Refresh them with `python3 tools/gen_forge.py <path to that repo>`.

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
