# -*- coding: utf-8 -*-
"""R4 database invariants and independent reconciliation evidence."""
from __future__ import annotations
import csv, json, pathlib, sqlite3
from decimal import Decimal

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
ST = BASE / "target" / "r4-staging" / "db" / "staging.db"
AUD = BASE / "target" / "r4-staging" / "db" / "staging_audit.db"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"


def d(v):
    return Decimal(str(v or 0)).quantize(Decimal("0.01"))


def main():
    c = sqlite3.connect(ST)
    a = sqlite3.connect(AUD)
    inv = {}
    inv["fk_check"] = c.execute("PRAGMA foreign_key_check").fetchall()
    inv["stock_negative"] = c.execute(
        "SELECT COUNT(*) FROM biz_stock_balance WHERE quantity_scaled < 0").fetchone()[0]
    inv["stock_qty_scaled"] = c.execute(
        "SELECT IFNULL(SUM(quantity_scaled),0) FROM biz_stock_balance").fetchone()[0]
    inv["stock_net_minor"] = c.execute(
        "SELECT IFNULL(SUM(CASE WHEN direction='IN' THEN amount_minor ELSE -amount_minor END),0) "
        "FROM biz_stock_ledger").fetchone()[0]
    inv["documents"] = c.execute("SELECT COUNT(*) FROM biz_document").fetchone()[0]
    inv["lines"] = c.execute("SELECT COUNT(*) FROM biz_document_line").fetchone()[0]
    inv["stock_lines"] = c.execute("SELECT COUNT(*) FROM biz_stock_ledger").fetchone()[0]
    inv["cost_entries"] = c.execute("SELECT COUNT(*) FROM biz_cost_entry").fetchone()[0]
    inv["payments"] = c.execute("SELECT COUNT(*) FROM biz_payment").fetchone()[0]
    inv["payment_minor"] = c.execute("SELECT IFNULL(SUM(amount_minor),0) FROM biz_payment").fetchone()[0]
    inv["disbursements"] = c.execute("SELECT COUNT(*) FROM biz_disbursement").fetchone()[0]
    inv["disbursement_minor"] = c.execute("SELECT IFNULL(SUM(amount_minor),0) FROM biz_disbursement").fetchone()[0]
    inv["receivable_balance_minor"] = c.execute("SELECT IFNULL(SUM(balance_minor),0) FROM biz_receivable").fetchone()[0]
    inv["payable_balance_minor"] = c.execute("SELECT IFNULL(SUM(balance_minor),0) FROM biz_payable").fetchone()[0]
    inv["vouchers"] = c.execute("SELECT COUNT(*) FROM biz_voucher").fetchone()[0]
    inv["duplicate_source_pk"] = a.execute(
        "SELECT COUNT(*) FROM (SELECT 1 FROM source_record GROUP BY "
        "source_database_id,source_table,source_pk HAVING COUNT(*)>1)").fetchone()[0]
    inv["source_records"] = a.execute("SELECT COUNT(*) FROM source_record").fetchone()[0]
    inv["source_exceptions"] = a.execute("SELECT COUNT(*) FROM exception").fetchone()[0]
    # reconciliation totals from allocation
    ar = list(csv.DictReader((OUT / "R4_C_AR_ALLOCATION.csv").open(encoding="utf-8-sig")))
    ap = list(csv.DictReader((OUT / "R4_C_AP_ALLOCATION.csv").open(encoding="utf-8-sig")))
    inv["ar_25_unpaid_minor"] = int(sum(d(r["unpaid"]) for r in ar if r["db"] == "25") * 100)
    inv["ar_23_unpaid_minor"] = int(sum(d(r["unpaid"]) for r in ar if r["db"] == "23") * 100)
    inv["ap_25_unpaid_minor"] = int(sum(d(r["unpaid"]) for r in ap if r["db"] == "25") * 100)
    inv["ap_23_unpaid_minor"] = int(sum(d(r["unpaid"]) for r in ap if r["db"] == "23") * 100)
    # invariants
    checks = [
        {"id": "I01", "name": "库存净数量=162", "expected": 1620000,
         "actual": inv["stock_qty_scaled"], "status": "PASS" if inv["stock_qty_scaled"] == 1620000 else "FAIL"},
        {"id": "I02", "name": "库存净金额=1,741.74", "expected": 174174,
         "actual": inv["stock_net_minor"], "status": "PASS" if inv["stock_net_minor"] == 174174 else "FAIL"},
        {"id": "I03", "name": "无负库存", "expected": 0, "actual": inv["stock_negative"],
         "status": "PASS" if inv["stock_negative"] == 0 else "FAIL"},
        {"id": "I04", "name": "库存流水=成本分录", "expected": inv["stock_lines"],
         "actual": inv["cost_entries"], "status": "PASS" if inv["stock_lines"] == inv["cost_entries"] else "FAIL"},
        {"id": "I05", "name": "单据行=3,404", "expected": 3404, "actual": inv["lines"],
         "status": "PASS" if inv["lines"] == 3404 else "FAIL"},
        {"id": "I06", "name": "收款=935,707.90", "expected": 93570790,
         "actual": inv["payment_minor"], "status": "PASS" if inv["payment_minor"] == 93570790 else "FAIL"},
        {"id": "I07", "name": "付款=2,164.50", "expected": 216450,
         "actual": inv["disbursement_minor"], "status": "PASS" if inv["disbursement_minor"] == 216450 else "FAIL"},
        {"id": "I08", "name": "25 AR=27,685.00", "expected": 2768500,
         "actual": inv["ar_25_unpaid_minor"], "status": "PASS" if inv["ar_25_unpaid_minor"] == 2768500 else "FAIL"},
        {"id": "I09", "name": "23 AR 净额=0（未收/多收各225）", "expected": 0,
         "actual": inv["ar_23_unpaid_minor"] - 22500,
         "status": "PASS" if inv["ar_23_unpaid_minor"] == 22500 else "FAIL"},
        {"id": "I10", "name": "25 AP=330,478.70", "expected": 33047870,
         "actual": inv["ap_25_unpaid_minor"], "status": "PASS" if inv["ap_25_unpaid_minor"] == 33047870 else "FAIL"},
        {"id": "I11", "name": "23 AP=296,764.50", "expected": 29676450,
         "actual": inv["ap_23_unpaid_minor"], "status": "PASS" if inv["ap_23_unpaid_minor"] == 29676450 else "FAIL"},
        {"id": "I12", "name": "重复来源主键=0", "expected": 0, "actual": inv["duplicate_source_pk"],
         "status": "PASS" if inv["duplicate_source_pk"] == 0 else "FAIL"},
        {"id": "I13", "name": "外键检查=无错误", "expected": 0, "actual": len(inv["fk_check"]),
         "status": "PASS" if len(inv["fk_check"]) == 0 else "FAIL"},
        {"id": "I14", "name": "历史凭证=0（不伪造）", "expected": 0, "actual": inv["vouchers"],
         "status": "PASS" if inv["vouchers"] == 0 else "FAIL"},
    ]
    with (OUT / "R4_DATABASE_INVARIANTS.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(checks[0])); w.writeheader(); w.writerows(checks)
    (OUT / "R4_INDEPENDENT_RECONCILIATION_DATA.json").write_text(
        json.dumps({"raw": inv, "checks": checks}, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({"checks": checks, "fk": len(inv["fk_check"])}, ensure_ascii=False, indent=2))
    c.close(); a.close()


if __name__ == "__main__":
    main()
