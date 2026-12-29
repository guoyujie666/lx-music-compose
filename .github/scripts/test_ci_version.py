#!/usr/bin/env python3
"""Offline real-Git fixtures for CI version policy."""
import subprocess
import tempfile
import unittest
from pathlib import Path
from ci_version import ANCHOR_CODE, derive_version


class GitVersionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.repo = Path(self.temp.name) / "fixture"
        self.repo.mkdir()
        self.git("init", "-q", "-b", "dev")
        self.git("config", "user.name", "Fixture")
        self.git("config", "user.email", "fixture@example.invalid")
        self.props("2.0.3", 100006)
        self.old = self.commit("old")
        self.git("tag", "-a", "v2.0.3", "-m", "old")
        self.props("2.0.4", ANCHOR_CODE)
        self.anchor = self.commit("anchor")
        self.git("tag", "-a", "v2.0.4", "-m", "anchor")

    def git(self, *args):
        return subprocess.check_output(("git", "-C", str(self.repo), *args), text=True, stderr=subprocess.PIPE).strip()

    def props(self, name, code):
        (self.repo / "gradle.properties").write_text(f"lxVersionName={name}\nlxVersionCode={code}\n")

    def commit(self, message):
        with (self.repo / "history.txt").open("a") as file:
            file.write(message + "\n")
        self.git("add", ".")
        self.git("commit", "-qm", message)
        return self.git("rev-parse", "HEAD")

    def version(self, ref="refs/heads/dev"):
        return derive_version(self.repo, ref)

    def test_exact_sha_and_deterministic_branch(self):
        sha = self.commit("feature")
        result = self.version()
        self.assertEqual(result["version_name"], f"v2.0.4-1-{sha[:8]}")
        self.assertEqual(result["version_code"], ANCHOR_CODE + 2)
        self.assertEqual(result, self.version("refs/heads/manual"))

    def test_ignore_non_stable_tags(self):
        self.commit("first")
        self.git("tag", "vci-0123456789")
        sha = self.commit("second")
        self.git("tag", "v2.1.0-rc1")
        self.git("tag", "v2.1.0junk")
        expected = f"v2.0.4-2-{sha[:8]}"
        self.assertEqual(self.version()["version_name"], expected)
        self.assertEqual(self.version("refs/tags/v2.1.0-rc1")["version_name"], expected)

    def test_merge_first_parent_and_full_commit_count(self):
        self.git("checkout", "-qb", "side")
        self.commit("side one")
        self.commit("side two")
        self.git("tag", "v8.0.0")
        self.git("checkout", "-q", "dev")
        (self.repo / "main.txt").write_text("main")
        self.git("add", ".")
        self.git("commit", "-qm", "main one")
        self.git("merge", "--no-ff", "-qm", "merge side", "side")
        result = self.version()
        self.assertEqual(result["base_tag"], "v2.0.4")
        self.assertEqual(result["commits"], 4)
        self.assertEqual(result["version_code"], ANCHOR_CODE + 8)

    def test_stable_same_commit_upgrades_and_next_dev_resets_name_count(self):
        sha = self.commit("dev")
        dev = self.version()
        self.git("tag", "-a", "v2.0.5", "-m", "stable")
        release = self.version("refs/tags/v2.0.5")
        self.assertEqual(release["version_name"], "2.0.5")
        self.assertEqual(release["version_code"], dev["version_code"] + 1)
        self.assertEqual(self.version()["version_name"], f"v2.0.5-0-{sha[:8]}")
        sha = self.commit("next dev")
        new = self.version()
        self.assertEqual(new["version_name"], f"v2.0.5-1-{sha[:8]}")
        self.assertGreater(new["version_code"], release["version_code"])

    def test_historical_tag_and_anchor(self):
        self.assertEqual(self.version("refs/tags/v2.0.4")["version_code"], ANCHOR_CODE)
        self.git("checkout", "-q", "v2.0.3")
        old = self.version("refs/tags/v2.0.3")
        self.assertEqual((old["version_name"], old["version_code"]), ("2.0.3", 100006))
        with self.assertRaisesRegex(ValueError, "not an ancestor"):
            self.version()

    def test_mismatched_ref_and_shallow_checkout_fail(self):
        self.commit("next")
        with self.assertRaisesRegex(ValueError, "does not point"):
            self.version("refs/tags/v2.0.4")
        clone = Path(self.temp.name) / "shallow"
        subprocess.run(("git", "clone", "-q", "--depth=1", self.repo.as_uri(), str(clone)), check=True)
        with self.assertRaisesRegex(ValueError, "Shallow"):
            derive_version(clone, "refs/heads/dev")

    def test_configured_code_cannot_silently_downgrade(self):
        self.props("2.0.4", ANCHOR_CODE + 1000)
        self.commit("newer manual code")
        with self.assertRaisesRegex(ValueError, "below lxVersionCode"):
            self.version()

    def test_multiple_stable_tags_same_commit(self):
        self.commit("release")
        self.git("tag", "v2.0.9")
        self.git("tag", "v2.0.10")
        self.assertEqual(self.version()["base_tag"], "v2.0.10")

    def test_workflow_wires_both_modules_and_preserves_paths(self):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/android-release.yml").read_text()
        for text in ('"-PlxVersionName=$LX_VERSION_NAME"', '"-PlxVersionCode=$LX_VERSION_CODE"',
                     "fetch-depth: 0", '"$AAPT2" dump badging "$apk"',
                     "dist/LX-Phone-$abi.apk", "dist/LX-Wear-$abi.apk", "files: dist/*.apk"):
            self.assertIn(text, workflow)
        for module in ("app", "wear"):
            gradle = (root / module / "build.gradle.kts").read_text()
            self.assertIn('providers.gradleProperty("lxVersionName").get()', gradle)
            self.assertIn('providers.gradleProperty("lxVersionCode").get()', gradle)


if __name__ == "__main__":
    unittest.main()
