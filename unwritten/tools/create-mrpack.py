#!/usr/bin/env python3
"""Build a private, version-pinned Modrinth pack from the tested Unwritten jar."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import urllib.request
from urllib.parse import urlparse
import zipfile

MC = "26.3"
LOADER = "26.3.0.118"
PINS = (
    ("cO2CvXug", "Iecn4oWC", "required"),
    ("6oyMM4yX", "sODLTfFT", "required"),
    ("k2ZPuTBm", "bi53CEze", "unsupported"),
)
README = """The Unwritten — сборка на двоих
Minecraft 26.3 / NeoForge 26.3.0.118 / Java 25.

Импортируйте один и тот же файл .mrpack в Modrinth App или Prism Launcher.
Не добавляйте моды из старой сборки 1.20.1. Создайте новый мир.
В Minecraft выберите русский язык. Хост приглашает друга через Essential.
На каждом клиенте /unwrittenfriends on включает использование списка
собственных друзей в текущем подключении. /unwrittenfriends off отключает.
Двойники, ложные входы и сообщения — игровые эффекты, не настоящие аккаунты.
Для событий тишины: /unwrittenmic on, две секунды тишины для калибровки.
/unwrittenmic off — выключить микрофон. Simple Voice Chat не нужен.
Голосовое подражание необязательно, требует локальную модель Vosk.
Оригинальные зависимости скачиваются лаунчером по проверенным хешам.
Не распространяйте сборку публично. Перед игрой сделайте копию мира.
"""

def get_version(version_id):
    req = urllib.request.Request(
        "https://api.modrinth.com/v2/version/" + version_id,
        headers={"User-Agent": "craftkot/the-unwritten-private-pack (github.com/craftkot/horror)"},
    )
    with urllib.request.urlopen(req, timeout=30) as response:
        return json.load(response)

def make_index(version_id, fetch=get_version):
    files = []
    projects = {p: v for p, v, _ in PINS}
    used_paths = set()
    for project, version, server in PINS:
        data = fetch(version)
        if data.get("id") != version or data.get("project_id") != project:
            raise ValueError(f"Wrong project/version: {version}")
        if MC not in data.get("game_versions", []) or "neoforge" not in data.get("loaders", []):
            raise ValueError(f"Wrong Minecraft/loader: {version}")
        for dependency in data.get("dependencies", []):
            if dependency.get("dependency_type") != "required":
                continue
            dep_project, dep_version = dependency.get("project_id"), dependency.get("version_id")
            if dep_project not in projects or (dep_version and projects[dep_project] != dep_version):
                raise ValueError(f"Unpinned required dependency: {version}: {dependency}")
        jars = [f for f in data.get("files", []) if f["filename"].lower().endswith(".jar")]
        primary = [f for f in jars if f.get("primary")]
        if len(primary) == 1:
            jar = primary[0]
        elif not primary and len(jars) == 1:
            jar = jars[0]
        else:
            raise ValueError(f"Ambiguous jar selection: {version}")
        name = jar["filename"]
        if not re.fullmatch(r"[A-Za-z0-9._+() -]+\.jar", name, re.IGNORECASE):
            raise ValueError(f"Unsafe filename: {name}")
        path = "mods/" + name
        if path.casefold() in used_paths:
            raise ValueError(f"Duplicate file: {path}")
        used_paths.add(path.casefold())
        url = urlparse(jar["url"])
        if url.scheme != "https" or url.hostname != "cdn.modrinth.com":
            raise ValueError(f"Unexpected download host: {url.hostname}")
        hashes = {key: jar["hashes"][key] for key in ("sha1", "sha512")}
        for key, size in (("sha1", 40), ("sha512", 128)):
            if not re.fullmatch(r"[a-fA-F0-9]{%d}" % size, hashes[key]):
                raise ValueError(f"Invalid {key}: {version}")
        if not isinstance(jar["size"], int) or jar["size"] <= 0:
            raise ValueError(f"Invalid file size: {version}")
        files.append({"path": path, "hashes": hashes,
                      "env": {"client": "required", "server": server},
                      "downloads": [jar["url"]], "fileSize": jar["size"]})
    return {"formatVersion": 1, "game": "minecraft", "versionId": version_id,
            "name": "The Unwritten — Coop", "summary": "Private two-player horror session",
            "files": files, "dependencies": {"minecraft": MC, "neoforge": LOADER}}

def create_pack(jar, output, version_id, fetch=get_version):
    jar = Path(jar)
    if not re.fullmatch(r"the-unwritten-[A-Za-z0-9._+-]+\.jar", jar.name):
        raise ValueError("Expected the tested Unwritten jar")
    with zipfile.ZipFile(jar) as source:
        metadata = source.read("META-INF/neoforge.mods.toml").decode("utf-8")
        if 'modId="unwritten"' not in metadata or source.testzip() is not None:
            raise ValueError("Invalid Unwritten jar")
        for path in ("assets/unwritten/lang/ru_ru.json", "assets/unwritten/lang/en_us.json"):
            json.loads(source.read(path))
    index = make_index(version_id, fetch)
    output = Path(output)
    output.parent.mkdir(parents=True, exist_ok=True)
    jar_path = "overrides/mods/" + jar.name
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as pack:
        pack.writestr("modrinth.index.json", json.dumps(index, ensure_ascii=False, indent=2))
        pack.write(jar, jar_path)
        pack.writestr("overrides/UNWRITTEN-README-RU.txt", README)
    with zipfile.ZipFile(output) as pack:
        assert pack.testzip() is None
        assert json.loads(pack.read("modrinth.index.json")) == index
        assert hashlib.sha256(pack.read(jar_path)).digest() == hashlib.sha256(jar.read_bytes()).digest()
        assert len(pack.namelist()) == 3
    print(f"Verified pack: {output} ({len(index['files'])} pinned external mods, one embedded Unwritten jar)")

def self_test():
    import tempfile
    def fake(version):
        project = next(p for p, v, _ in PINS if v == version)
        return {"id": version, "project_id": project, "game_versions": [MC],
                "loaders": ["neoforge"], "dependencies": [],
                "files": [{"filename": project+".jar", "primary": True,
                           "url": "https://cdn.modrinth.com/data/"+project+"/versions/"+version+"/file.jar",
                           "hashes": {"sha1": "a"*40, "sha512": "b"*128}, "size": 1}]}
    with tempfile.TemporaryDirectory() as root:
        jar = Path(root) / "the-unwritten-test.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("META-INF/neoforge.mods.toml", 'modId="unwritten"')
            archive.writestr("assets/unwritten/lang/ru_ru.json", "{}")
            archive.writestr("assets/unwritten/lang/en_us.json", "{}")
        create_pack(jar, Path(root)/"test.mrpack", "test", fake)
        def wrong(version):
            data = fake(version)
            data["loaders"] = ["fabric"]
            return data
        try:
            make_index("test", wrong)
        except ValueError:
            pass
        else:
            raise AssertionError("Wrong loader accepted")
        def unknown_dependency(version):
            data = fake(version)
            data["dependencies"] = [{"dependency_type": "required", "project_id": "unknown"}]
            return data
        try:
            make_index("test", unknown_dependency)
        except ValueError:
            pass
        else:
            raise AssertionError("Unpinned dependency accepted")
    print("Packaging self-test OK")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--version", default="0.1.0-alpha")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
    else:
        if not args.jar or not args.output:
            parser.error("--jar and --output are required")
        create_pack(args.jar, args.output, args.version)
