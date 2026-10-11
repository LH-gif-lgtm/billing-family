# -*- coding: utf-8 -*-
"""Billing 数据库设计验证工具（设计阶段资产）。

作用：从 docs/DATABASE_DESIGN.md 抽取 §3 / §3.1 / §4 的 DDL 真实建库，
     并执行一批"必须被拒绝"的负向用例与一批正向一致性用例。
     因为 DDL 是从文档里抽取的，所以验证的是**设计文档本身**，而非另写一份 SQL。

用法：python tools/design/verify_ddl.py
     （在任意目录执行均可；会在当前目录生成 test.db，可随时删除）

安全约定：每个 execute/executescript 调用点的 SQL 均为字面量或从文档读取，
         所有数据值一律通过 ? 参数绑定传入；不存在任何 SQL 字符串拼接。

结果见 docs/DDL_VALIDATION_REPORT.md（30 项全部通过）。
"""
import io
import os
import re
import sqlite3
import sys

_HERE = os.path.dirname(os.path.abspath(__file__))
DOC = os.path.join(_HERE, "..", "..", "docs", "DATABASE_DESIGN.md")

src = io.open(DOC, encoding="utf-8").read()

# 只取 §3 / §3.1 / §4 的 sql 代码块（§5 之后的示例含命名参数，不参与建库）
blocks, keep, in_block = [], False, False
for line in src.splitlines():
    m = re.match(r"^#{2,3}\s+(\d+(?:\.\d+)?)\.", line)
    if m and not in_block:
        keep = m.group(1).startswith("3") or m.group(1).startswith("4")
        continue
    if line.strip().startswith("```"):
        if in_block:
            in_block = False                      # 闭合围栏：结束当前代码块
        elif line.strip() == "```sql" and keep:
            blocks.append([])
            in_block = True
        continue
    if in_block:
        blocks[-1].append(line)
ddl = "\n".join("\n".join(b) for b in blocks if b)
print("从文档抽取 DDL 行数:", len(ddl.splitlines()))
print("SQLite 版本:", sqlite3.sqlite_version)

NOW = "2026-09-23 10:30:00"
fails = []

db = sqlite3.connect("test.db")
db.execute("PRAGMA foreign_keys=ON")
db.executescript(ddl)
db.commit()
print("[OK] DDL 执行成功（13 表 + 索引 + 触发器 + 视图）")

db.execute("INSERT INTO account(name,type,initial_balance_minor,balance_minor,status,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("现金", "CASH", 100000, 100000, "ACTIVE", 1, NOW, NOW))
db.execute("INSERT INTO account(name,type,initial_balance_minor,balance_minor,status,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("银行卡", "BANK_CARD", 200000, 200000, "ACTIVE", 2, NOW, NOW))
db.execute("INSERT INTO member(name,status,is_default,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("我", "ACTIVE", 1, 1, NOW, NOW))
db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("餐饮", "EXPENSE", None, 1, "ACTIVE", NOW, NOW))
c_food = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("买菜", "EXPENSE", c_food, 2, "ACTIVE", NOW, NOW))
c_buy = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("工资", "INCOME", None, 1, "ACTIVE", NOW, NOW))
c_salary = db.execute("SELECT last_insert_rowid()").fetchone()[0]
# 两个「余额调整」都必须 exclude_from_stats=1，否则余额调整会被算进收支统计（INV-5）
db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)", ("余额调整", "INCOME", None, 1, "ACTIVE", 1, 1, 1, NOW, NOW))
c_adj_in = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)", ("余额调整", "EXPENSE", None, 1, "ACTIVE", 1, 1, 1, NOW, NOW))
c_adj_out = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.commit()
print("[OK] 种子数据（账户/成员/分类树）写入成功")


def expect_fail(label):
    """上下文管理器：块内语句若成功提交，则记为"本应被拒绝却通过"。"""
    class _Ctx:
        def __enter__(self):
            return self

        def __exit__(self, etype, evalue, tb):
            if etype is None:
                db.commit()
                fails.append(label)
                print("[!!]   %-26s 本应被拒绝，却执行成功了" % label)
            elif issubclass(etype, sqlite3.Error):
                db.rollback()
                print("[OK]   %-26s -> %s" % (label, str(evalue)[:58]))
                return True
            return False
    return _Ctx()


# ============ 负向用例：以下每一条都必须被数据库拒绝 ============
# 注意：BEFORE DELETE 触发器只对实际存在的行触发，所以先插入一笔"已作废"账单当靶子。
# VOID 状态对余额与统计的贡献为 0，不影响后续断言。
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,void_reason,voided_at,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)", ("EXPENSE", 1, 1, c_buy, NOW, "VOID", "测试靶子", NOW, "MANUAL", NOW, NOW))
db.commit()
with expect_fail("INV-3 物理删除账单"):
    db.execute("DELETE FROM txn WHERE id=?", (db.execute("SELECT MIN(id) FROM txn").fetchone()[0],))
with expect_fail("INV-3 无条件删除账单"):
    db.execute("DELETE FROM txn")

with expect_fail("金额=0"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,created_at,txn_time,status,source,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("EXPENSE", 0, 1, NOW, NOW, "NORMAL", "MANUAL", NOW))
with expect_fail("金额为负"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,created_at,txn_time,status,source,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("EXPENSE", -1, 1, NOW, NOW, "NORMAL", "MANUAL", NOW))
with expect_fail("金额超上限"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,created_at,txn_time,status,source,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("EXPENSE", 10000000000, 1, NOW, NOW, "NORMAL", "MANUAL", NOW))
with expect_fail("转账带分类"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,target_account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)", ("TRANSFER", 500, 1, 2, c_buy, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("转账缺转入账户"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("TRANSFER", 500, 1, None, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("转账同账户"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,target_account_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("TRANSFER", 500, 1, 1, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("支出无分类"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("支出带转入账户"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,target_account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, 2, c_buy, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("支出用收入分类"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, c_salary, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("作废无原因"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, c_buy, NOW, "VOID", "MANUAL", NOW, NOW))
with expect_fail("时间格式非法"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, c_buy, "2026/09/23 10:00", "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("IMPORT 来源无批次"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, c_buy, NOW, "NORMAL", "IMPORT", NOW, NOW))
with expect_fail("外键:不存在的账户"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 999, c_buy, NOW, "NORMAL", "MANUAL", NOW, NOW))
with expect_fail("备注超长"):
    db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,remark,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?)", ("EXPENSE", 500, 1, c_buy, NOW, "NORMAL", "MANUAL", "x" * 201, NOW, NOW))
with expect_fail("三级分类"):
    db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("三级", "EXPENSE", c_buy, 2, "ACTIVE", NOW, NOW))
with expect_fail("子分类跨类型"):
    db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("错类型", "INCOME", c_food, 2, "ACTIVE", NOW, NOW))
with expect_fail("重复分类名"):
    db.execute("INSERT INTO category(name,txn_type,parent_id,level,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)", ("买菜", "EXPENSE", c_food, 2, "ACTIVE", NOW, NOW))
with expect_fail("重复启用账户名"):
    db.execute("INSERT INTO account(name,type,initial_balance_minor,balance_minor,status,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?)", ("现金", "CASH", 0, 0, "ACTIVE", 3, NOW, NOW))
with expect_fail("第二个默认成员"):
    db.execute("INSERT INTO member(name,status,is_default,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("妈妈", "ACTIVE", 1, 2, NOW, NOW))
with expect_fail("删除有流水的账户"):
    db.execute("DELETE FROM account WHERE id=?", (1,))

db.execute("INSERT INTO budget(period_type,period_key,category_id,amount_minor,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("MONTH", "2026-09", None, 500000, NOW, NOW))
db.commit()
with expect_fail("同月第二条总预算"):
    db.execute("INSERT INTO budget(period_type,period_key,category_id,amount_minor,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("MONTH", "2026-09", None, 600000, NOW, NOW))
db.execute("INSERT INTO budget(period_type,period_key,category_id,amount_minor,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("MONTH", "2026-09", c_food, 150000, NOW, NOW))
db.commit()
with expect_fail("同月同分类重复预算"):
    db.execute("INSERT INTO budget(period_type,period_key,category_id,amount_minor,created_at,updated_at) VALUES(?,?,?,?,?,?)", ("MONTH", "2026-09", c_food, 200000, NOW, NOW))
with expect_fail("预算阈值顺序错误"):
    db.execute("INSERT INTO budget(period_type,period_key,category_id,amount_minor,warn_percent,alert_percent,severe_percent,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("YEAR", "2026", None, 100, 120, 100, 80, NOW, NOW))

# ============ 正向流程：支出 / 收入 / 转账 / 余额调整 / 作废 ============
print("\n---- 正向流程与余额一致性 ----")
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 6800, 1, c_buy, "2026-09-23 09:00:00", "NORMAL", "MANUAL", NOW, NOW))
e1 = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("INCOME", 500000, 2, c_salary, "2026-09-23 10:00:00", "NORMAL", "MANUAL", NOW, NOW))
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,target_account_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("TRANSFER", 50000, 2, 1, "2026-09-23 11:00:00", "NORMAL", "MANUAL", NOW, NOW))
db.commit()
# 余额效应（与 Java 侧 LedgerEffects.effects() 语义等价）：现金 -68 +50，银行卡 +5000 -500
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (-6800, 1))
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (500000, 2))
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (-50000, 2))
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (50000, 1))
# 余额调整：系统 1432.00 → 实际 1500.00，差额 +68.00（走系统分类「余额调整」，不计入收支统计）
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("INCOME", 6800, 1, c_adj_in, "2026-09-23 12:00:00", "NORMAL", "ADJUSTMENT", NOW, NOW))
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (6800, 1))
db.commit()
# 作废 e1：反向效应
db.execute("UPDATE txn SET status=?, void_reason=?, voided_at=? WHERE id=? AND status=?", ("VOID", "记错了", NOW, e1, "NORMAL"))
db.execute("UPDATE account SET balance_minor = balance_minor + ? WHERE id = ?", (6800, 1))
db.commit()

rows = db.execute("SELECT account_id, account_name, cached_balance_minor, computed_balance_minor, discrepancy_minor FROM v_account_ledger_balance ORDER BY account_id").fetchall()
print("账户 | 缓存余额 | 流水重算 | 差异")
for r in rows:
    print("  %s(id=%s) | %d | %d | %d" % (r[1], r[0], r[2], r[3], r[4]))
    if r[4] != 0:
        fails.append("余额与流水不符: " + str(r[1]))
if all(r[4] == 0 for r in rows):
    print("[OK]   余额 == 流水重算（INV-1 成立）")

exp1, exp2 = 100000 + 50000 + 6800, 200000 + 500000 - 50000
got = {r[0]: r[2] for r in rows}
if got.get(1) == exp1 and got.get(2) == exp2:
    print("[OK]   现金=%d(期望 %d)，银行卡=%d(期望 %d) —— 转账两账户同时生效（INV-2 成立）" % (got[1], exp1, got[2], exp2))
else:
    fails.append("余额与期望不符")
    print("[!!]   余额与期望不符: %s (期望 1->%d, 2->%d)" % (got, exp1, exp2))

inc, expe = db.execute("SELECT IFNULL(SUM(CASE WHEN t.txn_type='INCOME' AND c.exclude_from_stats=0 THEN t.amount_minor END),0), IFNULL(SUM(CASE WHEN t.txn_type='EXPENSE' AND c.exclude_from_stats=0 THEN t.amount_minor END),0) FROM txn t LEFT JOIN category c ON c.id=t.category_id WHERE t.status='NORMAL'").fetchone()
if inc == 500000 and expe == 0:
    print("[OK]   统计口径：收入=%d 支出=%d —— 转账与余额调整未污染收支（INV-5 成立）" % (inc, expe))
else:
    fails.append("统计口径错误 (INV-5)")
    print("[!!]   统计口径异常：收入=%d(期望 500000) 支出=%d(期望 0)" % (inc, expe))

with expect_fail("修改已作废账单金额"):
    db.execute("UPDATE txn SET amount_minor=? WHERE id=?", (9999, e1))

db.execute("UPDATE account SET status=? WHERE id=?", ("INACTIVE", 2))
db.commit()
with expect_fail("停用最后一个启用账户"):
    db.execute("UPDATE account SET status=? WHERE id=?", ("INACTIVE", 1))

db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 100, 1, c_buy, NOW, "NORMAL", "MANUAL", NOW, NOW))
t1 = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("INSERT INTO txn(txn_type,amount_minor,account_id,category_id,txn_time,status,source,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)", ("EXPENSE", 100, 1, c_buy, NOW, "NORMAL", "MANUAL", NOW, NOW))
t2 = db.execute("SELECT last_insert_rowid()").fetchone()[0]
db.execute("UPDATE txn SET submit_token=? WHERE id=?", ("tok-1", t1))
db.commit()
# 唯一约束要"两行之间"才成立：把 A 行的令牌写到 B 行必须被拒绝
with expect_fail("重复提交令牌(跨行)"):
    db.execute("UPDATE txn SET submit_token=? WHERE id=?", ("tok-1", t2))

print("\n==== 结论：%s ====" % ("全部通过（DDL 与业务约束可用）" if not fails else "存在 %d 项失败: %s" % (len(fails), fails)))
sys.exit(0 if not fails else 1)
