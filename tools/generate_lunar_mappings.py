#!/usr/bin/env python3
"""Build the compact Lunar mapping index embedded in UwUtilsClient.jar.

Reads the Lunar Mapping Project tree (a checkout of
https://github.com/Lunar-Mapping-Project/mappings) and writes a flat,
tab-separated index:

    C  <obf-class>  <named-class>
    F  <obf-owner>  <obf-field>  <named-field>  <obf-desc>
    M  <obf-owner>  <obf-method> <named-method> <obf-desc>

Nested classes are flattened to Outer$Inner in both namespaces. ARG lines and
blank lines are dropped. Descriptors stay in the obfuscated namespace; the
runtime translates them through the class table.
"""
import argparse
import os
import sys


def parse_tree(source):
    classes = []
    members = []
    skipped = {}
    for root, _dirs, files in os.walk(source):
        for name in sorted(files):
            if not name.endswith(".mapping"):
                continue
            path = os.path.join(root, name)
            stack = []
            with open(path, "r", encoding="utf-8", errors="replace") as handle:
                for raw in handle:
                    line = raw.rstrip("\r\n")
                    if not line.strip():
                        continue
                    depth = len(line) - len(line.lstrip("\t"))
                    parts = line.split()
                    kind = parts[0]
                    if kind == "CLASS":
                        while stack and stack[-1][0] >= depth:
                            stack.pop()
                        if len(parts) >= 3:
                            obf, named = parts[1], parts[2]
                        elif len(parts) == 2:
                            # Anonymous class: the mapping keeps its numeric name.
                            obf = named = parts[1]
                        else:
                            skipped["CLASS"] = skipped.get("CLASS", 0) + 1
                            continue
                        if not stack:
                            full_obf, full_named = obf, named
                        else:
                            parent = stack[-1]
                            full_obf = parent[1] + "$" + obf
                            full_named = parent[2] + "$" + named
                        stack.append((depth, full_obf, full_named))
                        classes.append((full_obf, full_named))
                    elif kind in ("FIELD", "METHOD"):
                        while stack and stack[-1][0] >= depth:
                            stack.pop()
                        if not stack or len(parts) < 3:
                            skipped[kind + "_SHORT"] = skipped.get(kind + "_SHORT", 0) + 1
                            continue
                        if len(parts) >= 4:
                            obf_name, named_name, desc = parts[1], parts[2], parts[3]
                        else:
                            # Member name unchanged: METHOD <name> <desc>.
                            obf_name = named_name = parts[1]
                            desc = parts[2]
                        owner = stack[-1][1]
                        members.append((kind[0], owner, obf_name, named_name, desc))
                    else:
                        skipped[kind] = skipped.get(kind, 0) + 1
    return classes, members, skipped


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", default="/home/fonfon/Downloads/mappings-main")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    classes, members, skipped = parse_tree(args.source)
    seen_classes = set()
    seen_members = set()
    lines = ["# uwutils lunar mapping index v1"]
    class_count = 0
    member_count = 0
    for obf, named in classes:
        key = (obf, named)
        if key in seen_classes:
            continue
        seen_classes.add(key)
        lines.append("C\t%s\t%s" % (obf, named))
        class_count += 1
    for kind, owner, obf_name, named_name, desc in members:
        key = (kind, owner, obf_name, desc)
        if key in seen_members:
            continue
        seen_members.add(key)
        lines.append("%s\t%s\t%s\t%s\t%s" % (kind, owner, obf_name, named_name, desc))
        member_count += 1
    os.makedirs(os.path.dirname(args.output), exist_ok=True)
    with open(args.output, "w", encoding="utf-8", newline="\n") as handle:
        handle.write("\n".join(lines))
        handle.write("\n")
    size = os.path.getsize(args.output)
    print("classes=%d members=%d bytes=%d skipped=%s" % (
        class_count, member_count, size, skipped or "{}"))


if __name__ == "__main__":
    sys.exit(main())
