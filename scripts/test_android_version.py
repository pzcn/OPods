"""Exercise APK versioning against isolated histories, without a remote."""

import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from android_version import resolve


class AndroidVersionTest(unittest.TestCase):
    def git(self, *args):
        return subprocess.check_output([
            "git", "-c", "user.name=Test", "-c", "user.email=test@example.org",
            "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false", *args,
        ], text=True).strip()

    def commit(self):
        self.git("add", "VERSION")
        self.git("commit", "--allow-empty", "-qm", "fixture")
        return self.git("rev-parse", "HEAD")

    def setUp(self):
        repo = tempfile.TemporaryDirectory()
        self.addCleanup(repo.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(repo.name)
        self.git("init", "-q", "-b", "main")
        Path("VERSION").write_text("0.11.0-dev+120\n", encoding="utf-8")
        self.base = self.commit()
        self.first = self.commit()

    def test_first_development_and_release(self):
        name = f"0.11.0-dev.1-{self.first[:7]}"
        self.assertEqual(resolve(base=self.base), (name, 121, f"OPods-{name}-arm64"))
        self.assertEqual(resolve(preview=True, base=self.base)[2], f"OPods-preview-{name}-arm64")
        self.assertEqual(resolve("0.11.0", base=self.base), ("0.11.0", 122, "OPods-0.11.0-arm64"))

    def test_minor_bump_across_flutter_merge(self):
        self.git("switch", "-qc", "flutter")
        self.commit()
        self.git("tag", "-a", "v0.12.0", "-m", "Flutter")
        self.git("switch", "-q", "main")
        Path("VERSION").write_text("0.13.0-dev+120\n", encoding="utf-8")
        self.commit()
        self.git("merge", "-q", "-s", "ours", "-m", "Compose", "flutter")
        sha = self.git("rev-parse", "HEAD")
        self.assertEqual(resolve(base=self.base)[:2], (f"0.13.0-dev.3-{sha[:7]}", 125))
        self.assertEqual(resolve("0.13.0", base=self.base)[:2], ("0.13.0", 126))
        self.git("tag", "v0.13.0")
        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"0.13.1-{sha[:7]}", 127))

    def test_new_baseline_wins_over_old_first_parent_tag(self):
        self.git("tag", "v0.12.0")
        Path("VERSION").write_text("0.13.0-dev+120\n", encoding="utf-8")
        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"0.13.0-dev.2-{sha[:7]}", 123))
        with self.assertRaises(ValueError):
            resolve("0.12.1", base=self.base)

    def test_tag_resets_only_display_counter(self):
        self.commit()
        original = resolve(base=self.base)
        self.git("tag", "-a", "v0.12.0", "-m", "release")
        self.assertEqual(resolve(base=self.base), original)
        self.assertEqual(resolve("0.12.0", base=self.base)[1], 124)
        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"0.12.1-{sha[:7]}", 125))
        with self.assertRaises(ValueError):
            resolve("0.12.0", base=self.base)

    def test_candidate_to_stable_uses_a_new_commit_for_each_release(self):
        self.git("tag", "v0.16.0")
        Path("VERSION").write_text("1.0.0-dev+120\n", encoding="utf-8")
        sha = self.commit()
        dev = resolve(base=self.base)
        self.assertEqual(dev[:2], (f"1.0.0-dev.2-{sha[:7]}", 123))
        rc1 = ("1.0.0-rc1", 124, "OPods-1.0.0-rc1-arm64")
        self.assertEqual(resolve("1.0.0-rc1", base=self.base), rc1)
        self.git("tag", "-a", "v1.0.0-rc1", "-m", "RC1")
        self.assertEqual(resolve(base=self.base), dev)
        self.assertEqual(resolve("1.0.0-rc1", base=self.base), rc1)
        for other in ("1.0.0-rc2", "1.0.0", "1.0.1"):
            with self.subTest(other=other), self.assertRaises(ValueError):
                resolve(other, base=self.base)

        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"1.0.0-dev.3-{sha[:7]}", 125))
        with self.assertRaises(ValueError):
            resolve("1.0.0-rc1", base=self.base)
        self.assertEqual(resolve("1.0.0", base=self.base)[:2], ("1.0.0", 126))
        self.git("tag", "v1.0.0")
        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"1.0.1-{sha[:7]}", 127))
        with self.assertRaises(ValueError):
            resolve("1.0.0-rc2", base=self.base)
        self.assertEqual(resolve("1.0.1-rc1", base=self.base)[1], 128)

    def test_numeric_candidate_order_does_not_reset_stable_dev_counter(self):
        self.git("tag", "v0.11.0")
        self.commit()
        self.git("tag", "v0.11.1-rc2")
        sha = self.commit()
        self.assertEqual(resolve(base=self.base)[:2], (f"0.11.2-{sha[:7]}", 125))
        for older in ("0.11.0", "0.11.1-rc1", "0.11.1-rc2"):
            with self.subTest(older=older), self.assertRaises(ValueError):
                resolve(older, base=self.base)
        self.assertEqual(resolve("0.11.1-rc10", base=self.base)[1], 126)
        self.git("tag", "v0.11.1-rc10")
        self.commit()
        with self.assertRaises(ValueError):
            resolve("0.11.1-rc9", base=self.base)
        self.assertEqual(resolve("0.11.1", base=self.base)[1], 128)

    def test_candidate_tag_on_a_side_branch_is_reserved(self):
        self.git("switch", "-qc", "candidate")
        self.commit()
        self.git("tag", "v1.0.0-rc1")
        self.git("switch", "-q", "main")
        with self.assertRaises(ValueError):
            resolve("1.0.0-rc1", base=self.base)
        self.assertEqual(resolve("0.11.0", base=self.base)[1], 122)

    def test_merge_counts_once_and_ignores_side_tags(self):
        self.git("tag", "v0.11.0")
        self.git("switch", "-qc", "topic")
        self.commit()
        self.git("tag", "v7.0.0")
        self.commit()
        self.git("switch", "-q", "main")
        self.git("merge", "-q", "--no-ff", "-m", "merge", "topic")
        sha = self.git("rev-parse", "HEAD")
        self.assertEqual(resolve(base=self.base)[:2], (f"0.11.1-{sha[:7]}", 123))

    def test_rejects_missing_history_and_invalid_releases(self):
        with self.assertRaises(ValueError):
            resolve(base="missing")
        with self.assertRaises(ValueError):
            resolve("0.11.0", preview=True, base=self.base)
        with self.assertRaises(ValueError):
            resolve("1.0.0-rc1", preview=True, base=self.base)
        for invalid in [
            "0.10.0", "0.11", "0.11.0-rc", "v0.11.0", "0.11.0\nOTHER=1",
            "1.0.0-rc0", "1.0.0-rc01", "1.0.0-rc.1", "1.0.0-RC1", "1.0.0-rc-1",
            "1.0.0-rc1+2", "1.0.0-rc1\nOTHER=1", "01.0.0-rc1", "v1.0.0-rc1",
        ]:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                resolve(invalid, base=self.base)
