# -*- coding: utf-8 -*-
"""R5 disk-full, WAL and corruption tests."""
from __future__ import annotations
import json, pathlib, shutil, sqlite3

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
SRC = BASE / "target" / "r5-rehearsal" / "staging" / "db" / "staging.db"
OUT = BASE / "docs/trade-fusion/p3-closure-r5"
DIR = BASE / "target" / "r5-rehearsal" / "storage"


def main():
    DIR.mkdir(parents=True, exist_ok=True)
    res = {}
    # controlled SQLite FULL: small database with a page cap
    full = DIR / "diskfull.db"
    if full.exists():
        full.unlink()
    c = sqlite3.connect(full)
    c.execute("CREATE TABLE t(x BLOB)")
    c.execute("PRAGMA max_page_count=10")
    err = ""
    inserted = 0
    for i in range(1000):
        try:
            c.execute("INSERT INTO t VALUES(?)", (b"x" * 4096,))
            inserted += 1
        except Exception as e:
            err = type(e).__name__ + ":" + str(e)[:200]
            break
    c.rollback()
    c.close()
    res["sqlite_full"] = {"inserted_before_error": inserted, "error": err}

    # WAL: uncheckpointed commit, copy main only vs backup API
    wal = DIR / "wal.db"
    shutil.copy2(SRC, wal)
    w = sqlite3.connect(wal)
    w.execute("PRAGMA journal_mode=WAL")
    w.execute("INSERT INTO biz_operator(id,code,name,status,created_at,updated_at) "
              "VALUES(999999,'WALTEST','WALTEST','ACTIVE','2026-01-01 00:00:00','2026-01-01 00:00:00')")
    w.commit()
    main_only = DIR / "wal-main-only.db"
    shutil.copyfile(wal, main_only)
    c1 = sqlite3.connect(main_only)
    has1 = c1.execute("SELECT COUNT(*) FROM biz_operator WHERE id=999999").fetchone()[0]
    integrity1 = c1.execute("PRAGMA integrity_check").fetchone()[0]
    c1.close()
    consistent = DIR / "wal-consistent.db"
    c2 = sqlite3.connect(consistent)
    w.backup(c2)
    has2 = c2.execute("SELECT COUNT(*) FROM biz_operator WHERE id=999999").fetchone()[0]
    c2.close()
    w.close()
    res["wal"] = {"main_only_has_row": has1, "backup_api_has_row": has2,
                  "main_only_integrity": integrity1}

    bad = DIR / "truncated.db"
    shutil.copyfile(SRC, bad)
    data = bad.read_bytes()[:100]
    bad.write_bytes(data)
    try:
        c = sqlite3.connect(bad)
        res["truncated"] = c.execute("PRAGMA integrity_check").fetchone()[0]
        c.close()
    except Exception as e:
        res["truncated"] = "FAILED:" + type(e).__name__
    (OUT / "R5_D_STORAGE_DATA.json").write_text(json.dumps(res, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
