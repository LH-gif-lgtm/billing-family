# -*- coding: utf-8 -*-
"""R4-F backup/restore, integrity and fault-injection evidence."""
from __future__ import annotations
import hashlib, json, pathlib, shutil, sqlite3, os, stat

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
ST = BASE / "target" / "r4-staging"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"
DB = ST / "db" / "staging.db"
AUD = ST / "db" / "staging_audit.db"
BACK = ST / "backup"
REST = ST / "restore"
FAIL = ST / "fail"


def sha(p):
    h = hashlib.sha256()
    with p.open("rb") as f:
        for c in iter(lambda: f.read(1 << 20), b""):
            h.update(c)
    return h.hexdigest()


def stats(p):
    c = sqlite3.connect(p)
    out = {"integrity": c.execute("PRAGMA integrity_check").fetchone()[0],
           "tables": c.execute("SELECT COUNT(*) FROM sqlite_master WHERE type='table'").fetchone()[0]}
    out["biz_document"] = c.execute("SELECT COUNT(*) FROM biz_document").fetchone()[0]
    out["biz_document_line"] = c.execute("SELECT COUNT(*) FROM biz_document_line").fetchone()[0]
    out["biz_stock_ledger"] = c.execute("SELECT COUNT(*) FROM biz_stock_ledger").fetchone()[0]
    out["biz_payment"] = c.execute("SELECT COUNT(*) FROM biz_payment").fetchone()[0]
    out["biz_disbursement"] = c.execute("SELECT COUNT(*) FROM biz_disbursement").fetchone()[0]
    out["biz_payable"] = c.execute("SELECT COUNT(*) FROM biz_payable").fetchone()[0]
    out["biz_receivable"] = c.execute("SELECT COUNT(*) FROM biz_receivable").fetchone()[0]
    out["stock_qty"] = c.execute(
        "SELECT IFNULL(SUM(quantity_scaled),0) FROM biz_stock_balance").fetchone()[0]
    c.close()
    return out


def main():
    for p in (BACK, REST, FAIL):
        p.mkdir(parents=True, exist_ok=True)
    shutil.copy2(DB, BACK / "staging-backup.db")
    shutil.copy2(AUD, BACK / "staging_audit-backup.db")
    b = BACK / "staging-backup.db"
    shutil.copy2(b, REST / "staging.db")
    r = REST / "staging.db"
    result = {
        "source_sha": sha(DB), "backup_sha": sha(b), "restore_sha": sha(r),
        "backup_matches_source": sha(DB) == sha(b),
        "restore_matches_backup": sha(b) == sha(r),
        "source_stats": stats(DB), "backup_stats": stats(b), "restore_stats": stats(r),
    }
    bad = BACK / "corrupt-backup.db"
    shutil.copyfile(b, bad)
    os.chmod(bad, stat.S_IWRITE)
    data = bytearray(bad.read_bytes())
    data[len(data) // 2] ^= 0xFF
    bad.write_bytes(data)
    try:
        c = sqlite3.connect(bad)
        corrupt_integrity = c.execute("PRAGMA integrity_check").fetchone()[0]
        c.close()
    except Exception as e:
        corrupt_integrity = "OPEN_FAILED:" + type(e).__name__
    result["corrupt_backup_integrity"] = corrupt_integrity
    result["corrupt_detected"] = corrupt_integrity != "ok"

    testdb = FAIL / "fk-test.db"
    shutil.copy2(DB, testdb)
    c = sqlite3.connect(testdb)
    c.execute("PRAGMA foreign_keys=ON")
    try:
        c.execute("INSERT INTO biz_document_line(document_id,line_no,sku_id,unit_id,"
                  "conversion_numerator,conversion_denominator,quantity_scaled,"
                  "unit_price_scaled,amount_minor,tax_rate_bp,created_at) "
                  "VALUES(999999,1,999999,1,1,1,10000,100,100,0,'2026-01-01 00:00:00')")
        fk = "NOT_REJECTED"
    except Exception as e:
        fk = "REJECTED:" + type(e).__name__
    c.rollback()
    c.close()
    result["fk_missing"] = fk

    testdb2 = FAIL / "amount-test.db"
    shutil.copy2(DB, testdb2)
    c = sqlite3.connect(testdb2)
    try:
        c.execute("INSERT INTO biz_document(total_amount_minor,total_quantity_scaled,"
                  "document_no,document_type,document_subtype,status,document_date,"
                  "operator_id,created_at,updated_at) VALUES(-1,0,'X','SALE','SALE',"
                  "'DRAFT','2026-01-01',1,'2026-01-01 00:00:00','2026-01-01 00:00:00')")
        amt = "NOT_REJECTED"
    except Exception as e:
        amt = "REJECTED:" + type(e).__name__
    c.rollback()
    c.close()
    result["negative_amount"] = amt

    a = sqlite3.connect(AUD)
    result["source_records"] = a.execute("SELECT COUNT(*) FROM source_record").fetchone()[0]
    result["duplicate_source_pk"] = a.execute(
        "SELECT COUNT(*) FROM (SELECT 1 FROM source_record GROUP BY "
        "source_database_id,source_table,source_pk HAVING COUNT(*)>1)").fetchone()[0]
    a.close()

    (OUT / "R4_F_BACKUP_RESTORE_DATA.json").write_text(
        json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2)[:1200])


if __name__ == "__main__":
    main()
