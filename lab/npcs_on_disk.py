#!/usr/bin/env python3
"""Counts combat-logger NPCs saved in a world's entity region files: npcs_on_disk.py <world folder>"""
import glob, os, sys, zlib
count = 0
for path in glob.glob(os.path.join(sys.argv[1], "entities", "*.mca")):
    data = open(path, "rb").read()
    for i in range(1024):
        loc = int.from_bytes(data[i * 4:i * 4 + 3], "big")
        if loc == 0:
            continue
        off = loc * 4096
        length = int.from_bytes(data[off:off + 4], "big")
        kind = data[off + 4]
        body = data[off + 5:off + 4 + length]
        if kind == 2:
            body = zlib.decompress(body)
        count += body.count(b"pandacombat:logger")
print(count)
