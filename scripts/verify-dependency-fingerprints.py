#!/usr/bin/env python3
"""Independent dependency fingerprint verification (NUV-LUM-013).

Reads gradle/verification-metadata.xml and, for every pinned artifact,
re-checks its SHA-256 against the official repositories only:
Google Maven, Maven Central and the Gradle Plugin Portal.
Kotlin plugin markers are restricted to the Plugin Portal, matching the
exclusiveContent provenance rule in settings.gradle.kts.
Fails closed: any divergent or unverifiable artifact exits non-zero.
No signing secret is read or needed.
"""
import argparse
import concurrent.futures
import hashlib
import json
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

NS = {"v": "https://schema.gradle.org/dependency-verification"}
REPOS = [
    ("google-maven", "https://dl.google.com/android/maven2/"),
    ("maven-central", "https://repo.maven.apache.org/maven2/"),
    ("gradle-plugin-portal", "https://plugins.gradle.org/m2/"),
]
PORTAL_ONLY_GROUPS = {
    "org.jetbrains.kotlin.jvm",
    "org.jetbrains.kotlin.plugin.compose",
}
UA = {"User-Agent": "nuvia-dependency-verification"}


def fetch(url, timeout=30):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def fetch_hash(url, timeout=60):
    req = urllib.request.Request(url, headers=UA)
    digest = hashlib.sha256()
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        for chunk in iter(lambda: resp.read(1 << 16), b""):
            digest.update(chunk)
    return digest.hexdigest()


def exists(url, timeout=20):
    req = urllib.request.Request(url, headers=UA, method="HEAD")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status == 200
    except Exception:
        return False


def check(item):
    group, name, version, artifact, pinned = item
    # Gradle metadata records the resolved file name, which for
    # multiplatform variants differs from the repository file name
    # (e.g. animation.aar vs animation-android-1.13.1.aar). Try both,
    # as established by the LUM-010 independent verification.
    ext = artifact.rsplit(".", 1)[-1]
    filenames = [artifact]
    alternate = f"{name}-{version}.{ext}"
    if alternate not in filenames:
        filenames.append(alternate)
    repos = REPOS
    if group in PORTAL_ONLY_GROUPS:
        repos = [r for r in REPOS if r[0] == "gradle-plugin-portal"]
    divergent = []
    for source, base in repos:
     for filename in filenames:
        path = f"{group.replace('.', '/')}/{name}/{version}/{filename}"
        url = base + path
        official = None
        method = None
        for attempt in range(2):
            try:
                official = fetch(url + ".sha256").decode().strip().split()[0].lower()
                method = "official-sha256-file"
                break
            except Exception:
                official = None
        if official is None:
            for attempt in range(2):
                try:
                    official = fetch_hash(url)
                    method = "official-download-recalculated"
                    break
                except urllib.error.HTTPError as exc:
                    if exc.code == 404:
                        break
                    official = None
                except Exception:
                    official = None
        if official is None:
            continue
        if official == pinned:
            return {
                "group": group, "name": name, "version": version,
                "artifact": artifact, "pinned_sha256": pinned,
                "status": "confirmed", "source": source, "method": method,
                "publisher_signature_asc_available": exists(url + ".asc"),
                "divergent_sources": divergent,
            }
        divergent.append({"source": source, "official_sha256": official})
    status = "divergent" if divergent else "unverifiable"
    return {
        "group": group, "name": name, "version": version,
        "artifact": artifact, "pinned_sha256": pinned,
        "status": status, "source": None, "method": None,
        "publisher_signature_asc_available": False,
        "divergent_sources": divergent,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--metadata", default="gradle/verification-metadata.xml")
    parser.add_argument("--report", default="dependency-qualification-report.json")
    parser.add_argument("--expected-count", type=int, default=793)
    parser.add_argument("--workers", type=int, default=16)
    args = parser.parse_args()

    root = ET.parse(args.metadata).getroot()
    items = []
    for comp in root.findall(".//v:component", NS):
        for art in comp.findall("v:artifact", NS):
            sha = art.find("v:sha256", NS)
            items.append((
                comp.get("group"), comp.get("name"), comp.get("version"),
                art.get("name"),
                sha.get("value").lower() if sha is not None else None,
            ))
    missing = [i for i in items if not i[4]]
    with concurrent.futures.ThreadPoolExecutor(args.workers) as pool:
        results = list(pool.map(check, items))
    confirmed = [r for r in results if r["status"] == "confirmed"]
    divergent = [r for r in results if r["status"] == "divergent"]
    unverifiable = [r for r in results if r["status"] == "unverifiable"]
    report = {
        "metadata_file": args.metadata,
        "metadata_sha256": hashlib.sha256(Path(args.metadata).read_bytes()).hexdigest(),
        "components": len({(i[0], i[1], i[2]) for i in items}),
        "artifacts_total": len(items),
        "expected_count": args.expected_count,
        "confirmed": len(confirmed),
        "divergent": len(divergent),
        "unverifiable": len(unverifiable),
        "missing_pinned_sha256": len(missing),
        "publisher_signature_asc_available": sum(
            1 for r in confirmed if r["publisher_signature_asc_available"]),
        "by_source": {
            src: sum(1 for r in confirmed if r["source"] == src)
            for src, _ in REPOS
        },
        "failures": divergent + unverifiable,
        "results": results,
    }
    Path(args.report).write_text(json.dumps(report, indent=1) + "\n")
    print(
        f"artifacts={len(items)} confirmed={len(confirmed)} "
        f"divergent={len(divergent)} unverifiable={len(unverifiable)} "
        f"asc_available={report['publisher_signature_asc_available']}"
    )
    for failure in report["failures"]:
        print("FAIL", failure["status"], failure["group"],
              failure["name"], failure["version"], failure["artifact"],
              file=sys.stderr)
    if len(items) != args.expected_count or missing or divergent or unverifiable:
        print("Dependency qualification FAILED (fail-closed)", file=sys.stderr)
        return 1
    print("Dependency qualification PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
