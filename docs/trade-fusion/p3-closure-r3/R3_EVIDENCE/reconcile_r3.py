# -*- coding: utf-8 -*-
"""R3 reconciliation over staging audit + target. Read-only."""
from __future__ import annotations
import csv, sqlite3, json, pathlib
from decimal import Decimal
from collections import defaultdict

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
ST = BASE / "target" / "r3-staging"
OUT = BASE / "docs" / "trade-fusion" / "p3-closure-r3" / "R3_EVIDENCE"


def q(v):
    return Decimal(str(v or 0)).quantize(Decimal("0.01"))


def main():
    a = sqlite3.connect(ST / "staging_audit.db")
    t = sqlite3.connect(ST / "staging.db")
    rows = []
    for db, table, total in a.execute(
            "SELECT source_database_id,source_table,total FROM source_count "
            "WHERE batch_id=(SELECT batch_id FROM source_count ORDER BY batch_id DESC LIMIT 1) "
            "ORDER BY source_database_id,source_table"):
        counts = dict(a.execute(
            "SELECT status,COUNT(*) FROM source_record WHERE source_database_id=? "
            "AND source_table=? GROUP BY status", (db, table)).fetchall())
        processed = sum(counts.values())
        rows.append({"db": db, "table": table, "source_total": total,
                     "migrated": counts.get("MIGRATED", 0),
                     "deduped": counts.get("DEDUPED_MASTER", 0),
                     "excluded": counts.get("EXCLUDED", 0),
                     "exception": counts.get("EXCEPTION", 0),
                     "skipped": counts.get("SKIPPED_IDEMPOTENT", 0),
                     "processed": processed, "missing": total - processed,
                     "status": "PASS" if total == processed else "FAIL"})
    with (OUT / "R3_ZERO_LOSS_COUNTS.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader(); w.writerows(rows)

    sums = {}
    for label, sql in (
        ("purchase_line_amount", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_document_line l JOIN biz_document d ON d.id=l.document_id WHERE d.document_type='PURCHASE'"),
        ("sale_line_amount", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_document_line l JOIN biz_document d ON d.id=l.document_id WHERE d.document_type='SALE'"),
        ("stock_in_amount", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_stock_ledger WHERE direction='IN'"),
        ("stock_out_amount", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_stock_ledger WHERE direction='OUT'"),
        ("payment", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_payment"),
        ("disbursement", "SELECT IFNULL(SUM(amount_minor),0) FROM biz_disbursement"),
        ("payable_open", "SELECT IFNULL(SUM(balance_minor),0) FROM biz_payable"),
        ("receivable_open", "SELECT IFNULL(SUM(balance_minor),0) FROM biz_receivable"),
        ("stock_qty", "SELECT IFNULL(SUM(quantity_scaled),0) FROM biz_stock_balance"),
    ):
        sums[label] = int(t.execute(sql).fetchone()[0])
    (OUT / "R3_STAGING_TARGET_SUMS.json").write_text(json.dumps(sums, indent=2), encoding="utf-8")

    exceptions = []
    for r in a.execute("SELECT batch_id,source_database_id,source_table,source_pk,code,detail FROM exception ORDER BY id"):
        exceptions.append(dict(zip(("batch","db","table","pk","code","detail"), r)))
    with (OUT / "R3_MIGRATION_EXCEPTION_REGISTER.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["batch","db","table","pk","code","detail"])
        w.writeheader(); w.writerows(exceptions)

    print("counts", len(rows), "missing", sum(r["missing"] for r in rows))
    print("exceptions", len(exceptions))
    print("sums", sums)
    print("stock balances", t.execute("select count(*) from biz_stock_balance").fetchone()[0])
    print("negative balances", [r for r in exceptions if r["code"] == "NEGATIVE_BALANCE"])
    a.close(); t.close()


if __name__ == "__main__":
    main()
