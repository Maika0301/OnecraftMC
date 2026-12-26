"""First-run installer and launcher for an isolated Paper server. Python stdlib only."""
import argparse
import admins
import fcntl
import hashlib
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import threading
import time
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "server"
CACHE = ROOT / ".runtime"
UA = "OnecraftMC/1.0 (https://github.com/Maika0301/OnecraftMC)"
GITHUB = {
    "ViaVersion": ("ViaVersion/ViaVersion", "5.13.2"),
    "ViaBackwards": ("ViaVersion/ViaBackwards", "5.13.2"),
    "ViaRewind": ("ViaVersion/ViaRewind", "4.2.1"),
    "Towny": ("TownyAdvanced/Towny", "0.103.3.0"),
    "SiegeWar": ("TownyAdvanced/SiegeWar", "3.7.0"),
    "VaultUnlocked": ("TheNewEconomy/VaultUnlocked", "2.21.1"),
    "EssentialsX": ("EssentialsX/Essentials", "2.22.1"),
}
BRIDGES = {"Geyser-Spigot": "geyser", "floodgate-spigot": "floodgate"}
CONSOLE_EXTENSION = "MCXboxBroadcastExtension"
EULA = "https://aka.ms/MinecraftEULA"
DAYS = "monday,tuesday,wednesday,thursday,friday,saturday,sunday"
GEYSER = """bedrock:
  address: 0.0.0.0
  port: 19132
  clone-remote-port: false
  transport: nethernet
java:
  auth-type: floodgate
log-player-ip-addresses: false
config-version: 12
"""


def log(msg):
    print("[OnecraftMC]", msg, flush=True)


def atomic(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(data, encoding="utf-8")
    tmp.replace(path)


def download(url, target=None):
    if not url.startswith("https://"):
        raise ValueError("HTTPS 専用です")
    for attempt in range(3):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(request, timeout=90) as response:
                if not response.url.startswith("https://"):
                    raise ValueError("安全でない転送先です")
                if target is None:
                    return json.load(response)
                with target.open("wb") as output:
                    shutil.copyfileobj(response, output)
                return
        except (OSError, EOFError) as exc:
            if attempt == 2:
                raise RuntimeError(f"{url} の取得に失敗しました ({exc})") from exc
            time.sleep(2 ** attempt)


def sha(path, algorithm="sha256"):
    digest = hashlib.new(algorithm)
    with path.open("rb") as f:
        for buf in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(buf)
    return digest.hexdigest()


def github(repo, tag, pattern):
    release = "latest" if tag is None else "tags/" + tag
    info = download(f"https://api.github.com/repos/{repo}/releases/{release}")
    assets = [a for a in info["assets"] if re.fullmatch(pattern, a["name"], re.I)]
    if len(assets) != 1:
        names = [a["name"] for a in info["assets"] if a["name"].endswith(".jar")]
        raise ValueError(f"{repo} 配布物を特定できません {names}")
    item = assets[0]
    digest = (item.get("digest") or "").removeprefix("sha256:")
    return dict(url=item["browser_download_url"], version=info["tag_name"], sha256=digest)


def resolve(name):
    if name == CONSOLE_EXTENSION:
        return github("MCXboxBroadcast/Broadcaster", None, r"MCXboxBroadcastExtension\.jar")
    if name == "squaremap":
        release = download("https://api.modrinth.com/v2/version/6wmZVQBO")
        if (release["project_id"] != "PFb7ZqK6" or "26.3" not in release["game_versions"]
                or "paper" not in release["loaders"]):
            raise ValueError("squaremap の対象バージョンまたはプラットフォームが違います")
        item, = [f for f in release["files"] if f["primary"] and f["filename"].endswith(".jar")]
        return dict(url=item["url"], version=release["version_number"], sha512=item["hashes"]["sha512"])
    if name == "paper":
        builds = download("https://fill.papermc.io/v3/projects/paper/versions/26.3/builds")
        stable = [b for b in builds if b["channel"] == "STABLE"]
        if not stable:
            raise ValueError("Paper 26.3 の安定版が見つかりません")
        build = max(stable, key=lambda b: int(b["id"]))
        item = build["downloads"]["server:default"]
        return dict(url=item["url"], version=f'26.3-{build["id"]}',
                    sha256=item["checksums"]["sha256"])
    if name in BRIDGES:
        api = "https://download.geysermc.org/v2/projects/" + BRIDGES[name]
        info = download(api + "/versions/latest/builds/latest")
        ver, build = info["version"], info["build"]
        return dict(url=f"{api}/versions/{ver}/builds/{build}/downloads/spigot",
                    version=f"{ver}-{build}", sha256=info["downloads"]["spigot"]["sha256"])
    repo, tag = GITHUB[name]
    prefix = "(?:VaultUnlocked|Vault)" if name == "VaultUnlocked" else name
    return github(repo, tag, prefix + r"(?:[-_]v?" + re.escape(tag) + r")?(?:-bukkit)?\.jar")


def install(path, info, *, extension=False):
    algorithm = "sha512" if "sha512" in info else "sha256"
    digest = info[algorithm]
    if (len(digest) != hashlib.new(algorithm).digest_size * 2
            or not re.fullmatch("[0-9a-f]+", digest)):
        raise ValueError(f"{path.name} の配布元 {algorithm} がありません")
    if path.exists():
        if sha(path, algorithm) != digest:
            raise ValueError(f"{path} が記録と違います。退避して再実行してください")
        return
    log(f'{path.name} {info["version"]} をダウンロード中')
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".part")
    try:
        download(info["url"], tmp)
        if sha(tmp, algorithm) != digest:
            raise ValueError(f"{path.name} の {algorithm} が一致しません")
        if path.suffix == ".jar":
            with zipfile.ZipFile(tmp) as jar:
                if extension:
                    if "extension.yml" not in jar.namelist():
                        raise ValueError(path.name + " は Geyser 拡張機能ではありません")
                elif path.name != "paper.jar" and not {"plugin.yml", "paper-plugin.yml"}.intersection(jar.namelist()):
                    raise ValueError(path.name + " はサーバー用プラグインではありません")
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)


def jars():
    record = DATA / "downloads.lock.json"
    pins = json.loads(record.read_text()) if record.exists() else {}
    for name in ["paper", *GITHUB, *BRIDGES, "squaremap"]:
        folder = DATA if name == "paper" else DATA / "plugins"
        path = folder / (name + ".jar")
        if name not in pins:
            pins[name] = resolve(name)
        install(path, pins[name])
        atomic(record, json.dumps(pins, indent=2) + "\n")


def console_friends(activate):
    """Fetch once, then install inside Geyser after the bootstrap server stops."""
    record = DATA / "console-extension.lock.json"
    filename = CONSOLE_EXTENSION + ".jar"
    live = DATA / "plugins/Geyser-Spigot/extensions" / filename
    staged = CACHE / "console-extension" / filename
    info = json.loads(record.read_text()) if record.exists() else resolve(CONSOLE_EXTENSION)
    if live.exists():
        install(live, info, extension=True)
        atomic(record, json.dumps(info, indent=2) + "\n")
    else:
        install(staged, info, extension=True)
        # Persist the verified release before moving it into the live extension folder.
        atomic(record, json.dumps(info, indent=2) + "\n")
        if activate:
            live.parent.mkdir(parents=True, exist_ok=True)
            tmp = live.with_suffix(".part")
            try:
                shutil.copyfile(staged, tmp)
                if sha(tmp) != info["sha256"]:
                    raise ValueError("Geyser 拡張機能の配置中に SHA-256 が不一致になりました")
                tmp.replace(live)
            finally:
                tmp.unlink(missing_ok=True)
    if activate:
        log("フレンド参加用 MCXboxBroadcast を導入済み。初回はコンソールの認証案内に従ってください。")


def java25():
    local = CACHE / "jdk/bin/java"
    for exe in [shutil.which("java"), str(local)]:
        if not exe or not os.access(exe, os.X_OK):
            continue
        result = subprocess.run([exe, "-version"], capture_output=True, text=True)
        if result.returncode == 0 and re.search(r'version "25[.+"-]', result.stderr + result.stdout):
            check = subprocess.run([exe, "com.sun.tools.javac.Main", "-version"], capture_output=True)
            if check.returncode == 0:
                return str(Path(exe).resolve())
    arch = {"x86_64": "x64", "aarch64": "aarch64", "arm64": "aarch64"}.get(platform.machine())
    if not arch or platform.system() != "Linux" or Path("/etc/alpine-release").exists():
        raise ValueError("この環境では JDK 25 を手動導入してください")
    if not hasattr(tarfile, "data_filter"):
        raise ValueError("Python のセキュリティ更新、または Java 25 の導入が必要です")
    info = github("adoptium/temurin25-binaries", None,
                  rf"OpenJDK25U-jdk_{arch}_linux_hotspot_[0-9._]+\.tar\.gz")
    with tempfile.TemporaryDirectory(dir=CACHE) as tmp:
        dest = Path(tmp)
        archive = dest / "temurin.tar.gz"
        install(archive, info)
        with tarfile.open(archive) as tar:
            tar.extractall(dest, filter="data")
        (java,) = dest.glob("*/bin/java")
        subprocess.run([java, "-version"], check=True)
        java.parents[1].rename(local.parents[1])
    return str(local)


def build_plugin(java):
    source = ROOT / "plugin"
    sources = sorted(source.glob("*.java"))
    descriptor = source / "plugin.yml"
    destination = DATA / "plugins/OnecraftWorld.jar"
    stamp = DATA / ".OnecraftWorld.json"
    fingerprint = hashlib.sha256()
    for path in [descriptor, *sources, DATA / "downloads.lock.json"]:
        fingerprint.update(path.name.encode() + b"\0" + path.read_bytes() + b"\0")
    version = fingerprint.hexdigest()
    if destination.is_file() and stamp.is_file():
        saved = json.loads(stamp.read_text())
        if saved["jar"] != sha(destination):
            raise ValueError(f"{destination} が変更されています。退避してから起動してください")
        if saved["version"] == version:
            return
    elif destination.exists():
        raise ValueError(f"管理外の {destination} を退避してください")

    log("Paper のライブラリを準備して OnecraftWorld をビルド中")
    subprocess.run([java, "-Dpaperclip.patchonly=true", "-jar", "paper.jar"], cwd=DATA, check=True)
    classpath = [DATA / "plugins" / name for name in ("Towny.jar", "SiegeWar.jar", "squaremap.jar")]
    classpath.extend(sorted((DATA / "libraries").rglob("*.jar")))
    classpath.extend(sorted((DATA / "versions").rglob("*.jar")))
    with tempfile.TemporaryDirectory(dir=CACHE) as temp:
        classes = Path(temp) / "classes"
        classes.mkdir()
        subprocess.run([java, "-Xmx512m", "com.sun.tools.javac.Main", "-proc:none",
                        "-encoding", "UTF-8", "-classpath", os.pathsep.join(map(str, classpath)),
                        "-d", str(classes), *map(str, sources)], check=True)
        if not (classes / "mc/onecraft/OnecraftWorld.class").is_file():
            raise ValueError("OnecraftWorld のビルドに失敗しました")
        output = Path(temp) / "OnecraftWorld.jar"
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as jar:
            jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\npaperweight-mappings-namespace: mojang\r\n\r\n")
            jar.write(descriptor, "plugin.yml")
            for path in sorted(classes.rglob("*.class")):
                jar.write(path, path.relative_to(classes).as_posix())
        output.replace(destination)
        atomic(stamp, json.dumps(dict(version=version, jar=sha(destination))))


def accept():
    path = DATA / "eula.txt"
    if path.exists() and re.search(r"(?im)^\s*eula\s*=\s*true\s*$", path.read_text()):
        return
    print("Minecraft EULA", EULA)
    if not sys.stdin.isatty() or input("内容を確認し同意する場合のみ yes と入力 > ").strip() != "yes":
        raise ValueError("同意を確認できないため起動を中止しました")
    atomic(path, "# " + EULA + "\neula=true\n")


def patch_yaml(path, updates):
    """Replace only exact scalar paths in plugin-generated, block-style YAML."""
    stack = []
    changed = set()
    output = []
    for line in path.read_text(encoding="utf-8").splitlines(keepends=True):
        match = re.match(r"^( *)([\w.-]+):(?:\s|$)", line)
        if match:
            depth = len(match[1])
            while stack and stack[-1][0] >= depth:
                stack.pop()
            stack.append((depth, match[2]))
            key = ".".join(item[1] for item in stack)
            if key in updates:
                if key in changed:
                    raise ValueError(f"{path}: {key} が重複しています")
                changed.add(key)
                line = f"{match[1]}{match[2]}: {updates[key]}\n"
        output.append(line)
    missing = updates.keys() - changed
    if missing:
        raise ValueError(f"{path}: 設定項目が見つかりません {sorted(missing)}")
    atomic(path, "".join(output))


def configure():
    base = DATA / "plugins"
    towny = base / "Towny/settings"
    perms = (towny / "townyperms.yml").read_text(encoding="utf-8")
    if "siegewar.town.siege.*" not in perms or "siegewar.nation.siege." not in perms:
        raise ValueError("swa install の権限設定が未完了です。server/logs/latest.log を確認してください")
    patch_yaml(base / "Essentials/config.yml", {"starting-balance": "5000"})
    patch_yaml(towny / "config.yml", {
        "language.language": "'ja-JP.yml'",
        "economy.using_economy": "'true'",
        "economy.new_expand.price_new_town": "'250.0'",
        "economy.new_expand.price_new_nation": "'1000.0'",
        "economy.daily_taxes.price_nation_upkeep": "'0.0'",
        "economy.daily_taxes.price_town_upkeep": "'0.0'",
    })
    patch_yaml(base / "SiegeWar/config.yml", {
        "war.siege.switches.enabled": "'true'",
        "war.siege.times.siege_immunity_time_new_town_hours": "'24'",
        "war.siege.times.duration_battle_sessions": "'3'",
        "siege_start_day_limiter.allowed_siege_start_days": repr(DAYS),
        "battle_session_scheduler.session_duration_minutes": "'45'",
        **{"battle_session_scheduler.start_times." + day: "'19:00,21:00'"
           for day in DAYS.split(",")},
    })


def initialize(command, timeout=1800):
    log("初回のワールド生成・戦争権限の設定中です。自動再起動までお待ちください")
    ready = False
    errors = []
    with subprocess.Popen(command, cwd=DATA, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace") as child:
        def terminate():
            if child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=90)
                except subprocess.TimeoutExpired:
                    child.kill()
        watchdog = threading.Timer(timeout, terminate)
        watchdog.daemon = True
        watchdog.start()
        try:
            for line in child.stdout:
                print(line, end="", flush=True)
                plain = re.sub(r"\x1b\[[0-9;]*m", "", line)
                if re.search(r"No compatible Economy plugins|SiegeWar did not load|Error occurred while enabling|Could not load plugin|Failed to load plugin", plain, re.I):
                    errors.append(plain.strip())
                if not ready and re.search(r"\bDone \([0-9.,]+s\)!|For help, type [\"']help[\"']", plain):
                    ready = True
                    if not errors:
                        child.stdin.write("swa install\ntownyworld world toggle warallowed on\n")
                    child.stdin.write("stop\n")
                    child.stdin.flush()
            status = child.wait()
        finally:
            watchdog.cancel()
            if child.poll() is None:
                terminate()
    if not ready or status or errors:
        raise RuntimeError("初期起動に失敗しました。server/logs/latest.log を確認してください\n" + "\n".join(errors))
    configure()
    atomic(DATA / ".initialized", "Towny + SiegeWar\n")
    log("初期設定完了。設定を反映して起動します")


def setup_files():
    properties = DATA / "server.properties"
    template = ROOT / "server.properties.example"
    migrated = DATA / ".player-limit-11000"
    if not properties.exists():
        shutil.copyfile(template, properties)
    elif not migrated.exists():
        # Migrate only the player limit, once. Preserve comments and line endings.
        raw = properties.read_bytes()
        limit = next(line for line in template.read_bytes().splitlines()
                     if line.startswith(b"max-players="))
        updated, count = re.subn(rb"(?m)^[ \t]*max-players(?:[ \t:=]+[^\r\n]*)?(?=\r?$)",
                                 limit, raw)
        if not count:
            newline = b"\r\n" if b"\r\n" in raw else b"\n"
            updated = raw.rstrip(b"\r\n") + newline + limit + newline
        if updated != raw:
            tmp = properties.with_suffix(".properties.tmp")
            tmp.write_bytes(updated)
            tmp.replace(properties)
    if not migrated.exists():
        migrated.touch()
    squaremap = DATA / "plugins/squaremap/config.yml"
    if not squaremap.exists():
        atomic(squaremap, """config-version: 3
settings:
  web-address: "http://127.0.0.1:8080"
  internal-webserver:
    enabled: true
    bind: "127.0.0.1"
    port: 8080
world-settings:
  default:
    player-tracker:
      enabled: false
""")
    geyser = DATA / "plugins/Geyser-Spigot/config.yml"
    if not geyser.exists():
        atomic(geyser, GEYSER)


def main():
    parser = argparse.ArgumentParser(description="OnecraftMC | Paper 26.3 サーバー")
    parser.add_argument("--prepare", action="store_true", help="Java と配布物の取得・検証のみ。サーバーは起動しません")
    parser.add_argument("--onecraft-admins", action="store_true",
                        help="Nyam_C と masato_boy を OP にして管理国家を作成（初回のみ）")
    args = parser.parse_args()
    if sys.version_info < (3, 9):
        raise ValueError("Python 3.9 以上が必要です")
    ram = os.environ.get("RAM", "2G")
    if not re.fullmatch("[1-9][0-9]*[mMgG]", ram):
        raise ValueError("RAM は 2G や 1536M の形式で指定してください")
    CACHE.mkdir(exist_ok=True)
    with (CACHE / "running.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise ValueError("すでにこのサーバーが起動しています") from None
        if DATA.exists() and not (DATA / ".nations").exists() and any(DATA.iterdir()):
            raise ValueError("既存 server/ を保護するため中断しました。別の空フォルダーで実行してください")
        atomic(DATA / ".nations", "1\n")
        if not args.prepare:
            accept()
        java = java25()
        jars()
        if args.prepare:
            console_friends(activate=False)
            log("取得・検証が完了しました")
            return
        setup_files()
        build_plugin(java)
        command = [java, "-Xms512M", "-Xmx" + ram, "-Duser.timezone=Asia/Tokyo",
                   "-Dfile.encoding=UTF-8", "-jar", "paper.jar", "--nogui"]
        if not (DATA / ".initialized").exists():
            initialize(command)
        console_friends(activate=True)
        admins.prepare(DATA, args.onecraft_admins, download, atomic)
        log("Java 25565/TCP | Bedrock 19132/TCP+UDP（初期値）| 停止は stop")
        os.chdir(DATA)
        os.set_inheritable(lock.fileno(), True)
        os.execv(java, command)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except (subprocess.CalledProcessError, OSError, ValueError, RuntimeError, KeyError, tarfile.TarError, zipfile.BadZipFile) as err:
        sys.exit(f"[OnecraftMC] {err}")
