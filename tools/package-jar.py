#!/usr/bin/env python3
"""Package a directory tree (plus optional extra roots) into a jar/zip.

Usage: package-jar.py <out.jar> <root> [extra-root...]
Entries are written with their path relative to their root; duplicates are
tolerated (later entries win, matching java.util.zip.ZipFile semantics).
"""
import os
import sys
import zipfile


def main():
    out_path = sys.argv[1]
    roots = sys.argv[2:]
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as zf:
        for root in roots:
            for dirpath, _dirs, files in os.walk(root):
                for name in files:
                    full = os.path.join(dirpath, name)
                    rel = os.path.relpath(full, root)
                    zf.write(full, rel)
    print("wrote %s (%s)" % (out_path, os.path.getsize(out_path)))


if __name__ == "__main__":
    main()
