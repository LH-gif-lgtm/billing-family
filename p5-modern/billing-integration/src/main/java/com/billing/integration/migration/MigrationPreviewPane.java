package com.billing.integration.migration;

import com.billing.uikit.Kit;
import com.billing.uikit.Kit.Column;
import com.billing.uikit.Kit.Record;
import com.billing.uikit.States;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

/**
 * R12-06 迁移预演工作台（隔离）：合成源校验、隔离清单、试迁、回滚、对账。
 * 不读取真实 MDB、不写正式账本；显式标注“隔离预演”。
 */
public final class MigrationPreviewPane extends BorderPane {
    private final LegacyMigration.Source source = demoSource();
    private final LegacyMigration.TargetStore store = new LegacyMigration.TargetStore();
    private final VBox page = Kit.box(12, "kit-page");
    private final Label summary = Kit.text("尚未校验。", "muted");
    private final VBox issueHost = Kit.box(6, null);
    private final VBox targetHost = Kit.box(6, null);
    private final Label log = Kit.wrap("", "muted", "small");
    private LegacyMigration.Plan plan;

    public MigrationPreviewPane() {
        getStyleClass().add("kit-root");
        var banner = Kit.box(4, "callout", Kit.text("隔离预演 · 合成数据", "section-title"),
                Kit.wrap("不会读取真实 MDB，不会修改正式账本或发行目录。", "muted", "small"));
        var actions = Kit.flow(
                Kit.button("校验合成源", "migration-validate", "primary", this::validate),
                Kit.button("执行试迁", "migration-apply", "secondary", () -> apply(false)),
                Kit.button("模拟中途失败并回滚", "migration-rollback", "secondary", () -> apply(true)),
                Kit.button("对账", "migration-reconcile", "secondary", this::reconcile),
                Kit.button("重置", "migration-reset", "secondary", this::reset));
        var header = Kit.row(10, Kit.box(2, null, Kit.wrap("旧系统迁移预演", "page-title"),
                Kit.wrap("映射 → 校验/隔离 → 试迁 → 对账；真实 MDB 解码未验证。", "muted", "small")),
                Kit.stretch());
        page.getChildren().addAll(banner, actions, summary,
                Kit.text("隔离记录", "field-caption"), issueHost,
                Kit.text("试迁目标（内存）", "field-caption"), targetHost, log);
        setTop(header);
        setCenter(Kit.scroll(page));
        validate();
    }

    private void validate() {
        plan = LegacyMigration.plan(source);
        summary.setText("源记录 SKU " + source.skus().size() + " · 往来 " + source.parties().size()
                + " · 库存 " + source.stocks().size() + " · 往来单 " + source.openItems().size()
                + " · 凭证 " + source.vouchers().size()
                + "；可迁入 " + plan.skus().size() + "/" + plan.parties().size() + "/"
                + plan.stocks().size() + "/" + plan.openItems().size() + "/" + plan.vouchers().size()
                + "；隔离 " + plan.issues().size() + " 条。");
        var table = Kit.table(List.of(new Column("对象", 90), new Column("引用", 130),
                new Column("类型", 160), new Column("说明", 260)));
        table.getItems().setAll(plan.issues().stream().map(issue -> new Record((Runnable) null,
                issue.object(), issue.reference(), issue.type(), issue.detail())).toList());
        issueHost.getChildren().setAll(plan.issues().isEmpty()
                ? States.empty("没有隔离记录。", null) : table);
        log.setText(plan.clean() ? "校验通过，可试迁。" : "存在隔离记录；试迁只写入合法记录。");
    }

    private void apply(boolean failMidway) {
        if (plan == null) validate();
        try {
            var target = LegacyMigration.apply(plan, store, failMidway);
            showTarget(target);
            log.setText(failMidway ? "故障注入：试迁失败并已回滚，目标无残留。"
                    : "试迁完成（内存）；未写正式账本。");
        } catch (RuntimeException error) {
            showTarget(store.current());
            log.setText("试迁失败：" + error.getMessage() + "；目标已回滚。");
        }
    }

    private void reconcile() {
        if (plan == null) validate();
        var result = LegacyMigration.reconcile(source, store.current());
        var table = Kit.table(List.of(new Column("对象", 100), new Column("键", 100),
                new Column("源", 120), new Column("目标", 120)));
        table.getItems().setAll(result.differences().stream().map(difference -> new Record((Runnable) null,
                difference.object(), difference.key(), difference.source(), difference.target())).toList());
        targetHost.getChildren().addAll(Kit.text(result.balanced() ? "对账一致。" : "存在差异，禁止自动调平。",
                result.balanced() ? "value" : "negative"), table);
        log.setText("对账差异 " + result.differences().size() + " 项；不自动调平。");
    }

    private void showTarget(LegacyMigration.Target target) {
        targetHost.getChildren().setAll(Kit.stats(
                Kit.stat("SKU", target.skus().size() + " 条", "内存目标"),
                Kit.stat("往来", target.parties().size() + " 条", "内存目标"),
                Kit.stat("库存", target.stocks().size() + " 条", "内存目标"),
                Kit.stat("往来单", target.openItems().size() + " 条", "内存目标"),
                Kit.stat("凭证", target.vouchers().size() + " 条", "内存目标")));
    }

    private void reset() {
        store.reset();
        plan = null;
        targetHost.getChildren().clear();
        validate();
        log.setText("已重置隔离目标。");
    }

    /** 合成源：包含合法记录与 8 类可预期异常，不来自真实旧库。 */
    static LegacyMigration.Source demoSource() {
        var skus = new ArrayList<LegacyMigration.Sku>();
        skus.add(new LegacyMigration.Sku("S1", "折叠周转箱", "件", "10.00", "15.00"));
        skus.add(new LegacyMigration.Sku("S1", "重复编码", "件", "10.00", "15.00"));
        skus.add(new LegacyMigration.Sku("S2", "标签纸", "卷", "3.5", "5"));
        skus.add(new LegacyMigration.Sku("S3", "坏金额", "件", "abc", "5"));
        var parties = List.of(new LegacyMigration.Party("P1", "客户甲", "CUSTOMER"),
                new LegacyMigration.Party("P2", "供应商乙", "SUPPLIER"));
        var stocks = List.of(new LegacyMigration.StockRow("S1", "A", 10, "10.00"),
                new LegacyMigration.StockRow("S2", "B", 5, "3.50"),
                new LegacyMigration.StockRow("S1", "A", -2, "10.00"),
                new LegacyMigration.StockRow("S9", "A", 5, "10.00"),
                new LegacyMigration.StockRow("S1", "Z", 5, "10.00"));
        var items = List.of(new LegacyMigration.OpenItem("AR-1", "P1", true, "100.00", "60.00", "2026-10-01"),
                new LegacyMigration.OpenItem("AR-2", "P9", true, "10", "5", "2026-10-01"),
                new LegacyMigration.OpenItem("AR-3", "P1", true, "10", "5", "2026-13-40"));
        var vouchers = List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "100.00", "100.00"),
                new LegacyMigration.Voucher("V2", "2026-11-02", "90", "100"));
        return new LegacyMigration.Source(skus, parties, stocks, items, vouchers);
    }
}
