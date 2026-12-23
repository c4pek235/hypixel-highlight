#!/usr/bin/env python3
"""Regenerates forge.json from a NotEnoughUpdates-REPO checkout (MIT licence).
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


recipes = []
for d in items.values():
    for r in d.get("recipes", []):
        if r.get("type") != "forge":
            continue
        coins, inputs = 0, {}
        for s in r["inputs"]:
            i, n = s.rsplit(":", 1)
            if i == "SKYBLOCK_COIN":
                coins += float(n)
            else:
                inputs[i] = inputs.get(i, 0) + int(float(n))
        out = info(r.get("overrideOutputId") or d["internalname"])
        out.update(count=int(float(r.get("count", 1))), seconds=int(r["duration"]), coins=coins,
                   inputs=[dict(info(i), qty=n) for i, n in inputs.items()])
        recipes.append(out)

recipes.sort(key=lambda r: r["name"])
dest = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hypixelhighlight/forge.json"
dest.write_text(json.dumps(recipes, separators=(",", ":")), encoding="utf-8")
print(len(recipes), "recipes")
