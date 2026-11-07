# -*- coding: utf-8 -*-
"""R5 real process termination + restart test."""
from __future__ import annotations
import json, pathlib, sqlite3, subprocess, sys, time

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
OUT = BASE / "docs/trade-fusion/p3-closure-r5"
DIR = BASE / "target" / "r5-rehearsal" / "crash" / "staging" / "db"
MARK = BASE / "target" / "r5-rehearsal" / "crash" / "marker.txt"
CHILD = OUT / "R5_EVIDENCE" / "crash_run_r5.py"
PY = sys.executable


def count(db):
    if not db.exists():
        return {}
    c = sqlite3.connect(db)
    out = {"integrity": c.execute("PRAGMA integrity_check").fetchone()[0]}
    out["biz_document"] = c.execute("SELECT COUNT(*) FROM biz_document").fetchone()[0]
    out["biz_document_line"] = c.execute("SELECT COUNT(*) FROM biz_document_line").fetchone()[0]
    out["biz_party"] = c.execute("SELECT COUNT(*) FROM biz_party").fetchone()[0]
    out["biz_stock_ledger"] = c.execute("SELECT COUNT(*) FROM biz_stock_ledger").fetchone()[0]
    c.close()
    return out


def main():
    MARK.parent.mkdir(parents=True, exist_ok=True)
    if MARK.exists():
        MARK.unlink()
    proc = subprocess.Popen([PY, "-I", str(CHILD), str(MARK), str(DIR), "100"],
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    for _ in range(120):
        if MARK.exists():
            break
        time.sleep(0.5)
    killed = False
    if MARK.exists():
        proc.kill()
        killed = True
    proc.wait(timeout=30)
    db = DIR / "staging.db"
    after = count(db)
    retry = subprocess.run([PY, "-I", str(BASE / "docs/trade-fusion/p3-closure-r3/R3_EVIDENCE/etl_r3.py"),
                            "--staging-dir", str(DIR), "--fresh"],
                           capture_output=True, text=True, timeout=300)
    rec = {"marker_seen": MARK.exists(), "killed": killed,
           "child_exit": proc.returncode, "after_kill": after,
           "retry_exit": retry.returncode,
           "retry_tail": retry.stdout[-800:], "retry_stderr": retry.stderr[-300:]}
    (OUT / "R5_D_CRASH_DATA.json").write_text(json.dumps(rec, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(rec, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
