#!/usr/bin/env python3
"""Apply the KIMIA kotlinc-compatibility patches to gnu.trove sources.

Upstream: JetBrains/intellij-deps-trove4j (LGPL 2.1). The kotlin-compiler-
embeddable jar references trove types that were changed upstream:

1. TObjectHashingStrategy.IDENTITY was removed upstream; the shaded compiler
   still references it, so we re-add it.
2. The compiler shades subclasses of trove collection classes (e.g.
   org.jetbrains.kotlin.com.intellij.lang.impl.MarkerProduction extends
   TIntArrayList), so `final` classes are de-finalized.
3. The compiler's shaded subclasses write instance fields directly (e.g.
   TIntArrayList._data), so private instance fields become public.

Idempotent; writes the patched tree to tools/trove-src/src.
"""
import os
import re
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
UPSTREAM = os.path.join(HERE, "trove-src", "upstream", "core", "src", "main", "java")
OUT = os.path.join(HERE, "trove-src", "src")

IDENTITY_IMPL = """  /**
   * Restored for compatibility with kotlin-compiler-embeddable, whose shaded
   * code references TObjectHashingStrategy.IDENTITY.
   */
  TObjectHashingStrategy IDENTITY = new TObjectIdentityHashingStrategy();
"""
IDENTITY_CLASS = """

final class TObjectIdentityHashingStrategy<T> implements TObjectHashingStrategy<T> {
  @Override
  public int computeHashCode(T value) {
    return System.identityHashCode(value);
  }

  @Override
  public boolean equals(T value, T value1) {
    return value == value1;
  }
}"""


def main():
    if not os.path.isdir(UPSTREAM):
        print("upstream trove source not found at %s" % UPSTREAM)
        sys.exit(1)

    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    shutil.copytree(UPSTREAM, OUT)

    stats = {"definal": 0, "fields": 0, "identity": 0}
    for root, _dirs, files in os.walk(OUT):
        for name in files:
            if not name.endswith(".java"):
                continue
            path = os.path.join(root, name)
            with open(path, "r", encoding="utf-8") as fh:
                text = fh.read()
            original = text

            # 1. de-finalize classes
            text, n = re.subn(r"\bpublic final class\b", "public class", text)
            stats["definal"] += n

            # 2. publicize private instance fields (keep static + methods private)
            def _publicize(m):
                stats["fields"] += 1
                return m.group(1) + "public "

            text = re.sub(
                r"(\n\s+)private\s+(?!static)(?!class\b)(?!interface\b)(?!enum\b)",
                _publicize,
                text,
            )

            if name == "TObjectHashingStrategy.java" and "IDENTITY" not in text:
                marker = (
                    "  @Deprecated\n"
                    "  TObjectHashingStrategy CANONICAL = new TObjectCanonicalHashingStrategy();"
                )
                if marker in text:
                    text = text.replace(marker, marker + "\n" + IDENTITY_IMPL, 1)
                    text = text.rstrip() + "\n" + IDENTITY_CLASS
                    stats["identity"] += 1
                else:
                    print("WARNING: could not anchor IDENTITY in TObjectHashingStrategy")

            if text != original:
                with open(path, "w", encoding="utf-8") as fh:
                    fh.write(text)

    print("patched: %d de-finalized classes, %d fields publicized, %d IDENTITY anchors"
          % (stats["definal"], stats["fields"], stats["identity"]))


if __name__ == "__main__":
    main()
