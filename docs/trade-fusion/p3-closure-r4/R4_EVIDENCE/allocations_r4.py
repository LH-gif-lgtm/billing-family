# -*- coding: utf-8 -*-
"""R4-C customer/supplier-level FIFO allocation to invoices."""
from __future__ import annotations
import csv, json, pathlib, re
from collections import defaultdict
from decimal import Decimal

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
R2 = BASE / "docs/trade-fusion/p3-closure-r2"
R3 = BASE / "docs/trade-fusion/p3-closure-r3/R3_EVIDENCE"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"


def rows(p):
    with p.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def d(v):
    return Decimal(str(v or 0)).quantize(Decimal("0.01"))


def bill(code):
    m = re.search(r"(SS|PK)-\d{4}-\d{2}-\d{5}", code or "")
    return m.group(1) if m else ""


def main():
    # sales invoices
    inv = []
    s25 = rows(R2 / "08_SALES_COGS_TRACE.csv")
    by25 = defaultdict(lambda: {"amount": d(0), "party": "", "date": "", "code": ""})
    for r in s25:
        x = by25[r["billid"]]; x["amount"] += d(r["sale_amount"])
        x["party"] = r["customer_id"]; x["date"] = r["billdate"][:10]; x["code"] = r["billcode"]
    for _, x in sorted(by25.items(), key=lambda kv: kv[1]["date"]):
        inv.append({"db": "25", "party": x["party"], "code": x["code"], "date": x["date"], "amount": x["amount"]})
    s23 = rows(R3 / "R3_23_sale_lines.csv")
    by23 = defaultdict(lambda: {"amount": d(0), "party": "", "date": "", "code": ""})
    for r in s23:
        x = by23[r["code"]]; x["amount"] += d(r["sumamount"])
        x["party"] = r["traderid"]; x["date"] = r["billdate"][:10]; x["code"] = r["code"]
    for _, x in sorted(by23.items(), key=lambda kv: kv[1]["date"]):
        inv.append({"db": "23", "party": x["party"], "code": x["code"], "date": x["date"], "amount": x["amount"]})

    receipts = defaultdict(lambda: d(0))
    for r in [json.loads(l) for l in (R3 / "R3_CHARGE_FUND_ACCOUNT_ROWS.jsonl").open(encoding="utf-8") if '"a_charge"' in l]:
        if str(r.get("billstate")) != "1":
            continue
        receipts[(r["_db"], str(r["traderid"]))] += d(r["factamt"])

    out = []
    unalloc = []
    for db in ("23", "25"):
        parties = sorted({x["party"] for x in inv if x["db"] == db})
        for party in parties:
            pool = receipts.get((db, party), d(0))
            total_sales = sum(x["amount"] for x in inv if x["db"] == db and x["party"] == party)
            for x in [i for i in inv if i["db"] == db and i["party"] == party]:
                alloc = min(x["amount"], pool)
                pool -= alloc
                out.append({"db": db, "code": x["code"], "date": x["date"], "party_id": party,
                            "invoice_amount": str(x["amount"]), "allocated": str(alloc),
                            "unpaid": str(x["amount"] - alloc),
                            "status": "CLOSED" if alloc >= x["amount"] else ("PARTIAL" if alloc > 0 else "OPEN")})
            if pool > 0:
                unalloc.append({"db": db, "type": "CUSTOMER_OVERPAYMENT", "party_id": party,
                                "amount": str(pool), "linked_document": "",
                                "reason": "RECEIPTS_GT_SALES"})
    with (OUT / "R4_C_AR_ALLOCATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(out[0])); w.writeheader(); w.writerows(out)

    # AP
    pinv = []
    p25 = rows(R2 / "07_PURCHASE_COST_TRACE.csv")
    bp25 = defaultdict(lambda: {"amount": d(0), "party": "", "date": "", "code": ""})
    for r in p25:
        x = bp25[r["billcode"]]; x["amount"] += d(r["amount"])
        x["party"] = r["supplier_id"]; x["date"] = r["billdate"][:10]; x["code"] = r["billcode"]
    for _, x in sorted(bp25.items(), key=lambda kv: kv[1]["date"]):
        pinv.append({"db": "25", "party": x["party"], "code": x["code"], "date": x["date"], "amount": x["amount"]})
    p23 = rows(R3 / "R3_23_purchase_lines.csv")
    bp23 = defaultdict(lambda: {"amount": d(0), "party": "", "date": "", "code": ""})
    for r in p23:
        x = bp23[r["code"]]; x["amount"] += d(r["sumamount"])
        x["party"] = r["traderid"]; x["date"] = r["billdate"][:10]; x["code"] = r["code"]
    for _, x in sorted(bp23.items(), key=lambda kv: kv[1]["date"]):
        pinv.append({"db": "23", "party": x["party"], "code": x["code"], "date": x["date"], "amount": x["amount"]})
    ap = []
    for db in ("23", "25"):
        parties = sorted({x["party"] for x in pinv if x["db"] == db})
        paid = defaultdict(lambda: d(0))
        if db == "23":
            for r in [json.loads(l) for l in (R3 / "R3_APAY_ROWS.jsonl").open(encoding="utf-8")]:
                m = re.search(r"(PK-\d{4}-\d{2}-\d{5})", r.get("summary") or "")
                if m: paid[str(r["traderid"])] += d(r["factamt"])
        for party in parties:
            pool = paid.get(party, d(0))
            for x in [i for i in pinv if i["db"] == db and i["party"] == party]:
                alloc = min(x["amount"], pool); pool -= alloc
                ap.append({"db": db, "code": x["code"], "date": x["date"], "party_id": party,
                           "invoice_amount": str(x["amount"]), "allocated": str(alloc),
                           "unpaid": str(x["amount"] - alloc),
                           "status": "CLOSED" if alloc >= x["amount"] else ("PARTIAL" if alloc > 0 else "OPEN")})
    with (OUT / "R4_C_AP_ALLOCATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(ap[0])); w.writeheader(); w.writerows(ap)
    with (OUT / "R4_C_UNALLOCATED_FUNDS.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "type", "party_id", "amount", "linked_document", "reason"])
        w.writeheader(); w.writerows(unalloc)
    gaps = [
        {"db": "25", "period": "2025-01-01", "inventory_gap": "UNKNOWN", "ar_gap": "0.00",
         "ap_gap": "UNKNOWN", "fund_gap": "UNKNOWN", "evidence": "25 records zero opening; ledger relation unresolved"},
        {"db": "23", "period": "2023-07-01", "inventory_gap": "0.00", "ar_gap": "0.00",
         "ap_gap": "0.00", "fund_gap": "0.00", "evidence": "first business date; no earlier record"},
    ]
    with (OUT / "R4_C_OPENING_BALANCE_GAPS.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(gaps[0])); w.writeheader(); w.writerows(gaps)
    print("AR", len(out), "unpaid", sum(d(r["unpaid"]) for r in out), "unalloc", len(unalloc), sum(d(r["amount"]) for r in unalloc))
    print("AP", len(ap), "unpaid", sum(d(r["unpaid"]) for r in ap))


if __name__ == "__main__":
    main()
