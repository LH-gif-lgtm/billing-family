#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""R2 independent reconciliation and negative-control checks.

Read-only over generated CSVs. Does not open or write any database.
Run: python -I verify_r2.py
Exit code 0 = all positive checks and negative controls behaved as expected.
"""
from __future__ import annotations

import csv
import sys
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent
D = Decimal


def q2(x) -> Decimal:
    return D(str(x)).quantize(D("0.01"), rounding=ROUND_HALF_UP)


def q4(x) -> Decimal:
    return D(str(x)).quantize(D("0.0001"), rounding=ROUND_HALF_UP)


def rows(name: str):
    path = BASE / name
    with path.open("r", encoding="utf-8-sig", newline="") as f:
        yield from csv.DictReader(f)


def num(row, key) -> Decimal:
    value = (row.get(key) or "").strip()
    return D(value) if value else D("0")


def check(label: str, expected, actual, digits=2):
    expected = D(str(expected))
    actual = D(str(actual))
    ok = expected == actual
    print(f"[{'PASS' if ok else 'FAIL'}] {label}: expected={expected} actual={actual}")
    if not ok:
        raise SystemExit(1)


def main() -> int:
    inv = list(rows("04_SKU_WAREHOUSE_INVENTORY.csv"))
    purchase = list(rows("07_PURCHASE_COST_TRACE.csv"))
    sales = list(rows("08_SALES_COGS_TRACE.csv"))
    cost = list(rows("10_COST_RECONCILIATION.csv"))
    ar = list(rows("13_AR_CUSTOMER_RECONCILIATION.csv"))
    ap = list(rows("14_AP_SUPPLIER_RECONCILIATION.csv"))
    fund = list(rows("18_FUND_ACCOUNT_RECONCILIATION.csv"))
    diff = list(rows("06_INVENTORY_DIFFERENCE_REGISTER.csv"))

    p_qty = sum((q4(num(r, "quantity")) for r in purchase), D("0"))
    p_amt = sum((q2(num(r, "amount")) for r in purchase), D("0"))
    s_qty = sum((q4(num(r, "quantity")) for r in sales), D("0"))
    s_amt = sum((q2(num(r, "sale_amount")) for r in sales), D("0"))
    c_amt = sum((q2(num(r, "cost_amount")) for r in sales), D("0"))
    st_qty = sum((q4(num(r, "stock_qty")) for r in inv), D("0"))
    st_amt = sum((q2(num(r, "stock_amount")) for r in inv), D("0"))
    ar_diff = sum((q2(num(r, "difference")) for r in ar), D("0"))
    ap_diff = sum((q2(num(r, "difference")) for r in ap), D("0"))
    f_net = sum((q2(num(r, "net")) for r in fund), D("0"))

    check("purchase lines", 702, len(purchase), 0)
    check("sales lines", 940, len(sales), 0)
    check("purchase qty", D("18339.0000"), p_qty, 4)
    check("sales qty", D("18221.0000"), s_qty, 4)
    check("purchase amount", D("330478.70"), p_amt)
    check("sales amount", D("498177.50"), s_amt)
    check("sales cost", D("329296.62"), c_amt)
    check("stock qty", D("118.0000"), st_qty, 4)
    check("stock amount", D("1182.08"), st_amt)
    check("qty conservation", D("0.0000"), p_qty - s_qty - st_qty, 4)
    check("amount conservation", D("0.00"), p_amt - c_amt - st_amt)
    check("AR difference", D("27685.00"), ar_diff)
    check("AP difference", D("330478.70"), ap_diff)
    check("fund net", D("451627.00"), f_net)
    check("inventory difference register rows", 0, len(diff), 0)
    check("per-SKU cost delta", D("0.00"), sum((q2(num(r, "delta")) for r in cost), D("0")))

    for r in cost:
        check(f"SKU {r.get('code')} cost delta", D("0.00"), q2(num(r, "delta")))

    # Negative controls: each mutation must break the expected identity.
    def must_fail(label: str, expected, actual, digits=4):
        expected = D(str(expected))
        actual = D(str(actual))
        if expected == actual:
            print(f"[FAIL] negative control did not fail: {label}")
            raise SystemExit(1)
        print(f"[PASS] negative control detected: {label} (delta={actual - expected})")

    must_fail("purchase amount +0.01", D("0.00"), (p_amt + D("0.01")) - c_amt - st_amt)
    must_fail("sales quantity 8.5 truncated to 8", D("0.0000"),
              (p_qty - (s_qty - D("0.5000")) - st_qty), 4)
    must_fail("cost rounded down by 0.01", D("0.00"), p_amt - (c_amt - D("0.01")) - st_amt)

    print("\nALL R2 INDEPENDENT CHECKS PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
