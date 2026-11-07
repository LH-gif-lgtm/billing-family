# -*- coding: utf-8 -*-
"""R5 G0 protected asset baseline."""
from __future__ import annotations
import csv, hashlib, pathlib, datetime

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
LEGACY = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = BASE / "docs/trade-fusion/p3-closure-r5"


def sha(p):
    h = hashlib.sha256()
    with p.open("rb") as f:
        for c in iter(lambda: f.read(1 << 20), b""):
            h.update(c)
    return h.hexdigest()


def main():
    rows = []

    def add(p, cat):
        p = pathlib.Path(p)
        rows.append({"asset_id": f"A{len(rows)+1:04d}", "category": cat,
                     "path": str(p), "size": p.stat().st_size if p.exists() else "",
                     "mtime": datetime.datetime.fromtimestamp(p.stat().st_mtime).strftime("%Y-%m-%d %H:%M:%S") if p.exists() else "",
                     "sha256": sha(p) if p.exists() else "",
                     "protected": "YES", "exists": "YES" if p.exists() else "NO"})
    for rel in ("data/billing.db", "dist/Billing/data/billing.db",
                "dist/Billing/app/billing.jar", "release-personal/Billing/app/billing.jar",
                "dist/Billing/Billing.exe", "release-personal/Billing/Billing.exe"):
        add(BASE / rel, "PROTECTED_APP_OR_LEDGER")
    for p in sorted((BASE / "logs").glob("*")):
        if p.is_file():
            add(p, "ROOT_LOG")
    for p in sorted(LEGACY.rglob("*")):
        if p.is_file() and "legacy-re" not in p.parts and ".mimosa" not in p.parts:
            add(p, "LEGACY_ORIGINAL")
    for root in ("p3-closure-r3", "p3-closure-r4"):
        for p in sorted((BASE / "docs/trade-fusion" / root).rglob("*")):
            if p.is_file():
                add(p, root.upper() + "_DELIVERABLE_OR_EVIDENCE")
    with (OUT / "R5_PROTECTED_ASSET_BASELINE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader(); w.writerows(rows)
    print("rows", len(rows))


if __name__ == "__main__":
    main()
