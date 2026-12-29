#!/usr/bin/env python3
"""Scan kotlin-compiler-embeddable for references to the stub-supplied classes.

Prints every class/member the compiler references from the packages that the
KIMIA stub jars must provide, so stub coverage can be verified before running
the compiler. Read-only diagnostic.
"""
import os
import struct
import sys
import zipfile

TARGETS = (
    "org/jetbrains/kotlin/utils/PathUtil",
    "org/jetbrains/kotlin/utils/KotlinPaths",
    "org/jetbrains/kotlin/util/ServiceLoaderLite",
    "org/jetbrains/kotlin/cli/jvm/plugins/ServiceLoaderLite",
)
PREFIXES = ("org/jetbrains/kotlin/cli/jvm/config",)


def parse_pool(data):
    o = 8
    count = struct.unpack(">H", data[o:o + 2])[0]
    o += 2
    pool = {}
    i = 1
    while i < count:
        tag = data[o]
        o += 1
        if tag == 1:
            ln = struct.unpack(">H", data[o:o + 2])[0]
            o += 2
            pool[i] = ("utf8", data[o:o + ln].decode("utf-8", "replace"))
            o += ln
        elif tag in (7, 8, 16, 19, 20):
            pool[i] = ("ref", struct.unpack(">H", data[o:o + 2])[0])
            o += 2
        elif tag == 15:
            o += 3
        elif tag in (3, 4):
            o += 4
        elif tag in (5, 6):
            o += 8
            i += 1
        elif tag in (9, 10, 11, 12, 17, 18):
            a = struct.unpack(">HH", data[o:o + 4])
            o += 4
            pool[i] = ("member", a[0], a[1])
        else:
            raise ValueError("bad tag %d at %d" % (tag, o))
        i += 1
    return pool


def utf(pool, idx):
    entry = pool.get(idx)
    return entry[1] if entry else None


def main(jar_path):
    zf = zipfile.ZipFile(jar_path)
    members = {}
    classnames = set()
    for name in zf.namelist():
        if not name.endswith(".class"):
            continue
        data = zf.read(name)
        try:
            pool = parse_pool(data)
        except ValueError as exc:
            print("skip %s: %s" % (name, exc))
            continue
        for entry in pool.values():
            if entry[0] == "member":
                cls = pool.get(entry[1])
                if cls and cls[0] == "ref":
                    cname = utf(pool, cls[1]) or ""
                    if cname in TARGETS or cname.startswith(PREFIXES):
                        # NameAndType (tag 12) is stored as ('member', name_idx,
                        # desc_idx); both shapes carry the two utf8 indices at [1]/[2].
                        nat = pool.get(entry[2])
                        if nat:
                            key = (cname, utf(pool, nat[1]), utf(pool, nat[2]))
                            members[key] = members.get(key, 0) + 1
            elif entry[0] == "ref":
                cname = utf(pool, entry[1]) or ""
                if cname in TARGETS or cname.startswith(PREFIXES):
                    classnames.add(cname)

    print("== referenced classes ==")
    for cname in sorted(classnames):
        print("  ", cname)
    print("== referenced members ==")
    for (cname, mname, mdesc), hits in sorted(members.items()):
        print("  %3d  %s.%s %s" % (hits, cname.rsplit("/", 1)[-1], mname, mdesc))


if __name__ == "__main__":
    jar = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
        os.environ.get("KIMIA_TOOLCHAIN_ROOT", "/home/user/android-toolchain"),
        "embeddable", "kotlin-compiler-embeddable-1.7.20-Beta.jar")
    if not os.path.isfile(jar):
        print("embeddable jar not found: %s" % jar)
        sys.exit(1)
    main(jar)
