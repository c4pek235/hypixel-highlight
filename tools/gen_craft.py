#!/usr/bin/env python3
"""Regenerates craft.json from a NotEnoughUpdates-REPO checkout (MIT licence).
Usage: python3 tools/gen_forge.py path/to/NotEnoughUpdates-REPO"""
import base64, json, re, sys
from pathlib import Path

repo = Path(sys.argv[1])
items = {}
for f in (repo / "items").glob("*.json"):
    d = json.loads(f.read_text(encoding="utf-8"))
    items[d["internalname"]] = d


def bazaar_id(i):
    # NEU writes INK_SACK-4 where the Bazaar says INK_SACK:4
    return re.sub(r"-(\d+)$", r":\1", i)


def info(i):
    d = items.get(i, {})
    name = re.sub("§.", "", d.get("displayname", i.replace("_", " ").title()))
    if "{LVL}" in name:  # pets: "[Lvl {LVL}] Ammonite"
        rarity = ["Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic"][int(i.split(";")[1])]
        name = f"{rarity} {name.split('] ')[-1]} Pet"
    out = {"id": bazaar_id(i), "name": name, "item": d.get("itemid", "minecraft:paper")}
    m = re.search(r'Value:"([A-Za-z0-9+/=]+)"', d.get("nbttag", ""))
    if m:
        out["skin"] = m.group(1)
    m = re.search(r'ItemModel:"([a-z0-9_.:/-]+)"', d.get("nbttag", ""))
    if m:
        out["model"] = m.group(1)
    return out


SLOTS = [r + c for r in "ABC" for c in "123"]
recipes, seen = [], set()
for key, d in sorted(items.items()):
    found = [r for r in d.get("recipes", []) if r.get("type") == "crafting"]
    if "recipe" in d:
        found.append(d["recipe"])
    for r in found:
        inputs = {}
        for slot in SLOTS:
            if r.get(slot):
                i, _, n = r[slot].rpartition(":")
                if not i:
                    i, n = n, "1"
                inputs[i] = inputs.get(i, 0) + int(float(n))
        out_id = r.get("overrideOutputId") or d["internalname"]
        count = int(float(r.get("count", 1)))
        signature = (out_id, count, tuple(sorted(inputs.items())))
        if not inputs or signature in seen:
            continue
        seen.add(signature)
        out = info(out_id)
        out.update(count=count, req=re.sub("§.", "", d.get("crafttext", "")),
                   inputs=[dict(info(i), qty=n) for i, n in inputs.items()])
        recipes.append(out)

PLAIN_LINES = ("Collection Item", "Brewing Ingredient", "This item can be reforged", "Damage:", "XP Orbs")


def is_vanilla(i):
    """A plain Minecraft item: nothing in its lore but a common rarity and stock notes."""
    d = items.get(i.replace(":", "-"), {})
    lore = [x for x in (re.sub("§.", "", l).strip() for l in d.get("lore", [])) if x]
    if not lore or d.get("itemid") in ("minecraft:paper", "minecraft:skull", None):
        return False
    if i.startswith("MIRRORED_") or i == "TINY_HAMMER" or "ench" in d.get("nbttag", ""):
        return False
    return (lore[-1].startswith(("COMMON", "UNCOMMON"))
            and all(any(p in l for p in PLAIN_LINES) for l in lore[:-1]))


# Repeated item details are stored once
catalog = {}
for r in recipes:
    for x in [r] + r["inputs"]:
        catalog[x["id"]] = {k: x[k] for k in ("name", "item", "skin", "model") if k in x}
data = {"items": catalog,
        "vanilla": sorted({r["id"] for r in recipes if is_vanilla(r["id"])}),
        "recipes": [
    {"id": r["id"], "count": r["count"], "req": r["req"],
     "in": {x["id"]: x["qty"] for x in r["inputs"]}} for r in recipes]}
dest = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hypixelhighlight/craft.json"
dest.parent.mkdir(parents=True, exist_ok=True)
dest.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8")
print(len(recipes), "recipes")
