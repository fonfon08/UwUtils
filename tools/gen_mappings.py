#!/usr/bin/env python3
"""Generate src/main/resources/xyz/uwutils/runtime/mappings-1.8.9.txt.

The shipped UwUtilsClient.jar is compiled in the SRG namespace (net/minecraft
classes, func_/field_ members). Lunar Client 1.8.9 runs the official/notch
namespace (ave, pk, single-letter members). PayloadLoader rewrites every class
in the payload jar through this table before defineClass when notch is detected.

Rows:
  C <srg-class> <official-class>
  M <srg-owner> <srg-name> <srg-desc> <official-name>     (exact CP ref key)
  O <class> <srg-name> <srg-desc> <official-name>         (declared override)

Descriptors in M/O rows are the SRG-namespace descriptors exactly as they
appear in the shipped jar. tiny member descriptors are official-namespace;
they are converted with the C table before use as keys.

Validation replays the rewrite over every class in the jar and fails on any
unresolved MC-namespace reference.
"""
import io
import json
import os
import re
import struct
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TINY = ("/home/fonfon/.gradle/caches/essential-loom/1.8.9/"
        "de.oceanlabs.mcp.mcp_stable.1_8_9.22-1.8.9-forge-1.8.9-11.15.1.2318-1.8.9/"
        "mappings-srg.tiny")
MERGED = "/home/fonfon/.gradle/caches/essential-loom/1.8.9/minecraft-merged.jar"
FORGE_UNIVERSAL = ("/home/fonfon/.gradle/caches/modules-2/files-2.1/net.minecraftforge/"
                   "forge/1.8.9-11.15.1.2318-1.8.9/"
                   "beda619c465af293e63952dd573c137c17c0a4cd/"
                   "forge-1.8.9-11.15.1.2318-1.8.9-universal.jar")
JAR = os.path.join(ROOT, "build", "libs", "UwUtilsClient.jar")
OUT = os.path.join(ROOT, "src", "main", "resources", "xyz", "uwutils",
                   "runtime", "mappings-1.8.9.txt")

# Owners that are never Minecraft, even when they look close.
SKIP_OWNER = ("java/", "javax/", "sun/", "com/", "org/", "io/", "joptsimple/",
              "paulscode/", "net/minecraftforge/", "net/minecraft/launchwrapper/",
              "net/java/", "xyz/", "akka/", "scala/", "cpw/", "scala/")

CLASS_RE = re.compile(rb"(?:L|\[L)([a-zA-Z0-9_/$]+)(?:;)")


# ---------------------------------------------------------------- tiny parsing
def parse_tiny(path):
    cls_srg2off = {}
    cls_off2srg = {}
    cls_srg2named = {}
    # (srg class, srg name, srg desc) -> official name
    mem = {}
    # (srg class, srg name, srg desc) -> named (MCP) name
    mem_named = {}
    # (official class, official name, official desc) -> srg name
    decl_off = {}
    # (srg class, srg name) -> list of (srg desc, official name)
    mem_by_name = {}
    # srg member name -> set of official names (for unique-name string rewrites)
    name_off = {}
    # srg member name -> set of named names
    name_named = {}
    # pass 1: every class row first, member descs may forward-reference classes
    raw_members = []
    cur_srg = cur_off = None
    with open(path) as fh:
        for line in fh:
            line = line.rstrip("\n")
            if not line or line.startswith("tiny"):
                continue
            p = line.lstrip("\t").split("\t")
            if p[0] == "c":
                if len(p) < 5:
                    continue
                _, off, srg, _inter, named = p
                cur_off, cur_srg = off, srg
                cls_srg2off[srg] = off
                cls_off2srg[off] = srg
                cls_srg2named[srg] = named
            elif p[0] in ("m", "f") and cur_srg and len(p) >= 6:
                raw_members.append((cur_srg, cur_off, p[0], p[1], p[2], p[3],
                                    p[5].strip()))
    for cur_srg, cur_off, kind, off_desc, off_name, srg_name, named_name in raw_members:
        if off_name in ("<init>", "<clinit>"):
            continue
        srg_desc = desc_off_to_srg(off_desc, cls_off2srg)
        key = (cur_srg, srg_name, srg_desc)
        mem[key] = off_name
        mem_named[key] = named_name
        decl_off[(cur_off, off_name, off_desc)] = srg_name
        mem_by_name.setdefault((cur_srg, srg_name), []).append((srg_desc, off_name))
        if srg_name.startswith(("func_", "field_")):
            name_off.setdefault(srg_name, set()).add(off_name)
            name_named.setdefault(srg_name, set()).add(named_name)
    return (cls_srg2off, cls_off2srg, cls_srg2named, mem, mem_named,
            mem_by_name, name_off, name_named, decl_off)


_DESC_CLS_RE = re.compile(r"L([a-zA-Z0-9_/$]+);|\[+([a-zA-Z0-9_/$]+)")


def _desc_sub(desc, table):
    out = []
    i = 0
    n = len(desc)
    while i < n:
        c = desc[i]
        if c == "L":
            j = desc.index(";", i)
            name = desc[i + 1:j]
            out.append("L" + table.get(name, name) + ";")
            i = j + 1
        elif c == "[":
            j = i
            while j < n and desc[j] == "[":
                j += 1
            if j < n and desc[j] == "L":
                k = desc.index(";", j)
                name = desc[j + 1:k]
                out.append(desc[i:j] + "L" + table.get(name, name) + ";")
                i = k + 1
            else:
                out.append(desc[i:j + 1])
                i = j + 1
        else:
            out.append(c)
            i += 1
    return "".join(out)


def desc_off_to_srg(desc, off2srg):
    return _desc_sub(desc, off2srg)


def desc_srg_to_off(desc, srg2off):
    return _desc_sub(desc, srg2off)


# ------------------------------------------------------------- classfile parse
class Cp:
    def __init__(self, data):
        self.data = data
        self.pool = [None]
        self._parse()

    def _u1(self, i):
        return self.data[i], i + 1

    def _u2(self, i):
        return struct.unpack_from(">H", self.data, i)[0], i + 2

    def _u4(self, i):
        return struct.unpack_from(">I", self.data, i)[0], i + 4

    def _parse(self):
        d = self.data
        magic, minor, major, count = struct.unpack_from(">IHHH", d, 0)
        i = 10
        n = 1
        while n < count:
            tag = d[i]
            i += 1
            if tag == 1:  # Utf8
                ln, i = self._u2(i)
                self.pool.append(("utf8", d[i:i + ln].decode("utf-8", "replace")))
                i += ln
            elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
                idx, i = self._u2(i)
                self.pool.append((tag, idx))
            elif tag in (3, 4):  # Integer, Float
                v, i = self._u4(i)
                self.pool.append((tag, v))
            elif tag in (5, 6):  # Long, Double (two slots)
                hi, i = self._u4(i)
                lo, i = self._u4(i)
                self.pool.append((tag, (hi, lo)))
                self.pool.append(None)
                n += 1
            elif tag in (9, 10, 11, 12, 17, 18):  # refs + NameAndType + Dynamic
                a, i = self._u2(i)
                b, i = self._u2(i)
                self.pool.append((tag, a, b))
            elif tag == 15:  # MethodHandle
                k = d[i]
                idx, i = self._u2(i + 1)
                self.pool.append((tag, k, idx))
            else:
                raise ValueError("cp tag %d at %d" % (tag, i))
            n += 1
        self.after_cp = i

    def utf8(self, idx):
        e = self.pool[idx]
        return e[1] if e and e[0] == "utf8" else None

    def class_name(self, idx):
        e = self.pool[idx]
        if e and e[0] == 7:
            return self.utf8(e[1])
        return None


def parse_class(data):
    """-> dict(supers=[srg names], members=[(owner, name, desc, tag)],
       declared=[(name, desc, is_static)], utf8s=[str], class_refs=[name])"""
    cp = Cp(data)
    i = cp.after_cp
    d = data
    access, i = struct.unpack_from(">H", d, i)[0], i + 2
    this_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
    super_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
    this_name = cp.class_name(this_idx)
    supers = []
    if super_idx:
        s = cp.class_name(super_idx)
        if s:
            supers.append(s)
    ifc_count, i = struct.unpack_from(">H", d, i)[0], i + 2
    for _ in range(ifc_count):
        idx, i = struct.unpack_from(">H", d, i)[0], i + 2
        s = cp.class_name(idx)
        if s:
            supers.append(s)
    members = []
    class_refs = []
    for e in cp.pool:
        if not e:
            continue
        if e[0] == 7:
            name = cp.utf8(e[1])
            if name:
                class_refs.append(name)
        elif e[0] in (9, 10, 11):  # Fieldref, Methodref, InterfaceMethodref
            owner = cp.class_name(e[1])
            nat = cp.pool[e[2]]
            if owner and nat and nat[0] == 12:
                name = cp.utf8(nat[1])
                desc = cp.utf8(nat[2])
                if name and desc:
                    members.append((owner, name, desc, e[0]))
        elif e[0] == 12:
            pass
    # declared members
    declared = []
    ifc_count2 = ifc_count
    # re-walk: fields and methods
    # i currently sits at first field
    fields_count, i = struct.unpack_from(">H", d, i)[0], i + 2
    for _ in range(fields_count):
        fa, i = struct.unpack_from(">H", d, i)[0], i + 2
        name_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
        desc_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
        ac, i = struct.unpack_from(">H", d, i)[0], i + 2
        for _a in range(ac):
            _ai, i = struct.unpack_from(">H", d, i)[0], i + 2
            alen, i = struct.unpack_from(">I", d, i)[0], i + 4
            i += alen
        declared.append((cp.utf8(name_idx), cp.utf8(desc_idx), bool(fa & 0x8), "f"))
    methods_count, i = struct.unpack_from(">H", d, i)[0], i + 2
    for _ in range(methods_count):
        ma, i = struct.unpack_from(">H", d, i)[0], i + 2
        name_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
        desc_idx, i = struct.unpack_from(">H", d, i)[0], i + 2
        ac, i = struct.unpack_from(">H", d, i)[0], i + 2
        for _a in range(ac):
            _ai, i = struct.unpack_from(">H", d, i)[0], i + 2
            alen, i = struct.unpack_from(">I", d, i)[0], i + 4
            i += alen
        declared.append((cp.utf8(name_idx), cp.utf8(desc_idx), bool(ma & 0x8), "m"))
    return dict(this=this_name, supers=supers, members=members,
                declared=declared, class_refs=class_refs)


# ------------------------------------------------------------ hierarchy build
def jar_classes(path):
    out = {}
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if name.endswith(".class") and not name.startswith("META-INF/"):
                out[name[:-6]] = z.read(name)
    return out


def main():
    print("parsing tiny ...")
    (cls_srg2off, cls_off2srg, cls_srg2named, mem, mem_named,
     mem_by_name, name_off, name_named, decl_off) = parse_tiny(TINY)
    print("  classes %d, members %d" % (len(cls_srg2off), len(mem)))

    print("parsing payload jar ...")
    jar = jar_classes(JAR)
    print("  classes %d" % len(jar))

    jar_parsed = {}
    for name, data in jar.items():
        try:
            jar_parsed[name] = parse_class(data)
        except Exception as exc:
            print("  ! parse failed %s: %s" % (name, exc))

    print("parsing merged (notch) + forge universal (srg) for hierarchy ...")
    merged = jar_classes(MERGED)
    forge = jar_classes(FORGE_UNIVERSAL)
    merged_parsed = {}
    off_supers = {}
    for name, data in merged.items():
        try:
            info = parse_class(data)
        except Exception:
            continue
        merged_parsed[name] = info
        off_supers[name] = list(info["supers"])

    # srg-side superclass graph
    super_srg = {}
    for name, info in jar_parsed.items():
        super_srg[name] = list(info["supers"])
    for name, data in forge.items():
        try:
            super_srg[name] = parse_class(data)["supers"]
        except Exception:
            pass
    for name, data in merged.items():
        try:
            off_supers_list = parse_class(data)["supers"]
        except Exception:
            continue
        srg_name = cls_off2srg.get(name)
        if srg_name:
            super_srg[srg_name] = [cls_off2srg.get(s, s) for s in off_supers_list]

    def resolve_member(owner, name, desc, limit=48):
        """Walk owner supers in srg space; return (official, named) or None."""
        cur = owner
        seen = set()
        for _ in range(limit):
            if not cur or cur in seen:
                return None
            seen.add(cur)
            hit = mem.get((cur, name, desc))
            if hit is not None:
                named = mem_named.get((cur, name, desc))
                return (hit, named if named else hit)
            supers = super_srg.get(cur)
            if not supers:
                # last chance: owner is an MC class and member is declared on it
                return None
            nxt = None
            for s in supers:
                if s in cls_srg2off or s in super_srg:
                    nxt = s
                    break
            cur = nxt if nxt else (supers[0] if supers else None)
        return None

    # ---- C rows: every tiny class (keeps descriptor conversion total)
    c_rows = []
    for srg_name, off_name in sorted(cls_srg2off.items()):
        named_name = cls_srg2named.get(srg_name, srg_name)
        c_rows.append("C %s %s %s" % (srg_name, off_name, named_name))

    # ---- M rows: complete srg <-> official/named member table.
    # Keys are (srg owner, srg name, srg desc) -> official and named names.
    # Three sources:
    #   1. payload jar refs, resolved up the srg hierarchy
    #   2. every declared member in merged (notch) MC classes, resolved up the
    #      official hierarchy (covers overrides with no own tiny row)
    #   3. every member ref in merged (notch) MC classes, resolved the same way
    # The runtime Mappings.toSrg/toRuntime rewrites both declarations and refs
    # of game classes with this table, so it must be total over both.
    m_rows = []
    m_seen = set()
    m_values = {}
    m_named_values = {}
    unresolved_mc = []
    skipped = []

    def add_m_row(owner, name, desc, official, named):
        key = (owner, name, desc)
        prev = m_values.get(key)
        if prev is not None:
            if prev != official or m_named_values.get(key) != named:
                print("  ! conflicting M row %s.%s%s: (%s,%s) vs (%s,%s)"
                      % (owner, name, desc, prev,
                         m_named_values.get(key), official, named))
            return False
        m_values[key] = official
        m_named_values[key] = named
        m_seen.add(key)
        m_rows.append("M %s %s %s %s %s" % (owner, name, desc, official, named))
        return True

    for cls, info in sorted(jar_parsed.items()):
        for owner, name, desc, tag in info["members"]:
            if name in ("<init>", "<clinit>"):
                continue
            key = (owner, name, desc)
            if key in m_seen:
                continue
            owner_is_mc = owner in cls_srg2off
            if not owner_is_mc and not owner.startswith("net/minecraft/"):
                # forge/ours/java: only interesting if the walk reaches MC
                if not any(s in cls_srg2off for s in super_srg.get(owner, [])) \
                        and owner not in super_srg:
                    continue
            pair = resolve_member(owner, name, desc)
            if pair is None:
                if owner_is_mc and (name.startswith("func_") or name.startswith("field_")):
                    unresolved_mc.append((owner, name, desc))
                continue
            add_m_row(owner, name, desc, pair[0], pair[1])
        for ref in info["class_refs"]:
            if ref.startswith(SKIP_OWNER):
                continue
            if ref not in cls_srg2off and not ref.startswith("net/minecraft/"):
                skipped.append(ref)

    print("resolving merged (notch) classes for complete M rows ...")

    def resolve_off(owner, name, desc, limit=64):
        """Walk the official hierarchy for a member's declaring tiny row."""
        if owner not in cls_off2srg:
            return None
        queue = [owner]
        seen = set()
        while queue and len(seen) < limit:
            cur = queue.pop(0)
            if cur in seen:
                continue
            seen.add(cur)
            hit = decl_off.get((cur, name, desc))
            if hit is not None:
                return hit
            for sup in off_supers.get(cur, []):
                if sup in cls_off2srg and sup not in seen:
                    queue.append(sup)
        return None

    merged_misses = 0
    for cls, info in sorted(merged_parsed.items()):
        cls_srg = cls_off2srg.get(cls)
        if not cls_srg:
            continue
        for name, desc, _static, kind in info["declared"]:
            if name in ("<init>", "<clinit>"):
                continue
            srg_name = resolve_off(cls, name, desc)
            if srg_name is None:
                merged_misses += 1
                continue
            srg_desc = desc_off_to_srg(desc, cls_off2srg)
            pair = resolve_member(cls_srg, srg_name, srg_desc)
            if pair is None:
                pair = (name, mem_named.get((cls_srg, srg_name, srg_desc), name))
            add_m_row(cls_srg, srg_name, srg_desc, pair[0], pair[1])
        for owner, name, desc, tag in info["members"]:
            if name in ("<init>", "<clinit>"):
                continue
            owner_srg = cls_off2srg.get(owner)
            if not owner_srg:
                continue
            srg_name = resolve_off(owner, name, desc)
            if srg_name is None:
                continue
            srg_desc = desc_off_to_srg(desc, cls_off2srg)
            pair = resolve_member(owner_srg, srg_name, srg_desc)
            if pair is None:
                pair = (name, mem_named.get((owner_srg, srg_name, srg_desc), name))
            add_m_row(owner_srg, srg_name, srg_desc, pair[0], pair[1])
    print("  merged unresolved declarations: %d" % merged_misses)

    # ---- O rows: declared overrides in our classes
    o_rows = []
    o_seen = set()

    def srg_supers_of(cls, limit=48):
        out = []
        cur = cls
        seen = set()
        for _ in range(limit):
            if not cur or cur in seen:
                break
            seen.add(cur)
            for s in super_srg.get(cur, []):
                out.append(s)
            nxt = None
            for s in super_srg.get(cur, []):
                if s in cls_srg2off:
                    nxt = s
                    break
            cur = nxt
        return out

    for cls, info in sorted(jar_parsed.items()):
        if not cls.startswith("xyz/"):
            continue
        chain = srg_supers_of(cls)
        mc_chain = [c for c in chain if c in cls_srg2off]
        if not mc_chain:
            continue
        for name, desc, _static, kind in info["declared"]:
            if name in ("<init>", "<clinit>"):
                continue
            official = None
            named = None
            for sup in mc_chain:
                official = mem.get((sup, name, desc))
                if official:
                    named = mem_named.get((sup, name, desc), official)
                    break
            if official is None:
                continue
            key = (cls, name, desc)
            if key in o_seen:
                continue
            o_seen.add(key)
            o_rows.append("O %s %s %s %s %s"
                          % (cls, name, desc, official, named))

    # ---- N rows: globally unique srg member names (string constants)
    n_rows = []
    for srg_name, officials in sorted(name_off.items()):
        nameds = name_named.get(srg_name, set())
        if len(officials) == 1 and len(nameds) == 1:
            official = next(iter(officials))
            named = next(iter(nameds))
            if official != srg_name or named != srg_name:
                n_rows.append("N %s %s %s" % (srg_name, official, named))

    # ---- validation: replay the rewrite over the jar
    print("validating ...")
    errors = []
    for cls, info in sorted(jar_parsed.items()):
        for owner, name, desc, tag in info["members"]:
            if name in ("<init>", "<clinit>"):
                continue
            if owner.startswith(SKIP_OWNER):
                continue
            if (owner, name, desc) in m_seen:
                continue
            pair = resolve_member(owner, name, desc)
            if pair is not None:
                errors.append("missing M row: %s.%s%s (owner %s)"
                              % (cls, name, desc, owner))
            elif owner in cls_srg2off and (name.startswith("func_")
                                           or name.startswith("field_")):
                errors.append("unmapped MC member: %s.%s%s in %s"
                              % (owner, name, desc, cls))
        for ref in info["class_refs"]:
            if ref.startswith(SKIP_OWNER):
                continue
            if ref in cls_srg2off:
                continue
            if ref.startswith("net/minecraft/"):
                errors.append("missing C row: %s (referenced by %s)" % (ref, cls))
        # declared overrides must be present
        chain = [c for c in srg_supers_of(cls) if c in cls_srg2off]
        for name, desc, _s, _k in info["declared"]:
            if name in ("<init>", "<clinit>"):
                continue
            for sup in chain:
                if mem.get((sup, name, desc)):
                    if (cls, name, desc) not in o_seen:
                        errors.append("missing O row: %s.%s%s" % (cls, name, desc))
                    break

    # driver anchors must be resolvable from the emitted M rows
    anchors = [
        ("net/minecraft/client/Minecraft", "func_71407_l", "()V"),
        ("net/minecraft/client/Minecraft", "func_71411_J", "()V"),
        ("net/minecraft/client/Minecraft", "func_147108_a",
         "(Lnet/minecraft/client/gui/GuiScreen;)V"),
        ("net/minecraft/client/Minecraft", "field_71462_r",
         "Lnet/minecraft/client/gui/GuiScreen;"),
        ("net/minecraft/client/Minecraft", "field_71428_T",
         "Lnet/minecraft/util/Timer;"),
        ("net/minecraft/util/Timer", "field_74281_c", "F"),
        ("net/minecraft/client/renderer/EntityRenderer", "func_175068_a", "(IFJ)V"),
        ("net/minecraft/client/renderer/EntityRenderer", "func_181560_a", "(FJ)V"),
        ("net/minecraft/client/renderer/RenderGlobal", "func_72731_b",
         "(Lnet/minecraft/entity/player/EntityPlayer;"
         "Lnet/minecraft/util/MovingObjectPosition;IF)V"),
        ("net/minecraft/client/renderer/entity/RenderPlayer", "func_76986_a",
         "(Lnet/minecraft/client/entity/AbstractClientPlayer;DDDFF)V"),
        ("net/minecraft/client/renderer/entity/RendererLivingEntity",
         "func_177067_a", "(Lnet/minecraft/entity/EntityLivingBase;DDD)V"),
        ("net/minecraft/client/gui/GuiScreen", "func_146274_d", "()V"),
        ("net/minecraft/client/gui/GuiScreen", "func_146282_l", "()V"),
        ("net/minecraft/client/network/NetHandlerPlayClient", "func_147251_a",
         "(Lnet/minecraft/network/play/server/S02PacketChat;)V"),
        ("net/minecraft/network/play/server/S02PacketChat", "func_179841_c", "()B"),
        ("net/minecraft/network/play/server/S02PacketChat", "func_148915_c",
         "()Lnet/minecraft/util/IChatComponent;"),
        ("net/minecraft/world/World", "func_72838_d",
         "(Lnet/minecraft/entity/Entity;)Z"),
        ("net/minecraft/entity/player/EntityPlayer", "func_71059_n",
         "(Lnet/minecraft/entity/Entity;)V"),
        ("net/minecraft/entity/player/EntityPlayer", "func_71036_o", "()V"),
        ("net/minecraft/entity/player/EntityPlayer", "field_71074_e",
         "Lnet/minecraft/item/ItemStack;"),
        ("net/minecraft/entity/player/EntityPlayer", "field_71072_f", "I"),
        ("net/minecraft/item/ItemStack", "func_77950_b",
         "(Lnet/minecraft/world/World;"
         "Lnet/minecraft/entity/player/EntityPlayer;)Lnet/minecraft/item/ItemStack;"),
        ("net/minecraft/entity/EntityLivingBase", "func_70071_h_", "()V"),
    ]
    for owner, name, desc in anchors:
        if (owner, name, desc) not in m_values:
            errors.append("missing driver anchor M row: %s.%s%s" % (owner, name, desc))

    if errors:
        print("VALIDATION FAILED: %d problems" % len(errors))
        for e in errors[:40]:
            print("  " + e)
        if len(errors) > 40:
            print("  ... %d more" % (len(errors) - 40))
        return 1

    rows = ["# uwutils mappings 1.8.9 official(notch)/named(mcp) <- srg",
            "# generated by tools/gen_mappings.py"]
    rows.extend(c_rows)
    rows.extend(sorted(m_rows))
    rows.extend(sorted(o_rows))
    rows.extend(n_rows)
    text = "\n".join(rows) + "\n"
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w") as fh:
        fh.write(text)
    print("wrote %s (%d rows: C=%d M=%d O=%d N=%d, %d bytes)"
          % (OUT, len(rows), len(c_rows), len(m_rows), len(o_rows), len(n_rows),
             len(text)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
