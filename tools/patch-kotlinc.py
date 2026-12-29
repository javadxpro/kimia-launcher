#!/usr/bin/env python3
"""Apply desktop-JRE patches to the androlabs kotlinc patch sources.

Upstream sources (RivanParmar/androlabs, build-tools/kotlinc, Apache 2.0) are
written for Android: they vendor a marschall ZipFileSystemProvider and an
org.openjdk.* StAX fork because Android lacks both. On a desktop JDK the
standard java.nio.zipfs + javax.xml.stream are available, so we swap those
references. Idempotent: running twice is a no-op.
"""
import os
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "kotlinc-patch", "src")

REPLACEMENTS = {
    "org/jetbrains/kotlin/com/intellij/ide/plugins/DescriptorLoadingContext.java": [
        (
            "import com.github.marschall.com.sun.nio.zipfs.ZipFileSystemProvider;\n",
            "",
        ),
        (
            "result = new ZipFileSystemProvider().newFileSystem(file, Collections.emptyMap());",
            "result = java.nio.file.FileSystems.newFileSystem(file, java.util.Collections.<String, Object>emptyMap());",
        ),
    ],
    "org/jetbrains/kotlin/com/intellij/openapi/util/JDOMUtil.java": [
        (
            "org.openjdk.javax.xml.stream.",
            "javax.xml.stream.",
        ),
        (
            '"org.openjdk.com.sun.xml.internal.stream.XMLInputFactoryImpl"',
            '"com.sun.xml.internal.stream.XMLInputFactoryImpl"',
        ),
    ],
    "org/jetbrains/kotlin/com/intellij/openapi/util/SafeStAXStreamBuilderWrapper.java": [
        (
            "org.openjdk.javax.xml.stream.",
            "javax.xml.stream.",
        ),
    ],
}


def main():
    changed = 0
    for rel, pairs in REPLACEMENTS.items():
        path = os.path.join(ROOT, rel)
        with open(path, "r", encoding="utf-8") as fh:
            text = fh.read()
        original = text
        for old, new in pairs:
            if old in text:
                text = text.replace(old, new)
            elif new not in text:
                print("MISSING PATTERN in %s: %r" % (rel, old))
                sys.exit(1)
        if text != original:
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(text)
            changed += 1
            print("patched %s" % rel)
        else:
            print("already patched %s" % rel)
    print("%d files changed" % changed)


if __name__ == "__main__":
    main()
