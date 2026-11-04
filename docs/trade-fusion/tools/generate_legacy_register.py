#!/usr/bin/env python3
"""Generate the item-level legacy coverage register from the read-only evidence set.

Input is the legacy-re evidence directory produced by the reverse-engineering phase.
The output is CSV so every legacy item has a stable ID, evidence level, and status.
This script only reads evidence and writes under docs/trade-fusion/.
"""
from __future__ import annotations

import csv
import io
import sys
from pathlib import Path

LEGACY = Path(r"C:\Users\L.L\Desktop\小管家商贸通\legacy-re")
OUT = Path(__file__).resolve().parents[1] / "LEGACY_ASSET_REGISTER.csv"

APT = [
    "P_purchase_Rec_More_按业务员.apt",
    "P_purchase_Rec_More_按仓库.apt",
    "P_purchase_Rec_More_按单据编号.apt",
    "P_purchase_Rec_More_按往来单位.apt",
    "R_Client_Goods.apt",
    "R_Stock_EveryStore.apt",
    "R_Stock_More.apt",
    "R_Stock_TiaoBoMore.apt",
    "R_Supplier_Goods.apt",
    "S_Sale_Rec_More_按业务员.apt",
    "S_Sale_Rec_More_按仓库.apt",
    "S_Sale_Rec_More_按单据编号.apt",
    "S_Sale_Rec_More_按往来单位.apt",
    "S_sale.apt",
]

LAYOUT = [
    "Find_Rec_采购开单_u_vGridPar.mjp",
    "Find_Rec_销售开单_u_vGridPar.mjp",
    "Find_Rec_其他收货单_u_vGridPar.mjp",
    "Find_Rec_其他发货单_u_vGridPar.mjp",
    "Find_Rec_领料单_u_vGridPar.mjp",
    "Find_Rec_调拨单_u_vGridPar.mjp",
    "Find_Rec_盘点单_u_vGridPar.mjp",
    "Find_Rec_报损单_u_vGridPar.mjp",
    "Find_Rec_调价单_u_vGridPar.mjp",
    "Find_Rec_应收款单_u_vGridPar.mjp",
    "Find_Rec_应付款单_u_vGridPar.mjp",
    "Find_Rec_费用开支_u_vGridPar.mjp",
    "Find_Rec_银行存取款_u_vGridPar.mjp",
    "Find_Rec_资金拆借_u_vGridPar.mjp",
    "Find_Rec_其他收入_u_vGridPar.mjp",
    "Find_Rec_所有类型单据_u_vGridPar.mjp",
    "R_Stock_Sum_u_vGridPar.mjp",
    "R_Stock_More_u_vGridPar.mjp",
    "R_Client_Goods_u_vGridPar.mjp",
    "R_Supplier_Goods_u_vGridPar.mjp",
]

PRIV_MODULE = {
    "2": "trade.masterdata",
    "4": "trade.purchase",
    "5": "trade.sales",
    "6": "trade.inventory",
    "7": "trade.fund",
    "8": "trade.receivable_payable",
    "9": "trade.expense_income",
    "13": "trade.online_order",
    "14": "trade.system",
    "16": "trade.report.purchase",
    "17": "trade.report.sales",
    "18": "trade.report.inventory",
    "19": "trade.report.ar_ap",
    "20": "trade.report.finance",
    "103": "trade.pricing",
}


def read_csv(path: Path) -> list[dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def rows() -> list[dict[str, str]]:
    out: list[dict[str, str]] = []

    def add(category, legacy_id, parent_id, name, source, level, verification, target, note=""):
        out.append({
            "asset_id": f"{category}-{len([r for r in out if r['category'] == category]) + 1:03d}",
            "category": category,
            "legacy_id": legacy_id,
            "parent_id": parent_id,
            "name": name,
            "evidence_source": source,
            "evidence_level": level,
            "verification_status": verification,
            "implementation_status": "NOT_STARTED",
            "target_module": target,
            "notes": note,
        })

    bill_types = read_csv(LEGACY / "database-analysis/25/reference-data/bill_type.csv")
    for row in bill_types:
        add("DOC_TYPE", row["id"], "", row["name"],
            "database-analysis/25/reference-data/bill_type.csv", "E1",
            "OBSERVED_REFERENCE_DATA", "trade.document",
            f"table={row['tablename']}; number={row['demo']}; stock_rec={row['stock_rec']}")

    bill_kinds = read_csv(LEGACY / "database-analysis/25/reference-data/bill_kind.csv")
    for row in bill_kinds:
        add("DOC_SUBTYPE", f"{row['billtype']}/{row['billkind']}", row["billtype"],
            row["name"], "database-analysis/25/reference-data/bill_kind.csv", "E1",
            "OBSERVED_REFERENCE_DATA", "trade.document",
            "billtype/billkind identity from legacy reference table")

    for row in read_csv(LEGACY / "database-analysis/25/reference-data/o_PrivilType.csv"):
        module = PRIV_MODULE.get(row["privilid"], "trade.permission")
        add("PERMISSION", row["doid"], row["privilid"], row["privilname"],
            "database-analysis/25/reference-data/o_PrivilType.csv", "E1",
            "OBSERVED_REFERENCE_DATA", module,
            "12 operation columns; values are blank in the observed account, role matrix unverified")

    for row in read_csv(LEGACY / "report-analysis/report-catalog.csv"):
        add("REPORT", row["ReID"], row["ReportStly"], row["ReportName"],
            "report-analysis/report-catalog.csv", "E1", "NAME_ONLY",
            "trade.report", f"apt_md5={row['aptmd5']}; formula/layout NOT_AVAILABLE")

    for name in APT:
        add("APT_TEMPLATE", name, "", name, "ToReport/ and aptReport/", "E1",
            "NAME_ONLY", "trade.report.print", "2 physical copies observed; content unreadable")

    for name in LAYOUT:
        add("LAYOUT_FILE", name, "", name, "ToLayout/", "E1",
            "NAME_ONLY", "trade.ui.layout", "2 physical copies observed; LONGBINARY layout not decoded")

    for row in read_csv(LEGACY / "import-analysis/templates.csv"):
        add("EXCEL_TEMPLATE", row["TEMPLATE"], "", row["TEMPLATE"],
            "import-analysis/templates.csv", "E1", "HEADERS_OBSERVED",
            "trade.import", f"bytes={row['BYTES']}; sheets={row['SHEETS']}")

    for idx, row in enumerate(read_csv(LEGACY / "report-analysis/form-list.csv"), start=1):
        add("FORM", str(idx), "", row["name"],
            "report-analysis/form-list.csv", "E1", "NAME_ONLY",
            "trade.ui", "form title/fields/buttons NOT_AVAILABLE; VSFlex UI not runnable")

    # P2 core has real, tested posting for purchase/sale receipts and returns.
    # Keep these IN_PROGRESS (not TESTED/ACCEPTED): orders, pricing, discount,
    # payable/refund and full legacy variants are still missing.
    p2_types = {"4", "14"}
    p2_subtypes = {"4/1", "4/2", "14/1", "14/2"}
    for row in out:
        if row["category"] == "DOC_TYPE" and row["legacy_id"] in p2_types:
            row["implementation_status"] = "IN_PROGRESS"
            row["notes"] += "; P2 core purchase/sale posting tested; full legacy behavior not complete"
        elif row["category"] == "DOC_SUBTYPE" and row["legacy_id"] in p2_subtypes:
            row["implementation_status"] = "IN_PROGRESS"
            row["notes"] += "; P2 core receipt/return posting tested; full legacy behavior not complete"
    return out


def main() -> int:
    data = rows()
    if not OUT.parent.exists():
        print(f"output directory missing: {OUT.parent}", file=sys.stderr)
        return 2
    with OUT.open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=list(data[0].keys()))
        writer.writeheader()
        writer.writerows(data)
    counts: dict[str, int] = {}
    for row in data:
        counts[row["category"]] = counts.get(row["category"], 0) + 1
    print(f"wrote {OUT} ({len(data)} rows)")
    for category in sorted(counts):
        print(f"  {category}: {counts[category]}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
