# -*- coding: utf-8 -*-
"""Execute three additional R4-F fault checks."""
from __future__ import annotations
import json, pathlib, shutil, sqlite3

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
ST = BASE / "target" / "r4-staging"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"
DB = ST / "db" / "staging.db"
ATT = ST / "attachments"
FAIL = ST / "fail"


def main():
    FAIL.mkdir(parents=True, exist_ok=True)
    out = {}
    # F01 backup to nonexistent directory
    try:
        shutil.copy2(DB, FAIL / "no-such-dir" / "backup.db")
        out["F01"] = "NOT_REJECTED"
    except Exception as e:
        out["F01"] = "REJECTED:" + type(e).__name__
    # F09 attachment missing: copy 47/48 to temp
    missing = FAIL / "attachments-missing"
    if missing.exists():
        shutil.rmtree(missing)
    missing.mkdir()
    files = sorted(ATT.glob("*"))
    for p in files[:47]:
        shutil.copy2(p, missing / p.name)
    out["F09"] = f"copied={len(list(missing.glob('*')))}/expected={len(files)} missing={len(files)-len(list(missing.glob('*')))}"
    # F14 read-only target insert
    ro = FAIL / "readonly.db"
    shutil.copy2(DB, ro)
    c = sqlite3.connect(f"file:{ro.as_posix()}?mode=ro", uri=True)
    try:
        c.execute("INSERT INTO biz_operator(id,code,name,status,created_at,updated_at) "
                  "VALUES(999,'X','X','ACTIVE','2026-01-01 00:00:00','2026-01-01 00:00:00')")
        out["F14"] = "NOT_REJECTED"
    except Exception as e:
        out["F14"] = "REJECTED:" + type(e).__name__
    c.close()
    (OUT / "R4_F_AUX_FAULT_RESULTS.json").write_text(
        json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    print(out)


if __name__ == "__main__":
    main()
