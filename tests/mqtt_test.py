#!/usr/bin/env python3
"""Bugami/AB_myTV: the TV's small MQTT client (android/launcher/.../Mqtt.java, through tests/MqttRun.java) against a small MQTT 3.1.1 server
played here: it connects, subscribes to its two names, takes a long Arabic message on one (more than 127 bytes: a length of two bytes, and
more than 16 KB: three), and its answer reaches another client subscribed to the other. No network: 127.0.0.1 only.

  python3 tests/mqtt_test.py
"""
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
failed = 0


def check(name, ok, detail=""):
    global failed
    print(("PASS " if ok else "FAIL ") + name + ("" if ok else f"  -> {detail}"))
    failed += not ok


def enc_len(n):
    out = bytearray()
    while True:
        d, n = n % 128, n // 128
        out.append(d | (0x80 if n else 0))
        if not n:
            return bytes(out)


def read_packet(s):
    h = s.recv(1)
    if not h:
        raise EOFError
    n, mul = 0, 1
    while True:
        d = s.recv(1)[0]
        n += (d & 127) * mul
        mul *= 128
        if not d & 128:
            break
    body = b""
    while len(body) < n:
        c = s.recv(n - len(body))
        if not c:
            raise EOFError
        body += c
    return h[0], body


def mstr(b):
    return len(b).to_bytes(2, "big") + b


subs = {}   # topic -> [sockets]
lock = threading.Lock()


def client(conn):
    try:
        while True:
            t, body = read_packet(conn)
            kind = t >> 4
            if kind == 1:
                conn.sendall(bytes([0x20, 2, 0, 0]))
            elif kind == 8:
                pid, i, topics = body[:2], 2, []
                while i < len(body):
                    ln = int.from_bytes(body[i:i + 2], "big")
                    topics.append(body[i + 2:i + 2 + ln].decode())
                    i += 2 + ln + 1
                with lock:
                    for tp in topics:
                        subs.setdefault(tp, []).append(conn)
                conn.sendall(bytes([0x90]) + enc_len(2 + len(topics)) + pid + bytes(len(topics)))
            elif kind == 3:
                ln = int.from_bytes(body[:2], "big")
                tp = body[2:2 + ln].decode()
                with lock:
                    for c in subs.get(tp, []):
                        c.sendall(bytes([0x30]) + enc_len(len(body)) + body)
            elif kind == 12:
                conn.sendall(bytes([0xD0, 0]))
    except (EOFError, OSError):
        pass


srv = socket.socket()
srv.bind(("127.0.0.1", 0))
srv.listen()
port = srv.getsockname()[1]
threading.Thread(target=lambda: [threading.Thread(target=client, args=(srv.accept()[0],), daemon=True).start() for _ in iter(int, 1)], daemon=True).start()

if not shutil.which("javac"):
    print("SKIP no javac")
    sys.exit(0)
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run(["javac", "-d", tmp, str(ROOT / "android/launcher/src/main/java/sa/urtv/home/Mqtt.java"), str(ROOT / "tests/MqttRun.java")], check=True)
    tv = subprocess.Popen(["java", "-cp", tmp, "sa.urtv.home.MqttRun", str(port)], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    first = tv.stdout.readline().decode().strip()
    check("the TV's client connects and the server accepts it", first == "connected", first)
    time.sleep(0.5)
    with lock:
        check("it subscribes to both its names", "abtv/a" in subs and "abtv/b" in subs, list(subs))
    phone = socket.create_connection(("127.0.0.1", port))
    phone.sendall(bytes([0x10]) + enc_len(len(mstr(b"MQTT") + bytes([4, 2, 0, 60]) + mstr(b"phone"))) + mstr(b"MQTT") + bytes([4, 2, 0, 60]) + mstr(b"phone"))
    read_packet(phone)
    sub = b"\x00\x01" + mstr(b"abtv/a") + b"\x00"
    phone.sendall(bytes([0x82]) + enc_len(len(sub)) + sub)
    read_packet(phone)
    text = ("السلام عليكم " * 1500).encode()   # about 24 KB: a three-byte length
    pub = mstr(b"abtv/b") + text
    phone.sendall(bytes([0x30]) + enc_len(len(pub)) + pub)
    got = tv.stdout.readline().decode().strip()
    check("a long Arabic message comes whole to the TV", got == f"got abtv/b {len(text.decode())}", got)
    phone.settimeout(10)
    t, body = read_packet(phone)
    ln = int.from_bytes(body[:2], "big")
    check("the TV's answer reaches a client on its other name", t >> 4 == 3 and body[2:2 + ln] == b"abtv/a" and body[2 + ln:] == b"re:" + text, body[:40])
    tv.kill()

if failed:
    print(f"{failed} failed")
    sys.exit(1)
print("all mqtt tests passed")
