"""Drive only the isolated localhost CI server. No external accounts or servers."""
from pathlib import Path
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
    client1 = Path("/tmp/unwritten-world-client1.log")
    client2 = Path("/tmp/unwritten-world-client2.log")
    server_log = Path("/tmp/unwritten-world-server.log")
    def wait_marker(path, marker, seconds=60):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            if path.exists() and marker in path.read_text(errors="replace"):
                return
            time.sleep(0.5)
        raise RuntimeError(f"Missing client evidence: {marker} in {path}")
    def require(command, marker):
        if marker not in execute(command):
            raise RuntimeError(f"Missing server evidence: {marker}")
    wait_marker(client1, "UNWRITTEN_CLIENT_WORLD_OK")
    wait_marker(client2, "UNWRITTEN_CLIENT_WORLD_OK")
    wait_marker(client1, "UNWRITTEN_COOP_CLIENT_OK: received personalized cue event.unwritten.coop.footsteps")
    wait_marker(client2, "UNWRITTEN_COOP_CLIENT_OK: received personalized cue event.unwritten.coop.breath")
    require("unwritten_ci_social_join UnwrittenCI", "UNWRITTEN_CI_SOCIAL_JOIN")
    wait_marker(server_log, "UNWRITTEN_CI_FRIEND_ALIAS_RESPONSE_OK")
    wait_marker(client1, "UNWRITTEN_CI_GHOST_OK")
    wait_marker(client1, "UNWRITTEN_CI_FRIEND_FALLBACK_OK")
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    wait_marker(client1, "UNWRITTEN_CI_GHOST_CLEAN_OK")
    execute("forceload add 32 -16 47 15")
    execute("fill 36 200 -6 46 200 6 minecraft:stone")
    execute("fill 36 201 -6 46 205 6 minecraft:air")
    require("tp UnwrittenCI2 40.5 201 0.5 0 0", "Teleported")
    require("unwritten_ci_social_hide UnwrittenCI", "UNWRITTEN_CI_SOCIAL_HIDE")
    wait_marker(client1, "UNWRITTEN_CI_HIDE_OK")
    wait_marker(client1, "UNWRITTEN_CI_COPY_OK")
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    wait_marker(client1, "UNWRITTEN_CI_HIDE_CLEAN_OK")
    if "UNWRITTEN_CI_SOCIAL_LEAK" in client2.read_text(errors="replace"):
        raise RuntimeError("Private social sequence leaked to the second client")
    online = execute("list")
    if not re.search(r"\bUnwrittenCI\b", online) or not re.search(r"\bUnwrittenCI2\b", online):
        raise RuntimeError("Social presentation changed real server membership")
    print("UNWRITTEN_CLIENT_SOCIAL_OK: two clients, shared identity, private projection and cleanup", flush=True)
    print("UNWRITTEN_CLIENT_FIXTURE_OK", flush=True)
