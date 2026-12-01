"""Drive only the isolated localhost CI server. No external accounts or servers."""
import re
import socket
import struct
import time

def recv_exact(sock, size):
    data = bytearray()
    while len(data) < size:
        chunk = sock.recv(size - len(data))
        if not chunk:
            raise ConnectionError("RCON closed")
        data.extend(chunk)
    return bytes(data)

def receive(sock):
    length, = struct.unpack("<i", recv_exact(sock, 4))
    data = recv_exact(sock, length)
    ident, kind = struct.unpack("<ii", data[:8])
    return ident, kind, data[8:-2].decode("utf-8", "replace")

def send(sock, ident, kind, command):
    data = command.encode("utf-8")
    sock.sendall(struct.pack("<iii", len(data) + 10, ident, kind) + data + b"\0\0")

with socket.create_connection(("127.0.0.1", 25575), timeout=10) as sock:
    sock.settimeout(120)
    send(sock, 1, 3, "unwritten-local-client-ci")
    ident, kind, _ = receive(sock)
    if ident != 1 or kind == -1:
        raise RuntimeError("RCON auth failed")
    index = 1
    def execute(command):
        global index
        index += 1
        send(sock, index, 2, command)
        ident, _, response = receive(sock)
        if ident != index or "An unexpected error occurred" in response:
            raise RuntimeError(f"Failed: {command}: {response}")
        print(command, response, flush=True)
        return response

    execute("forceload add -16 -16 15 15")
    execute("fill -6 200 -6 6 200 6 minecraft:stone")
    execute("fill -6 201 -6 6 205 6 minecraft:air")
    deadline = time.monotonic() + 420
    while True:
        online = execute("list")
        if re.search(r"\bUnwrittenCI\b", online) and re.search(r"\bUnwrittenCI2\b", online):
            break
        if time.monotonic() >= deadline:
            raise RuntimeError("Both real clients did not connect")
        time.sleep(2)
    if "Teleported" not in execute("tp UnwrittenCI 0.5 201 0.5 0 0"):
        raise RuntimeError("First client teleport failed")
    if "Teleported" not in execute("tp UnwrittenCI2 1.5 201 0.5 0 0"):
        raise RuntimeError("Second client teleport failed")
    if "Summoned" not in execute('summon unwritten:stalker 0.5 201 4.5 {NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}'):
        raise RuntimeError("Stalker summon failed")
    if "UNWRITTEN_REAL_COOP_OK" not in execute("unwritten_ci_real_coop UnwrittenCI"):
        raise RuntimeError("Real two-client co-op sequence did not start")
    print("UNWRITTEN_CLIENT_FIXTURE_OK", flush=True)
