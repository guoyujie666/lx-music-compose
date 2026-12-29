#!/usr/bin/env python3
"""Reproducible Android CI version; nearest stable tag for names, fixed anchor for codes."""
import argparse
import json
import os
import re
import subprocess
from pathlib import Path

ANCHOR_TAG = "v2.0.4"
ANCHOR_CODE = 100007
MAX_ANDROID_CODE = 2_100_000_000
STABLE = re.compile(r"v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)\Z")


def git(repo, *args):
    return subprocess.check_output(("git", "-C", str(repo), *args), text=True, stderr=subprocess.PIPE).strip()


def ancestor(repo, a, b):
    result = subprocess.run(("git", "-C", str(repo), "merge-base", "--is-ancestor", a, b), capture_output=True)
    if result.returncode not in (0, 1):
        raise ValueError("Could not verify Git ancestry.")
    return result.returncode == 0


def tag_commit(repo, tag):
    return git(repo, "rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}")


def configured_version(repo):
    values = {}
    for line in (repo / "gradle.properties").read_text(encoding="utf-8").splitlines():
        key, sep, value = line.partition("=")
        if sep:
            values[key.strip()] = value.strip()
    name, code = values.get("lxVersionName", ""), int(values.get("lxVersionCode", "0"))
    if not re.fullmatch(r"[a-zA-Z0-9.+_-]+", name) or not 0 < code <= MAX_ANDROID_CODE:
        raise ValueError("Invalid configured lxVersionName/lxVersionCode.")
    return name, code


def nearest_stable_tag(repo, head):
    # Exact stable semver only; annotated and lightweight tags are peeled.
    candidates = {}
    for tag in git(repo, "tag", "--list").splitlines():
        if STABLE.fullmatch(tag):
            try:
                commit = tag_commit(repo, tag)
            except subprocess.CalledProcessError:
                continue
            candidates.setdefault(commit, []).append(tag)
    for commit in git(repo, "rev-list", "--first-parent", head).splitlines():
        if commit in candidates:
            return max(candidates[commit], key=lambda t: tuple(map(int, t[1:].split(".")))), commit
    raise ValueError("No stable semantic-version tag on the first-parent history.")


def count_since(repo, base, head):
    # Count all reachable commits once, including merged side-branch commits.
    return int(git(repo, "rev-list", "--count", f"{base}..{head}"))


def derive_version(repo, ref):
    if git(repo, "rev-parse", "--is-shallow-repository") != "false":
        raise ValueError("Shallow checkout: use fetch-depth: 0.")
    head = git(repo, "rev-parse", "--verify", "HEAD^{commit}")
    if not re.fullmatch(r"[0-9a-f]{40}", head):
        raise ValueError("Expected a full Git SHA-1 commit ID.")
    short = head[:8]
    configured_name, configured_code = configured_version(repo)
    tag = ref.removeprefix("refs/tags/") if ref.startswith("refs/tags/") else None
    if tag is not None and tag_commit(repo, tag) != head:
        raise ValueError("The selected tag does not point to the checked-out commit.")
    stable = tag is not None and STABLE.fullmatch(tag) is not None
    anchor = tag_commit(repo, ANCHOR_TAG)

    if not ancestor(repo, anchor, head):
        if stable and ancestor(repo, head, anchor):
            # Historical stable release rerun retains checked-in version.
            return dict(version_name=configured_name, version_code=configured_code, label=tag,
                        base_tag=tag, commits=0, sha=short)
        raise ValueError(f"{ANCHOR_TAG} is not an ancestor of this build.")

    base_tag, base = (tag, head) if stable else nearest_stable_tag(repo, head)
    commits = count_since(repo, base, head)
    generations = count_since(repo, anchor, head)
    # Retain the shipped anchor code; reserve two codes per later generation.
    # A stable tag upgrades a CI APK from the same commit; new tags never reset it.
    code = ANCHOR_CODE + 2 * generations + int(stable and generations > 0)
    if not 0 < code <= MAX_ANDROID_CODE:
        raise ValueError("Derived Android versionCode exceeds supported range.")
    if code < configured_code:
        raise ValueError("Derived code is below lxVersionCode; update the migration policy before building.")
    label = tag if stable else f"{base_tag}-{commits}-{short}"
    return dict(version_name=tag[1:] if stable else label, version_code=code, label=label,
                base_tag=base_tag, commits=commits, sha=short)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path.cwd())
    parser.add_argument("--ref", default=os.environ.get("GITHUB_REF", ""))
    parser.add_argument("--github-output", type=Path)
    args = parser.parse_args()
    try:
        result = derive_version(args.repo, args.ref)
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        parser.exit(1, f"CI version error: {exc}\n")
    if args.github_output:
        with args.github_output.open("a", encoding="utf-8") as output:
            for key, value in result.items():
                print(f"{key}={value}", file=output)
    print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
