#!/usr/bin/env python3
"""
Converts the Paper 26.x deity structures + loot tables into data a NeoForge 1.21.1 mod can load.

Run:  python3 tools/convert_structures.py        (from the project root)

Why this is needed (all of it was verified against the original files):
  * 26.x structure NBT stores palette entries as {id, properties}; 1.21.1 wants {Name, Properties}.
  * DataVersion 5023 (26.x) -> 3955 (1.21.1).
  * Blocks that do not exist in 1.21.1: copper chests, poplar wood, pale oak, shelves.
  * `minecraft:cushion` entities are 26.x only. Paintings are kept (1.21.1 knows those variants).
  * Chests get one shared loot table that rolls one of the six original tables.
  * Sign text uses the 1.21.5+ NBT text-component format; 1.21.1 wants JSON strings.
Output goes straight into src/main/resources/data/vessels/.
"""
import glob
import gzip
import json
import os
import struct
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ORIG = os.path.join(ROOT, "tools", "original_26x")
OUT = os.path.join(ROOT, "src", "main", "resources", "data", "vessels")
TARGET_DATA_VERSION = 3955  # 1.21.1

# ---------------------------------------------------------------- NBT reader / writer
END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTE_ARRAY, STRING, LIST, COMPOUND, INT_ARRAY, LONG_ARRAY = range(13)


class Tag:
    """A value with an explicit NBT type so the writer never has to guess."""

    def __init__(self, t, v, et=None):
        self.t, self.v, self.et = t, v, et


class Reader:
    def __init__(self, b):
        self.b, self.i = b, 0

    def u(self, fmt):
        n = struct.calcsize(fmt)
        v = struct.unpack_from(fmt, self.b, self.i)[0]
        self.i += n
        return v

    def string(self):
        n = self.u(">H")
        v = self.b[self.i:self.i + n].decode("utf-8")
        self.i += n
        return v

    def payload(self, t):
        if t == BYTE: return Tag(t, self.u(">b"))
        if t == SHORT: return Tag(t, self.u(">h"))
        if t == INT: return Tag(t, self.u(">i"))
        if t == LONG: return Tag(t, self.u(">q"))
        if t == FLOAT: return Tag(t, self.u(">f"))
        if t == DOUBLE: return Tag(t, self.u(">d"))
        if t == STRING: return Tag(t, self.string())
        if t == BYTE_ARRAY:
            n = self.u(">i"); v = list(self.b[self.i:self.i + n]); self.i += n
            return Tag(t, v)
        if t == INT_ARRAY:
            n = self.u(">i"); return Tag(t, [self.u(">i") for _ in range(n)])
        if t == LONG_ARRAY:
            n = self.u(">i"); return Tag(t, [self.u(">q") for _ in range(n)])
        if t == LIST:
            et = self.u(">b"); n = self.u(">i")
            return Tag(t, [self.payload(et) for _ in range(n)], et)
        if t == COMPOUND:
            d = {}
            while True:
                tt = self.u(">b")
                if tt == END: break
                k = self.string()
                d[k] = self.payload(tt)
            return Tag(t, d)
        raise ValueError(t)


def load(path):
    r = Reader(gzip.open(path).read())
    t = r.u(">b"); r.string()
    return r.payload(t)


def w_string(s):
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def w_payload(tag):
    t, v = tag.t, tag.v
    if t == BYTE: return struct.pack(">b", v)
    if t == SHORT: return struct.pack(">h", v)
    if t == INT: return struct.pack(">i", v)
    if t == LONG: return struct.pack(">q", v)
    if t == FLOAT: return struct.pack(">f", v)
    if t == DOUBLE: return struct.pack(">d", v)
    if t == STRING: return w_string(v)
    if t == BYTE_ARRAY: return struct.pack(">i", len(v)) + bytes(x & 0xFF for x in v)
    if t == INT_ARRAY: return struct.pack(">i", len(v)) + b"".join(struct.pack(">i", x) for x in v)
    if t == LONG_ARRAY: return struct.pack(">i", len(v)) + b"".join(struct.pack(">q", x) for x in v)
    if t == LIST:
        et = tag.et if v else END
        return struct.pack(">bi", et, len(v)) + b"".join(w_payload(x) for x in v)
    if t == COMPOUND:
        out = b""
        for k, x in v.items():
            out += struct.pack(">b", x.t) + w_string(k) + w_payload(x)
        return out + b"\x00"
    raise ValueError(t)


def save(path, root):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with gzip.GzipFile(path, "wb", mtime=0) as f:
        f.write(struct.pack(">b", COMPOUND) + w_string("") + w_payload(root))


def S(v): return Tag(STRING, v)
def I(v): return Tag(INT, v)
def B(v): return Tag(BYTE, v)
def D(v): return Tag(DOUBLE, v)
def C(d): return Tag(COMPOUND, d)
def L(items, et): return Tag(LIST, items, et)


# ---------------------------------------------------------------- block mapping
WOOD_FALLBACK = {"poplar": "dark_oak", "pale_oak": "dark_oak"}


def map_block(bid, props):
    """Return (new_id, new_props) for a 26.x block, mapped onto what 1.21.1 has."""
    name = bid.split(":", 1)[1]
    props = dict(props or {})
    # copper chests -> plain chests (keeps facing / single-left-right / waterlogged)
    if name.endswith("copper_chest"):
        return "minecraft:chest", {k: v for k, v in props.items() if k in ("facing", "type", "waterlogged")}
    # shelves -> chiseled bookshelves, facing is the only property that matters
    if name.endswith("_shelf"):
        return "minecraft:chiseled_bookshelf", {"facing": props.get("facing", "north")}
    for new_wood_old, repl in WOOD_FALLBACK.items():
        if name.startswith(new_wood_old + "_"):
            return "minecraft:" + repl + name[len(new_wood_old):], props
    # moss carpet gained directional properties after 1.21.1
    if name == "moss_carpet":
        return bid, {}
    return bid, props


# ---------------------------------------------------------------- text / block entities
def plain_text(tag):
    """Reads a 1.21.5+ style text component tag into (text, extra_flags)."""
    if tag.t == STRING:
        return tag.v, {}
    if tag.t == COMPOUND:
        d = tag.v
        # heterogeneous lists wrap plain strings as {"": "text"}
        if "" in d and len(d) == 1:
            return plain_text(d[""])
        text = d["text"].v if "text" in d else ""
        flags = {k: bool(d[k].v) for k in ("bold", "italic", "obfuscated", "underlined", "strikethrough") if k in d}
        return text, flags
    return "", {}


def convert_sign_side(side):
    msgs = []
    for m in side.v["messages"].v:
        text, flags = plain_text(m)
        comp = {"text": text}
        comp.update(flags)
        msgs.append(S(json.dumps(comp)))
    while len(msgs) < 4:
        msgs.append(S('{"text":""}'))
    return C({
        "messages": L(msgs, STRING),
        "color": side.v.get("color", S("black")),
        "has_glowing_text": B(int(side.v["has_glowing_text"].v)) if "has_glowing_text" in side.v else B(0),
    })


def convert_block_entity(new_id, nbt):
    """nbt is the 26.x block entity compound. Returns a 1.21.1 compound or None."""
    if new_id == "minecraft:chest":
        # LootTable replaces Items; the table itself picks one of the six originals at random.
        return C({"id": S("minecraft:chest"), "LootTable": S("vessels:deity/chest_random")})
    if new_id.endswith("hanging_sign"):
        return C({
            "id": S("minecraft:hanging_sign"),
            "is_waxed": B(int(nbt.v["is_waxed"].v)) if "is_waxed" in nbt.v else B(0),
            "front_text": convert_sign_side(nbt.v["front_text"]),
            "back_text": convert_sign_side(nbt.v["back_text"]),
        })
    if new_id == "minecraft:suspicious_sand":
        return C({"id": S("minecraft:brushable_block")})
    return None  # chiseled bookshelf etc. need no block entity data


def convert_entity(e):
    nbt = e.v["nbt"]
    eid = nbt.v["id"].v
    if eid != "minecraft:painting":
        return None  # cushions are 26.x only
    block_pos = e.v["blockPos"].v
    clean = {
        "id": S(eid),
        "variant": nbt.v["variant"],
        "facing": B(nbt.v["facing"].v),
        "TileX": I(block_pos[0].v), "TileY": I(block_pos[1].v), "TileZ": I(block_pos[2].v),
        "Motion": L([D(0.0), D(0.0), D(0.0)], DOUBLE),
        "Rotation": nbt.v["Rotation"],
        "Invulnerable": B(1),
    }
    return C({"pos": e.v["pos"], "blockPos": e.v["blockPos"], "nbt": C(clean)})


# ---------------------------------------------------------------- structure conversion
def detect_sink(size, solid_by_layer):
    """Same rule as the plugin: bury up to 3 mostly-empty bottom layers (< 25% filled)."""
    area = size[0] * size[2]
    sink = 0
    for y in range(min(3, size[1] - 1)):
        if solid_by_layer[y] < area * 0.25:
            sink += 1
        else:
            break
    return sink


def convert_structure(path, index):
    root = load(path)
    r = root.v
    size = [x.v for x in r["size"].v]
    palette_in = r["palette"].v

    new_palette, palette_map = [], {}
    air_states = set()
    for i, p in enumerate(palette_in):
        bid = p.v["id"].v
        props = {k: v.v for k, v in p.v.get("properties", C({})).v.items()} if "properties" in p.v else {}
        nid, nprops = map_block(bid, props)
        key = (nid, tuple(sorted(nprops.items())))
        if key not in palette_map:
            entry = {"Name": S(nid)}
            if nprops:
                entry["Properties"] = C({k: S(v) for k, v in nprops.items()})
            palette_map[key] = len(new_palette)
            new_palette.append(C(entry))
        palette_map[i] = palette_map[key]
        if nid in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air"):
            air_states.add(palette_map[key])

    blocks, solid_by_layer = [], [0] * size[1]
    for b in r["blocks"].v:
        s_old = b.v["state"].v
        pos = [x.v for x in b.v["pos"].v]
        s_new = palette_map[s_old]
        if s_new not in air_states:
            solid_by_layer[pos[1]] += 1
        entry = {"state": I(s_new), "pos": L([I(x) for x in pos], INT)}
        if "nbt" in b.v:
            nid = new_palette[s_new].v["Name"].v
            be = convert_block_entity(nid, b.v["nbt"])
            if be is not None:
                entry["nbt"] = be
        blocks.append(C(entry))

    entities = [x for x in (convert_entity(e) for e in r["entities"].v) if x is not None]

    out = C({
        "DataVersion": I(TARGET_DATA_VERSION),
        "size": L([I(x) for x in size], INT),
        "palette": L(new_palette, COMPOUND),
        "blocks": L(blocks, COMPOUND),
        "entities": L(entities, COMPOUND),
    })
    save(os.path.join(OUT, "structure", f"deity_reroll{index}.nbt"), out)
    return size, detect_sink(size, solid_by_layer), len(entities)


def write_json(rel, obj):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def main():
    files = sorted(glob.glob(os.path.join(ORIG, "deity_reroll*.nbt")))
    if not files:
        sys.exit("no input files in " + ORIG)

    structure_entries = []
    for path in files:
        idx = int(os.path.basename(path).replace("deity_reroll", "").replace(".nbt", ""))
        size, sink, ents = convert_structure(path, idx)
        # A jigsaw start piece is placed one block below the free surface block (ground-level delta = 1),
        # so layer 0 already sits level with the ground. The plugin buried `sink` layers below ground+1,
        # which is the same as an offset of (1 - sink) here.
        offset = 1 - sink

        write_json(f"worldgen/template_pool/deity/reroll{idx}.json", {
            "name": f"vessels:deity/reroll{idx}",
            "fallback": "minecraft:empty",
            "elements": [{
                "weight": 1,
                "element": {
                    "element_type": "minecraft:single_pool_element",
                    "location": f"vessels:deity_reroll{idx}",
                    "processors": "vessels:deity_no_air",
                    "projection": "rigid",
                },
            }],
        })
        write_json(f"worldgen/structure/deity_reroll{idx}.json", {
            "type": "minecraft:jigsaw",
            "biomes": "#vessels:has_deity_shrine",
            "step": "surface_structures",
            "spawn_overrides": {},
            "terrain_adaptation": "beard_thin",
            "start_pool": f"vessels:deity/reroll{idx}",
            "size": 1,
            "start_height": {"absolute": offset},
            "project_start_to_heightmap": "WORLD_SURFACE_WG",
            "max_distance_from_center": 16,
            "use_expansion_hack": False,
        })
        structure_entries.append({"structure": f"vessels:deity_reroll{idx}", "weight": 1})
        print(f"deity_reroll{idx}: size={size} sink={sink} offset={offset} paintings={ents}")

    # Air in the templates must not be placed: it would carve a pit out of the terrain around the shrine.
    write_json("worldgen/processor_list/deity_no_air.json", {
        "processors": [{
            "processor_type": "minecraft:block_ignore",
            "blocks": [{"Name": "minecraft:air"}, {"Name": "minecraft:cave_air"}, {"Name": "minecraft:void_air"}],
        }],
    })
    write_json("worldgen/structure_set/deity_shrines.json", {
        "structures": structure_entries,
        "placement": {
            "type": "minecraft:random_spread",
            "spacing": 20,
            "separation": 8,
            "salt": 1938571204,
        },
    })
    write_json("tags/worldgen/biome/has_deity_shrine.json", {
        "values": ["#minecraft:is_overworld"],
    })

    # ----- loot tables: swap the banner pattern for our own item, add the shared random table
    for n in range(1, 7):
        with open(os.path.join(ORIG, "loot_table", "deity", f"chest_{n}.json")) as f:
            table = json.load(f)
        for pool in table["pools"]:
            for entry in pool["entries"]:
                if entry.get("name") == "minecraft:mojang_banner_pattern":
                    entry["name"] = "vessels:deity_thing"
                    entry.pop("functions", None)
        write_json(f"loot_table/deity/chest_{n}.json", table)
    write_json("loot_table/deity/chest_random.json", {
        "pools": [{
            "rolls": 1,
            "entries": [{"type": "minecraft:loot_table", "value": f"vessels:deity/chest_{n}", "weight": 1}
                        for n in range(1, 7)],
        }]
    })

    write_json("recipe/slime_fire_charge.json", {
        "type": "minecraft:smelting",
        "category": "misc",
        "ingredient": {"item": "minecraft:slime_ball"},
        "result": {"id": "minecraft:fire_charge"},
        "experience": 0.1,
        "cookingtime": 200,
    })


if __name__ == "__main__":
    main()
