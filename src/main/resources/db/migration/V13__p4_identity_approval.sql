-- =============================================================================
-- Billing V13 — P4-R1 商贸身份唯一绑定与订单职责分离
-- 范围：biz_operator.identity_id 唯一索引；biz_order 提交/审核留痕列。
-- 边界：不重建表，不改历史数据，不伪造审核人。
-- =============================================================================

CREATE UNIQUE INDEX ux_biz_operator_identity
    ON biz_operator(identity_id)
    WHERE identity_id IS NOT NULL;

ALTER TABLE biz_order ADD COLUMN submitted_by INTEGER REFERENCES biz_operator(id);
ALTER TABLE biz_order ADD COLUMN submitted_at TEXT;
ALTER TABLE biz_order ADD COLUMN approved_by INTEGER REFERENCES biz_operator(id);
ALTER TABLE biz_order ADD COLUMN approved_at TEXT;
ALTER TABLE biz_order ADD COLUMN approval_note TEXT;
