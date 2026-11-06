# -*- coding: utf-8 -*-
"""Extract full 23/25 client and goods master rows from read-only copies."""
from __future__ import annotations
import csv, hashlib, pathlib, shutil, struct, tempfile

import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r4\R4_EVIDENCE")
XOR = [0x6aba,0x37ec,0xd561,0xfa9c,0xcffa,0xe628,0x272f,0x608a,0x0568,0x367b,
       0xe3c9,0xb1df,0x654b,0x4313,0x3ef3,0x33b1,0xf008,0x5b79,0x24ae,0x2a7c]


def password(path):
    data = path.read_bytes()[:4096]
    words = list(struct.unpack("<20H", data[0x42:0x42+40]))
    magic = struct.unpack("<H", data[0x66:0x68])[0] ^ XOR[18]
    out = []
    for i in range(18):
        v = words[i] ^ XOR[i]
        if v > 255:
            v ^= magic
        out.append(v & 255)
    return bytes(out).split(b"\x00")[0].decode("latin1")


def main():
    for db in ("23", "25"):
        src = ROOT / "DATA" / db / f"{db}.mdb"
        tmp = pathlib.Path(tempfile.mkdtemp(prefix=f"r4-master-{db}-"))
        work = tmp / f"{db}.mdb"
        shutil.copy2(src, work)
        if hashlib.sha256(src.read_bytes()).hexdigest() != hashlib.sha256(work.read_bytes()).hexdigest():
            raise RuntimeError("copy hash mismatch")
        conn = win32com.client.Dispatch("ADODB.Connection")
        conn.Open("Provider=Microsoft.ACE.OLEDB.12.0;Data Source=%s;Jet OLEDB:Database Password=%s;Mode=Read;"
                  % (work, password(work)))
        try:
            for label, sql in (("clients", "SELECT * FROM B_Client ORDER BY cliid"),
                               ("goods", "SELECT * FROM B_goods ORDER BY id")):
                rs = conn.Execute(sql)[0]
                names = [rs.Fields.Item(i).Name for i in range(rs.Fields.Count)]
                rows = []
                while not rs.EOF:
                    rows.append({names[i]: "" if rs.Fields.Item(i).Value is None
                                 else str(rs.Fields.Item(i).Value) for i in range(len(names))})
                    rs.MoveNext()
                path = OUT / f"R4_MASTERS_{db}_{label}.csv"
                with path.open("w", encoding="utf-8-sig", newline="") as f:
                    w = csv.DictWriter(f, fieldnames=names)
                    w.writeheader(); w.writerows(rows)
                print(db, label, len(rows))
        finally:
            conn.Close()
            shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
