# -*- coding: utf-8 -*-
"""Child process for R5 real-termination test."""
from __future__ import annotations
import importlib.util, pathlib, sys, time

ETL_PATH = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3\R3_EVIDENCE\etl_r3.py")
spec = importlib.util.spec_from_file_location("etl_r3", ETL_PATH)
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

MARKER = pathlib.Path(sys.argv[1])
DBDIR = pathlib.Path(sys.argv[2])
N = int(sys.argv[3])
orig = mod.ETL.ins
count = {"n": 0}


def ins(self, table, values):
    rid = orig(self, table, values)
    count["n"] += 1
    if count["n"] == N:
        MARKER.write_text("READY", encoding="utf-8")
        time.sleep(300)
    return rid


mod.ETL.ins = ins
etl = mod.ETL(DBDIR, True, None, ["23", "25"])
sys.exit(etl.run())
