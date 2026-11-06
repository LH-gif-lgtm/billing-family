# -*- coding: utf-8 -*-
"""R3 read-only Access forensic extractor.

Copies every original to an isolated temp directory, recovers the Jet4 password
in memory only, opens with ADO Mode=Read, and writes evidence under R3_EVIDENCE.

No original is written, repaired, compacted or connected by the old program.
Passwords are never printed or persisted.
"""
from __future__ import annotations

import csv
import hashlib
import json
import pathlib
import shutil
import struct
import sys
import tempfile
import traceback
from datetime import datetime
from decimal import Decimal

import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3")
EVID = OUT / "R3_EVIDENCE"
DATA = EVID / "data"
DATA.mkdir(parents=True, exist_ok=True)
DICT_CSV = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure\P3C_ACCESS_DATA_DICTIONARY.csv")

DBS = [
    ("25", ROOT / "DATA" / "25" / "25.mdb"),
    ("23", ROOT / "DATA" / "23" / "23.mdb"),
    ("AccSet", ROOT / "DATA" / "AccSet.mdb"),
    ("XGJMini", ROOT / "DATA" / "XGJMini" / "XGJMini.mdb"),
    ("Sample", ROOT / "DefaultData" / "Sample.mdb"),
    ("DefaultXGJMini", ROOT / "DefaultData" / "XGJMini.mdb"),
]
MJP_DIR = ROOT / "DATA" / "23" / "BackUpData"


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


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
    if isinstance(v, (datetime,)):
        return v.strftime("%Y-%m-%d %H:%M:%S")
    if isinstance(v, Decimal):
        return format(v, "f")
    if isinstance(v, bytes):
        return "0x" + v.hex()
    return str(v)


def quote(name: str) -> str:
    return "[" + name.replace("]", "]]") + "]"


class Session:
    def __init__(self, path: pathlib.Path):
        self.path = path
        self.conn = None
        self.tempdir = None

    def open(self):
        self.tempdir = pathlib.Path(tempfile.mkdtemp(prefix="r3-access-"))
        work = self.tempdir / (self.path.stem + ".mdb")
        shutil.copy2(self.path, work)
        pwd = recover_password(work)
        self.conn = win32com.client.Dispatch("ADODB.Connection")
        self.conn.Open(f"Provider=Microsoft.ACE.OLEDB.12.0;Data Source={work};"
                       f"Jet OLEDB:Database Password={pwd};Mode=Read;")
        return self

    def query(self, sql: str):
        rs = self.conn.Execute(sql)[0]
        fields = [(rs.Fields.Item(i).Name, rs.Fields.Item(i).Type,
                   rs.Fields.Item(i).DefinedSize) for i in range(rs.Fields.Count)]
        rows = []
        while not rs.EOF:
            rows.append({fields[i][0]: rs.Fields.Item(i).Value for i in range(len(fields))})
            rs.MoveNext()
        return fields, rows

    def close(self):
        try:
            if self.conn is not None:
                self.conn.Close()
        except Exception:
            pass
        if self.tempdir:
            shutil.rmtree(self.tempdir, ignore_errors=True)


def write_csv(path: pathlib.Path, fields, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=fields, extrasaction="ignore")
        w.writeheader()
        for r in rows:
            w.writerow({k: clean(r.get(k)) for k in fields})
    print(f"{path.name}: {len(rows)} rows")


def write_jsonl(path: pathlib.Path, rows):
    with path.open("w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write(json.dumps({k: clean(v) for k, v in r.items()},
                               ensure_ascii=False) + "\n")
    print(f"{path.name}: {len(rows)} rows")


_TABLE_CACHE = {}


def load_dictionary_tables():
    if _TABLE_CACHE:
        return _TABLE_CACHE
    with DICT_CSV.open(encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            _TABLE_CACHE.setdefault(r["source_database"], [])
            if r["table_name"] not in _TABLE_CACHE[r["source_database"]]:
                _TABLE_CACHE[r["source_database"]].append(r["table_name"])
    for k in _TABLE_CACHE:
        _TABLE_CACHE[k].sort()
    return _TABLE_CACHE


def table_fields(s: Session, table: str):
    try:
        fields, _ = s.query(f"SELECT TOP 1 * FROM {quote(table)}")
        return fields
    except Exception:
        return []


def table_count(s: Session, table: str):
    try:
        _, rows = s.query(f"SELECT COUNT(*) AS N FROM {quote(table)}")
        return int(rows[0]["N"])
    except Exception:
        return None


def main() -> int:
    source_rows = []
    table_rows = []
    field_rows = []
    mjp_rows = []
    apay_rows = []
    charge_rows = []
    candidate_rows = []

    for db_id, path in DBS:
        if not path.exists():
            source_rows.append({"db_id": db_id, "path": str(path), "status": "MISSING"})
            continue
        digest = sha256(path)
        print(f"OPEN {db_id} {path.name} {digest[:12]}")
        s = Session(path)
        try:
            s.open()
            tables = load_dictionary_tables().get(db_id, [])
            source_rows.append({
                "db_id": db_id, "path": str(path), "filename": path.name,
                "size": path.stat().st_size, "sha256": digest,
                "tables": len(tables), "status": "OPENED_READ_ONLY"})
            for t in tables:
                fields = table_fields(s, t)
                n = table_count(s, t)
                table_rows.append({"db_id": db_id, "table": t, "rows": n,
                                   "fields": len(fields)})
                for name, typ, size in fields:
                    field_rows.append({"db_id": db_id, "table": t, "field": name,
                                       "ado_type": typ, "defined_size": size})
                low = t.lower()
                if any(k in low for k in
                       ("pay", "charge", "money", "fund", "bank", "cash", "fee",
                        "expense", "otherin", "otherout", "attach", "file", "image",
                        "photo", "report", "print", "cod", "balance", "opening")):
                    _, probe = s.query(f"SELECT TOP 3 * FROM {quote(t)}")
                    candidate_rows.append({"db_id": db_id, "table": t, "rows": n,
                                           "sample_json": json.dumps(
                                               {k: clean(v) for k, v in probe[0].items()},
                                               ensure_ascii=False) if probe else ""})
                if low in ("a_pay", "a_charge", "bill_money", "b_fnaccounts"):
                    _, rows = s.query(f"SELECT * FROM {quote(t)}")
                    for r in rows:
                        r["_db"] = db_id
                        r["_table"] = t
                        (apay_rows if low == "a_pay" else
                         charge_rows if low == "a_charge" else
                         charge_rows).append(r)
        except Exception as e:
            source_rows.append({"db_id": db_id, "path": str(path), "filename": path.name,
                                "size": path.stat().st_size if path.exists() else "",
                                "sha256": digest, "tables": "",
                                "status": "OPEN_FAILED:" + type(e).__name__,
                                "error": str(e)[:300]})
            print("  FAILED", e)
        finally:
            s.close()

    write_csv(EVID / "R3_SOURCE_INVENTORY.csv",
              ["db_id", "path", "filename", "size", "sha256", "tables", "status", "error"],
              source_rows)
    write_csv(EVID / "R3_DB_TABLE_INVENTORY.csv",
              ["db_id", "table", "rows", "fields"], table_rows)
    write_csv(EVID / "R3_DB_FIELD_INVENTORY.csv",
              ["db_id", "table", "field", "ado_type", "defined_size"], field_rows)
    write_csv(EVID / "R3_PAYMENT_CANDIDATE_TABLES.csv",
              ["db_id", "table", "rows", "sample_json"], candidate_rows)
    write_jsonl(EVID / "R3_APAY_ROWS.jsonl", apay_rows)
    write_jsonl(EVID / "R3_CHARGE_FUND_ACCOUNT_ROWS.jsonl", charge_rows)

    # MJP lineage: only database backups are opened; patch/layout files are
    # registered without pretending they are databases.
    if ROOT.exists():
        for p in sorted(ROOT.rglob("*.mjp")):
            low = str(p).lower()
            if "\\backupdata\\" in low:
                kind = "ACCESS_BACKUP_MJP"
            elif "\\scriptfilename\\" in low:
                kind = "PATCH_MJP"
            elif "\\tolayout\\" in low or "\\toreport\\" in low:
                kind = "LAYOUT_MJP"
            else:
                kind = "OTHER_MJP"
            rec = {"path": str(p.relative_to(ROOT)), "filename": p.name,
                   "size": p.stat().st_size, "sha256": sha256(p), "kind": kind,
                   "status": "", "tables": "", "apay_rows": "",
                   "min_date": "", "max_date": "", "error": ""}
            if kind != "ACCESS_BACKUP_MJP":
                rec["status"] = "NOT_A_DATABASE_BACKUP"
                mjp_rows.append(rec)
                continue
            s = Session(p)
            try:
                s.open()
                tables = load_dictionary_tables().get("23", [])
                rec["tables"] = len(tables)
                if "a_pay" in tables:
                    rec["apay_rows"] = table_count(s, "a_pay")
                _, rng = s.query("SELECT MIN(billdate) AS mn, MAX(billdate) AS mx FROM bill_goods")
                rec["min_date"] = clean(rng[0]["mn"]) if rng else ""
                rec["max_date"] = clean(rng[0]["mx"]) if rng else ""
                rec["status"] = "OPENED_READ_ONLY"
            except Exception as e:
                rec["status"] = "OPEN_FAILED"
                rec["error"] = (type(e).__name__ + ": " + str(e))[:300]
            finally:
                s.close()
            mjp_rows.append(rec)
            print("MJP", p.name, rec["status"], rec["tables"], rec["apay_rows"],
                  rec["min_date"], rec["max_date"])
        write_csv(EVID / "R3_MJP_OPEN_RESULTS.csv",
                  ["path", "filename", "size", "sha256", "kind", "status", "tables",
                   "apay_rows", "min_date", "max_date", "error"], mjp_rows)

    print("DONE")
    return 0


if __name__ == "__main__":
    sys.exit(main())
