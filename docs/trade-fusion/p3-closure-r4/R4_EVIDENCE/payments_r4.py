# -*- coding: utf-8 -*-
"""R4-B payment forensics / cash-flow classification."""
from __future__ import annotations
import csv, pathlib
from decimal import Decimal
from collections import defaultdict

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
R3 = BASE / "docs/trade-fusion/p3-closure-r3/R3_EVIDENCE"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"


def rows(p):
    with p.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def d(v):
    return Decimal(str(v or 0)).quantize(Decimal("0.01"))


def main():
    pay = rows(R3 / "R3_PAYMENT_EVIDENCE.csv")
    with (OUT / "R4_B_PAYMENT_TRACE.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(pay[0]) + ["link_status", "classification"])
        w.writeheader()
        for r in pay:
            link = r.get("link_confidence", "")
            cls = ("CUSTOMER_RECEIPT" if r["table"] == "a_charge" else
                   "SUPPLIER_PAYMENT" if r["table"] == "a_pay" else
                   "CASH_EXPENSE" if r["table"] == "bill_money" else "UNKNOWN")
            w.writerow({**r, "link_status": link, "classification": cls})

    ap = rows(BASE / "docs/trade-fusion/p3-closure-r3/R3_AP_RECONCILIATION.csv")
    with (OUT / "R4_B_MISSING_PAYMENT_REGISTER.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["db", "supplier_id", "code", "name", "purchases",
                                          "payments", "missing", "a_pay_rows",
                                          "classification", "recoverability", "evidence"])
        w.writeheader()
        for r in ap:
            miss = d(r["difference"])
            if miss <= 0:
                continue
            w.writerow({"db": r["db"], "supplier_id": r["supplier_id"], "code": r["code"],
                        "name": r["name"], "purchases": r["purchases"],
                        "payments": r["payments"], "missing": str(miss),
                        "a_pay_rows": "0" if r["db"] == "25" else "见 23 的 6 笔",
                        "classification": "D+G" if r["db"] == "25" else "PARTIAL_PAYMENT",
                        "recoverability": "UNKNOWN" if r["db"] == "25" else "PARTIAL",
                        "evidence": "25: no a_pay, 10 backups also 0" if r["db"] == "25"
                                    else "23: 6 a_pay with purchase code"})

    # cash-flow classification
    out = []
    for r in rows(R3 / "R3_PROBE_25_bill_money_all.csv"):
        out.append({"db": "25", "id": r.get("id", ""), "date": r.get("billdate", "")[:10],
                    "billtype": r.get("billtype", ""), "code": r.get("billcode", ""),
                    "party_id": r.get("traderid", ""), "account_id": r.get("accountid", ""),
                    "direction": "IN" if r.get("ioflag") == "1" else "OUT",
                    "amount": r.get("amount", ""),
                    "classification": "CUSTOMER_RECEIPT" if r.get("billtype") == "62" else
                                      "CASH_EXPENSE" if r.get("billtype") == "52" else "OTHER"})
    pay23 = rows(R3 / "R3_PROBE_23_a_pay.csv")
    pay_keys = {(r["billdate"][:10], r["traderid"], r["accountid"], r["factamt"]) for r in pay23}
    for r in rows(R3 / "R3_23_money.csv"):
        key = (r["billdate"][:10], r["traderid"], r["accountid"], r["amount"])
        if r.get("ioflag") == "1":
            cls = "CUSTOMER_RECEIPT"
        elif key in pay_keys:
            cls = "SUPPLIER_PAYMENT"
        else:
            cls = "CASH_EXPENSE"
        out.append({"db": "23", "id": "", "date": r.get("billdate", "")[:10],
                    "billtype": "", "code": "", "party_id": r.get("traderid", ""),
                    "account_id": r.get("accountid", ""),
                    "direction": "IN" if r.get("ioflag") == "1" else "OUT",
                    "amount": r.get("amount", ""), "classification": cls})
    with (OUT / "R4_B_CASH_FLOW_CLASSIFICATION.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(out[0]))
        w.writeheader(); w.writerows(out)
    print("payment trace", len(pay), "cash flows", len(out))


if __name__ == "__main__":
    main()
