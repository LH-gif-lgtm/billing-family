# -*- coding: utf-8 -*-
"""R5 archive the 7 excluded historical records as read-only JSONL."""
from __future__ import annotations
import csv, hashlib, json, pathlib, shutil, struct, tempfile

import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r5\R5_EVIDENCE")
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


def clean(v):
    if v is None:
        return None
    if isinstance(v, bytes):
        return "0x" + v.hex()
    return str(v)


def main():
    rows = []
    for db in ("23", "25"):
        src = ROOT / "DATA" / db / f"{db}.mdb"
        tmp = pathlib.Path(tempfile.mkdtemp(prefix=f"r5-archive-{db}-"))
        work = tmp / f"{db}.mdb"
        shutil.copy2(src, work)
        conn = win32com.client.Dispatch("ADODB.Connection")
        conn.Open("Provider=Microsoft.ACE.OLEDB.12.0;Data Source=%s;"
                  "Jet OLEDB:Database Password=%s;Mode=Read;" % (work, password(work)))
        try:
            queries = []
            if db == "23":
                queries = [
                    ("p_purchase", "SELECT * FROM p_purchase WHERE billid=378"),
                    ("p_purchasepart", "SELECT * FROM p_purchasepart WHERE billid=378 ORDER BY itemno"),
                    ("s_sale", "SELECT * FROM s_sale WHERE billid=638"),
                    ("s_salepart", "SELECT * FROM s_salepart WHERE billid=638 ORDER BY itemno"),
                ]
            else:
                queries = [
                    ("s_sale", "SELECT * FROM s_sale WHERE billid=267"),
                    ("s_salepart", "SELECT * FROM s_salepart WHERE billid=267 ORDER BY itemno"),
                ]
            for table, sql in queries:
                rs = conn.Execute(sql)[0]
                names = [rs.Fields.Item(i).Name for i in range(rs.Fields.Count)]
                while not rs.EOF:
                    rows.append({"source_account": db, "source_table": table,
                                 "source_primary_key": str(rs.Fields.Item(names.index("billid")).Value)
                                 + "/" + str(rs.Fields.Item(names.index("itemno")).Value)
                                 if "itemno" in names else str(rs.Fields.Item(names.index("billid")).Value),
                                 "record": {names[i]: clean(rs.Fields.Item(i).Value)
                                            for i in range(len(names))}})
                    rs.MoveNext()
        finally:
            conn.Close()
            shutil.rmtree(tmp, ignore_errors=True)
    payload = "".join(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n" for r in rows)
    (OUT / "R5_SEVEN_EXCLUDED_ARCHIVE.jsonl").write_text(payload, encoding="utf-8")
    print("rows", len(rows), "sha", hashlib.sha256(payload.encode("utf-8")).hexdigest())


if __name__ == "__main__":
    main()
