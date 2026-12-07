"""Drive only the isolated localhost CI server. No external accounts or servers."""
from pathlib import Path
import re
import math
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
    wait_marker(client1, "UNWRITTEN_CI_LOCALE_OK: ru_ru")
    wait_marker(client2, "UNWRITTEN_CI_LOCALE_OK: en_us")
    wait_marker(client1, "UNWRITTEN_COOP_CLIENT_OK: received personalized cue event.unwritten.coop.footsteps")
    wait_marker(client2, "UNWRITTEN_COOP_CLIENT_OK: received personalized cue event.unwritten.coop.breath")
    require("unwritten_ci_social_join UnwrittenCI", "UNWRITTEN_CI_SOCIAL_JOIN")
    wait_marker(server_log, "UNWRITTEN_CI_FRIEND_ALIAS_RESPONSE_OK")
    wait_marker(client1, "UNWRITTEN_CI_GHOST_OK")
    wait_marker(client1, "UNWRITTEN_CI_FRIEND_FALLBACK_OK")
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    wait_marker(client1, "UNWRITTEN_CI_GHOST_CLEAN_OK")
    # Second request uses a controlled local skin and an accepted offline alias.
    # This proves the live presentation path, not Essential account authentication.
    require("unwritten_ci_social_join UnwrittenCI", "UNWRITTEN_CI_SOCIAL_JOIN")
    wait_marker(client1, "UNWRITTEN_CI_OFFLINE_FRIEND_OK")
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    wait_marker(client1, "UNWRITTEN_CI_OFFLINE_FRIEND_CLEAN_OK")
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

    def wait_log_line(path, predicate, seconds=60, after_offset=0):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            if path.exists():
                with path.open("r", errors="replace") as log_file:
                    log_file.seek(after_offset)
                    lines = log_file.readlines()
                for line in reversed(lines):
                    if predicate(line):
                        return line
            time.sleep(0.25)
        raise RuntimeError(f"Missing new server event in {path} after offset {after_offset} within {seconds}s")

    def parse_xyz(line):
        match = re.search(r"x=([-+0-9.eE]+) y=([-+0-9.eE]+) z=([-+0-9.eE]+)", line)
        if not match:
            raise RuntimeError(f"Could not parse event coordinates: {line}")
        return tuple(float(value) for value in match.groups())

    def aim_at(px, pz, tx, tz):
        # Minecraft yaw: atan2(-dx, dz) points the first-person camera at the target.
        return math.degrees(math.atan2(-(tx - px), tz - pz))

    # Build a sealed, dim ritual chamber in the disposable CI world.
    # A full floor gives the mimic valid spawn positions; the central lane stays clear for its chase.
    execute("forceload add 80 80 144 112")
    execute("fill 80 200 80 144 200 112 minecraft:polished_blackstone_bricks")
    execute("fill 80 201 80 144 207 112 minecraft:air")
    execute("fill 80 201 80 144 207 80 minecraft:deepslate_bricks")
    execute("fill 80 201 112 144 207 112 minecraft:deepslate_bricks")
    execute("fill 80 201 81 80 207 111 minecraft:deepslate_bricks")
    execute("fill 144 201 81 144 207 111 minecraft:deepslate_bricks")
    execute("fill 80 208 80 144 208 112 minecraft:polished_blackstone_bricks")
    for x, z in ((96, 86), (96, 106), (128, 86), (128, 106)):
        execute(f"fill {x} 201 {z} {x} 206 {z} minecraft:polished_blackstone_bricks")
    for x, y, z in ((92, 201, 88), (132, 201, 88), (92, 201, 104), (132, 201, 104)):
        execute(f"setblock {x} {y} {z} minecraft:soul_torch")
    execute("setblock 136 201 96 minecraft:crying_obsidian")
    require("gamerule minecraft:advance_time false", "false")
    require("gamerule minecraft:advance_weather false", "false")
    require("gamerule minecraft:spawn_mobs false", "false")
    execute("time set midnight")
    execute("weather thunder 6000")
    execute("difficulty hard")
    execute("gamemode survival UnwrittenCI")
    execute("gamemode survival UnwrittenCI2")
    execute("effect give UnwrittenCI minecraft:resistance 180 4 true")
    execute("effect give UnwrittenCI2 minecraft:resistance 180 4 true")
    # Night Vision is for recording clarity, not part of the encounter's mechanics.
    # /effect give takes seconds, not ticks. 180 seconds covers the full fixture.
    execute("effect give UnwrittenCI minecraft:night_vision 180 0 true")
    execute("effect give UnwrittenCI2 minecraft:night_vision 180 0 true")
    require("tp UnwrittenCI 112.5 201 96.5 -90 0", "Teleported")
    require("tp UnwrittenCI2 84.5 201 96.5 -90 0", "Teleported")

    # Prove a paired double and the real donor coexist on one client only.
    require("tp UnwrittenCI2 115.5 201 96.5 0 0", "Teleported")
    require("unwritten_ci_coop_double UnwrittenCI", "UNWRITTEN_CI_COOP_DOUBLE")
    wait_marker(client1, "UNWRITTEN_CI_PAIR_DOUBLE_OK")
    wait_marker(client1, "UNWRITTEN_CI_PAIR_WHISPER_OK")
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    wait_marker(client1, "UNWRITTEN_CI_PAIR_DOUBLE_CLEAN_OK")
    donor_log = client2.read_text(errors="replace")
    if "UNWRITTEN_CI_SOCIAL_LEAK" in donor_log or "UNWRITTEN_CI_PAIR_WHISPER_LEAK" in donor_log:
        raise RuntimeError("Paired double or fabricated whisper leaked to donor client")
    print("UNWRITTEN_CI_PAIR_PRIVATE_OK", flush=True)

    # Real AI, real health loss, no /damage command and no simulated attack.
    execute("effect clear UnwrittenCI minecraft:resistance")
    execute("effect clear UnwrittenCI2 minecraft:resistance")
    require("gamerule minecraft:natural_health_regeneration false", "false")
    execute("effect give UnwrittenCI minecraft:instant_health 1 4 true")
    execute("effect give UnwrittenCI2 minecraft:instant_health 1 4 true")
    time.sleep(1)
    def health(name):
        response = execute(f"data get entity {name} Health")
        match = re.search(r"([-+]?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?)f?\s*$", response)
        if not match:
            raise RuntimeError(f"Cannot read health: {response}")
        return float(match.group(1))
    first_health = health("UnwrittenCI")
    second_health = health("UnwrittenCI2")
    require("unwritten_ci_chase UnwrittenCI", "UNWRITTEN_CI_CHASE")
    deadline = time.monotonic() + 20
    while health("UnwrittenCI") >= first_health:
        if time.monotonic() >= deadline:
            raise RuntimeError("Real Stalker AI did not damage its target")
        time.sleep(0.5)
    execute("effect give UnwrittenCI minecraft:resistance 180 4 true")
    wait_marker(client1, "UNWRITTEN_CI_ATTACK_ANIMATION_OK", 10)
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    if health("UnwrittenCI2") < second_health:
        raise RuntimeError("Stalker damaged the non-target player")
    print("UNWRITTEN_CI_MELEE_OK: actual health loss, partner unharmed", flush=True)
    execute("effect give UnwrittenCI minecraft:instant_health 1 4 true")
    execute("effect give UnwrittenCI minecraft:resistance 180 4 true")
    execute("effect give UnwrittenCI2 minecraft:resistance 180 4 true")
    require("tp UnwrittenCI 112.5 201 96.5 -90 0", "Teleported")
    require("tp UnwrittenCI2 84.5 201 96.5 -90 0", "Teleported")

    # Real Minecraft clients, controlled numeric reports (no hardware microphone).
    require("unwritten_ci_mic_quiet UnwrittenCI", "UNWRITTEN_CI_MIC_QUIET")
    wait_marker(client1, "UNWRITTEN_CI_MIC_SAFE", 40)
    mic_offset = server_log.stat().st_size
    require("unwritten_ci_mic_quiet UnwrittenCI", "UNWRITTEN_CI_MIC_QUIET")
    wait_marker(client1, "UNWRITTEN_CI_MIC_WARNING", 20)
    wait_marker(client1, "UNWRITTEN_CI_MIC_CAUGHT", 20)
    wait_log_line(server_log, lambda line: "UNWRITTEN_CINEMATIC_CHASE_START" in line and "viewer=UnwrittenCI" in line, 10, mic_offset)
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    time.sleep(1)
    require("unwritten_ci_mic_quiet UnwrittenCI", "UNWRITTEN_CI_MIC_QUIET")
    wait_marker(client1, "UNWRITTEN_CI_MIC_CANCEL", 10)
    if "UNWRITTEN_CI_MIC_LEAK" in client2.read_text(errors="replace"):
        raise RuntimeError("Private microphone scene leaked")
    print("UNWRITTEN_CI_MIC_NOISE_OK: silence, loud reports, real chase, opt-out and viewer isolation", flush=True)

    # The real partner stays elsewhere in the chamber. The synthetic friend will borrow their skin.
    # Ignore all earlier social-test events in the same server log. Only use events
    # generated after this cinematic starts, otherwise the camera can aim at a stale mimic.
    cinematic_log_offset = server_log.stat().st_size if server_log.exists() else 0
    print("UNWRITTEN_CINEMATIC_RECORDING_START", flush=True)
    time.sleep(2)
    require("unwritten_ci_social_join UnwrittenCI", "UNWRITTEN_CI_SOCIAL_JOIN")

    mimic_start = wait_log_line(
        server_log,
        lambda line: "UNWRITTEN_CINEMATIC_MIMIC_START" in line and "viewer=UnwrittenCI" in line,
        45,
        cinematic_log_offset,
    )
    mimic_start_pos = parse_xyz(mimic_start)
    start_yaw = aim_at(112.5, 96.5, mimic_start_pos[0], mimic_start_pos[2])
    require(f"tp UnwrittenCI 112.5 201 96.5 {start_yaw:.2f} 0", "Teleported")
    time.sleep(3)

    if "phase=MIRROR" in mimic_start:
        mimic_mirror = mimic_start
    else:
        mimic_mirror = wait_log_line(
            server_log,
            lambda line: "UNWRITTEN_CINEMATIC_MIMIC_PHASE" in line and "phase=MIRROR" in line,
            25,
            cinematic_log_offset,
        )
    mirror_pos = parse_xyz(mimic_mirror)
    mirror_yaw = aim_at(112.5, 96.5, mirror_pos[0], mirror_pos[2])
    require(f"tp UnwrittenCI 112.5 201 96.5 {mirror_yaw:.2f} 0", "Teleported")
    time.sleep(3)

    # After the mirrored friend has watched and copied the player, the actual Stalker takes its place.
    chase_line = wait_log_line(
        server_log,
        lambda line: "UNWRITTEN_CINEMATIC_CHASE_START" in line and "viewer=UnwrittenCI" in line,
        50,
        cinematic_log_offset,
    )
    chase_pos = parse_xyz(chase_line)
    execute("effect give UnwrittenCI minecraft:resistance 180 4 true")
    first_yaw = aim_at(112.5, 96.5, chase_pos[0], chase_pos[2])
    require(f"tp UnwrittenCI 112.5 201 96.5 {first_yaw:.2f} 0", "Teleported")
    time.sleep(2)

    # A short controlled retreat keeps the Stalker in the camera while it pathfinds naturally.
    for next_x in (116.5, 120.5, 124.5, 128.5):
        response = execute("execute at UnwrittenCI run data get entity @e[type=unwritten:stalker,limit=1,sort=nearest,distance=..24] Pos")
        pos_match = re.search(
            r"\[\s*([-+0-9.eE]+)d?,\s*([-+0-9.eE]+)d?,\s*([-+0-9.eE]+)d?\s*\]",
            response,
        )
        mob_x, mob_z = chase_pos[0], chase_pos[2]
        if pos_match:
            mob_x, _, mob_z = (float(value) for value in pos_match.groups())
        yaw = aim_at(next_x, 96.5, mob_x, mob_z)
        require(f"tp UnwrittenCI {next_x} 201 96.5 {yaw:.2f} 0", "Teleported")
        time.sleep(2.5)

    time.sleep(4)
    require("unwritten_ci_social_clear", "UNWRITTEN_CI_SOCIAL_CLEAR")
    time.sleep(1)
    online = execute("list")
    if not re.search(r"\bUnwrittenCI\b", online) or not re.search(r"\bUnwrittenCI2\b", online):
        raise RuntimeError("Cinematic event changed real server membership")
    print("UNWRITTEN_CINEMATIC_EVENT_OK: friend alias, mirrored player, Stalker reveal and chase", flush=True)
    print("UNWRITTEN_CLIENT_FIXTURE_OK", flush=True)
