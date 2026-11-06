# -*- coding: utf-8 -*-
"""R3 isolated staging ETL: reads temp copies of 23/25, writes only staging."""
from __future__ import annotations
import argparse, hashlib, json, pathlib, shutil, sqlite3, struct, sys, tempfile, uuid
from collections import Counter
from datetime import datetime
from decimal import Decimal, ROUND_HALF_UP
import win32com.client

ROOT = pathlib.Path(r"C:\Users\L.L\Desktop\小管家商贸通")
MIG = pathlib.Path(r"C:\Users\L.L\Desktop\billing\src\main\resources\db\migration")
OUT = pathlib.Path(r"C:\Users\L.L\Desktop\billing\docs\trade-fusion\p3-closure-r3\R3_EVIDENCE")
SYS = 1
Q4, Q6, Q2 = Decimal("0.0001"), Decimal("0.000001"), Decimal("0.01")

DEFS = {
"biz_unit": (("code","name","decimal_places","status","created_at","updated_at"),"INSERT INTO biz_unit(code,name,decimal_places,status,created_at,updated_at) VALUES(?,?,?,?,?,?)"),
"biz_warehouse": (("code","name","address","manager","phone","is_default","status","created_at","updated_at"),"INSERT INTO biz_warehouse(code,name,address,manager,phone,is_default,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)"),
"biz_party": (("code","name","contact","phone","address","tax_no","status","created_at","updated_at"),"INSERT INTO biz_party(code,name,contact,phone,address,tax_no,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)"),
"biz_party_role": (("party_id","role","created_at"),"INSERT INTO biz_party_role(party_id,role,created_at) VALUES(?,?,?)"),
"biz_goods": (("code","name","goods_type","base_unit_id","tax_rate_bp","status","remark","created_at","updated_at"),"INSERT INTO biz_goods(code,name,goods_type,base_unit_id,tax_rate_bp,status,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)"),
"biz_sku": (("goods_id","sku_code","spec","base_unit_id","status","created_at","updated_at"),"INSERT INTO biz_sku(goods_id,sku_code,spec,base_unit_id,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)"),
"biz_sku_unit": (("sku_id","unit_id","numerator","denominator","is_base","created_at"),"INSERT INTO biz_sku_unit(sku_id,unit_id,numerator,denominator,is_base,created_at) VALUES(?,?,?,?,?,?)"),
"biz_business_event": (("event_id","event_type","aggregate_type","aggregate_id","actor","request_id","trace_id","occurred_at","status","summary"),"INSERT INTO biz_business_event(event_id,event_type,aggregate_type,aggregate_id,actor,request_id,trace_id,occurred_at,status,summary) VALUES(?,?,?,?,?,?,?,?,?,?)"),
"biz_document": (("document_no","document_type","document_subtype","status","document_date","posting_date","party_id","warehouse_id","currency","total_amount_minor","total_quantity_scaled","operator_id","source_document_id","business_event_id","remark","posted_at","posted_by","created_at","updated_at"),"INSERT INTO biz_document(document_no,document_type,document_subtype,status,document_date,posting_date,party_id,warehouse_id,currency,total_amount_minor,total_quantity_scaled,operator_id,source_document_id,business_event_id,remark,posted_at,posted_by,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"),
"biz_document_line": (("document_id","line_no","sku_id","unit_id","conversion_numerator","conversion_denominator","quantity_scaled","unit_price_scaled","amount_minor","tax_rate_bp","description_snapshot","source_line_id","created_at"),"INSERT INTO biz_document_line(document_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,amount_minor,tax_rate_bp,description_snapshot,source_line_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)"),
"biz_payable": (("document_id","party_id","gross_amount_minor","original_amount_minor","paid_minor","returned_minor","offset_minor","balance_minor","status","due_date","created_at","updated_at"),"INSERT INTO biz_payable(document_id,party_id,gross_amount_minor,original_amount_minor,paid_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)"),
"biz_receivable": (("document_id","party_id","gross_amount_minor","original_amount_minor","received_minor","returned_minor","offset_minor","balance_minor","status","due_date","created_at","updated_at"),"INSERT INTO biz_receivable(document_id,party_id,gross_amount_minor,original_amount_minor,received_minor,returned_minor,offset_minor,balance_minor,status,due_date,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)"),
"biz_stock_ledger": (("document_id","document_line_id","sku_id","warehouse_id","direction","quantity_scaled","unit_cost_scaled","amount_minor","business_event_id","created_at"),"INSERT INTO biz_stock_ledger(document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,unit_cost_scaled,amount_minor,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)"),
"biz_cost_entry": (("document_id","document_line_id","sku_id","warehouse_id","direction","quantity_scaled","amount_minor","unit_cost_scaled","algorithm","algorithm_version","source_document_id","source_line_id","source_layer_id","status","business_event_id","created_at"),"INSERT INTO biz_cost_entry(document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,amount_minor,unit_cost_scaled,algorithm,algorithm_version,source_document_id,source_line_id,source_layer_id,status,business_event_id,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"),
"biz_payment": (("payment_no","party_id","fund_account_id","amount_minor","allocated_minor","status","payment_date","operator_id","business_event_id","created_at","updated_at"),"INSERT INTO biz_payment(payment_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)"),
"biz_fund_ledger": (("fund_account_id","direction","amount_minor","payment_id","business_event_id","created_at"),"INSERT INTO biz_fund_ledger(fund_account_id,direction,amount_minor,payment_id,business_event_id,created_at) VALUES(?,?,?,?,?,?)"),
"biz_disbursement": (("disbursement_no","party_id","fund_account_id","amount_minor","allocated_minor","status","payment_date","operator_id","business_event_id","created_at","updated_at"),"INSERT INTO biz_disbursement(disbursement_no,party_id,fund_account_id,amount_minor,allocated_minor,status,payment_date,operator_id,business_event_id,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)"),
"biz_disbursement_fund_ledger": (("fund_account_id","amount_minor","disbursement_id","business_event_id","created_at"),"INSERT INTO biz_disbursement_fund_ledger(fund_account_id,amount_minor,disbursement_id,business_event_id,created_at) VALUES(?,?,?,?,?)"),
"biz_fund_account": (("code","name","account_type","currency","is_default","status","remark","created_at","updated_at"),"INSERT INTO biz_fund_account(code,name,account_type,currency,is_default,status,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)"),
"biz_operator": (("id","code","name","identity_id","status","created_at","updated_at"),"INSERT INTO biz_operator(id,code,name,identity_id,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)"),
"biz_stock_balance": (("sku_id","warehouse_id","quantity_scaled","updated_at"),"INSERT INTO biz_stock_balance(sku_id,warehouse_id,quantity_scaled,updated_at) VALUES(?,?,?,?)"),
}

def q(v, quantum=Q2): return Decimal(str(v or 0)).quantize(quantum, rounding=ROUND_HALF_UP)
def minor(v): return int(q(v, Q2) * 100)
def scaled(v, scale=4): return int(q(v, Q4 if scale == 4 else Q6) * (10 ** scale))
def iso(v):
    if v is None: return ""
    if isinstance(v, datetime): return v.strftime("%Y-%m-%d %H:%M:%S")
    return str(v).replace("T", " ")[:19]
def day(v): return iso(v)[:10]
def canon(row):
    payload = json.dumps({k: ("" if v is None else str(v)) for k, v in sorted(row.items())}, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()

def password(path):
    data = path.read_bytes()[:4096]
    xor = [0x6aba,0x37ec,0xd561,0xfa9c,0xcffa,0xe628,0x272f,0x608a,0x0568,0x367b,0xe3c9,0xb1df,0x654b,0x4313,0x3ef3,0x33b1,0xf008,0x5b79,0x24ae,0x2a7c]
    words = list(struct.unpack("<20H", data[0x42:0x42+40]))
    magic = struct.unpack("<H", data[0x66:0x68])[0] ^ xor[18]
    out = []
    for i in range(18):
        v = words[i] ^ xor[i]
        if v > 255: v ^= magic
        out.append(v & 255)
    return bytes(out).split(b"\x00")[0].decode("latin1")

class Source:
    def __init__(self, db):
        self.tmp = pathlib.Path(tempfile.mkdtemp(prefix=f"r3-etl-{db}-"))
        self.work = self.tmp / f"{db}.mdb"
        shutil.copy2(ROOT / "DATA" / db / f"{db}.mdb", self.work)
        if hashlib.sha256(self.work.read_bytes()).hexdigest() != hashlib.sha256((ROOT/"DATA"/db/f"{db}.mdb").read_bytes()).hexdigest():
            raise RuntimeError("copy hash mismatch")
        self.conn = win32com.client.Dispatch("ADODB.Connection")
        self.conn.Open("Provider=Microsoft.ACE.OLEDB.12.0;Data Source=%s;Jet OLEDB:Database Password=%s;Mode=Read;" % (self.work, password(self.work)))
    def rows(self, rs):
        names = [rs.Fields.Item(i).Name for i in range(rs.Fields.Count)]
        out = []
        while not rs.EOF:
            out.append({names[i]: rs.Fields.Item(i).Value for i in range(len(names))}); rs.MoveNext()
        return out
    def goods(self): return self.rows(self.conn.Execute("SELECT * FROM B_goods ORDER BY id")[0])
    def clients(self): return self.rows(self.conn.Execute("SELECT * FROM B_Client ORDER BY cliid")[0])
    def warehouses(self): return self.rows(self.conn.Execute("SELECT * FROM B_WareHouse")[0])
    def accounts(self): return self.rows(self.conn.Execute("SELECT * FROM B_FNAccounts ORDER BY id")[0])
    def purchase_heads(self): return self.rows(self.conn.Execute("SELECT * FROM p_purchase ORDER BY billid")[0])
    def purchase_lines(self): return self.rows(self.conn.Execute("SELECT p.*, h.code AS _billcode, h.billdate, h.billstate, h.traderid, h.operid, g.code AS _goodscode, g.name AS _goodsname FROM (p_purchase h INNER JOIN p_purchasepart p ON p.billid=h.billid) INNER JOIN B_goods g ON g.id=p.goodid ORDER BY p.billid,p.itemno")[0])
    def sale_heads(self): return self.rows(self.conn.Execute("SELECT * FROM s_sale ORDER BY billid")[0])
    def sale_lines(self): return self.rows(self.conn.Execute("SELECT p.*, h.code AS _billcode, h.billdate, h.billstate, h.traderid, h.operid, g.code AS _goodscode, g.name AS _goodsname FROM (s_sale h INNER JOIN s_salepart p ON p.billid=h.billid) INNER JOIN B_goods g ON g.id=p.goodid ORDER BY p.billid,p.itemno")[0])
    def stock(self): return self.rows(self.conn.Execute("SELECT b.*, g.code AS _goodscode, w.code AS _warehousecode FROM (bill_goods b INNER JOIN B_goods g ON g.id=b.goodsid) LEFT JOIN B_WareHouse w ON w.whid=b.storeid ORDER BY b.billdate,b.id")[0])
    def charges(self): return self.rows(self.conn.Execute("SELECT * FROM a_charge WHERE billstate=1 ORDER BY billid")[0])
    def payments(self): return self.rows(self.conn.Execute("SELECT * FROM a_pay WHERE billstate=1 ORDER BY billid")[0])
    def close(self):
        try: self.conn.Close()
        except Exception: pass
        shutil.rmtree(self.tmp, ignore_errors=True)

class Audit:
    def __init__(self, path):
        self.c = sqlite3.connect(path); self.c.execute("PRAGMA journal_mode=DELETE")
        self.c.executescript("""CREATE TABLE IF NOT EXISTS run(batch_id TEXT PRIMARY KEY,started_at TEXT,finished_at TEXT,status TEXT,scope TEXT,failure_at INTEGER,target_db TEXT);
CREATE TABLE IF NOT EXISTS source_record(source_database_id TEXT NOT NULL,source_table TEXT NOT NULL,source_pk TEXT NOT NULL,source_hash TEXT NOT NULL,target_entity TEXT,target_id TEXT,batch_id TEXT NOT NULL,status TEXT NOT NULL,exception_code TEXT,transformed_at TEXT,PRIMARY KEY(source_database_id,source_table,source_pk));
CREATE TABLE IF NOT EXISTS source_count(batch_id TEXT NOT NULL,source_database_id TEXT NOT NULL,source_table TEXT NOT NULL,total INTEGER NOT NULL,PRIMARY KEY(batch_id,source_database_id,source_table));
CREATE TABLE IF NOT EXISTS exception(id INTEGER PRIMARY KEY AUTOINCREMENT,batch_id TEXT NOT NULL,source_database_id TEXT,source_table TEXT,source_pk TEXT,code TEXT NOT NULL,detail TEXT NOT NULL,created_at TEXT NOT NULL);""")
    def seen(self, db, table, pk): return self.c.execute("SELECT 1 FROM source_record WHERE source_database_id=? AND source_table=? AND source_pk=?", (db, table, pk)).fetchone() is not None
    def changed(self, db, table, pk, digest):
        row = self.c.execute("SELECT source_hash FROM source_record WHERE source_database_id=? AND source_table=? AND source_pk=?", (db, table, pk)).fetchone()
        return bool(row and row[0] != digest)
    def target(self, db, table, pk):
        row = self.c.execute("SELECT target_id FROM source_record WHERE source_database_id=? AND source_table=? AND source_pk=?", (db, table, pk)).fetchone()
        return int(row[0]) if row and str(row[0]).isdigit() else None
    def record(self, db, table, pk, digest, entity, target, batch, status, code=""):
        self.c.execute("INSERT OR REPLACE INTO source_record VALUES(?,?,?,?,?,?,?,?,?,?)", (db,table,pk,digest,entity,str(target),batch,status,code,datetime.now().strftime("%Y-%m-%d %H:%M:%S")))
    def count(self, batch, db, table, n): self.c.execute("INSERT OR REPLACE INTO source_count VALUES(?,?,?,?)", (batch,db,table,n))
    def exc(self, batch, db, table, pk, code, detail):
        self.c.execute("INSERT INTO exception(batch_id,source_database_id,source_table,source_pk,code,detail,created_at) VALUES(?,?,?,?,?,?,?)", (batch,db,table,str(pk),code,detail,datetime.now().strftime("%Y-%m-%d %H:%M:%S")))

class Staging:
    def __init__(self, path):
        self.c = sqlite3.connect(path); self.c.execute("PRAGMA foreign_keys=ON"); self.c.execute("PRAGMA journal_mode=DELETE")
    def has_event(self, eid): return self.c.execute("SELECT 1 FROM biz_business_event WHERE event_id=?", (eid,)).fetchone() is not None
    def sku_unit(self, sid): return int(self.c.execute("SELECT base_unit_id FROM biz_sku WHERE id=?", (sid,)).fetchone()[0])
    def sku_of_goods(self, gid): return int(self.c.execute("SELECT id FROM biz_sku WHERE goods_id=?", (gid,)).fetchone()[0])
    def has_balance(self, sid, wid): return self.c.execute("SELECT 1 FROM biz_stock_balance WHERE sku_id=? AND warehouse_id=?", (sid,wid)).fetchone() is not None
    def has_operator(self): return self.c.execute("SELECT 1 FROM biz_operator WHERE id=?", (SYS,)).fetchone() is not None
    def insert(self, table, values):
        if table not in DEFS: raise RuntimeError("unregistered target table")
        cols, sql = DEFS[table]
        return int(self.c.execute(sql, tuple(values.get(c) for c in cols)).lastrowid)

class ETL:
    def __init__(self, path, fresh, failure_at, scope):
        self.path, self.fresh, self.failure_at, self.scope = path, fresh, failure_at, scope
        self.target = path/"staging.db"; self.audit_path = path/"staging_audit.db"
        self.batch = "R3-" + datetime.now().strftime("%Y%m%d-%H%M%S")
        self.n = 0; self.tables = Counter(); self.status = Counter()
        self.units, self.parties, self.party_codes, self.goods, self.skus = {}, {}, {}, {}, {}
        self.warehouses, self.accounts, self.docs, self.lines = {}, {}, {}, {}
    def prep(self):
        self.path.mkdir(parents=True, exist_ok=True)
        if self.fresh:
            for p in (self.target, self.audit_path):
                if p.exists(): p.unlink()
        if not self.target.exists():
            c = sqlite3.connect(self.target)
            for p in sorted(MIG.glob("V*__*.sql"), key=lambda x:int(x.name.split("__")[0][1:])):
                c.executescript(p.read_text(encoding="utf-8"))
            c.commit()
            n = c.execute("SELECT COUNT(*) FROM sqlite_master WHERE type='table'").fetchone()[0]
            c.close()
            if n != 82: raise RuntimeError(f"expected 82 tables, got {n}")
        self.db = Staging(self.target); self.au = Audit(self.audit_path)
        self.au.c.execute("INSERT INTO run VALUES(?,?,?,?,?,?,?)", (self.batch, datetime.now().strftime("%Y-%m-%d %H:%M:%S"), "", "RUNNING", ",".join(self.scope), self.failure_at, str(self.target)))
        self.au.c.commit()
    def fail(self):
        if self.failure_at is not None and self.n >= self.failure_at: raise RuntimeError(f"INJECTED_FAILURE_AT_{self.failure_at}")
    def ins(self, table, values):
        self.fail(); rid = self.db.insert(table, values); self.n += 1; self.tables[table] += 1; return rid
    def unit(self, name):
        name = (name or "").strip() or "未标注单位"
        if name in self.units: return self.units[name]
        now = "2026-11-06 00:00:00"
        uid = self.ins("biz_unit", dict(code=f"U{len(self.units)+1:03d}", name=name[:40], decimal_places=4, status="ACTIVE", created_at=now, updated_at=now))
        self.units[name] = uid; return uid
    def warehouse(self, row, db, pk, digest):
        if self.au.changed(db, "B_WareHouse", pk, digest):
            self.au.exc(self.batch, db, "B_WareHouse", pk, "SOURCE_HASH_CHANGED", "来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; return None
        prior = self.au.target(db, "B_WareHouse", pk)
        code = str(row.get("code") or row.get("whcode") or "0001").strip()
        if prior:
            self.warehouses[(db, code)] = prior
            self.status["SKIPPED_IDEMPOTENT"] += 1
            return prior
        now = "2026-11-06 00:00:00"
        wid = self.ins("biz_warehouse", dict(code=f"{db}-{code}"[:32], name=f"{db} {row.get('name') or code}"[:80], address=None, manager=None, phone=None, is_default=0, status="ACTIVE", created_at=now, updated_at=now))
        self.warehouses[(db, code)] = wid; self.au.record(db,"B_WareHouse",pk,digest,"biz_warehouse",wid,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1; return wid
    def party(self, row, db, pk, digest):
        if self.au.changed(db, "B_Client", pk, digest):
            self.au.exc(self.batch, db, "B_Client", pk, "SOURCE_HASH_CHANGED", "来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; return None
        prior = self.au.target(db, "B_Client", pk)
        code = str(row["clicode"]).strip()
        if prior:
            pid = prior; self.party_codes[(db, code)] = pid; self.parties[(db, str(row["cliid"]))] = pid
            self.status["SKIPPED_IDEMPOTENT"] += 1
            return pid
        now = "2026-11-06 00:00:00"
        pid = self.ins("biz_party", dict(code=f"{db}-{code}"[:40], name=str(row.get("sname") or row.get("lname") or code)[:120], contact=None, phone=None, address=None, tax_no=None, status="ACTIVE" if int(row.get("closed") or 0)==0 else "INACTIVE", created_at=now, updated_at=now))
        self.ins("biz_party_role", dict(party_id=pid, role="CUSTOMER" if int(row.get("isclientorsup") or 0)==1 else "SUPPLIER", created_at=now))
        self.party_codes[(db, code)] = pid; self.parties[(db, str(row["cliid"]))] = pid
        self.au.record(db,"B_Client",pk,digest,"biz_party",pid,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1; return pid
    def good(self, row, db, pk, digest):
        if self.au.changed(db, "B_goods", pk, digest):
            self.au.exc(self.batch, db, "B_goods", pk, "SOURCE_HASH_CHANGED", "来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; return None
        prior = self.au.target(db, "B_goods", pk)
        code = str(row["code"]).strip()
        if prior:
            gid = prior; sid = self.db.sku_of_goods(gid)
            self.goods[(db, code)] = gid; self.skus[(db, code)] = sid
            self.status["SKIPPED_IDEMPOTENT"] += 1
            return gid
        now = "2026-11-06 00:00:00"; uid = self.unit(row.get("unit"))
        gid = self.ins("biz_goods", dict(code=f"{db}-{code}"[:40], name=str(row.get("name") or code)[:120], goods_type="GOODS", base_unit_id=uid, tax_rate_bp=0, status="ACTIVE" if int(row.get("closed") or 0)==0 else "INACTIVE", remark=f"legacy:{db}:{row.get('id')}", created_at=now, updated_at=now))
        sid = self.ins("biz_sku", dict(goods_id=gid, sku_code=f"{db}-{code}"[:50], spec=(str(row.get("spec"))[:200] if row.get("spec") else None), base_unit_id=uid, status="ACTIVE", created_at=now, updated_at=now))
        self.ins("biz_sku_unit", dict(sku_id=sid, unit_id=uid, numerator=1, denominator=1, is_base=1, created_at=now))
        self.goods[(db, code)] = gid; self.skus[(db, code)] = sid; self.au.record(db,"B_goods",pk,digest,"biz_goods",gid,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1; return gid
    def event(self, db, table, pk, when, etype, atype):
        eid = str(uuid.uuid5(uuid.NAMESPACE_URL, f"r3:{db}:{table}:{pk}:{etype}"))
        if not self.db.has_event(eid):
            self.ins("biz_business_event", dict(event_id=eid, event_type=etype, aggregate_type=atype, aggregate_id=str(pk)[:80], actor="system:migration", request_id=f"R3:{self.batch}", trace_id=None, occurred_at=when, status="COMMITTED", summary="R3 isolated staging migration"))
        return eid
    def doc(self, db, head, lines, side, person):
        pk = str(head["billid"]); digest = canon(head)
        if self.au.changed(db, side, pk, digest):
            self.au.exc(self.batch, db, side, pk, "SOURCE_HASH_CHANGED", "来源主键内容变化，拒绝覆盖")
            self.status["EXCEPTION"] += 1; return
        if self.au.seen(db, side, pk): self.status["SKIPPED_IDEMPOTENT"] += 1; return
        if int(head.get("billstate") or 0) != 1:
            self.au.record(db,side,pk,digest,"biz_document","",self.batch,"EXCLUDED","UNAPPROVED"); self.au.exc(self.batch,db,side,pk,"UNAPPROVED","旧单据未审核")
            self.status["EXCLUDED"] += 1
            for ln in lines:
                lpk = f"{pk}/{ln['itemno']}"; self.au.record(db,side+"part",lpk,canon(ln),"biz_document_line","",self.batch,"EXCLUDED","UNAPPROVED_DOCUMENT"); self.status["EXCLUDED"] += 1
            return
        if not lines:
            self.au.record(db,side,pk,digest,"biz_document","",self.batch,"EXCLUDED","NO_LINES"); self.status["EXCLUDED"] += 1; return
        amt = sum(minor(x["sumamount"]) for x in lines); qty = sum(scaled(x["aquantity"]) for x in lines); when = iso(head["billdate"])
        ret = int(head.get("billkind") or 0) == 2 or amt < 0
        amt, qty = abs(amt), abs(qty)
        eid = self.event(db, side, pk, when, "LEGACY_" + ("PURCHASE" if person=="supplier" else "SALE"), "DOCUMENT")
        did = self.ins("biz_document", dict(document_no=str(head["code"])[:50], document_type="PURCHASE" if person=="supplier" else "SALE", document_subtype=("SALE_RETURN" if (ret and person!="supplier") else ("PURCHASE_RETURN" if (ret and person=="supplier") else ("PURCHASE_RECEIPT" if person=="supplier" else "SALE"))), status="POSTED", document_date=day(head["billdate"]), posting_date=day(head["billdate"]), party_id=None, warehouse_id=None, currency="CNY", total_amount_minor=amt, total_quantity_scaled=qty, operator_id=SYS, source_document_id=None, business_event_id=eid, remark=f"legacy:{db}:{side}:{pk}; original party={head.get('traderid')}; original operator={head.get('operid')}", posted_at=when, posted_by=SYS, created_at=when, updated_at=when))
        self.docs[(db,side,pk)] = did; self.au.record(db,side,pk,digest,"biz_document",did,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1
        for ln in lines:
            lpk = f"{pk}/{ln['itemno']}"; lg = canon(ln)
            if self.au.seen(db, side+"part", lpk): self.status["SKIPPED_IDEMPOTENT"] += 1; continue
            sid = self.skus.get((db, str(ln["_goodscode"])))
            if sid is None:
                self.au.record(db,side+"part",lpk,lg,"biz_document_line","",self.batch,"EXCEPTION","SKU_NOT_FOUND"); self.status["EXCEPTION"] += 1; continue
            lid = self.ins("biz_document_line", dict(document_id=did, line_no=int(ln["itemno"]), sku_id=sid, unit_id=self.db.sku_unit(sid), conversion_numerator=1, conversion_denominator=1, quantity_scaled=abs(scaled(ln["aquantity"])), unit_price_scaled=abs(scaled(ln["atprice"],6)), amount_minor=abs(minor(ln["sumamount"])), tax_rate_bp=0, description_snapshot=None, source_line_id=None, created_at=when))
            self.lines[(db,side,pk,str(ln["itemno"]))] = lid; self.au.record(db,side+"part",lpk,lg,"biz_document_line",lid,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1
        # Invoice-level allocation is not exposed by the old system. Supplier
        # payments have a per-purchase header amount; customer receipts are
        # account-level, so they stay unallocated instead of being forced onto
        # a particular invoice.
        if amt <= 0:
            return
        paid = minor(head.get("payamount") or 0) if person == "supplier" else 0
        if paid > amt: self.au.exc(self.batch,db,side,pk,"PAID_GT_TOTAL",f"paid={paid} total={amt}"); paid = amt
        pid = self.parties.get((db, str(head.get("traderid"))))
        if pid is None: self.au.exc(self.batch,db,side,pk,"PARTY_NOT_FOUND",f"traderid={head.get('traderid')}"); return
        bal = amt-paid; status = "CLOSED" if bal==0 else ("PARTIAL" if paid>0 else "OPEN")
        fin = dict(document_id=did, party_id=pid, gross_amount_minor=amt, original_amount_minor=amt, returned_minor=0, offset_minor=0, balance_minor=bal, status=status, due_date=None, created_at=when, updated_at=when)
        fin["paid_minor" if person=="supplier" else "received_minor"] = paid
        self.ins("biz_payable" if person=="supplier" else "biz_receivable", fin)
    def stock(self, db, rows):
        for r in rows:
            pk = str(r["id"]); digest = canon(r)
            if self.au.changed(db,"bill_goods",pk,digest):
                self.au.exc(self.batch,db,"bill_goods",pk,"SOURCE_HASH_CHANGED","来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; continue
            if self.au.seen(db,"bill_goods",pk): self.status["SKIPPED_IDEMPOTENT"] += 1; continue
            side = "p_purchase" if int(r["billtype"])==4 else "s_sale"; key = (db,side,str(r["billid"]),str(r["itemno"]))
            did, lid = self.docs.get((db, side, str(r["billid"]))), self.lines.get(key)
            sid = self.skus.get((db, str(r["_goodscode"]))); wid = self.warehouses.get((db, str(r.get("_warehousecode") or "0001")))
            if did is None or lid is None or sid is None or wid is None:
                self.au.record(db,"bill_goods",pk,digest,"biz_stock_ledger","",self.batch,"EXCEPTION","LINK_NOT_FOUND"); self.status["EXCEPTION"] += 1; continue
            qty_raw = scaled(r["quantity"]); amt_raw = minor(r["amount"])
            qty = abs(qty_raw); amount = abs(amt_raw)
            unit_cost = int((Decimal(amount)/Decimal(qty)*Decimal(1000000)).quantize(Decimal("1"), rounding=ROUND_HALF_UP)) if qty else 0
            direction = "IN" if int(r["ioflag"])==1 else "OUT"
            if qty_raw < 0:
                direction = "IN" if direction == "OUT" else "OUT"
            when = iso(r["billdate"])
            eid = self.event(db,"bill_goods",pk,when,"LEGACY_STOCK_"+direction,"STOCK")
            self.ins("biz_stock_ledger", dict(document_id=did, document_line_id=lid, sku_id=sid, warehouse_id=wid, direction=direction, quantity_scaled=qty, unit_cost_scaled=unit_cost, amount_minor=amount, business_event_id=eid, created_at=when))
            self.ins("biz_cost_entry", dict(document_id=did, document_line_id=lid, sku_id=sid, warehouse_id=wid, direction=direction, quantity_scaled=qty, amount_minor=amount, unit_cost_scaled=unit_cost, algorithm="MOVING_AVERAGE", algorithm_version=1, source_document_id=None, source_line_id=None, source_layer_id=None, status="READY", business_event_id=eid, created_at=when))
            self.au.record(db,"bill_goods",pk,digest,"biz_stock_ledger",did,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1
    def cash(self, db, charges, payments):
        for r in charges:
            pk = str(r["billid"]); digest = canon(r)
            if self.au.changed(db,"a_charge",pk,digest):
                self.au.exc(self.batch,db,"a_charge",pk,"SOURCE_HASH_CHANGED","来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; continue
            if self.au.seen(db,"a_charge",pk): self.status["SKIPPED_IDEMPOTENT"] += 1; continue
            amount = minor(r["factamt"]); pid = self.parties.get((db, str(r["traderid"]))); aid = self.accounts.get((db,str(r["accountid"])))
            if amount <= 0 or pid is None or aid is None:
                self.au.record(db,"a_charge",pk,digest,"biz_payment","",self.batch,"EXCEPTION","INVALID_OR_UNRESOLVED"); self.status["EXCEPTION"] += 1; continue
            when = iso(r["billdate"]); eid = self.event(db,"a_charge",pk,when,"LEGACY_RECEIPT","PAYMENT")
            pay = self.ins("biz_payment", dict(payment_no=str(r["code"])[:50], party_id=pid, fund_account_id=aid, amount_minor=amount, allocated_minor=0, status="OPEN", payment_date=day(r["billdate"]), operator_id=SYS, business_event_id=eid, created_at=when, updated_at=when))
            self.ins("biz_fund_ledger", dict(fund_account_id=aid, direction="IN", amount_minor=amount, payment_id=pay, business_event_id=eid, created_at=when))
            self.au.record(db,"a_charge",pk,digest,"biz_payment",pay,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1
        for r in payments:
            pk = str(r["billid"]); digest = canon(r)
            if self.au.changed(db,"a_pay",pk,digest):
                self.au.exc(self.batch,db,"a_pay",pk,"SOURCE_HASH_CHANGED","来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"] += 1; continue
            if self.au.seen(db,"a_pay",pk): self.status["SKIPPED_IDEMPOTENT"] += 1; continue
            amount = minor(r["factamt"]); pid = self.parties.get((db, str(r["traderid"]))); aid = self.accounts.get((db,str(r["accountid"])))
            if amount <= 0 or pid is None or aid is None:
                self.au.record(db,"a_pay",pk,digest,"biz_disbursement","",self.batch,"EXCEPTION","INVALID_OR_UNRESOLVED"); self.status["EXCEPTION"] += 1; continue
            when = iso(r["billdate"]); eid = self.event(db,"a_pay",pk,when,"LEGACY_DISBURSEMENT","PAYMENT")
            dis = self.ins("biz_disbursement", dict(disbursement_no=str(r["code"])[:50], party_id=pid, fund_account_id=aid, amount_minor=amount, allocated_minor=0, status="OPEN", payment_date=day(r["billdate"]), operator_id=SYS, business_event_id=eid, created_at=when, updated_at=when))
            self.ins("biz_disbursement_fund_ledger", dict(fund_account_id=aid, amount_minor=amount, disbursement_id=dis, business_event_id=eid, created_at=when))
            self.au.record(db,"a_pay",pk,digest,"biz_disbursement",dis,self.batch,"MIGRATED"); self.status["MIGRATED"] += 1
    def run(self):
        self.prep()
        try:
            self.au.c.execute("BEGIN IMMEDIATE"); self.db.c.execute("BEGIN IMMEDIATE")
            if not self.db.has_operator():
                now = "2026-11-06 00:00:00"; self.ins("biz_operator", dict(id=SYS, code="SYS_MIGRATION", name="历史数据迁移系统账号", identity_id=None, status="ACTIVE", created_at=now, updated_at=now))
            for db in self.scope: self.one_db(db)
            rows = self.db.c.execute("SELECT sku_id,warehouse_id,SUM(CASE WHEN direction='IN' THEN quantity_scaled ELSE -quantity_scaled END) FROM biz_stock_ledger GROUP BY sku_id,warehouse_id").fetchall()
            now = "2026-11-06 00:00:00"
            for sid,wid,qty in rows:
                if int(qty) < 0:
                    self.au.exc(self.batch, "STAGING", "biz_stock_balance", f"{sid}/{wid}", "NEGATIVE_BALANCE", f"qty_scaled={qty}")
                    self.status["EXCEPTION"] += 1
                    continue
                if self.db.has_balance(sid, wid):
                    self.status["SKIPPED_IDEMPOTENT"] += 1
                    continue
                self.ins("biz_stock_balance", dict(sku_id=sid, warehouse_id=wid, quantity_scaled=int(qty), updated_at=now))
            self.au.c.commit(); self.db.c.commit()
            self.au.c.execute("UPDATE run SET status='COMPLETED',finished_at=? WHERE batch_id=?", (datetime.now().strftime("%Y-%m-%d %H:%M:%S"),self.batch)); self.au.c.commit()
            self.report("COMPLETED"); return 0
        except Exception as e:
            self.db.c.rollback(); self.au.c.rollback()
            try:
                self.au.c.execute("UPDATE run SET status=?,finished_at=? WHERE batch_id=?", ("FAILED",datetime.now().strftime("%Y-%m-%d %H:%M:%S"),self.batch)); self.au.c.commit()
            except Exception: pass
            self.report("FAILED", str(e)); print("ETL FAILED:", type(e).__name__, str(e)[:300]); return 2
        finally:
            try: self.db.c.close(); self.au.c.close()
            except Exception: pass
    def one_db(self, db):
        s = Source(db)
        try:
            goods, clients, whs = s.goods(), s.clients(), s.warehouses()
            accounts, ph, pl = s.accounts(), s.purchase_heads(), s.purchase_lines()
            sh, sl, st = s.sale_heads(), s.sale_lines(), s.stock()
            ch, pay = s.charges(), s.payments()
        finally: s.close()
        for t, rows in (("B_goods",goods),("B_Client",clients),("B_WareHouse",whs),("B_FNAccounts",accounts),("p_purchase",ph),("p_purchasepart",pl),("s_sale",sh),("s_salepart",sl),("bill_goods",st),("a_charge",ch),("a_pay",pay)):
            self.au.count(self.batch,db,t,len(rows))
        for r in whs: self.warehouse(r,db,str(r.get("whid") or r.get("id")),canon(r))
        for r in goods: self.good(r,db,str(r["id"]),canon(r))
        for r in clients: self.party(r,db,str(r["cliid"]),canon(r))
        for r in accounts:
            key=(db,str(r["id"]))
            if self.au.changed(db,"B_FNAccounts",key[1],canon(r)):
                self.au.exc(self.batch,db,"B_FNAccounts",key[1],"SOURCE_HASH_CHANGED","来源主键内容变化，拒绝覆盖"); self.status["EXCEPTION"]+=1; continue
            prior = self.au.target(db,"B_FNAccounts",key[1])
            if prior:
                self.accounts[key]=prior; self.status["SKIPPED_IDEMPOTENT"]+=1; continue
            if key in self.accounts: continue
            name=str(r.get("name") or key[1]); atype="CASH" if name.startswith("现") else ("BANK" if name.startswith("公") else "OTHER"); now="2026-11-06 00:00:00"
            aid=self.ins("biz_fund_account", dict(code=f"{db}-{r['code']}"[:32], name=name[:80], account_type=atype, currency="CNY", is_default=0, status="ACTIVE", remark=f"legacy:{db}:{key[1]}; type inferred from name", created_at=now, updated_at=now))
            self.accounts[key]=aid; self.au.record(db,"B_FNAccounts",key[1],canon(r),"biz_fund_account",aid,self.batch,"MIGRATED"); self.status["MIGRATED"]+=1
        for h in ph: self.doc(db,h,[x for x in pl if str(x["billid"])==str(h["billid"])],"p_purchase","supplier")
        for h in sh: self.doc(db,h,[x for x in sl if str(x["billid"])==str(h["billid"])],"s_sale","customer")
        self.stock(db,st); self.cash(db,ch,pay)
    def report(self, status, error=""):
        data={"batch_id":self.batch,"status":status,"error":error,"scope":self.scope,"inserted_rows":self.n,"target_db":str(self.target),"table_counts":dict(self.tables),"status_counts":dict(self.status)}
        OUT.mkdir(parents=True,exist_ok=True); (OUT/f"R3_ETL_RUN_{self.batch}.json").write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding="utf-8"); print(json.dumps(data,ensure_ascii=False,indent=2))

def main():
    ap=argparse.ArgumentParser(); ap.add_argument("--staging-dir",required=True); ap.add_argument("--fresh",action="store_true"); ap.add_argument("--failure-at",type=int,default=None); ap.add_argument("--scope",default="23,25"); a=ap.parse_args()
    target=pathlib.Path(a.staging_dir).resolve()
    if "staging" not in str(target).lower(): print("REFUSED: staging dir must contain 'staging'"); return 3
    forbidden=[pathlib.Path(r"C:\Users\L.L\AppData\Local\Billing"),pathlib.Path(r"C:\Users\L.L\Desktop\billing\data"),pathlib.Path(r"C:\Users\L.L\Desktop\billing\dist"),pathlib.Path(r"C:\Users\L.L\Desktop\billing\release-personal")]
    if any(str(target).lower().startswith(str(p).lower()) for p in forbidden): print("REFUSED: protected path overlap"); return 3
    return ETL(target,a.fresh,a.failure_at,[x.strip() for x in a.scope.split(",") if x.strip()]).run()

if __name__ == "__main__": sys.exit(main())
