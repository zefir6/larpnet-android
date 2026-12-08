#!/usr/bin/env python3
"""Releases an already uploaded build on another Google Play track.

Usage: play_promote.py beta|production [--dry-run]

The build is the newest one made from this branch: release.yml tags each build's commit
v<versionName>-<versionCode>. If the app's sources differ from that tag, something was committed
past dev, and the script stops instead of releasing a build without it.
"""
import argparse
import json
import os
import pathlib
import re
import subprocess
import sys

PACKAGE = "pl.larpnet.android"
EDITS = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/edits"
# What a build is made of; release notes, docs and CI may differ.
SOURCES = ["app", "gradle", "build.gradle.kts", "settings.gradle.kts", "gradle.properties"]
ROOT = pathlib.Path(__file__).resolve().parent.parent


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def find_build():
    """(versionName, versionCode) of the newest build in this branch's history."""
    tags = [re.fullmatch(r"v(.+)-(\d+)", t) for t in git("tag", "--merged", "HEAD").split()]
    builds = [(int(m[2]), m[1], m[0]) for m in tags if m]
    if not builds:
        sys.exit("No build tag (v<versionName>-<versionCode>) in this branch.")
    code, name, tag = max(builds)
    changed = git("diff", "--name-only", tag, "HEAD", "--", *SOURCES).split()
    if changed:
        sys.exit(f"The app changed since build {tag}; merge through dev. Changed: {', '.join(changed)}")
    return name, code


def release_notes():
    return [
        {"language": f.name.removeprefix("whatsnew-"), "text": f.read_text(encoding="utf-8").strip()}
        for f in sorted((ROOT / "distribution/whatsnew").glob("whatsnew-*"))
    ]


def call(session, method, url, **kwargs):
    response = session.request(method, url, timeout=60, **kwargs)
    if not response.ok:
        sys.exit(f"Google Play: {response.status_code} {response.text}")
    return response.json() if response.content else {}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("track", choices=["beta", "production"])
    parser.add_argument("--dry-run", action="store_true", help="let Play validate it, release nothing")
    args = parser.parse_args()

    name, code = find_build()
    release = {
        "name": f"{name} ({code})",
        "versionCodes": [str(code)],
        "status": "completed",
        "releaseNotes": release_notes(),
    }

    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    session = AuthorizedSession(service_account.Credentials.from_service_account_info(
        json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"]),
        scopes=["https://www.googleapis.com/auth/androidpublisher"]))

    edit = f"{EDITS}/{call(session, 'POST', EDITS, json={})['id']}"
    track = call(session, "GET", f"{edit}/tracks/{args.track}")
    live = [int(c) for r in track.get("releases", []) for c in r.get("versionCodes", [])]
    print(f"{args.track} has {live or 'nothing'}; releasing {release['name']}")
    if live and max(live) >= code:
        call(session, "DELETE", edit)
        if max(live) == code:
            print("Already there.")
            return
        sys.exit("The track already has a newer build.")

    call(session, "PUT", f"{edit}/tracks/{args.track}", json={"track": args.track, "releases": [release]})
    call(session, "POST", f"{edit}:validate")
    if args.dry_run:
        call(session, "DELETE", edit)
        print("Dry run: valid, nothing released.")
        return
    call(session, "POST", f"{edit}:commit")
    print("Released; testers or users get it once Google's review passes.")


if __name__ == "__main__":
    main()
