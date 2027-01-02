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
import re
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
    repos = [r for r in REPOS if (r[0] == "gradle-plugin-portal") == (group in PORTAL_ONLY_GROUPS)]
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
                if not re.fullmatch(r"[0-9a-f]{64}", official):
                    raise ValueError("Malformed official SHA-256")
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
            if divergent:
                break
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


def read_pins(root):
    """Review the checksum + strict PGP policy before any network access.

    NUV-SEC-001 reviewed policy: SHA-256 for every artifact, PGP
    signatures verified only for 18 publisher-provenance keys
    restricted by group, 35 keyserver-only keys ignored by long key
    id (checksum mandatory), key servers disabled, armored keyring,
    and no trusted-artifacts exemption of any kind.
    """
    tag = lambda name: "{" + NS["v"] + "}" + name
    if root.tag != tag("verification-metadata") or [n.tag for n in root] != [
            tag("configuration"), tag("components")]:
        raise ValueError("Unexpected verification metadata layout")
    config, components = root
    if [n.tag for n in config] != [
            tag("verify-metadata"), tag("verify-signatures"),
            tag("keyring-format"), tag("key-servers"),
            tag("ignored-keys"), tag("trusted-keys")]:
        raise ValueError("Unreviewed verification policy or trust exception")
    verify_metadata, verify_signatures, keyring_format, key_servers, \
        ignored_keys, trusted_keys = config
    if ((verify_metadata.text or "").strip() != "true"
            or (verify_signatures.text or "").strip() != "true"
            or (keyring_format.text or "").strip() != "armored"
            or key_servers.get("enabled") != "false" or len(key_servers)):
        raise ValueError("Unreviewed verification policy or trust exception")
    ignored_ids = []
    for node in ignored_keys:
        key_id = node.get("id", "")
        if (node.tag != tag("ignored-key") or len(node)
                or not re.fullmatch(r"[0-9A-F]{16}", key_id)
                or "keyserver-only" not in node.get("reason", "")):
            raise ValueError("Unreviewed ignored key")
        ignored_ids.append(key_id)
    trusted_ids = []
    j2objc_key = "C3259D20DAEC4ACE6D57CC83340B090F727518D8"
    for node in trusted_keys:
        key_id = node.get("id", "")
        if (node.tag != tag("trusted-key")
                or not re.fullmatch(r"[0-9A-F]{40}", key_id)
                or "official:" not in node.get("reason", "")
                or not len(node)
                or any(child.tag != tag("trusting") or len(child)
                       or (child.attrib != {"group": "com.google.j2objc", "name": "j2objc-annotations", "version": "3.1"}
                           if key_id == j2objc_key else set(child.attrib) != {"group"})
                       or not re.fullmatch(
                           r"[A-Za-z0-9_.-]+", child.get("group", ""))
                       for child in node)):
            raise ValueError("Unreviewed trusted key")
        trusted_ids.append(key_id)
    if (len(ignored_ids) != 35 or len(set(ignored_ids)) != 35
            or len(trusted_ids) != 18 or len(set(trusted_ids)) != 18 or j2objc_key not in trusted_ids
            or set(ignored_ids) & {key_id[-16:] for key_id in trusted_ids}):
        raise ValueError("Unreviewed PGP key scope")
    items = []
    seen = set()
    scoped_jdom = set()
    for comp in components:
        coord = tuple(comp.get(key, "") for key in ("group", "name", "version"))
        if comp.tag != tag("component") or not len(comp) or coord in seen:
            raise ValueError("Invalid or duplicate component")
        seen.add(coord)
        names = set()
        for art in comp:
            name = art.get("name", "")
            if art.tag != tag("artifact") or name in names:
                raise ValueError("Invalid or duplicate artifact")
            names.add(name)
            if any(not re.fullmatch(r"[A-Za-z0-9_+-][A-Za-z0-9_.+-]*", part)
                   or ".." in part for part in (*coord, name)):
                raise ValueError("Invalid Maven path segment")
            if len(art) == 2:
                # Explicit historical exception: only these two exact artifacts,
                # no global trust, no additional digest, no other signer.
                ignored = art[1]
                if (coord != ("org.jdom", "jdom2", "2.0.6.1")
                        or name not in {"jdom2-2.0.6.1.jar", "jdom2-2.0.6.1.pom"}
                        or ignored.tag != tag("ignored-keys") or len(ignored) != 1
                        or ignored[0].tag != tag("ignored-key") or len(ignored[0])
                        or ignored[0].get("id") != "59A7C2A1BD98C013"
                        or "keyserver-only historical" not in ignored[0].get("reason", "")):
                    raise ValueError("Unreviewed artifact-scoped exception")
                scoped_jdom.add(name)
            elif len(art) != 1:
                raise ValueError("Expected one SHA-256 without alternate trust entries")
            if art[0].tag != tag("sha256") or len(art[0]):
                raise ValueError("Expected SHA-256 without alternate digests")
            digest = art[0].get("value", "").lower()
            if not re.fullmatch(r"[0-9a-f]{64}", digest):
                raise ValueError("Invalid SHA-256 pin")
            items.append((*coord, name, digest))
    if scoped_jdom != {"jdom2-2.0.6.1.jar", "jdom2-2.0.6.1.pom"}:
        raise ValueError("Historical JDOM policy missing or altered")
    return items


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--metadata", default="gradle/verification-metadata.xml")
    parser.add_argument("--report", default="dependency-qualification-report.json")
    parser.add_argument("--expected-count", type=int, default=810)
    parser.add_argument("--workers", type=int, default=16)
    args = parser.parse_args()

    items = read_pins(ET.parse(args.metadata).getroot())
    if args.expected_count <= 0 or len(items) != args.expected_count:
        parser.error(f"unexpected artifact count: {len(items)}")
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
    if args.expected_count <= 0 or len(items) != args.expected_count or missing or divergent or unverifiable:
        print("Dependency qualification FAILED (fail-closed)", file=sys.stderr)
        return 1
    print("Dependency qualification PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
