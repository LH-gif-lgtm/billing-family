# -*- coding: utf-8 -*-
"""Build R3 AR/AP/fund/payment/opening evidence from extracted source rows."""
from __future__ import annotations
import csv, json, pathlib
from collections import defaultdict
from decimal import Decimal

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
R2 = BASE / "docs/trade-fusion/p3-closure-r2"
R3 = BASE / "docs/trade-fusion/p3-closure-r3/R3_EVIDENCE"
Q = Decimal("0.01")


def d(v):
    return Decimal(str(v or 0)).quantize(Q)


def rows(path, enc="utf-8-sig"):
    with path.open(encoding=enc, newline="") as f:
        return list(csv.DictReader(f))


def master(db):
    out = {}
    for r in rows(R3 / f"R3_MASTER_{db}_clients.csv"):
        out[str(r["cliid"])] = r
    return out


def main():
    m25, m23 = master("25"), master("23")
    # 25 sales/purchases from R2 traces
    s25 = rows(R2 / "08_SALES_COGS_TRACE.csv")
    p25 = rows(R2 / "07_PURCHASE_COST_TRACE.csv")
    # 23 raw lines
    s23 = rows(R3 / "R3_23_sale_lines.csv")
    p23 = rows(R3 / "R3_23_purchase_lines.csv")
    # receipts
    ch25 = [json.loads(l) for l in (R3 / "R3_CHARGE_FUND_ACCOUNT_ROWS.jsonl").open(encoding="utf-8")
            if '"a_charge"' in l and '"_db": "25"' in l]
    ch23 = rows(R3 / "R3_23_charge.csv")
    # supplier head paid
    ph25 = rows(R3 / "R3_PROBE_25_purchase_head.csv")
    ph23 = rows(R3 / "R3_PROBE_23_purchase_head.csv")

    ap = defaultdict(lambda: {"purchases": d(0), "paid": d(0)})
    for r in p25:
        ap[("25", str(r["supplier_id"]))]["purchases"] += d(r["amount"])
    for r in ph25:
        ap[("25", str(r["traderid"]))]["paid"] += d(r["payamount"])
    for r in p23:
        ap[("23", str(r["traderid"]))]["purchases"] += d(r["sumamount"])
    for r in ph23:
        ap[("23", str(r["traderid"]))]["paid"] += d(r["payamount"])
    for db, masters in (("25", m25), ("23", m23)):
        for cid, m in masters.items():
            if str(m.get("isclientorsup")) == "0":
                ap.setdefault((db, cid), {"purchases": d(0), "paid": d(0)})

    ap23_by_code = {}
    for (db, sid), v in ap.items():
        if db == "23":
            code = m23.get(sid, {}).get("clicode", "")
            ap23_by_code[code] = v["purchases"] - v["paid"]
    with (R3 / "R3_AP_RECONCILIATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "supplier_id", "code", "name", "purchases",
                                          "payments", "difference", "opening", "closing_candidate",
                                          "status"])
        w.writeheader()
        for (db, sid), v in sorted(ap.items()):
            m = (m25 if db == "25" else m23).get(sid, {})
            diff = v["purchases"] - v["paid"]
            opening = d(0)
            w.writerow({"db": db, "supplier_id": sid, "code": m.get("clicode", ""),
                        "name": m.get("sname", ""), "purchases": str(v["purchases"]),
                        "payments": str(v["paid"]), "difference": str(diff),
                        "opening": str(opening), "closing_candidate": str(diff + opening),
                        "status": "DERIVED_STRONG" if db == "23" else "OPENING_ZERO_RECORDED"})

    ar = defaultdict(lambda: {"sales": d(0), "receipts": d(0)})
    for r in s25:
        ar[("25", str(r["customer_id"]))]["sales"] += d(r["sale_amount"])
    for r in ch25:
        ar[("25", str(r["traderid"]))]["receipts"] += d(r["factamt"])
    for r in s23:
        ar[("23", str(r["traderid"]))]["sales"] += d(r["sumamount"])
    for r in ch23:
        ar[("23", str(r["traderid"]))]["receipts"] += d(r["factamt"])
    for db, masters in (("25", m25), ("23", m23)):
        for cid, m in masters.items():
            if str(m.get("isclientorsup")) == "1":
                ar.setdefault((db, cid), {"sales": d(0), "receipts": d(0)})

    ar23_by_code = {}
    for (db, cid), v in ar.items():
        if db == "23":
            code = m23.get(cid, {}).get("clicode", "")
            ar23_by_code[code] = v["sales"] - v["receipts"]
    with (R3 / "R3_AR_RECONCILIATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "customer_id", "code", "name", "sales",
                                          "receipts", "difference", "opening", "closing_candidate",
                                          "status"])
        w.writeheader()
        for (db, cid), v in sorted(ar.items()):
            m = (m25 if db == "25" else m23).get(cid, {})
            diff = v["sales"] - v["receipts"]
            opening = d(0)
            w.writerow({"db": db, "customer_id": cid, "code": m.get("clicode", ""),
                        "name": m.get("sname", ""), "sales": str(v["sales"]),
                        "receipts": str(v["receipts"]), "difference": str(diff),
                        "opening": str(opening), "closing_candidate": str(diff + opening),
                        "status": "DERIVED_STRONG" if db == "23" else "OPENING_ZERO_RECORDED"})

    # fund by account
    fund = defaultdict(lambda: {"in": d(0), "out": d(0)})
    for r in rows(R3 / "R3_PROBE_25_bill_money_all.csv"):
        key = ("25", str(r["accountid"]))
        fund[key]["in" if int(r["ioflag"]) == 1 else "out"] += d(r["amount"])
    for r in rows(R3 / "R3_23_money.csv"):
        key = ("23", str(r["accountid"]))
        fund[key]["in" if int(r["ioflag"]) == 1 else "out"] += d(r["amount"])
    names = {}
    for r in rows(R3 / "R3_PROBE_25_B_FNAccounts.csv"):
        names[("25", str(r["id"]))] = (r["code"], r["name"])
    for r in rows(R3 / "R3_PROBE_23_B_FNAccounts.csv"):
        names[("23", str(r["id"]))] = (r["code"], r["name"])
    with (R3 / "R3_FUND_RECONCILIATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "account_id", "code", "name", "opening",
                                          "in_amount", "out_amount", "net", "closing_candidate",
                                          "status"])
        w.writeheader()
        for (db, aid), v in sorted(fund.items()):
            code, name = names.get((db, aid), ("", ""))
            net = v["in"] - v["out"]
            w.writerow({"db": db, "account_id": aid, "code": code, "name": name,
                        "opening": "0.00", "in_amount": str(v["in"]), "out_amount": str(v["out"]),
                        "net": str(net), "closing_candidate": str(net),
                        "status": "OPENING_MISSING"})

    # payment evidence
    with (R3 / "R3_PAYMENT_EVIDENCE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "table", "billid", "code", "date", "party_id",
                                          "party_name", "amount", "account_id", "summary",
                                          "link_confidence", "status"])
        w.writeheader()
        for db, table, data, name_map in (
                ("25", "a_charge", ch25, m25), ("23", "a_charge", ch23, m23)):
            for r in data:
                m = name_map.get(str(r.get("traderid")), {})
                w.writerow({"db": db, "table": table, "billid": r.get("billid", ""),
                            "code": r.get("code", ""), "date": str(r.get("billdate", ""))[:10],
                            "party_id": r.get("traderid", ""), "party_name": m.get("sname", ""),
                            "amount": r.get("factamt", ""), "account_id": r.get("accountid", ""),
                            "summary": r.get("summary", ""),
                            "link_confidence": "SUMMARY_SALE_CODE" if "SS-" in (r.get("summary") or "") else "UNKNOWN",
                            "status": "RECEIPT"})
        for r in rows(R3 / "R3_PROBE_23_a_pay.csv"):
            m = m23.get(str(r["traderid"]), {})
            w.writerow({"db": "23", "table": "a_pay", "billid": r["billid"], "code": r["code"],
                        "date": r["billdate"][:10], "party_id": r["traderid"],
                        "party_name": m.get("sname", ""), "amount": r["factamt"],
                        "account_id": r["accountid"], "summary": r["summary"],
                        "link_confidence": "SUMMARY_PURCHASE_CODE" if "PK-" in (r["summary"] or "") else "UNKNOWN",
                        "status": "DISBURSEMENT"})
        for r in rows(R3 / "R3_PROBE_25_bill_money_out.csv"):
            m = m25.get(str(r["traderid"]), {})
            w.writerow({"db": "25", "table": "bill_money", "billid": r["billid"],
                        "code": r["billcode"], "date": r["billdate"][:10],
                        "party_id": r["traderid"], "party_name": m.get("sname", ""),
                        "amount": r["amount"], "account_id": r["accountid"],
                        "summary": r["summary"], "link_confidence": "CASH_EXPENSE_NOT_AP",
                        "status": "EXPENSE_OUTFLOW"})
    print("AP", len(ap), "AR", len(ar), "FUND", len(fund))


if __name__ == "__main__":
    main()
