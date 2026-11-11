package com.billingprototype;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

final class Model {
    private Model() {}

    enum Center {
        HOME("经营驾驶舱", "经营总览", "掌握经营走势、履约待办与仓储风险。"),
        INTELLIGENCE("智能经营分析", "智能经营分析", "用明确规则解释库存、销售、资金和退货异常。"),
        DECISIONS("智能库存决策", "智能库存决策", "风险诊断、安全库存、补货、预测与调拨的资金闭环。"),
        PURCHASE("采购管理", "采购工作台", "从采购订单到审核和入库，跟进每批交付。"),
        SALES("销售管理", "销售工作台", "连接客户订单、分批出库和未收款。"),
        INVENTORY("库存管理", "库存工作台", "按仓查看库存状态，并追踪每次库存变动。"),
        FUNDS("资金与往来", "资金工作台", "查看账户余额、收付款流水与核销进度。"),
        RETURNS("退货退款", "退货工作台", "串联退货审核、质量记录、退款和冲正。"),
        FINANCE("财务分析", "财务分析", "凭证和报表样例仅演示交互，不是正式会计结果。"),
        REPORTS("专业报表", "专业报表", "自定义字段与汇总，在演示数据上预览。");

        final String title, heading, summary;
        Center(String title, String heading, String summary) {
            this.title = title;
            this.heading = heading;
            this.summary = summary;
        }
    }

    enum Role {
        ADMIN("演示管理员"), A("A 仓操作员"), B("B 仓操作员"),
        BUSINESS("业务操作员"), READ_ONLY("只读观察员"), NO_COST("无成本权限");
        final String title;
        Role(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    enum Warehouse {
        A("A · 星港主仓"), B("B · 云桥分仓");
        final String title;
        Warehouse(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    enum Status {
        DRAFT("草稿"), REVIEW("待审核"), APPROVED("待执行"), PARTIAL("部分执行"), DONE("已完成"),
        REJECTED("已退回"), REVERSED("已冲正");
        final String title;
        Status(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    record Line(String sku, int quantity, BigDecimal price, int fulfilled) {
        Line {
            if (sku == null || sku.isBlank() || quantity < 1 || quantity > 10000
                    || price == null || price.signum() <= 0 || price.compareTo(new BigDecimal("1000000")) > 0
                    || fulfilled < 0 || fulfilled > quantity) {
                throw new IllegalArgumentException("请选择商品，填写 1–10,000 件及有效单价。");
            }
            try { price = price.setScale(2, RoundingMode.UNNECESSARY); }
            catch (ArithmeticException ex) { throw new IllegalArgumentException("单价最多保留两位小数。"); }
        }
        BigDecimal amount() { return price.multiply(BigDecimal.valueOf(quantity)); }
        Line withFulfilled(int additional) { return new Line(sku, quantity, price, fulfilled + additional); }
    }

    record Order(String id, Center center, String party, Warehouse warehouse, String date, Status status,
                 List<Line> lines) {
        Order { lines = List.copyOf(lines); }
        BigDecimal total() { return lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add); }
        int planned() { return lines.stream().mapToInt(Line::quantity).sum(); }
        int completed() { return lines.stream().mapToInt(Line::fulfilled).sum(); }
        Order next(Status status, List<Line> lines) { return new Order(id, center, party, warehouse, date, status, lines); }
    }

    enum QualityOutcome { SALEABLE, DAMAGED, UNSALEABLE }

    record Stock(String sku, String name, Warehouse warehouse, int available, int inspection, int damaged, int unsaleable,
                 BigDecimal unitCost) {
        int physical() { return available + inspection + damaged + unsaleable; }
        Stock delta(int difference) { return new Stock(sku, name, warehouse, available + difference, inspection, damaged, unsaleable, unitCost); }
    }

    record Move(String id, String sku, Warehouse warehouse, Warehouse peer, String reference, String type, int delta) {}

    record Transfer(String id, String sku, Warehouse source, Warehouse target, int quantity, boolean arrived) {}

    record OpenItem(String id, String party, boolean receivable, BigDecimal original, BigDecimal remaining,
                    String date) {
        int ageDays() {
            try {
                return (int) java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(date),
                        java.time.LocalDate.parse(SyntheticDataProvider.DATE));
            } catch (RuntimeException ex) {
                return 0;
            }
        }
    }

    record FundFlow(String id, String account, String item, BigDecimal amount, String description) {}
    record Contact(String name, Warehouse warehouse, String note) {}
    record Prepayment(String id, String party, String type, BigDecimal amount, BigDecimal unused) {}

    record ReturnItem(String id, String kind, String party, String sku, Warehouse warehouse, int quantity,
                      BigDecimal amount, Status status) {
        ReturnItem withStatus(Status next) {
            return new ReturnItem(id, kind, party, sku, warehouse, quantity, amount, next);
        }
    }

    record Allocation(String returnId, BigDecimal amount) {}

    record RefundBatch(String id, List<Allocation> allocations, boolean reversed) {
        RefundBatch { allocations = List.copyOf(allocations); }
    }

    record LedgerView(String type, String sku, String warehouse, int quantity, String reference, String peer) {}

    record ReportCondition(String field, String op, String value) {}

    record ReportPlan(String dataset, List<String> fields, List<ReportCondition> conditions, boolean anyMatch,
                      String sortField, boolean descending, String groupField, boolean subtotal, boolean total,
                      java.util.Map<String, Double> widths) {
        ReportPlan {
            fields = List.copyOf(fields);
            conditions = List.copyOf(conditions);
            widths = java.util.Map.copyOf(widths);
        }
    }

    record SavedReport(String id, String name, ReportPlan plan) {}
}
