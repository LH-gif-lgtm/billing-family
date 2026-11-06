# -*- coding: utf-8 -*-
"""R3 aggregate source analysis for 25 and 23 (read-only copies)."""
from __future__ import annotations

import csv
import pathlib
import shutil
import struct
import sys
import tempfile
from datetime import datetime
from decimal import Decimal

import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3\R3_EVIDENCE")

SQL = [
    ("purchase_year", "SELECT Year(h.billdate) AS y, COUNT(*) AS lines, "
                      "SUM(p.aquantity) AS qty, SUM(p.sumamount) AS amount "
                      "FROM p_purchase h INNER JOIN p_purchasepart p ON p.billid=h.billid "
                      "WHERE h.billstate=1 GROUP BY Year(h.billdate) ORDER BY y"),
    ("sale_year", "SELECT Year(h.billdate) AS y, COUNT(*) AS lines, "
                  "SUM(s.aquantity) AS qty, SUM(s.sumamount) AS amount "
                  "FROM s_sale h INNER JOIN s_salepart s ON s.billid=h.billid "
                  "WHERE h.billstate=1 GROUP BY Year(h.billdate) ORDER BY y"),
    ("purchase_head_year", "SELECT Year(billdate) AS y, COUNT(*) AS bills, "
                           "SUM(payamount) AS payamount, SUM(sumamount) AS header_sum "
                           "FROM p_purchase WHERE billstate=1 GROUP BY Year(billdate) ORDER BY y"),
    ("sale_head_year", "SELECT Year(billdate) AS y, COUNT(*) AS bills, "
                       "SUM(reamount) AS reamount, SUM(sumamount) AS header_sum "
                       "FROM s_sale WHERE billstate=1 GROUP BY Year(billdate) ORDER BY y"),
    ("charge_year", "SELECT Year(billdate) AS y, COUNT(*) AS rows_n, SUM(factamt) AS factamt, "
                    "SUM(reamount) AS reamount, SUM(discamt) AS discamt "
                    "FROM a_charge WHERE billstate=1 GROUP BY Year(billdate) ORDER BY y"),
    ("pay_year", "SELECT Year(billdate) AS y, COUNT(*) AS rows_n, SUM(factamt) AS factamt, "
                 "SUM(payamount) AS payamount, SUM(discamt) AS discamt "
                 "FROM a_pay WHERE billstate=1 GROUP BY Year(billdate) ORDER BY y"),
    ("money_year", "SELECT Year(billdate) AS y, ioflag, COUNT(*) AS rows_n, "
                   "SUM(amount) AS amount FROM bill_money GROUP BY Year(billdate),ioflag "
                   "ORDER BY y,ioflag"),
    ("client_role", "SELECT isclientorsup, COUNT(*) AS n, SUM(credamount) AS credit "
                    "FROM B_Client GROUP BY isclientorsup"),
    ("goods_costtype", "SELECT costtypeid, COUNT(*) AS n FROM B_goods GROUP BY costtypeid"),
    ("stock_range", "SELECT MIN(billdate) AS min_date, MAX(billdate) AS max_date, "
                    "COUNT(*) AS n, SUM(quantity) AS qty, SUM(amount) AS amount FROM bill_goods"),
    ("purchase_line_range", "SELECT MIN(h.billdate) AS min_date, MAX(h.billdate) AS max_date, "
                            "COUNT(*) AS n FROM p_purchase h INNER JOIN p_purchasepart p "
                            "ON p.billid=h.billid WHERE h.billstate=1"),
    ("sale_line_range", "SELECT MIN(h.billdate) AS min_date, MAX(h.billdate) AS max_date, "
                        "COUNT(*) AS n FROM s_sale h INNER JOIN s_salepart p "
                        "ON p.billid=h.billid WHERE h.billstate=1"),
]


def recover_password(path: pathlib.Path) -> str:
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


def clean(v):
    if v is None:
        return ""
    if isinstance(v, datetime):
        return v.strftime("%Y-%m-%d %H:%M:%S")
    if isinstance(v, Decimal):
        return format(v, "f")
    return str(v)


def main() -> int:
    for db in ("25", "23"):
        src = ROOT / "DATA" / db / f"{db}.mdb"
        temp = pathlib.Path(tempfile.mkdtemp(prefix=f"r3-agg-{db}-"))
        work = temp / f"{db}.mdb"
        shutil.copy2(src, work)
        conn = win32com.client.Dispatch("ADODB.Connection")
        conn.Open(f"Provider=Microsoft.ACE.OLEDB.12.0;Data Source={work};"
                  f"Jet OLEDB:Database Password={recover_password(work)};Mode=Read;")
        try:
            for label, sql in SQL:
                try:
                    rs = conn.Execute(sql)[0]
                    names = [rs.Fields.Item(i).Name for i in range(rs.Fields.Count)]
                    rows = []
                    while not rs.EOF:
                        rows.append({names[i]: clean(rs.Fields.Item(i).Value)
                                     for i in range(len(names))})
                        rs.MoveNext()
                    path = OUT / f"R3_AGG_{db}_{label}.csv"
                    with path.open("w", encoding="utf-8-sig", newline="") as f:
                        w = csv.DictWriter(f, fieldnames=names)
                        w.writeheader()
                        w.writerows(rows)
                    print(db, label, rows)
                except Exception as e:
                    print(db, label, "ERROR", e)
        finally:
            conn.Close()
            shutil.rmtree(temp, ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
