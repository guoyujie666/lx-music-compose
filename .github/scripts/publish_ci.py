#!/usr/bin/env python3
"""Publish a single rolling CI prerelease without modifying formal releases.

Upload version-addressed APKs before atomically changing the release's body.
An interrupted upload cannot turn an older manifest into a different APK.
"""
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

TAG = "ci-latest"
MARKER = "<!-- lx-ci-channel -->"
VERSION = re.compile(r"v\d+\.\d+\.\d+-\d+-[0-9a-f]{8}\Z")
SHA = re.compile(r"[0-9a-f]{40}\Z")
APK_NAMES = [
    *(f"LX-Phone-{abi}" for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal")),
    *(f"LX-Wear-{abi}" for abi in ("armeabi-v7a", "arm64-v8a", "universal")),
]
OLD_ASSET = re.compile(r"LX-(?:Phone|Wear)-(?:arm64-v8a|armeabi-v7a|x86|x86_64|universal)-v\d+\.\d+\.\d+-\d+-[0-9a-f]{8}\.apk\Z")


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True).strip()


def api(path, *args):
    return json.loads(gh("api", path, *args))


def sha256(path):
    with path.open("rb") as f:
        return "sha256:" + hashlib.file_digest(f, "sha256").hexdigest()


def prepare(dist, stage, version, code, sha, run_url):
    if not VERSION.fullmatch(version) or not SHA.fullmatch(sha) or not version.endswith(sha[:8]):
        raise ValueError("Invalid CI build identity")
    if not 0 < code <= 2_100_000_000:
        raise ValueError("Invalid Android versionCode")
    expected = {}
    for name in APK_NAMES:
        source = dist / (name + ".apk")
        dest = stage / f"{name}-{version}.apk"
        if not source.is_file() or not 0 < source.stat().st_size <= 256 * 1024 * 1024:
            raise ValueError(f"Missing or invalid verified APK: {source.name}")
        shutil.copyfile(source, dest)
        expected[dest.name] = (dest.stat().st_size, sha256(dest))
    body = (
        f"{MARKER}\n<!-- lx-phone {code} {version} -->\n"
        f"<!-- lx-wear {code} {version} -->\n\n"
        f"CI 构建：`{version}`（{code}）\n\n"
        f"源码提交：`{sha}`\n\n[构建详情]({run_url})\n\n"
        "此为自动化测试构建，不是正式 Release。\n"
    )
    return expected, body


def managed_release(release):
    return (release.get("tag_name") == TAG and release.get("prerelease") is True
            and MARKER in (release.get("body") or ""))


def verify_assets(assets, expected):
    for name, (size, digest) in expected.items():
        found = [a for a in assets if a["name"] == name and a.get("state") == "uploaded"
                 and a.get("size") == size and a.get("digest") == digest]
        if len(found) != 1:
            raise ValueError(f"CI asset missing or checksum mismatch: {name}")


def publish():
    repo, sha = os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_SHA"]
    version, code = os.environ["LX_VERSION_NAME"], int(os.environ["LX_VERSION_CODE"])
    run_url = f"https://github.com/{repo}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
    prefix = "repos/" + repo
    if not SHA.fullmatch(sha):
        raise ValueError("Invalid commit")
    def at_dev_head():
        return api(prefix + "/git/ref/heads/dev")["object"]["sha"] == sha
    if not at_dev_head():
        print("Skip stale CI run; dev advanced")
        return
    with tempfile.TemporaryDirectory(prefix="lx-ci-") as tmp:
        stage = Path(tmp)
        expected, body = prepare(Path("dist"), stage, version, code, sha, run_url)
        # Slurp pages rather than treating an HTTP/network error as missing release.
        pages = json.loads(gh("api", "--paginate", "--slurp", prefix + "/releases?per_page=100"))
        matches = [r for page in pages for r in page if r["tag_name"] == TAG]
        if len(matches) > 1:
            raise ValueError("Several ci-latest releases")
        if matches:
            release = matches[0]
            if not managed_release(release):
                raise ValueError("Existing ci-latest is not a managed prerelease")
            previous = re.findall(r"<!-- lx-(?:phone|wear) (\d+) ", release.get("body") or "")
            if not release["draft"] and previous and max(map(int, previous)) >= code:
                print("Skip already published or newer CI build")
                return
        else:
            # A draft is not visible to the updater until all eight assets are present.
            release = api(prefix + "/releases", "-X", "POST",
                          "-f", f"tag_name={TAG}", "-f", f"target_commitish={sha}",
                          "-f", "name=CI 构建", "-f", f"body={MARKER}",
                          "-F", "prerelease=true", "-F", "draft=true", "-f", "make_latest=false")
        release_id = release["id"]
        gh("release", "upload", TAG, "--repo", repo, "--clobber",
           *(str(stage / name) for name in expected))
        def list_assets():
            pages = json.loads(gh("api", "--paginate", "--slurp",
                                  prefix + f"/releases/{release_id}/assets?per_page=100"))
            return [a for page in pages for a in page]
        assets = list_assets()
        verify_assets(assets, expected)
        if not at_dev_head():
            print("Skip stale CI manifest; dev advanced during upload")
            return
        # Keep the rolling tag pointed at the actual source commit, never a stable tag.
        # The first draft publication creates its tag from target_commitish.
        tag_ref = subprocess.check_output(
            ["git", "ls-remote", "--refs", "origin", f"refs/tags/{TAG}"], text=True
        ).strip()
        if tag_ref and tag_ref.split()[0] != sha:
            gh("api", prefix + f"/git/refs/tags/{TAG}", "-X", "PATCH",
               "-f", f"sha={sha}", "-F", "force=true")
        updated = api(prefix + f"/releases/{release_id}", "-X", "PATCH",
                      "-f", f"name=CI 构建 {version}", "-f", f"body={body}",
                      "-f", f"target_commitish={sha}", "-F", "draft=false",
                      "-F", "prerelease=true", "-f", "make_latest=false")
        if not managed_release(updated) or updated["draft"] or updated["body"] != body:
            raise ValueError("Failed to publish CI manifest")
        # Only remove this automation's older versioned assets, never arbitrary assets.
        for asset in assets:
            if asset["name"] not in expected and OLD_ASSET.fullmatch(asset["name"]):
                gh("api", prefix + f"/releases/assets/{asset['id']}", "-X", "DELETE")
        print(f"Published CI prerelease {version}; verified {len(expected)} APKs.")


if __name__ == "__main__":
    publish()
