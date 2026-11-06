# -*- coding: utf-8 -*-
"""Read Excel import templates/example workbooks from isolated copies."""
from __future__ import annotations
import csv, hashlib, pathlib, shutil, tempfile
import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3\R3_EVIDENCE")


def main():
    files = sorted(p for p in ROOT.rglob("*.xls") if "legacy-re" not in str(p))
    rows = []
    excel = win32com.client.DispatchEx("Excel.Application")
    excel.Visible = False
    excel.DisplayAlerts = False
    try:
        for p in files:
            tmp = pathlib.Path(tempfile.mkdtemp(prefix="r3-xls-"))
            work = tmp / p.name
            shutil.copy2(p, work)
            rec = {"path": str(p.relative_to(ROOT)), "size": p.stat().st_size,
                   "sha256": hashlib.sha256(p.read_bytes()).hexdigest(),
                   "sheets": "", "rows": "", "cols": "", "headers": "",
                   "first_rows": "", "role": "IMPORT_TEMPLATE_OR_EXAMPLE"}
            try:
                wb = excel.Workbooks.Open(str(work), ReadOnly=True, UpdateLinks=0)
                ws = wb.Worksheets(1)
                ur = ws.UsedRange
                rec["sheets"] = wb.Worksheets.Count
                rec["rows"] = ur.Rows.Count
                rec["cols"] = ur.Columns.Count
                headers = [ws.Cells(1, c).Value for c in range(1, min(8, ur.Columns.Count) + 1)]
                rec["headers"] = " | ".join("" if v is None else str(v) for v in headers)
                data = []
                for r in range(2, min(7, ur.Rows.Count) + 1):
                    data.append([ws.Cells(r, c).Value for c in range(1, min(8, ur.Columns.Count) + 1)])
                rec["first_rows"] = " || ".join(
                    " | ".join("" if v is None else str(v) for v in line) for line in data)
                wb.Close(False)
            except Exception as e:
                rec["role"] = "READ_FAILED:" + type(e).__name__
            finally:
                shutil.rmtree(tmp, ignore_errors=True)
            rows.append(rec)
            print(rec["path"], rec["rows"], rec["cols"])
    finally:
        excel.Quit()
    with (OUT / "R3_EXCEL_TEMPLATE_INVENTORY.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    print("total", len(rows))


if __name__ == "__main__":
    main()
