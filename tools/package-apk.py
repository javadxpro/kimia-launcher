#!/usr/bin/env python3
"""Merge APK parts and align stored entries — a minimal zipalign replacement.

Usage: package-apk.py <base.apk> <out.apk> [extra-entry ...]  (entry = path=zipname)

Why this exists: apps targeting API 30+ must ship resources.arsc uncompressed
and 4-byte aligned or Android 11+ refuses to install. aapt2 link does not
align; this writer re-emits every entry, padding STORED entries (via the
local-header extra field) so their data starts on a 4-byte boundary. DEFLATED
entries are re-compressed from their logical content.
"""
import struct
import sys
import zipfile
import zlib

ALIGNMENT = 4
SIG_LOCAL = 0x04034B50
SIG_CDIR = 0x02014B50
SIG_EOCD = 0x06054B50


class Writer:
    def __init__(self, fh):
        self.fh = fh
        self.records = []  # (name_b, flags, crc, usize, csize, method, offset)

    def add(self, name, data, method):
        offset = self.fh.tell()
        crc = zlib.crc32(data) & 0xFFFFFFFF
        if method == zipfile.ZIP_STORED:
            csize = len(data)
            cdata = data
        else:
            comp = zlib.compressobj(9, zlib.DEFLATED, -15)
            cdata = comp.compress(data) + comp.flush()
            csize = len(cdata)

        if isinstance(name, bytes):
            name_b = name
            flags = 0
        else:
            name_b = name.encode("utf-8")
            flags = 0x800 if any(b > 0x7F for b in name_b) else 0

        extra = b""
        if method == zipfile.ZIP_STORED:
            header_len = 30 + len(name_b)
            data_start = offset + header_len
            rem = (ALIGNMENT - (data_start % ALIGNMENT)) % ALIGNMENT
            if rem:
                extra = struct.pack("<HH", 0xD935, rem) + b"\x00" * rem

        self.fh.write(struct.pack(
            "<IHHHHHIIIHH", SIG_LOCAL, 20, flags, method, 0, 0,
            crc, csize, len(data), len(name_b), len(extra)))
        self.fh.write(name_b)
        self.fh.write(extra)
        self.fh.write(cdata)
        self.records.append((name_b, flags, crc, len(data), csize, method, offset))

    def finish(self):
        cd_offset = self.fh.tell()
        for name_b, flags, crc, usize, csize, method, offset in self.records:
            self.fh.write(struct.pack(
                "<IHHHHHHIIIHHHHHII", SIG_CDIR, 20, 20, flags, method, 0, 0,
                crc, csize, usize, len(name_b), 0, 0, 0, 0, 0, offset))
            self.fh.write(name_b)
        cd_size = self.fh.tell() - cd_offset
        self.fh.write(struct.pack("<IHHHHIIH", SIG_EOCD, 0, 0,
                                  len(self.records), len(self.records),
                                  cd_size, cd_offset, 0))
        return len(self.records)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(1)
    base_apk, out_apk = sys.argv[1], sys.argv[2]
    extras = []
    for spec in sys.argv[3:]:
        if "=" not in spec:
            print("bad entry spec: %s (want path=zipname)" % spec)
            sys.exit(1)
        extras.append(tuple(spec.split("=", 1)))

    with open(out_apk, "wb") as fh:
        writer = Writer(fh)
        zin = zipfile.ZipFile(base_apk)
        for info in zin.infolist():
            if info.filename.endswith("/"):
                continue
            writer.add(info.filename, zin.read(info.filename), info.compress_type)
        for path, zipname in extras:
            with open(path, "rb") as ef:
                writer.add(zipname, ef.read(), zipfile.ZIP_DEFLATED)
        count = writer.finish()
    print("wrote %s (%d entries)" % (out_apk, count))


if __name__ == "__main__":
    main()
