#!/usr/bin/env python3
"""Fail closed on unresolved Gradle graphs and OSV response errors.

Uses selected versions, not requested versions or inactive verification metadata.
Reports graph provenance separately; never claims APK contents from Gradle output.
"""
import argparse
import json
import re
import urllib.request
from pathlib import Path

TREE = re.compile(r"^\s*(?:\|    |     )*(?:\+---|\\---)\s+(.*)$")
COORD = re.compile(r"^[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+$")
VERSION = re.compile(r"^[A-Za-z0-9_.+-]+$")


def parse_graph(text):
    found = set()
    for line in text.splitlines():
        match = TREE.match(line)
        if not match:
            continue
        dep = match[1]
        if " FAILED" in dep or "(n)" in dep:
            raise ValueError(f"Unresolved dependency: {dep}")
        if " (c)" in dep:  # Gradle constraint alone does not select a module.
            continue
        dep = re.sub(r"\s+\(\*\)$", "", dep).strip()
        if dep.startswith("project "):
            continue
        requested, sep, resolved = dep.partition(" -> ")
        if sep and resolved.startswith("project "):
            continue
        if ":" in resolved and sep:
            selected = resolved
        elif sep:
            selected = ":".join(requested.split(":")[:2]) + ":" + resolved
        else:
            selected = requested
        name, colon, version = selected.rpartition(":")
        if (not colon or not COORD.fullmatch(name) or not VERSION.fullmatch(version)
                or version.endswith("+") or version.startswith("latest.")):
            raise ValueError(f"Unrecognized selected Maven coordinate: {dep}")
        found.add((name, version))
    if not found:
        raise ValueError("No selected Maven components in graph")
    return found


def scan_batch(items):
    payload = json.dumps({"queries": [{"package": {"name": name, "ecosystem": "Maven"}, "version": version} for name, version in items]}).encode()
    request = urllib.request.Request("https://api.osv.dev/v1/querybatch", data=payload, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        data = json.load(response)
    results = data.get("results") if isinstance(data, dict) else None
    if not isinstance(results, list) or len(results) != len(items) or set(data) != {"results"}:
        raise ValueError("Invalid, incomplete or unexpected OSV batch response")
    findings = []
    for (name, version), result in zip(items, results, strict=True):
        if not isinstance(result, dict) or set(result) - {"vulns"}:
            raise ValueError("Invalid OSV result")
        vulns = result.get("vulns", [])
        if not isinstance(vulns, list):
            raise ValueError("Invalid OSV advisory list")
        for v in vulns:
            if not isinstance(v, dict) or not isinstance(v.get("id"), str) or not v["id"]:
                raise ValueError("Invalid OSV advisory")
            findings.append({"coordinate": name, "version": version, "advisory": v["id"]})
    return findings


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--graph", action="append", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    graphs = {str(path): parse_graph(path.read_text(encoding="utf-8")) for path in args.graph}
    items = sorted(set.union(*graphs.values()))
    findings = []
    for offset in range(0, len(items), 100):
        findings.extend(scan_batch(items[offset:offset + 100]))
    report = {"graphs": {name: len(coords) for name, coords in graphs.items()}, "selected": len(items), "findings": findings}
    args.report.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))
    return int(bool(findings))


if __name__ == "__main__":
    raise SystemExit(main())
