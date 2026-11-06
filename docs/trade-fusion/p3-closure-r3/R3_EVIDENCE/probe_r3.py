# -*- coding: utf-8 -*-
"""Targeted read-only probe for R3. All originals are copied to temp first."""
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

QUERIES = {
    "25": [
        ("B_FNAccounts", "SELECT * FROM B_FNAccounts"),
        ("Report", "SELECT * FROM Report"),
        ("ReportDefault", "SELECT * FROM ReportDefault"),
        ("sys_CodPrintTemp", "SELECT * FROM sys_CodPrintTemp"),
        ("sys_PrintDataPar", "SELECT * FROM sys_PrintDataPar"),
        ("f_bankcash", "SELECT TOP 200 * FROM f_bankcash"),
        ("Data_R_CashBank_More", "SELECT * FROM Data_R_CashBank_More"),
        ("Data_R_CashBank_MoreTemp", "SELECT * FROM Data_R_CashBank_MoreTemp"),
        ("bill_money_out", "SELECT * FROM bill_money WHERE ioflag=-1 ORDER BY billdate,id"),
        ("bill_money_all", "SELECT * FROM bill_money ORDER BY billdate,id"),
        ("purchase_head", "SELECT * FROM p_purchase ORDER BY billdate,billid"),
        ("sale_head", "SELECT * FROM s_sale ORDER BY billdate,billid"),
    ],
    "23": [
        ("B_FNAccounts", "SELECT * FROM B_FNAccounts"),
        ("Report", "SELECT * FROM Report"),
        ("ReportDefault", "SELECT * FROM ReportDefault"),
        ("sys_CodPrintTemp", "SELECT * FROM sys_CodPrintTemp"),
        ("sys_PrintDataPar", "SELECT * FROM sys_PrintDataPar"),
        ("f_bankcash", "SELECT TOP 200 * FROM f_bankcash"),
        ("Data_R_CashBank_More", "SELECT * FROM Data_R_CashBank_More"),
        ("Data_R_CashBank_MoreTemp", "SELECT * FROM Data_R_CashBank_MoreTemp"),
        ("a_pay", "SELECT * FROM a_pay ORDER BY billdate,billid"),
        ("purchase_head", "SELECT * FROM p_purchase ORDER BY billdate,billid"),
        ("sale_head", "SELECT * FROM s_sale ORDER BY billdate,billid"),
    ],
}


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
    if isinstance(v, bytes):
        return "0x" + v.hex()
    return str(v)


def main() -> int:
    for db_id, items in QUERIES.items():
        src = (ROOT / "DATA" / db_id / f"{db_id}.mdb") if db_id in ("25", "23") else None
        temp = pathlib.Path(tempfile.mkdtemp(prefix=f"r3-probe-{db_id}-"))
        work = temp / f"{db_id}.mdb"
        shutil.copy2(src, work)
        conn = win32com.client.Dispatch("ADODB.Connection")
        pwd = recover_password(work)
        conn.Open(f"Provider=Microsoft.ACE.OLEDB.12.0;Data Source={work};"
                  f"Jet OLEDB:Database Password={pwd};Mode=Read;")
        try:
            for label, sql in items:
                rs = conn.Execute(sql)[0]
                names = [rs.Fields.Item(i).Name for i in range(rs.Fields.Count)]
                rows = []
                while not rs.EOF:
                    rows.append({names[i]: clean(rs.Fields.Item(i).Value)
                                 for i in range(len(names))})
                    rs.MoveNext()
                path = OUT / f"R3_PROBE_{db_id}_{label}.csv"
                with path.open("w", encoding="utf-8-sig", newline="") as f:
                    w = csv.DictWriter(f, fieldnames=names)
                    w.writeheader()
                    w.writerows(rows)
                print(db_id, label, len(rows), len(names))
        finally:
            conn.Close()
            shutil.rmtree(temp, ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
