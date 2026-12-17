"""Local tests never use the network, Docker, or actual credentials."""
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

release = runpy.run_path(str(Path(__file__).with_name("mall-dev-release")))
deploy = release["deploy"]
switch = release["switch"]


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.old = self.root / "releases" / "old"
        self.old.mkdir(parents=True)
        (self.root / "current").symlink_to("releases/old")
        (self.old / "release.env").write_text("MALL_API_IMAGE=previous-api\nMALL_WEB_IMAGE=previous-web\n")
        (self.old / "revision.txt").write_text("backend abc\nweb def\n")
        (self.old / "compose.dev.yaml").touch()
        self.start = Mock()
        self.tip = Mock()
        self.backup = Mock()
        self.compose = Mock(return_value=b"")
        self.pull = Mock(return_value=("new-image", {}))
        mocks = patch.dict(deploy.__globals__, ROOT=self.root, start=self.start, tip=self.tip,
                           pull=self.pull, backup=self.backup, compose=self.compose, health=Mock(),
                           run=lambda *args: b"previous-api" if "api" in args[-1] else b"previous-web")
        mocks.start()
        self.addCleanup(mocks.stop)

    def test_web_keeps_api_and_skips_migrations(self):
        deploy("web", "a"*40, "digest", "test")
        current = self.root / "current"
        self.assertIn("MALL_API_IMAGE=previous-api\n", (current / "release.env").read_text())
        self.assertIn("MALL_WEB_IMAGE=new-image\n", (current / "release.env").read_text())
        self.backup.assert_not_called()
        self.compose.assert_called_once()

    def test_old_run_cannot_replace_newer_revision(self):
        self.tip.side_effect = [None, RuntimeError("stale")]
        with self.assertRaisesRegex(RuntimeError, "stale"):
            deploy("web", "a"*40, "digest", "test")
        self.start.assert_not_called()

    def test_missing_or_failed_staged_migration_blocks_backup_and_upgrade(self):
        first = b"202612161101\tV202612161101__operations_home_banners.sql\t1\n"
        second = b"202612161102\tV202612161102__operations_banner_dictionaries.sql\t"
        guard = release["require_banner_baseline"]
        for history in (b"", first, first + second + b"0"):
            with patch.dict(guard.__globals__, run=Mock(return_value=history)):
                with self.assertRaisesRegex(RuntimeError, "Banner baseline"):
                    guard([], b"")
        with patch.dict(guard.__globals__, run=Mock(return_value=first + second + b"1")):
            guard([], b"")

    def test_migration_failure_prevents_switch(self):
        import hashlib
        self.pull.return_value = ("api", {"dev.compose.sha256": hashlib.sha256(b"").hexdigest()})
        self.compose.side_effect = [b"", RuntimeError("migration")]
        with self.assertRaisesRegex(RuntimeError, "migration"):
            deploy("api", "b"*40, "digest", "test")
        self.backup.assert_called_once()
        self.start.assert_not_called()
        self.assertEqual((self.root / "current").resolve(), self.old)

    def test_unhealthy_release_restores_previous_image_and_fails_job(self):
        new = self.root / "releases" / "new"
        new.mkdir()
        self.start.side_effect = [RuntimeError("unhealthy"), None]
        with self.assertRaisesRegex(RuntimeError, "unhealthy"):
            switch(self.old, new, "api")
        self.assertEqual([call.args for call in self.start.call_args_list], [(new, "api"), (self.old, "api")])
        self.assertEqual((self.root / "current").resolve(), self.old)


if __name__ == "__main__":
    unittest.main()
