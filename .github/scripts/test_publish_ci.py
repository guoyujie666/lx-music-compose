import json
import os
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

from publish_ci import APK_NAMES, MARKER, TAG, managed_release, prepare, verify_assets, publish, sha256


class PublishCiTest(unittest.TestCase):
    def test_stages_all_versioned_assets(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            dist, stage = root / "dist", root / "stage"
            dist.mkdir()
            stage.mkdir()
            for name in APK_NAMES:
                (dist / (name + ".apk")).write_bytes(name.encode())
            sha = "01234567" * 5
            version = "v2.1.0-19-01234567"
            expected, body = prepare(dist, stage, version, 100117, sha, "https://github.com/x/y/actions/runs/1")
            self.assertEqual(8, len(expected))
            self.assertIn(f"<!-- lx-phone 100117 {version} -->", body)
            self.assertIn(f"<!-- lx-wear 100117 {version} -->", body)
            self.assertTrue(all(name.endswith(version + ".apk") for name in expected))
            assets = [{"name": name, "size": size, "digest": digest, "state": "uploaded"}
                      for name, (size, digest) in expected.items()]
            verify_assets(assets, expected)
            with self.assertRaises(ValueError):
                verify_assets(assets[:-1], expected)
            assets[0]["digest"] = "bad"
            with self.assertRaises(ValueError):
                verify_assets(assets, expected)
            (dist / (APK_NAMES[0] + ".apk")).unlink()
            with self.assertRaises(ValueError):
                prepare(dist, stage, version, 100117, sha, "url")
            with self.assertRaises(ValueError):
                prepare(dist, stage, "v2.1.0", 100117, sha, "url")

    def test_publishes_manifest_only_after_all_assets_verified(self):
        sha = "01234567" * 5
        version = "v2.1.0-19-01234567"
        events = []
        uploaded = []
        def fake_gh(*args):
            events.append(args)
            if args[:2] == ("release", "upload"):
                for item in args[6:]:
                    path = Path(item)
                    uploaded.append({"id": len(uploaded) + 1, "name": path.name,
                                     "size": path.stat().st_size, "digest": sha256(path), "state": "uploaded"})
                return ""
            if args[0] == "api" and args[1:3] == ("--paginate", "--slurp"):
                return json.dumps([uploaded] if "/assets?" in args[3] else [[]])
            if "/git/ref/heads/dev" in args[1]:
                return json.dumps({"object": {"sha": sha}})
            if args[1].endswith("/releases") and "POST" in args:
                return json.dumps({"id": 7, "tag_name": TAG, "draft": True, "prerelease": True, "body": MARKER})
            if args[1].endswith("/releases/7") and "PATCH" in args:
                self.assertEqual(8, len(uploaded))
                self.assertIn("make_latest=false", args)
                self.assertIn("prerelease=true", args)
                body = next(v.removeprefix("body=") for v in args if v.startswith("body="))
                return json.dumps({"id": 7, "tag_name": TAG, "draft": False, "prerelease": True, "body": body})
            raise AssertionError(args)
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            dist = root / "dist"
            dist.mkdir()
            for name in APK_NAMES:
                (dist / (name + ".apk")).write_bytes(name.encode())
            old = Path.cwd()
            try:
                os.chdir(root)
                with patch.dict(os.environ, {"GITHUB_REPOSITORY": "test/example", "GITHUB_SHA": sha,
                        "GITHUB_RUN_ID": "1", "LX_VERSION_NAME": version, "LX_VERSION_CODE": "100117"}), \
                     patch("publish_ci.gh", side_effect=fake_gh), \
                     patch("publish_ci.subprocess.check_output", return_value=""):
                    publish()
            finally:
                os.chdir(old)
        self.assertTrue(any(args[0] == "release" and args[2] == TAG for args in events))
        self.assertTrue(any("draft=false" in args and "make_latest=false" in args for args in events))

    def test_never_claims_an_unrelated_release(self):
        self.assertTrue(managed_release(dict(tag_name=TAG, prerelease=True, body=MARKER)))
        for release in (dict(tag_name="v2.1.0", prerelease=True, body=MARKER),
                        dict(tag_name=TAG, prerelease=False, body=MARKER),
                        dict(tag_name=TAG, prerelease=True, body="not ours")):
            self.assertFalse(managed_release(release))


if __name__ == "__main__":
    unittest.main()
