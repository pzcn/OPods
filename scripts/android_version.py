"""Resolve OPods Android names from the checked-out first-parent history."""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess


# Last main commit before 0.11 development. Never reset the Android code at tags.
BASE = "013f04eb89c49837977951a4ebbdef17ffa16517"
NUMBER = r"(?:0|[1-9][0-9]*)"
VERSION = re.compile(rf"{NUMBER}\.{NUMBER}\.{NUMBER}")


def git(*args):
    return subprocess.check_output(["git", *args], text=True, encoding="utf-8").splitlines()


def resolve(release="", preview=False, base=BASE):
    baseline = re.search(
        r"^(\d+\.\d+)\.0-dev\+(\d+)$",
        Path("VERSION").read_text(encoding="utf-8"), re.MULTILINE,
    )
    if not baseline:
        raise ValueError("Expected the Android baseline X.Y.0-dev+CODE in VERSION")
    series, initial_code = baseline.groups()
    history = git("rev-list", "--first-parent", "HEAD")
    if base not in history:
        raise ValueError("Missing 0.11 base commit. Fetch full main history and tags.")
    total = history.index(base)
    head = history[0]

    tags = {}
    for line in git("for-each-ref", "--format=%(refname:strip=2) %(objectname) %(*objectname)", "refs/tags/v*"):
        name, commit, target = line.split(" ")
        if VERSION.fullmatch(name[1:]):
            tags[name[1:]] = target or commit  # annotated or lightweight

    # Skip HEAD itself so a dev rebuild after tagging returns the original name.
    previous = None
    count = total
    by_commit = {sha: version for version, sha in tags.items()}
    for distance, sha in enumerate(history[1:total], 1):
        if sha in by_commit:
            previous = by_commit[sha]
            # A new minor in VERSION takes precedence over an older release tag.
            tagged_series = previous.rsplit(".", 1)[0]
            if tuple(map(int, tagged_series.split("."))) >= tuple(map(int, series.split("."))):
                series = tagged_series
            count = distance
            break

    if release:
        if preview or not VERSION.fullmatch(release):
            raise ValueError("Releases require a signed main build and a numeric X.Y.Z version")
        version = tuple(map(int, release.split(".")))
        if version[:2] < tuple(map(int, series.split("."))) or (
            previous and version <= tuple(map(int, previous.split(".")))
        ):
            raise ValueError("Release version must advance the current series")
        if release in tags and tags[release] != head:
            raise ValueError(f"v{release} already belongs to another commit")
        if head in by_commit and by_commit[head] != release:
            raise ValueError("This commit already has a different release version")

    if previous and previous.rsplit(".", 1)[0] == series:
        development = f"{series}.{count}"
    else:
        development = f"{series}.0-dev.{total}"
    name = release or f"{development}-{head[:7]}"
    code = int(initial_code) + 2 * total - (0 if release else 1)
    prefix = "OPods-preview" if preview else "OPods"
    return name, code, f"{prefix}-{name}-arm64"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", default="", help="Explicit numeric release, e.g. 0.15.0")
    parser.add_argument("--debug-apk", action="store_true", help="Build a local development APK")
    args = parser.parse_args()
    if args.release and args.debug_apk:
        parser.error("Debug APKs cannot be official releases")
    try:
        name, code, stem = resolve(args.release, os.getenv("OBUDS_PREVIEW") == "true")
    except ValueError as error:
        parser.error(str(error))
    print(f"VERSION_NAME={name}")
    print(f"VERSION_CODE={code}")
    print(f"APK_NAME={stem}")
    if args.debug_apk:
        wrapper = Path("android/gradlew.bat" if os.name == "nt" else "android/gradlew").resolve()
        subprocess.run(
            [str(wrapper), "-p", "android", ":app:assembleDebug"],
            env={**os.environ, "VERSION_NAME": name, "VERSION_CODE": str(code)}, check=True,
        )
        out = Path("android/app/build/outputs/apk/debug")
        print(shutil.copyfile(out / "app-debug.apk", out / f"{stem}-debug.apk"))


if __name__ == "__main__":
    main()
