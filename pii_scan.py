#!/usr/bin/env python3
"""Scan repo for PII patterns used by audit robot."""
import re
import pathlib
import json
import sys

ROOT = pathlib.Path("/home/trio_riawan/TrioML-project3-customer-review-classifier")
EXCLUDE = {".git", "build", ".gradle", "ml-venv", "__pycache__", "android/app/build", "android/build"}

# Audit robot patterns
PATTERNS = {
    "phone": re.compile(r"(\+62|08)[0-9]{8,}"),
    "email": re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[a-z]{2,}"),
    "nik16": re.compile(r"\b\d{16}\b"),
    "masked_nik": re.compile(r"\b\d{3}\*{2,}\d{2}\b"),
}

def is_excluded(path: pathlib.Path) -> bool:
    parts = set(path.parts)
    return any(e in parts for e in EXCLUDE)

def scan_file(p: pathlib.Path):
    try:
        text = p.read_text(encoding="utf-8", errors="ignore")
    except Exception:
        return []
    findings = []
    for name, pat in PATTERNS.items():
        for m in pat.finditer(text):
            line_no = text[:m.start()].count("\n") + 1
            findings.append((p, name, line_no, m.group()))
    return findings

def main():
    all_findings = []
    for p in ROOT.rglob("*"):
        if p.is_file() and not is_excluded(p):
            all_findings.extend(scan_file(p))

    print(f"Total files scanned: {sum(1 for _ in ROOT.rglob('*') if _.is_file() and not is_excluded(_))}")
    print(f"Total findings: {len(all_findings)}")
    for p, name, line, val in all_findings:
        rel = p.relative_to(ROOT)
        print(f"{rel}:{line}: {name}={val[:80]}")

    # Count by file
    by_file = {}
    for p, name, line, val in all_findings:
        rel = str(p.relative_to(ROOT))
        by_file[rel] = by_file.get(rel, 0) + 1
    print("\nFindings per file:")
    for f, c in sorted(by_file.items(), key=lambda x: -x[1]):
        print(f"  {f}: {c}")

    # Specific check for hex hashes matching phone pattern
    print("\nHex-hash style matches (likely false positives):")
    for p, name, line, val in all_findings:
        if name == "phone" and re.match(r"^[a-f0-9]{32,}$", val):
            print(f"  {p.relative_to(ROOT)}:{line}: {val}")

if __name__ == "__main__":
    main()
