# -*- coding: utf-8 -*-
"""R2 read-only Access extractor.

Copies the protected source to a temporary directory, recovers the Jet4 password
in memory only, queries through ADO in Mode=Read, and writes CSV evidence.
The password is never printed, logged or written to any output file.

Usage: python -I extract_r2.py
"""
import csv
import hashlib
import os
import pathlib
import shutil
import struct
import sys
import tempfile
from decimal import Decimal

import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r2")
SRC25 = ROOT / "DATA" / "25" / "25.mdb"
STOCK = ROOT / "legacy-re" / "business-flows" / "reference" / "stock-balance-by-goods.csv"


def recover_password(path):
    data = path.read_bytes()[:4096]
    xor = [0x6aba, 0x37ec, 0xd561, 0xfa9c, 0xcffa, 0xe628, 0x272f, 0x608a,
           0x0568, 0x367b, 0xe3c9, 0xb1df, 0x654b, 0x4313, 0x3ef3, 0x33b1,
           0xf008, 0x5b79, 0x24ae, 0x2a7c]
    words = list(struct.unpack("<20H", data[0x42:0x42 + 40]))
    magic = struct.unpack("<H", data[0x66:0x68])[0] ^ xor[18]
    out = []
    for i in range(18):
        value = words[i] ^ xor[i]
        if value > 255:
            value ^= magic
        out.append(value & 0xFF)
    return bytes(out).split(b"\x00")[0].decode("latin1")


def money(value):
    return "" if value is None else str(value)


def write_csv(name, fields, rows):
    path = OUT / name
    with path.open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        for row in rows:
            writer.writerow({field: row.get(field, "") for field in fields})
    print(name, len(rows))


def main():
    tempdir = pathlib.Path(tempfile.mkdtemp(prefix="r2-access-"))
    work = tempdir / "25.mdb"
    shutil.copy2(SRC25, work)
    conn = win32com.client.Dispatch("ADODB.Connection")
    pwd = recover_password(work)
    conn.Open(f"Provider=Microsoft.ACE.OLEDB.12.0;Data Source={work};"
              f"Jet OLEDB:Database Password={pwd};Mode=Read;")

    def query(sql):
        rs = conn.Execute(sql)[0]
        rows = []
        while not rs.EOF:
            rows.append({rs.Fields.Item(i).Name: rs.Fields.Item(i).Value
                         for i in range(rs.Fields.Count)})
            rs.MoveNext()
        return rows

    try:
        goods = query("SELECT id,code,name,spec,unit,otherUnit,otherUnitRate,costtypeid,closed FROM B_goods ORDER BY id")
        goods_by_id = {int(g["id"]): g for g in goods}
        clients = query("SELECT cliid,clicode,sname,lname,isclientorsup,credamount,closed FROM B_Client ORDER BY cliid")
        client_by_id = {int(c["cliid"]): c for c in clients}
        accounts = query("SELECT id,code,name,bankname,bankcode,memo,bamount,closed FROM B_FNAccounts ORDER BY id")
        account_by_id = {int(a["id"]): a for a in accounts}

        purchase_lines = query(
            "SELECT p.billid,p.itemno,p.storeid,p.goodid,p.aquantity,p.atprice,p.disc,p.price,p.sumamount,"
            "h.billdate,h.billstate,h.traderid,h.code AS billcode "
            "FROM p_purchase h INNER JOIN p_purchasepart p ON p.billid=h.billid "
            "WHERE h.billstate=1 ORDER BY h.billdate,h.billid,p.itemno")
        sales_lines = query(
            "SELECT s.billid,s.itemno,s.storeid,s.goodid,s.aquantity,s.atprice,s.disc,s.price,s.sumamount,"
            "h.billdate,h.billstate,h.traderid,h.code AS billcode "
            "FROM s_sale h INNER JOIN s_salepart s ON s.billid=h.billid "
            "WHERE h.billstate=1 ORDER BY h.billdate,h.billid,s.itemno")
        stock_moves = query(
            "SELECT billdate,billtype,billkind,billid,billcode,storeid,goodsid,quantity,price,amount,ioflag,status "
            "FROM bill_goods ORDER BY billdate,billid,itemno")
        money_rows = query(
            "SELECT id,billdate,billorder,billtype,billkind,billid,billcode,traderid,accountid,amount,ioflag "
            "FROM bill_money ORDER BY billdate,id")
        settlements = query(
            "SELECT billid,billtype,billkind,billstate,code,billdate,traderid,accountid,reamount,disc,factamt,discamt,summary "
            "FROM a_charge WHERE billstate=1 ORDER BY billdate,billid")

        # 03 SKU master
        sku_rows = []
        for g in goods:
            gid = int(g["id"])
            sku_rows.append({"sku_id": gid, "code": g["code"], "name": g["name"],
                             "spec": g["spec"], "base_unit": g["unit"],
                             "other_unit": g["otherUnit"], "other_unit_rate": g["otherUnitRate"],
                             "cost_method": "MAVG" if int(g["costtypeid"]) == 1 else "FIFO",
                             "status": "ACTIVE" if int(g["closed"]) == 0 else "CLOSED",
                             "source_table": "B_goods"})
        write_csv("03_SKU_MASTER_AUDIT.csv",
                  ["sku_id", "code", "name", "spec", "base_unit", "other_unit",
                   "other_unit_rate", "cost_method", "status", "source_table"], sku_rows)

        # 05 stock movement trace
        move_rows = []
        for m in stock_moves:
            move_rows.append({"billdate": m["billdate"], "billtype": m["billtype"],
                              "billkind": m["billkind"], "billid": m["billid"],
                              "billcode": m["billcode"], "storeid": m["storeid"],
                              "goodsid": m["goodsid"], "quantity": m["quantity"],
                              "price": m["price"], "amount": m["amount"],
                              "ioflag": m["ioflag"], "status": m["status"]})
        write_csv("05_STOCK_MOVEMENT_TRACE.csv",
                  ["billdate", "billtype", "billkind", "billid", "billcode", "storeid",
                   "goodsid", "quantity", "price", "amount", "ioflag", "status"], move_rows)

        # stock snapshot
        stock_rows = []
        if STOCK.exists():
            with STOCK.open(encoding="utf-8-sig", newline="") as handle:
                stock_rows = list(csv.DictReader(handle))
        stock_by_key = {(int(r["storeid"]), int(r["goodsid"])): r for r in stock_rows}

        # aggregate movements
        move_agg = {}
        for m in stock_moves:
            key = (int(m["storeid"]), int(m["goodsid"]))
            rec = move_agg.setdefault(key, {"in_qty": Decimal("0"), "out_qty": Decimal("0"),
                                            "in_amt": Decimal("0"), "out_amt": Decimal("0")})
            if int(m["ioflag"]) == 1:
                rec["in_qty"] += Decimal(str(m["quantity"]))
                rec["in_amt"] += Decimal(str(m["amount"]))
            else:
                rec["out_qty"] += Decimal(str(m["quantity"]))
                rec["out_amt"] += Decimal(str(m["amount"]))
        purchase_agg = {}
        for p in purchase_lines:
            key = (int(p["storeid"]), int(p["goodid"]))
            rec = purchase_agg.setdefault(key, {"qty": Decimal("0"), "amt": Decimal("0")})
            rec["qty"] += Decimal(str(p["aquantity"]))
            rec["amt"] += Decimal(str(p["sumamount"]))
        sales_agg = {}
        for s in sales_lines:
            key = (int(s["storeid"]), int(s["goodid"]))
            rec = sales_agg.setdefault(key, {"qty": Decimal("0"), "amt": Decimal("0")})
            rec["qty"] += Decimal(str(s["aquantity"]))
            rec["amt"] += Decimal(str(s["sumamount"]))

        inv_rows = []
        diff_rows = []
        keys = sorted(set(stock_by_key) | set(move_agg) | set(purchase_agg) | set(sales_agg))
        for key in keys:
            storeid, goodsid = key
            g = goods_by_id.get(goodsid, {})
            stock = stock_by_key.get(key, {})
            moves = move_agg.get(key, {})
            opening = Decimal(str(stock.get("startqty", 0) or 0))
            theoretical = opening + moves.get("in_qty", Decimal("0")) - moves.get("out_qty", Decimal("0"))
            actual = Decimal(str(stock.get("quantity", 0) or 0))
            inv_rows.append({
                "sku_id": goodsid, "code": g.get("code", ""), "name": g.get("name", ""),
                "warehouse_id": storeid, "warehouse_code": "0001",
                "opening_qty": f"{opening:.4f}",
                "purchase_qty": f"{purchase_agg.get(key, {}).get('qty', Decimal('0')):.4f}",
                "sales_qty": f"{sales_agg.get(key, {}).get('qty', Decimal('0')):.4f}",
                "theoretical_qty": f"{theoretical:.4f}", "stock_qty": f"{actual:.4f}",
                "difference_qty": f"{actual - theoretical:.4f}",
                "opening_amount": stock.get("startamt", "0"),
                "purchase_amount": f"{purchase_agg.get(key, {}).get('amt', Decimal('0')):.2f}",
                "sales_cost": f"{moves.get('out_amt', Decimal('0')):.2f}",
                "stock_amount": stock.get("amount", "0"),
                "difference_amount": f"{Decimal(str(stock.get('amount', 0) or 0)) - (purchase_agg.get(key, {}).get('amt', Decimal('0')) - moves.get('out_amt', Decimal('0'))):.2f}",
                "evidence": "VERIFIED_DERIVED"})
            if actual != theoretical:
                diff_rows.append({"sku_id": goodsid, "warehouse_id": storeid,
                                  "metric": "quantity", "expected": f"{theoretical:.4f}",
                                  "actual": f"{actual:.4f}", "difference": f"{actual - theoretical:.4f}",
                                  "status": "CONFLICT", "reason": "opening/flow/snapshot mismatch"})
        write_csv("04_SKU_WAREHOUSE_INVENTORY.csv",
                  ["sku_id", "code", "name", "warehouse_id", "warehouse_code",
                   "opening_qty", "purchase_qty", "sales_qty", "theoretical_qty",
                   "stock_qty", "difference_qty", "opening_amount", "purchase_amount",
                   "sales_cost", "stock_amount", "difference_amount", "evidence"], inv_rows)
        write_csv("06_INVENTORY_DIFFERENCE_REGISTER.csv",
                  ["sku_id", "warehouse_id", "metric", "expected", "actual", "difference",
                   "status", "reason"], diff_rows)

        # 07 purchase trace
        p_rows = []
        for p in purchase_lines:
            g = goods_by_id.get(int(p["goodid"]), {})
            c = client_by_id.get(int(p["traderid"]), {})
            p_rows.append({"billid": p["billid"], "billcode": p["billcode"],
                           "billdate": p["billdate"], "supplier_id": p["traderid"],
                           "supplier_name": c.get("sname", ""), "goodsid": p["goodid"],
                           "code": g.get("code", ""), "name": g.get("name", ""),
                           "quantity": p["aquantity"], "price": p["atprice"],
                           "disc": p["disc"], "amount": p["sumamount"],
                           "tax": "UNKNOWN", "status": "VERIFIED_DERIVED"})
        write_csv("07_PURCHASE_COST_TRACE.csv",
                  ["billid", "billcode", "billdate", "supplier_id", "supplier_name",
                   "goodsid", "code", "name", "quantity", "price", "disc", "amount",
                   "tax", "status"], p_rows)

        # 08 sales COGS trace: join bill_goods on billid/itemno/goodsid
        sales_cost = {}
        for m in stock_moves:
            if int(m["ioflag"]) == -1:
                sales_cost[(int(m["billid"]), int(m["itemno"] if "itemno" in m else 0),
                            int(m["goodsid"]))] = m
        # stock_moves query lacks itemno; re-query with itemno
        sales_cost_rows = query(
            "SELECT billid,itemno,goodsid,quantity,amount,camount,ioflag "
            "FROM bill_goods WHERE ioflag=-1")
        cost_by_line = {(int(r["billid"]), int(r["itemno"]), int(r["goodsid"])): r
                        for r in sales_cost_rows}
        s_rows = []
        for s in sales_lines:
            g = goods_by_id.get(int(s["goodid"]), {})
            c = client_by_id.get(int(s["traderid"]), {})
            cost = cost_by_line.get((int(s["billid"]), int(s["itemno"]), int(s["goodid"])), {})
            sale_amt = Decimal(str(s["sumamount"]))
            cost_amt = Decimal(str(cost.get("amount", 0) or 0))
            s_rows.append({"billid": s["billid"], "billcode": s["billcode"],
                           "billdate": s["billdate"], "customer_id": s["traderid"],
                           "customer_name": c.get("sname", ""), "goodsid": s["goodid"],
                           "code": g.get("code", ""), "name": g.get("name", ""),
                           "quantity": s["aquantity"], "unit_price": s["atprice"],
                           "sale_amount": f"{sale_amt:.2f}",
                           "cost_quantity": cost.get("quantity", ""),
                           "cost_amount": f"{cost_amt:.2f}",
                           "gross_profit": f"{sale_amt - cost_amt:.2f}",
                           "status": "VERIFIED_DERIVED" if cost else "COST_MISSING"})
        write_csv("08_SALES_COGS_TRACE.csv",
                  ["billid", "billcode", "billdate", "customer_id", "customer_name",
                   "goodsid", "code", "name", "quantity", "unit_price", "sale_amount",
                   "cost_quantity", "cost_amount", "gross_profit", "status"], s_rows)
        write_csv("09_RETURN_COST_TRACE.csv",
                  ["return_type", "count", "amount", "status", "reason"],
                  [{"return_type": "PURCHASE/SALES_RETURN", "count": 0, "amount": "0.00",
                    "status": "NOT_APPLICABLE", "reason": "25.mdb has no billkind=2 actual rows"}])

        # 10 cost reconciliation
        cost_rows = []
        for row in inv_rows:
            purchase = Decimal(str(row["purchase_amount"] or 0))
            sales = Decimal(str(row["sales_cost"] or 0))
            stock_amt = Decimal(str(row["stock_amount"] or 0))
            delta = purchase - sales - stock_amt
            cost_rows.append({"sku_id": row["sku_id"], "code": row["code"],
                              "name": row["name"], "purchase_amount": f"{purchase:.2f}",
                              "sales_cost": f"{sales:.2f}", "stock_amount": f"{stock_amt:.2f}",
                              "delta": f"{delta:.2f}",
                              "status": "VERIFIED_DERIVED" if abs(delta) < 0.01 else "CONFLICT"})
        write_csv("10_COST_RECONCILIATION.csv",
                  ["sku_id", "code", "name", "purchase_amount", "sales_cost",
                   "stock_amount", "delta", "status"], cost_rows)

        # 11/12 masters
        cust_rows = []
        sup_rows = []
        for c in clients:
            row = {"cliid": c["cliid"], "clicode": c["clicode"], "sname": c["sname"],
                   "lname": c["lname"], "type": c["isclientorsup"],
                   "credit": c["credamount"], "closed": c["closed"],
                   "status": "VERIFIED_RAW"}
            (cust_rows if int(c["isclientorsup"]) == 1 else sup_rows).append(row)
        write_csv("11_CUSTOMER_MASTER_AUDIT.csv",
                  ["cliid", "clicode", "sname", "lname", "type", "credit", "closed", "status"], cust_rows)
        write_csv("12_SUPPLIER_MASTER_AUDIT.csv",
                  ["cliid", "clicode", "sname", "lname", "type", "credit", "closed", "status"], sup_rows)

        # 13 AR per customer
        sales_by_customer = {}
        for s in sales_lines:
            key = int(s["traderid"])
            rec = sales_by_customer.setdefault(key, {"amount": Decimal("0"), "lines": 0})
            rec["amount"] += Decimal(str(s["sumamount"]))
            rec["lines"] += 1
        receipts_by_customer = {}
        for r in settlements:
            key = int(r["traderid"])
            rec = receipts_by_customer.setdefault(key, {"amount": Decimal("0"), "cnt": 0})
            rec["amount"] += Decimal(str(r["reamount"]))
            rec["cnt"] += 1
        ar_rows = []
        for c in clients:
            if int(c["isclientorsup"]) != 1:
                continue
            cid = int(c["cliid"])
            sales = sales_by_customer.get(cid, {}).get("amount", Decimal("0"))
            receipts = receipts_by_customer.get(cid, {}).get("amount", Decimal("0"))
            ar_rows.append({"customer_id": cid, "code": c["clicode"], "name": c["sname"],
                            "sales": f"{sales:.2f}", "receipts": f"{receipts:.2f}",
                            "difference": f"{sales - receipts:.2f}", "opening": "",
                            "closing": "", "status": "BLOCKED_OPENING"})
        write_csv("13_AR_CUSTOMER_RECONCILIATION.csv",
                  ["customer_id", "code", "name", "sales", "receipts", "difference",
                   "opening", "closing", "status"], ar_rows)

        # 14 AP per supplier
        purchases_by_supplier = {}
        for p in purchase_lines:
            key = int(p["traderid"])
            rec = purchases_by_supplier.setdefault(key, {"amount": Decimal("0"), "lines": 0})
            rec["amount"] += Decimal(str(p["sumamount"]))
            rec["lines"] += 1
        ap_rows = []
        for c in clients:
            if int(c["isclientorsup"]) != 0:
                continue
            cid = int(c["cliid"])
            purchases = purchases_by_supplier.get(cid, {}).get("amount", Decimal("0"))
            ap_rows.append({"supplier_id": cid, "code": c["clicode"], "name": c["sname"],
                            "purchases": f"{purchases:.2f}", "payments": "0.00",
                            "difference": f"{purchases:.2f}", "opening": "",
                            "closing": "", "status": "BLOCKED_PAYMENT_EVIDENCE"})
        write_csv("14_AP_SUPPLIER_RECONCILIATION.csv",
                  ["supplier_id", "code", "name", "purchases", "payments", "difference",
                   "opening", "closing", "status"], ap_rows)

        # 15 settlement trace
        set_rows = []
        for r in settlements:
            set_rows.append({"billid": r["billid"], "billtype": r["billtype"],
                             "billkind": r["billkind"], "billstate": r["billstate"],
                             "code": r["code"], "billdate": r["billdate"],
                             "traderid": r["traderid"], "accountid": r["accountid"],
                             "factamt": money(r["factamt"]), "reamount": money(r["reamount"]),
                             "disc": money(r["disc"]), "discamt": money(r["discamt"]),
                             "summary": r["summary"], "status": "VERIFIED_RAW"})
        write_csv("15_SETTLEMENT_TRACE.csv",
                  ["billid", "billtype", "billkind", "billstate", "code", "billdate",
                   "traderid", "accountid", "factamt", "reamount", "disc", "discamt",
                   "summary", "status"], set_rows)

        # 16 fund master
        fund_rows = []
        for a in accounts:
            fund_rows.append({"account_id": a["id"], "code": a["code"], "name": a["name"],
                              "bankname": a["bankname"], "bamount": a["bamount"],
                              "closed": a["closed"], "type": "UNKNOWN_NEEDS_VERIFICATION"})
        write_csv("16_FUND_ACCOUNT_MASTER.csv",
                  ["account_id", "code", "name", "bankname", "bamount", "closed", "type"], fund_rows)

        # 17 fund trace
        fund_trace = []
        for m in money_rows:
            fund_trace.append({"id": m["id"], "billdate": m["billdate"],
                               "billtype": m["billtype"], "billkind": m["billkind"],
                               "billid": m["billid"], "billcode": m["billcode"],
                               "traderid": m["traderid"], "accountid": m["accountid"],
                               "amount": m["amount"], "ioflag": m["ioflag"],
                               "status": "VERIFIED_RAW"})
        write_csv("17_FUND_TRANSACTION_TRACE.csv",
                  ["id", "billdate", "billtype", "billkind", "billid", "billcode",
                   "traderid", "accountid", "amount", "ioflag", "status"], fund_trace)

        # 18 fund reconciliation
        fund_recon = []
        for a in accounts:
            aid = int(a["id"])
            in_amt = sum((Decimal(str(m["amount"])) for m in money_rows
                          if int(m["accountid"]) == aid and int(m["ioflag"]) == 1), Decimal("0"))
            out_amt = sum((Decimal(str(m["amount"])) for m in money_rows
                           if int(m["accountid"]) == aid and int(m["ioflag"]) == -1), Decimal("0"))
            net = in_amt - out_amt
            fund_recon.append({"account_id": aid, "code": a["code"], "name": a["name"],
                               "opening": a["bamount"], "in_amount": f"{in_amt:.2f}",
                               "out_amount": f"{out_amt:.2f}", "net": f"{net:.2f}",
                               "closing": "", "status": "BLOCKED_OPENING"})
        write_csv("18_FUND_ACCOUNT_RECONCILIATION.csv",
                  ["account_id", "code", "name", "opening", "in_amount", "out_amount",
                   "net", "closing", "status"], fund_recon)

        # 19 database scope
        scope = [
            ("25", ROOT / "DATA/25/25.mdb", "主营账套（当前分析）"),
            ("23", ROOT / "DATA/23/23.mdb", "历史/归档账套（用途待确认）"),
            ("AccSet", ROOT / "DATA/AccSet.mdb", "账套管理配置"),
            ("XGJMini", ROOT / "DATA/XGJMini/XGJMini.mdb", "演示/轻量数据（用途待确认）"),
            ("Sample", ROOT / "DefaultData/Sample.mdb", "模板/示例"),
            ("DefaultXGJMini", ROOT / "DefaultData/XGJMini.mdb", "模板/示例"),
        ]
        meta = {db: {} for db in ["25", "23", "XGJMini", "AccSet"]}
        for db in meta:
            d = ROOT / "legacy-re/database-analysis" / db
            if d.exists():
                with (d / "tables.csv").open(encoding="utf-8-sig") as f:
                    meta[db]["tables"] = len(list(csv.DictReader(f)))
                with (d / "columns.csv").open(encoding="utf-8-sig") as f:
                    meta[db]["fields"] = len(list(csv.DictReader(f)))
                with (d / "indexes.csv").open(encoding="utf-8-sig") as f:
                    meta[db]["indexes"] = len(list(csv.DictReader(f)))
                with (d / "row-counts.csv").open(encoding="utf-8-sig") as f:
                    meta[db]["rows"] = sum(int(r["ROW_COUNT"]) for r in csv.DictReader(f))
        scope_rows = []
        for name, path, role in scope:
            raw = path.read_bytes()
            dbmeta = meta.get(name, {})
            scope_rows.append({"database": name, "path": str(path.relative_to(ROOT)),
                               "size": len(raw), "sha256": hashlib.sha256(raw).hexdigest(),
                               "tables": dbmeta.get("tables", ""), "fields": dbmeta.get("fields", ""),
                               "indexes": dbmeta.get("indexes", ""), "rows": dbmeta.get("rows", ""),
                               "role": role, "status": "VERIFIED_SCOPE"})
        write_csv("19_DATABASE_SCOPE_REGISTER.csv",
                  ["database", "path", "size", "sha256", "tables", "fields", "indexes",
                   "rows", "role", "status"], scope_rows)

        # 20 version comparison
        def colset(db):
            path = ROOT / "legacy-re/database-analysis" / db / "columns.csv"
            if not path.exists():
                return set()
            with path.open(encoding="utf-8-sig") as f:
                return {(r["TABLE_NAME"], r["COLUMN_NAME"]) for r in csv.DictReader(f)}
        sets = {db: colset(db) for db in ["25", "23", "XGJMini", "AccSet"]}
        comp = [
            {"item": "table_count", "value_25": meta.get("25", {}).get("tables"),
             "value_23": meta.get("23", {}).get("tables"),
             "value_xgjmini": meta.get("XGJMini", {}).get("tables")},
            {"item": "field_count", "value_25": meta.get("25", {}).get("fields"),
             "value_23": meta.get("23", {}).get("fields"),
             "value_xgjmini": meta.get("XGJMini", {}).get("fields")},
            {"item": "columns_only_25_vs_23", "value_25": len(sets["25"] - sets["23"]),
             "value_23": len(sets["23"] - sets["25"]), "value_xgjmini": ""},
            {"item": "columns_only_25_vs_xgjmini", "value_25": len(sets["25"] - sets["XGJMini"]),
             "value_23": "", "value_xgjmini": len(sets["XGJMini"] - sets["25"])},
        ]
        write_csv("20_DATABASE_VERSION_COMPARISON.csv",
                  ["item", "value_25", "value_23", "value_xgjmini"], comp)

        # 21 backups
        backups = []
        for path in sorted((ROOT / "DATA").rglob("*.mjp")):
            if "BackUpData" not in path.parts:
                continue
            raw = path.read_bytes()
            backups.append({"path": str(path.relative_to(ROOT)), "size": len(raw),
                            "sha256": hashlib.sha256(raw).hexdigest(),
                            "type": "ACCESS_BACKUP_MJP", "status": "REGISTERED_UNVERIFIED"})
        write_csv("21_BACKUP_INTEGRITY_REGISTER.csv",
                  ["path", "size", "sha256", "type", "status"], backups)

        # 22 attachments
        attach = []
        for ext in ("*.xls", "*.xlsx", "*.apt", "ToLayout/*.mjp", "*.jpg", "*.png"):
            for path in ROOT.rglob(ext):
                if "legacy-re" in path.parts:
                    continue
                raw = path.read_bytes()
                attach.append({"category": path.suffix.lower().lstrip("."),
                               "path": str(path.relative_to(ROOT)), "size": len(raw),
                               "sha256": hashlib.sha256(raw).hexdigest(),
                               "referenced": "UNKNOWN", "status": "REGISTERED_UNVERIFIED"})
        write_csv("22_ATTACHMENT_REFERENCE_REGISTER.csv",
                  ["category", "path", "size", "sha256", "referenced", "status"], attach)

    finally:
        try:
            conn.Close()
        except Exception:
            pass
        shutil.rmtree(tempdir, ignore_errors=True)


if __name__ == "__main__":
    main()
