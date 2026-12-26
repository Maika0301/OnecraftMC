import io
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch
from uuid import uuid4

import admins
from launch import atomic


class Admins(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.target = self.root / "plugins/OnecraftWorld/founders.txt"
        self.records = {n: dict(name=n, id=uuid4().hex) for n in admins.NAMES}
        self.fetch = Mock(side_effect=lambda url: self.records[url.split("/")[-1]])

    def prepare(self, enabled=True):
        admins.prepare(self.root, enabled, self.fetch, atomic)

    def test_java_pair_pinned(self):
        self.prepare()
        old = self.target.read_text()
        self.assertEqual([r.split()[1] for r in old.splitlines()], ["Nyam_C", "masato_boy"])
        self.records.clear()
        self.prepare()
        self.assertEqual(self.target.read_text(), old)
        self.assertEqual(self.fetch.call_count, 2)

    def test_no_unattended_grant(self):
        with patch.object(sys, "stdin", io.StringIO("yes\n")):
            self.prepare(False)
        self.assertFalse(self.target.exists())
        self.fetch.assert_not_called()

    def test_decline_then_opt_in(self):
        with patch.object(sys, "stdin", Mock(isatty=lambda: True)), patch("builtins.input", return_value="no"):
            self.prepare(False)
        self.assertFalse(self.target.exists())
        self.prepare()
        self.assertTrue(self.target.is_file())

    def test_bad_pair_leaves_no_file(self):
        for key, value in [("name", "Somebody"), ("id", "bad"), ("id", "0"*32),
                           ("id", self.records["Nyam_C"]["id"])]:
            bad = self.records["masato_boy"]
            with patch.dict(bad, {key: value}), self.assertRaises(ValueError):
                self.prepare()
            self.assertFalse(self.target.exists())

    def test_no_second_grant(self):
        self.target.parent.mkdir(parents=True)
        (self.target.parent / ".ops-issued").touch()
        self.prepare()
        self.fetch.assert_not_called()
