-- Billing V12 — P3-FINAL F3 成本更正依据
-- 为采购退货来源层不足时的受控替代成本记录依据与原因；不创建负数成本层。

ALTER TABLE biz_cost_entry ADD COLUMN cost_basis TEXT NOT NULL DEFAULT 'SOURCE'
    CHECK (cost_basis IN ('SOURCE','CURRENT_FIFO','CURRENT_MAVG','TRANSFER','ADJUSTMENT'));
ALTER TABLE biz_cost_entry ADD COLUMN fallback_reason TEXT
    CHECK (fallback_reason IS NULL OR length(fallback_reason) <= 500);

INSERT INTO biz_accounting_setting(setting_key,setting_value,updated_at)
VALUES('accounting.policy.status','TEST','2026-11-05 00:00:00')
ON CONFLICT(setting_key) DO NOTHING;
