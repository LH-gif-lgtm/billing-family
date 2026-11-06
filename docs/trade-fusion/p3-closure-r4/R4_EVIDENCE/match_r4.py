# -*- coding: utf-8 -*-
"""R4-A master-data matching and ledger identity evidence."""
from __future__ import annotations
import csv, difflib, pathlib, re
from collections import Counter

BASE = pathlib.Path(r"C:\Users\L.L\Desktop\billing")
E = BASE / "docs/trade-fusion/p3-closure-r4/R4_EVIDENCE"
OUT = BASE / "docs/trade-fusion/p3-closure-r4"


def rows(name):
    with (E / name).open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def norm(s):
    s = (s or "").strip().lower()
    s = re.sub(r"\s+", "", s)
    s = s.replace("临时供应商", "")
    s = s.replace("有限责任公司", "").replace("有限公司", "")
    return s


def role(v):
    return "CUSTOMER" if str(v) == "1" else "SUPPLIER"


def best(src, cand, key_name, key_code, key_role, n=3):
    sn = norm(src[key_name])
    sr = role(src[key_role])
    scored = []
    for c in cand:
        cn = norm(c[key_name])
        cr = role(c[key_role])
        score = difflib.SequenceMatcher(None, sn, cn).ratio()
        code_same = str(src[key_code]) == str(c[key_code])
        scored.append((score, code_same, cr == sr, c, cn, cr))
    scored.sort(key=lambda x: (x[0], x[1], x[2]), reverse=True)
    return scored[:n]


def main():
    c23, c25 = rows("R4_MASTERS_23_clients.csv"), rows("R4_MASTERS_25_clients.csv")
    g23, g25 = rows("R4_MASTERS_23_goods.csv"), rows("R4_MASTERS_25_goods.csv")
    out = []
    conflicts = []

    def match(src, cand, account, obj, name_key, code_key, role_key, id_key):
        sn = norm(src[name_key]); sr = role(src[role_key])
        ranked = best(src, cand, name_key, code_key, role_key)
        score, code_same, same_role, c, cn, cr = ranked[0]
        if code_same and sn == cn and sr == cr:
            status = "EXACT_MATCH"
        elif sn == cn and sr == cr:
            status = "EXACT_MATCH_NAME"
        elif code_same and (sn != cn or sr != cr):
            status = "CONFLICT"
        elif code_same and score < 1.0:
            status = "CONFLICT"
        elif sn == cn and sr != cr:
            status = "CONFLICT"
        elif score >= 0.90 and sr == cr:
            status = "PROBABLE_MATCH"
        elif score >= 0.75 and sr == cr:
            status = "NEEDS_MANUAL_CONFIRMATION"
        else:
            status = "UNMATCHED"
        rec = {
            "object_type": obj, "source_account": account,
            "source_id": src[id_key], "source_code": src[code_key],
            "source_name": src[name_key], "source_role": sr,
            "candidate_account": "25" if account == "23" else "23",
            "candidate_id": c[id_key] if c else "",
            "candidate_code": c[code_key] if c else "",
            "candidate_name": c[name_key] if c else "",
            "candidate_role": cr if c else "",
            "name_score": f"{score:.3f}", "same_code": "YES" if code_same else "NO",
            "status": status,
            "evidence": "normalized name+role+code; fuzzy score",
        }
        out.append(rec)
        if status not in ("EXACT_MATCH", "EXACT_MATCH_NAME"):
            conflicts.append(rec)

    for x in c23:
        match(x, c25, "23", "PARTY", "sname", "clicode", "isclientorsup", "cliid")
    for x in c25:
        match(x, c23, "25", "PARTY", "sname", "clicode", "isclientorsup", "cliid")
    for x in g23:
        match(x, g25, "23", "GOODS", "name", "code", "unit", "id")
    for x in g25:
        match(x, g23, "25", "GOODS", "name", "code", "unit", "id")

    with (OUT / "R4_A_MASTER_DATA_MATCH.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(out[0]))
        w.writeheader(); w.writerows(out)
    with (OUT / "R4_A_UNRESOLVED_CONFLICTS.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(conflicts[0]))
        w.writeheader(); w.writerows(conflicts)

    print("match rows", len(out), Counter(r["status"] for r in out))
    print("conflicts", len(conflicts))


if __name__ == "__main__":
    main()
