# -*- coding: utf-8 -*-
"""Build R3 source, backup, account and attachment inventories."""
from __future__ import annotations
import csv, hashlib, pathlib

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3\R3_EVIDENCE")


def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


def category(p: pathlib.Path):
    s = str(p).lower()
    if p.suffix.lower() == ".mdb":
        return "ACCESS_DATABASE"
    if p.suffix.lower() == ".mjp":
        if "\\backupdata\\" in s:
            return "ACCESS_BACKUP_MJP"
        if "\\scriptfilename\\" in s:
            return "PATCH_MJP"
        return "LAYOUT_MJP"
    if p.suffix.lower() == ".xls":
        return "EXCEL_TEMPLATE_OR_EXAMPLE"
    if p.suffix.lower() == ".apt":
        return "REPORT_LAYOUT_APT"
    if p.suffix.lower() in (".exe", ".dll", ".ocx"):
        return "LEGACY_PROGRAM_BINARY"
    if p.suffix.lower() in (".avi", ".wav"):
        return "MEDIA_ASSET"
    return "OTHER_ORIGINAL"


def account_identity(p: pathlib.Path):
    s = str(p).lower()
    if "\\data\\25\\" in s:
        return "25"
    if "\\data\\23\\" in s:
        return "23"
    if "\\xg jmini\\" in s or "\\xgjmini\\" in s:
        return "XGJMini"
    if "\\accset" in s:
        return "AccSet"
    if "\\defaultdata\\" in s:
        return "TEMPLATE"
    return "UNKNOWN"


def main():
    files = sorted(p for p in ROOT.rglob("*") if p.is_file()
                    and "legacy-re" not in p.parts and ".mimosa" not in p.parts)
    mjp = {}
    with (OUT / "R3_MJP_OPEN_RESULTS.csv").open(encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            mjp[r["path"]] = r
    source = []
    for i, p in enumerate(files, 1):
        rel = p.relative_to(ROOT)
        cat = category(p)
        rel_s = str(rel)
        m = mjp.get(rel_s, {})
        source.append({
            "file_id": f"F{i:03d}", "original_path": rel_s, "filename": p.name,
            "extension": p.suffix.lower().lstrip("."), "size": p.stat().st_size,
            "sha256": sha(p), "category": cat,
            "detected_version": ("Jet4/Access" if cat.startswith("ACCESS") else
                                 "OLE/Excel97-2003" if cat == "EXCEL_TEMPLATE_OR_EXAMPLE" else
                                 "legacy binary" if cat == "LEGACY_PROGRAM_BINARY" else "UNKNOWN"),
            "data_scope": (f"{m.get('min_date','')}..{m.get('max_date','')}"
                           if m.get("min_date") else "UNKNOWN"),
            "account_identity": account_identity(p),
            "source_relationship":
                ("backup of 23" if "23(" in p.name and cat == "ACCESS_BACKUP_MJP" else
                 "backup of 25" if "25(" in p.name and cat == "ACCESS_BACKUP_MJP" else
                 "backup of XGJMini" if "XGJMINI" in p.name.upper() and cat == "ACCESS_BACKUP_MJP" else
                 "primary 23" if rel_s.lower().endswith("data\\23\\23.mdb") else
                 "primary 25" if rel_s.lower().endswith("data\\25\\25.mdb") else
                 "configuration/template/support file" if cat != "ACCESS_DATABASE" else "standalone"),
            "confidence": "VERIFIED_HASH" if cat.startswith("ACCESS") or cat in
                          ("EXCEL_TEMPLATE_OR_EXAMPLE", "REPORT_LAYOUT_APT") else "VERIFIED_HASH_ROLE_INFERRED",
        })
    with (OUT / "R3_SOURCE_INVENTORY.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(source[0]))
        w.writeheader(); w.writerows(source)

    backups = [r for r in source if r["category"] == "ACCESS_BACKUP_MJP"]
    with (OUT / "R3_BACKUP_LINEAGE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["file_id", "path", "size", "sha256",
                                          "account_identity", "backup_time",
                                          "data_min_date", "data_max_date",
                                          "tables", "apay_rows", "relationship", "status"])
        w.writeheader()
        for r in backups:
            m = mjp.get(r["original_path"], {})
            w.writerow({"file_id": r["file_id"], "path": r["original_path"],
                        "size": r["size"], "sha256": r["sha256"],
                        "account_identity": r["account_identity"],
                        "backup_time": r["filename"],
                        "data_min_date": m.get("min_date", ""),
                        "data_max_date": m.get("max_date", ""),
                        "tables": m.get("tables", ""), "apay_rows": m.get("apay_rows", ""),
                        "relationship": r["source_relationship"],
                        "status": "OPENED_READ_ONLY" if m else "NOT_OPENED"})

    with (OUT / "R3_ACCOUNT_SCOPE_MATRIX.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["account", "primary_path", "tables", "rows",
                                          "date_min", "date_max", "apay_rows",
                                          "role", "evidence", "status"])
        w.writeheader()
        for row in [
            {"account": "25", "primary_path": "DATA\\25\\25.mdb", "tables": 94, "rows": 12060,
             "date_min": "2025-01-01", "date_max": "2026-09-30", "apay_rows": 0,
             "role": "当前主营账套", "evidence": "AccSet name=25; data 2025-2026; 44 goods/106 clients",
             "status": "PRIMARY"},
            {"account": "23", "primary_path": "DATA\\23\\23.mdb", "tables": 94, "rows": 11924,
             "date_min": "2023-07-01", "date_max": "2024-12-31", "apay_rows": 6,
             "role": "前序历史账套（同日历连续）", "evidence": "AccSet name=李; 48 goods/88 clients; all included in 25",
             "status": "PREDECESSOR_STRONG"},
            {"account": "XGJMini", "primary_path": "DATA\\XGJMini\\XGJMini.mdb", "tables": 96, "rows": 4826,
             "date_min": "2009-12-31", "date_max": "2019-06-27", "apay_rows": 11,
             "role": "演示账套", "evidence": "AccSet accname=演示帐套, delflag=1", "status": "EXCLUDED_DEMO"},
            {"account": "AccSet", "primary_path": "DATA\\AccSet.mdb", "tables": 2, "rows": 3,
             "date_min": "", "date_max": "", "apay_rows": "",
             "role": "账套索引/配置", "evidence": "3 rows: XGJMini/23/25", "status": "CONFIG"},
        ]:
            w.writerow(row)

    att = [r for r in source if r["category"] in ("EXCEL_TEMPLATE_OR_EXAMPLE", "REPORT_LAYOUT_APT")]
    with (OUT / "R3_ATTACHMENT_INVENTORY.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["attachment_id", "path", "filename", "type",
                                          "size", "sha256", "role", "linked_business_object",
                                          "status"])
        w.writeheader()
        for i, r in enumerate(att, 1):
            role = "IMPORT_TEMPLATE_OR_EXAMPLE" if r["category"].startswith("EXCEL") else "REPORT_LAYOUT"
            w.writerow({"attachment_id": f"A{i:03d}", "path": r["original_path"],
                        "filename": r["filename"], "type": r["extension"],
                        "size": r["size"], "sha256": r["sha256"], "role": role,
                        "linked_business_object": "", "status": "UNLINKED"})

    with (OUT / "R3_ATTACHMENT_LINKAGE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["attachment_id", "path", "candidate_document",
                                          "candidate_voucher", "evidence", "confidence",
                                          "status"])
        w.writeheader()
        for i, r in enumerate(att, 1):
            w.writerow({"attachment_id": f"A{i:03d}", "path": r["original_path"],
                        "candidate_document": "", "candidate_voucher": "",
                        "evidence": "NO_DB_REFERENCE; B_goods_picture=0; CRM_ClientFiles=0",
                        "confidence": "UNKNOWN", "status": "UNLINKED"})
    print("source", len(source), "backups", len(backups), "attachments", len(att))


if __name__ == "__main__":
    main()
