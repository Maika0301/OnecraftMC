"""Offline checks. No acceptance of an actual EULA or downloads during these tests."""
import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import launch as app


class Setup(unittest.TestCase):
    def setUp(self):
        box = tempfile.TemporaryDirectory()
        self.addCleanup(box.cleanup)
        self.root = Path(box.name)
        for attr, name in (("DATA", "server"), ("CACHE", ".runtime")):
            p = patch.object(app, attr, self.root / name)
            p.start()
            self.addCleanup(p.stop)
        app.DATA.mkdir()
        self.plugins = app.DATA / "plugins"

    def test_no_implicit_consent(self):
        with patch.object(sys, "stdin", io.StringIO("")), self.assertRaises(ValueError):
            app.accept()
        self.assertFalse((app.DATA / "eula.txt").exists())

    def test_settings(self):
        app.setup_files()
        self.assertIn("online-mode=true", (app.DATA / "server.properties").read_text())
        self.assertIn("max-players=11000", (app.DATA / "server.properties").read_text().splitlines())
        geyser = self.plugins / "Geyser-Spigot/config.yml"
        self.assertIn("auth-type: floodgate", geyser.read_text())
        geyser.write_text("custom")
        app.setup_files()
        self.assertEqual(geyser.read_text(), "custom")

    def test_existing_player_limit_migrated_once(self):
        path = app.DATA / "server.properties"
        old = b"# max-players=20\r\nmax-players=20\r\nserver-port=25577\r\n"
        path.write_bytes(old)
        app.setup_files()
        self.assertEqual(path.read_bytes(), old.replace(b"\nmax-players=20", b"\nmax-players=11000"))
        path.write_bytes(old)
        app.setup_files()
        self.assertEqual(path.read_bytes(), old)

    def test_missing_player_limit(self):
        path = app.DATA / "server.properties"
        path.write_bytes(b"white-list=true")
        app.setup_files()
        self.assertEqual(path.read_bytes(), b"white-list=true\nmax-players=11000\n")

    def test_github(self):
        for name, (repo, tag) in app.GITHUB.items():
            asset = {"name": f"{name}-{tag}.jar", "browser_download_url": "https://example.invalid",
                     "digest": "sha256:" + "a"*64}
            data = {"tag_name": tag, "assets": [asset, {"name": f"{name}-sources.jar"}]}
            with patch.object(app, "download", return_value=data):
                self.assertEqual(app.resolve(name)["sha256"], "a"*64)

    def test_paper_and_geyser(self):
        item = {"url": "https://example.invalid", "checksums": {"sha256": "f"*64}}
        with patch.object(app, "download", return_value=[
            {"id": 280, "channel": "ALPHA"},
            {"id": 278, "channel": "STABLE", "downloads": {"server:default": item}},
        ]):
            self.assertEqual(app.resolve("paper")["version"], "26.3-278")
        with patch.object(app, "download", return_value={
            "version": "2.1.0", "build": 4, "downloads": {"spigot": {"sha256": "f"*64}}
        }):
            for name in app.BRIDGES:
                self.assertTrue(app.resolve(name)["url"].endswith("/2.1.0/builds/4/downloads/spigot"))

    def test_console_extension(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            z.writestr("extension.yml", "id: mcxboxbroadcast")
        name = app.CONSOLE_EXTENSION
        asset = {"name": name + ".jar", "browser_download_url": "https://example.invalid/extension.jar",
                 "digest": "sha256:" + app.hashlib.sha256(buf.getvalue()).hexdigest()}
        release = {"tag_name": "123", "assets": [asset, {"name": "MCXboxBroadcastStandalone.jar"}]}
        live = self.plugins / "Geyser-Spigot/extensions" / (name + ".jar")
        calls = []

        def transfer(url, path=None):
            calls.append(url)
            if path is None:
                self.assertEqual(url, "https://api.github.com/repos/MCXboxBroadcast/Broadcaster/releases/latest")
                return release
            self.assertEqual(url, asset["browser_download_url"])
            path.write_bytes(buf.getvalue())

        with patch.object(app, "download", side_effect=transfer):
            app.console_friends(activate=False)
            self.assertEqual(len(calls), 2)
            self.assertFalse(live.exists())  # No Microsoft sign-in during the first world bootstrap.
        with patch.object(app, "download", side_effect=AssertionError("no network")):
            app.console_friends(activate=True)
            app.console_friends(activate=True)
            self.assertEqual(live.read_bytes(), buf.getvalue())
            live.write_bytes(b"wrong")
            with self.assertRaises(ValueError):
                app.console_friends(activate=True)
            self.assertEqual(live.read_bytes(), b"wrong")

    def test_console_extension_rejects_regular_plugin(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            z.writestr("plugin.yml", "name: not-an-extension")
        info = dict(sha256=app.hashlib.sha256(buf.getvalue()).hexdigest(), version="mock",
                    url="https://example.invalid/extension.jar")
        with patch.object(app, "resolve", return_value=info), patch.object(
                app, "download", side_effect=lambda url, out: out.write_bytes(buf.getvalue())):
            with self.assertRaises(ValueError):
                app.console_friends(activate=True)
        self.assertFalse((app.DATA / "console-extension.lock.json").exists())
        self.assertFalse((self.plugins / "Geyser-Spigot/extensions").exists())

    def test_map_package(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            z.writestr("plugin.yml", "name: squaremap")
        file = dict(primary=True, filename="squaremap.jar", url="https://example.invalid/map.jar",
                    hashes={"sha512": app.hashlib.sha512(buf.getvalue()).hexdigest()})
        release = dict(project_id="PFb7ZqK6", game_versions=["26.3"], loaders=["paper"],
                       version_number="1.4.3", files=[file])
        with patch.object(app, "download", return_value=release):
            info = app.resolve("squaremap")
            release["loaders"] = ["fabric"]
            with self.assertRaises(ValueError):
                app.resolve("squaremap")
        with patch.object(app, "download", side_effect=lambda url, path: path.write_bytes(buf.getvalue())):
            app.install(self.plugins / "squaremap.jar", info)
        app.setup_files()
        conf = self.plugins / "squaremap/config.yml"
        self.assertIn('bind: "127.0.0.1"', conf.read_text())
        self.assertIn("player-tracker:\n      enabled: false", conf.read_text())
        conf.write_text("custom")
        app.setup_files()
        self.assertEqual(conf.read_text(), "custom")

    def test_corrupt(self):
        path = app.DATA / "invalid.jar"
        with patch.object(app, "download", side_effect=lambda url, out: out.write_bytes(b"wrong")):
            with self.assertRaises(ValueError):
                app.install(path, dict(sha256="0"*64, version="mock", url="https://example.invalid"))
        self.assertFalse(path.exists())
        self.assertFalse(path.with_suffix(".part").exists())

    def test_cache(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            z.writestr("plugin.yml", "name: test")
        digest = app.hashlib.sha256(buf.getvalue()).hexdigest()
        meta = dict(sha256=digest, version="mock", url="https://example.invalid")
        with patch.object(app, "resolve", return_value=meta), patch.object(
                app, "download", side_effect=lambda url, out: out.write_bytes(buf.getvalue())):
            app.jars()
        with patch.object(app, "download", side_effect=AssertionError("no network on restart")):
            app.jars()
        self.assertEqual(len(json.loads((app.DATA / "downloads.lock.json").read_text())), 11)

    def test_first_boot(self):
        app.setup_files()
        app.atomic(self.plugins / "Essentials/config.yml", "starting-balance: 0\n")
        app.atomic(self.plugins / "Towny/settings/config.yml", """language:
  language: en-US.yml
economy:
  using_economy: 'true'
  new_expand:
    price_new_town: 0
    price_new_nation: 0
  daily_taxes:
    price_nation_upkeep: 90
    price_town_upkeep: 10
""")
        sw = self.plugins / "SiegeWar/config.yml"
        app.atomic(sw, """war:
  siege:
    switches:
      enabled: true
    times:
      siege_immunity_time_new_town_hours: 168
      duration_battle_sessions: 7
siege_start_day_limiter:
  allowed_siege_start_days: thursday
battle_session_scheduler:
  session_duration_minutes: 60
  start_times:
""" + "".join("    " + day + ": ''\n" for day in app.DAYS.split(",")))
        script = """from pathlib import Path
print('Done (1.503s)! For help, type "help"', flush=True)
assert input() == "swa install"
Path('plugins/Towny/settings/townyperms.yml').write_text('siegewar.town.siege.* siegewar.nation.siege.*')
assert input() == "townyworld world toggle warallowed on"
assert input() == "stop"
"""
        app.initialize([sys.executable, "-c", script], timeout=5)
        self.assertTrue((app.DATA / ".initialized").is_file())
        self.assertEqual(sw.read_text().count("19:00,21:00"), 7)
        self.assertIn("5000", (self.plugins / "Essentials/config.yml").read_text())

    def test_failed_boot(self):
        with self.assertRaises(RuntimeError):
            app.initialize([sys.executable, "-c", "print('failed')"], timeout=5)
        self.assertFalse((app.DATA / ".initialized").exists())

    def test_missing_config_key(self):
        path = app.DATA / "config.yml"
        app.atomic(path, "other:\n  enabled: true\n")
        with self.assertRaises(ValueError):
            app.patch_yaml(path, {"war.enabled": "false"})
        self.assertIn("true", path.read_text())


if __name__ == "__main__":
    unittest.main()
