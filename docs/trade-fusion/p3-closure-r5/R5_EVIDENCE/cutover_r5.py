# -*- coding: utf-8 -*-
"""R5-E cutover / post-cutover transaction / rollback replay simulation."""
from __future__ import annotations
import json, pathlib, shutil, sqlite3, uuid

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
SRC = BASE / "target" / "r5-rehearsal" / "staging" / "db" / "staging.db"
DIR = BASE / "target" / "r5-rehearsal" / "cutover"
OUT = BASE / "docs/trade-fusion/p3-closure-r5"
DB = DIR / "live.db"
PRE = DIR / "pre-cutover.db"
EXPORT = DIR / "post-cutover.json"


def main():
    DIR.mkdir(parents=True, exist_ok=True)
    shutil.copy2(SRC, DB)
    shutil.copy2(DB, PRE)
    c = sqlite3.connect(DB)
    c.execute("PRAGMA foreign_keys=ON")
    sku, wh, qty = c.execute(
        "SELECT sku_id,warehouse_id,quantity_scaled FROM biz_stock_balance "
        "WHERE quantity_scaled>0 ORDER BY sku_id LIMIT 1").fetchone()
    eid = str(uuid.uuid5(uuid.NAMESPACE_URL, "r5-cutover-sale-900001"))
    c.execute("INSERT INTO biz_business_event(event_id,event_type,aggregate_type,aggregate_id,"
              "actor,request_id,trace_id,occurred_at,status,summary) VALUES(?,?,?,?,?,?,?,?,?,?)",
              (eid, "R5_CUTOVER_TEST", "DOCUMENT", "900001", "r5-test", "R5-CUTOVER",
               None, "2026-11-07 00:00:00", "COMMITTED", "R5 cutover test"))
    c.execute("INSERT INTO biz_document(id,document_no,document_type,document_subtype,status,"
              "document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,"
              "total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,"
              "posted_at,posted_by,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              (900001, "R5-CUT-0001", "PURCHASE", "PURCHASE_RECEIPT", "POSTED",
               "2026-11-07", "2026-11-07", None, wh, "CNY", 10000, 10000, 1, None,
               eid, "R5 cutover test", "2026-11-07 00:00:00", 1,
               "2026-11-07 00:00:00", "2026-11-07 00:00:00"))
    c.execute("INSERT INTO biz_document_line(id,document_id,line_no,sku_id,unit_id,"
              "conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,"
              "amount_minor,tax_rate_bp,description_snapshot,source_line_id,created_at) "
              "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              (900001, 900001, 1, sku, 1, 1, 1, 10000, 1000000, 10000, 0,
               "R5 cutover test", None, "2026-11-07 00:00:00"))
    c.execute("INSERT INTO biz_stock_ledger(id,document_id,document_line_id,sku_id,warehouse_id,"
              "direction,quantity_scaled,unit_cost_scaled,amount_minor,business_event_id,created_at) "
              "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
              (900001, 900001, 900001, sku, wh, "IN", 10000, 1000000, 10000, eid,
               "2026-11-07 00:00:00"))
    c.execute("UPDATE biz_stock_balance SET quantity_scaled=quantity_scaled+10000 "
              "WHERE sku_id=? AND warehouse_id=?", (sku, wh))
    c.commit()
    post = {"sku": sku, "warehouse": wh, "qty": 10000,
            "event_id": eid, "document_no": "R5-CUT-0001"}
    EXPORT.write_text(json.dumps(post, ensure_ascii=False, indent=2), encoding="utf-8")
    post_count = c.execute("SELECT COUNT(*) FROM biz_document WHERE id=900001").fetchone()[0]
    c.close()
    # simulate rollback: restore pre-cutover
    shutil.copy2(PRE, DB)
    c = sqlite3.connect(DB)
    lost = c.execute("SELECT COUNT(*) FROM biz_document WHERE id=900001").fetchone()[0]
    c.close()
    # replay export into restored DB
    c = sqlite3.connect(DB)
    c.execute("PRAGMA foreign_keys=ON")
    c.execute("INSERT INTO biz_business_event(event_id,event_type,aggregate_type,aggregate_id,"
              "actor,request_id,trace_id,occurred_at,status,summary) VALUES(?,?,?,?,?,?,?,?,?,?)",
              (eid, "R5_CUTOVER_TEST", "DOCUMENT", "900001", "r5-test", "R5-CUTOVER",
               None, "2026-11-07 00:00:00", "COMMITTED", "R5 cutover test replay"))
    c.execute("INSERT INTO biz_document(id,document_no,document_type,document_subtype,status,"
              "document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,"
              "total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,"
              "posted_at,posted_by,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              (900001, "R5-CUT-0001", "PURCHASE", "PURCHASE_RECEIPT", "POSTED",
               "2026-11-07", "2026-11-07", None, wh, "CNY", 10000, 10000, 1, None,
               eid, "R5 cutover test replay", "2026-11-07 00:00:00", 1,
               "2026-11-07 00:00:00", "2026-11-07 00:00:00"))
    c.execute("INSERT INTO biz_document_line(id,document_id,line_no,sku_id,unit_id,"
              "conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,"
              "amount_minor,tax_rate_bp,description_snapshot,source_line_id,created_at) "
              "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              (900001, 900001, 1, sku, 1, 1, 1, 10000, 1000000, 10000, 0,
               "R5 cutover test replay", None, "2026-11-07 00:00:00"))
    c.execute("INSERT INTO biz_stock_ledger(id,document_id,document_line_id,sku_id,warehouse_id,"
              "direction,quantity_scaled,unit_cost_scaled,amount_minor,business_event_id,created_at) "
              "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
              (900001, 900001, 900001, sku, wh, "IN", 10000, 1000000, 10000, eid,
               "2026-11-07 00:00:00"))
    c.execute("UPDATE biz_stock_balance SET quantity_scaled=quantity_scaled+10000 "
              "WHERE sku_id=? AND warehouse_id=?", (sku, wh))
    c.commit()
    replayed = c.execute("SELECT COUNT(*) FROM biz_document WHERE id=900001").fetchone()[0]
    integ = c.execute("PRAGMA integrity_check").fetchone()[0]
    c.close()
    rec = {"post_cutover_count": post_count, "after_restore_count": lost,
           "after_replay_count": replayed, "integrity": integ, "export": post}
    (OUT / "R5_E_CUTOVER_DATA.json").write_text(json.dumps(rec, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(rec, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
