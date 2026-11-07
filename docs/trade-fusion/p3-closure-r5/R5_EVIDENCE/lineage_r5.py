# -*- coding: utf-8 -*-
"""R5 target -> source lineage for all 24,361 staging rows."""
from __future__ import annotations
import csv, sqlite3, pathlib
from collections import defaultdict

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
DB = BASE / "target" / "r5-rehearsal" / "staging" / "db" / "staging.db"
AUD = BASE / "target" / "r5-rehearsal" / "staging" / "db" / "staging_audit.db"
OUT = BASE / "docs/trade-fusion/p3-closure-r5"


def main():
    a = sqlite3.connect(AUD)
    maps = defaultdict(dict)
    for db, t, pk, h, st, ent, tid in a.execute(
            "SELECT source_database_id,source_table,source_pk,source_hash,status,"
            "target_entity,target_id FROM source_record"):
        if tid and ent:
            maps[ent][int(tid)] = (db, t, pk, h)
    a.close()
    c = sqlite3.connect(DB)
    docs = {r[0]: r[1] for r in c.execute("SELECT id,business_event_id FROM biz_document")}
    event_doc = {v: k for k, v in docs.items() if v}
    out = []

    def emit(table, rows, idfn, source_fn, rule, reason, parent_fn=lambda r: ""):
        for r in rows:
            rid = idfn(r)
            src = source_fn(r)
            if src:
                db, st, pk, h = src
                out.append({"target_table": table, "target_record_id": str(rid),
                            "source_account": db, "source_table": st,
                            "source_primary_key": pk, "source_record_hash": h,
                            "parent_target_id": str(parent_fn(r)), "transformation_rule": rule,
                            "generation_reason": reason, "migration_batch": "R5-REHEARSAL",
                            "validation_status": "TRACEABLE"})
            else:
                out.append({"target_table": table, "target_record_id": str(rid),
                            "source_account": "", "source_table": "", "source_primary_key": "",
                            "source_record_hash": "", "parent_target_id": str(parent_fn(r)),
                            "transformation_rule": rule, "generation_reason": reason,
                            "migration_batch": "R5-REHEARSAL",
                            "validation_status": "DERIVED_NO_DIRECT_SOURCE"})

    rows = c.execute("SELECT * FROM biz_operator").fetchall()
    emit("biz_operator", rows, lambda r: r[0], lambda r: None, "SYSTEM_ACCOUNT", "migration system operator")
    rows = c.execute("SELECT * FROM biz_warehouse").fetchall()
    emit("biz_warehouse", rows, lambda r: r[0], lambda r: maps["biz_warehouse"].get(r[0]), "DIRECT", "warehouse")
    rows = c.execute("SELECT * FROM biz_unit").fetchall()
    emit("biz_unit", rows, lambda r: r[0], lambda r: None, "DERIVED", "unit from goods")
    rows = c.execute("SELECT * FROM biz_goods").fetchall()
    emit("biz_goods", rows, lambda r: r[0], lambda r: maps["biz_goods"].get(r[0]), "DIRECT", "goods master")
    rows = c.execute("SELECT * FROM biz_sku").fetchall()
    emit("biz_sku", rows, lambda r: r[0], lambda r: maps["biz_goods"].get(r[1]), "DERIVED_1TO1", "sku from legacy goods", lambda r: r[1])
    rows = c.execute("SELECT * FROM biz_sku_unit").fetchall()
    emit("biz_sku_unit", rows, lambda r: r[0], lambda r: maps["biz_goods"].get(c.execute("SELECT goods_id FROM biz_sku WHERE id=?", (r[1],)).fetchone()[0]), "DERIVED_BASE_UNIT", "base unit", lambda r: r[1])
    rows = c.execute("SELECT * FROM biz_party").fetchall()
    emit("biz_party", rows, lambda r: r[0], lambda r: maps["biz_party"].get(r[0]), "DIRECT", "party master")
    rows = c.execute("SELECT * FROM biz_party_role").fetchall()
    emit("biz_party_role", rows, lambda r: f"{r[0]}/{r[1]}", lambda r: maps["biz_party"].get(r[0]), "DERIVED_ROLE", "role from isclientorsup", lambda r: r[0])
    rows = c.execute("SELECT * FROM biz_fund_account").fetchall()
    emit("biz_fund_account", rows, lambda r: r[0], lambda r: maps["biz_fund_account"].get(r[0]), "DIRECT", "fund account")
    rows = c.execute("SELECT * FROM biz_document").fetchall()
    emit("biz_document", rows, lambda r: r[0], lambda r: maps["biz_document"].get(r[0]), "DIRECT", "purchase/sale head")
    rows = c.execute("SELECT * FROM biz_document_line").fetchall()
    emit("biz_document_line", rows, lambda r: r[0], lambda r: maps["biz_document_line"].get(r[0]), "DIRECT", "purchase/sale line", lambda r: r[1])
    rows = c.execute("SELECT * FROM biz_payable").fetchall()
    emit("biz_payable", rows, lambda r: r[0], lambda r: maps["biz_document"].get(r[1]), "DERIVED_FROM_DOCUMENT", "AP from purchase", lambda r: r[1])
    rows = c.execute("SELECT * FROM biz_receivable").fetchall()
    emit("biz_receivable", rows, lambda r: r[0], lambda r: maps["biz_document"].get(r[1]), "DERIVED_FROM_DOCUMENT", "AR from sale", lambda r: r[1])
    rows = c.execute("SELECT * FROM biz_business_event").fetchall()
    emit("biz_business_event", rows, lambda r: r[0], lambda r: maps["biz_document"].get(event_doc.get(r[0])), "DERIVED_EVENT", "event from document/line", lambda r: event_doc.get(r[0], ""))
    rows = c.execute("SELECT * FROM biz_stock_ledger").fetchall()
    emit("biz_stock_ledger", rows, lambda r: r[0], lambda r: maps["biz_document_line"].get(r[2]), "DERIVED_STOCK", "stock from document line", lambda r: r[2])
    rows = c.execute("SELECT * FROM biz_cost_entry").fetchall()
    emit("biz_cost_entry", rows, lambda r: r[0], lambda r: maps["biz_document_line"].get(r[2]), "DERIVED_COST", "cost from stock line", lambda r: r[2])
    rows = c.execute("SELECT * FROM biz_payment").fetchall()
    emit("biz_payment", rows, lambda r: r[0], lambda r: maps["biz_payment"].get(r[0]), "DIRECT", "customer receipt")
    rows = c.execute("SELECT * FROM biz_fund_ledger").fetchall()
    emit("biz_fund_ledger", rows, lambda r: r[0], lambda r: maps["biz_payment"].get(r[4]), "DERIVED_FUND", "fund ledger from payment", lambda r: r[3])
    rows = c.execute("SELECT * FROM biz_disbursement").fetchall()
    emit("biz_disbursement", rows, lambda r: r[0], lambda r: maps["biz_disbursement"].get(r[0]), "DIRECT", "supplier payment")
    rows = c.execute("SELECT * FROM biz_disbursement_fund_ledger").fetchall()
    emit("biz_disbursement_fund_ledger", rows, lambda r: r[0], lambda r: maps["biz_disbursement"].get(r[3]), "DERIVED_FUND", "fund ledger from disbursement", lambda r: r[2])
    rows = c.execute("SELECT * FROM biz_stock_balance").fetchall()
    emit("biz_stock_balance", rows, lambda r: f"{r[0]}/{r[1]}", lambda r: None, "DERIVED_BALANCE", "aggregate of stock ledger", lambda r: r[0])

    with (OUT / "R5_TARGET_LINEAGE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(out[0]))
        w.writeheader(); w.writerows(out)
    print("rows", len(out), "traceable", sum(1 for x in out if x["validation_status"] == "TRACEABLE"))
    c.close()


if __name__ == "__main__":
    main()
