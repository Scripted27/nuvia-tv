#!/usr/bin/env python3
"""Protected-coordinate security gate.

Fails closed unless every protected coordinate is present in the Gradle
verification metadata at exactly its reviewed fixed version (the three
Bouncy Castle coordinates therefore stay aligned), no known vulnerable
version is present, and the public OSV API reports no advisory for any of
the 8 protected coordinates at the fixed version. Only Maven coordinates
are sent to OSV; no source code and no secret is transmitted.
"""
import argparse
import json
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

# coordinate -> (known vulnerable versions, reviewed fixed version)
PROTECTED = {
    "org.bouncycastle:bcprov-jdk18on": ({"1.80.2"}, "1.85"),
    "org.bouncycastle:bcpkix-jdk18on": ({"1.80.2"}, "1.85"),
    "org.bouncycastle:bcutil-jdk18on": ({"1.80.2"}, "1.85"),
    "org.bitbucket.b_c:jose4j": ({"0.9.5"}, "0.9.6"),
    "org.jdom:jdom2": ({"2.0.6"}, "2.0.6.1"),
    "com.google.guava:guava": ({"33.4.0-jre"}, "33.7.2-jre"),
    "org.apache.commons:commons-lang3": ({"3.16.0"}, "3.18.0"),
    "org.apache.httpcomponents:httpclient": ({"4.5.6"}, "4.5.14"),
}


def osv_vulns(coordinate, version):
    payload = json.dumps({
        "package": {"ecosystem": "Maven", "name": coordinate},
        "version": version,
    }).encode()
    request = urllib.request.Request(
        "https://api.osv.dev/v1/query",
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        body = json.load(response)
    # OSV documents an empty object for a package/version with no advisories.
    # An error object, null, malformed advisory list or partial record is not
    # equivalent to that successful response. Never treat it as a clean scan.
    if not isinstance(body, dict) or set(body) - {"vulns"}:
        raise SystemExit(
            f"Invalid OSV response for {coordinate}:{version}: "
            "refusing false success")
    vulns = body.get("vulns", [])
    if not isinstance(vulns, list) or any(
        not isinstance(v, dict)
        or not isinstance(v.get("id"), str) or not v["id"].strip()
        or ("aliases" in v and (
            not isinstance(v["aliases"], list)
            or any(not isinstance(a, str) for a in v["aliases"])
        ))
        for v in vulns
    ):
        raise SystemExit(
            f"Invalid OSV advisory list for {coordinate}:{version}")
    return vulns


def validate_protected(found, online=True):
    """found: coordinate -> set of versions present.

    Returns (verified, findings) where verified is the sorted list of
    (coordinate, fixed version) pairs present at the exact fixed version.
    """
    findings = []
    verified = []
    for coordinate, (vulnerable, fixed) in sorted(PROTECTED.items()):
        versions = found.get(coordinate, set())
        if not versions:
            findings.append(
                f"{coordinate} missing, required exactly {fixed}")
            continue
        for version in sorted(versions):
            if version in vulnerable:
                findings.append(
                    f"{coordinate}:{version} known vulnerable, "
                    f"fixed in {fixed}")
            elif version != fixed:
                findings.append(
                    f"{coordinate}:{version} not the reviewed fixed "
                    f"version {fixed}")
        if versions == {fixed}:
            verified.append((coordinate, fixed))
            if online:
                for vuln in osv_vulns(coordinate, fixed):
                    if not isinstance(vuln, dict):
                        findings.append(
                            f"{coordinate}:{fixed} invalid OSV advisory")
                        continue
                    aliases = ",".join(vuln.get("aliases") or [])
                    findings.append(
                        f"{coordinate}:{fixed} {vuln.get('id')} {aliases}")
    return verified, findings


def check_metadata(path, online=True):
    root = ET.parse(path).getroot()
    components = [
        c for c in root.iter()
        if c.tag.rsplit("}", 1)[-1] == "component"
    ]
    if not components:
        raise SystemExit("No components in metadata: refusing false success")
    found = {}
    for component in components:
        coordinate = f"{component.get('group')}:{component.get('name')}"
        if coordinate in PROTECTED:
            found.setdefault(coordinate, set()).add(component.get("version"))
    verified, findings = validate_protected(found, online=online)
    return len(components), verified, findings


def check_osv_report(path, online=False):
    report = json.loads(Path(path).read_text(encoding="utf-8"))
    if not isinstance(report, dict) or not isinstance(
            report.get("results"), list):
        raise SystemExit("Invalid OSV-Scanner report format")
    scanned = 0
    findings = []
    found = {}
    for result in report["results"]:
        for package in result.get("packages") or []:
            scanned += 1
            details = package.get("package") or {}
            name = details.get("name")
            if name in PROTECTED:
                found.setdefault(name, set()).add(details.get("version"))
            for vuln in package.get("vulnerabilities") or []:
                findings.append(
                    f"{name}:{details.get('version')} {vuln.get('id')}")
    if scanned == 0:
        raise SystemExit("No packages scanned: refusing false success")
    verified, protected_findings = validate_protected(found, online=online)
    return scanned, verified, protected_findings + findings


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--metadata", default="gradle/verification-metadata.xml")
    parser.add_argument("--osv-report")
    parser.add_argument("--offline", action="store_true",
                        help="exact-version and known-vulnerable checks only, "
                             "no OSV query")
    args = parser.parse_args()
    if args.osv_report:
        examined, verified, findings = check_osv_report(
            args.osv_report, online=not args.offline)
        examined_label = "packages in OSV report"
    else:
        if not Path(args.metadata).is_file():
            raise SystemExit(f"Metadata missing: {args.metadata}")
        examined, verified, findings = check_metadata(
            args.metadata, online=not args.offline)
        examined_label = "metadata components examined for presence"
    for coordinate, version in verified:
        print(f"protected {coordinate}:{version}")
    if findings:
        for finding in findings:
            print(f"VULNERABLE: {finding}")
        return 1
    if len(verified) != len(PROTECTED):
        print(f"FAIL: only {len(verified)} of {len(PROTECTED)} protected "
              "coordinates verified")
        return 1
    osv_label = ("OSV queried for the 8 protected coordinates"
                 if not args.offline else "OSV not queried (offline)")
    scan_result = ("no reported vulnerabilities" if not args.offline
                   else "known-vulnerable version checks only")
    print(f"PASS: {len(PROTECTED)} protected coordinates verified at exact fixed versions, "
          f"{scan_result}; {examined} {examined_label}; {osv_label}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
