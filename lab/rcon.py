#!/usr/bin/env python3
"""Tiny RCON client for the lab server: rcon.py "command" ["command" ...]"""
import os, socket, struct, sys
creds = dict(l.strip().split("=", 1) for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".rcon")) if "=" in l)
def pkt(i, t, body):
    b = body.encode() + b"\x00\x00"
    return struct.pack("<iii", len(b) + 8, i, t) + b
def recv(s):
    n = struct.unpack("<i", s.recv(4))[0]
    data = b""
    while len(data) < n:
        data += s.recv(n - len(data))
    i, t = struct.unpack("<ii", data[:8])
    return i, data[8:-2].decode(errors="replace")
s = socket.create_connection(("127.0.0.1", int(os.environ.get("RCON_PORT", "25671"))), timeout=15)
s.sendall(pkt(1, 3, creds["RCON_PASS"]))
if recv(s)[0] == -1:
    sys.exit("rcon auth failed")
for cmd in sys.argv[1:]:
    s.sendall(pkt(2, 2, cmd))
    print(recv(s)[1])
