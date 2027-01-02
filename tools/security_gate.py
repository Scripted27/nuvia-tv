#!/usr/bin/env python3
"""NUV-SEC-001 security gate.

Fails closed: zero scanned packages, a known vulnerable version, or any
OSV advisory for a protected coordinate at its resolved version exits
non-zero. Only Maven coordinates are sent to the public OSV API; no source
code and no secret is transmitted.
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
        return json.load(response).get("vulns", [])


def check_metadata(path, online=True):
    root = ET.parse(path).getroot()
    components = [
        c for c in root.iter()
        if c.tag.rsplit("}", 1)[-1] == "component"
    ]
    if not components:
        raise SystemExit("No components scanned: refusing false success")
    findings = []
    seen = set()
    for component in components:
        coordinate = f"{component.get('group')}:{component.get('name')}"
        version = component.get("version")
        if coordinate not in PROTECTED or (coordinate, version) in seen:
            continue
        seen.add((coordinate, version))
        vulnerable, fixed = PROTECTED[coordinate]
        if version in vulnerable:
            findings.append(
                f"{coordinate}:{version} known vulnerable, fixed in {fixed}")
            continue
        if online:
            for vuln in osv_vulns(coordinate, version):
                aliases = ",".join(vuln.get("aliases", []))
                findings.append(
                    f"{coordinate}:{version} {vuln.get('id')} {aliases}")
    if not seen:
        raise SystemExit(
            "No protected coordinate scanned: refusing false success")
    return len(components), sorted(seen), findings


def check_osv_report(path):
    report = json.loads(Path(path).read_text(encoding="utf-8"))
    if not isinstance(report, dict) or not isinstance(
            report.get("results"), list):
        raise SystemExit("Invalid OSV-Scanner report format")
    scanned = 0
    findings = []
    for result in report["results"]:
        for package in result.get("packages", []):
            scanned += 1
            details = package.get("package", {})
            for vuln in package.get("vulnerabilities", []):
                findings.append(
                    f"{details.get('name')}:{details.get('version')} "
                    f"{vuln.get('id')}")
    if scanned == 0:
        raise SystemExit("No packages scanned: refusing false success")
    return scanned, [], findings


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--metadata", default="gradle/verification-metadata.xml")
    parser.add_argument("--osv-report")
    parser.add_argument("--offline", action="store_true",
                        help="known-vulnerable check only, no OSV query")
    args = parser.parse_args()
    if args.osv_report:
        scanned, seen, findings = check_osv_report(args.osv_report)
    else:
        if not Path(args.metadata).is_file():
            raise SystemExit(f"Metadata missing: {args.metadata}")
        scanned, seen, findings = check_metadata(
            args.metadata, online=not args.offline)
    for coordinate, version in seen:
        print(f"protected {coordinate}:{version}")
    if findings:
        for finding in findings:
            print(f"VULNERABLE: {finding}")
        return 1
    print(f"PASS: {scanned} components scanned, "
          "no reported vulnerabilities on protected coordinates")
    return 0


if __name__ == "__main__":
    sys.exit(main())
