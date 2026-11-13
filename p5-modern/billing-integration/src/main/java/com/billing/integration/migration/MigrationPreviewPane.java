package com.billing.integration.migration;

import com.billing.integration.migration.mdb.FixtureMdbReader;
import com.billing.integration.migration.mdb.JackcessMdbReader;
import com.billing.integration.migration.mdb.LegacyMdbMapper;
import com.billing.integration.migration.mdb.MdbAccessException;
import com.billing.integration.migration.mdb.MdbMappingProfile;
import com.billing.integration.migration.mdb.SyntheticMdbFixture;
import com.billing.uikit.Kit;
import com.billing.uikit.Kit.Column;
import com.billing.uikit.Kit.Record;
import com.billing.uikit.States;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/**
 * R12-06 迁移预演工作台（隔离）：合成夹具或真实 Jet MDB 只读预演、隔离清单、试迁、回滚、对账。
 * 不写正式账本；真实字段兼容性未验证，显式标注“隔离预演”。
 */
public final class MigrationPreviewPane extends BorderPane {
    private LegacyMdbMapper.MappingResult fixture =
            LegacyMdbMapper.map(SyntheticMdbFixture.tables(), MdbMappingProfile.XGJ_V1);
    private LegacyMigration.Source source = fixture.source();
    private final FixtureMdbReader reader = new FixtureMdbReader();
    private final JackcessMdbReader realReader = new JackcessMdbReader();
    private final LegacyMigration.TargetStore store = new LegacyMigration.TargetStore();
    private final VBox page = Kit.box(12, "kit-page");
    private final Label summary = Kit.text("尚未校验。", "muted");
    private final Label sourceLabel = Kit.wrap("源：内置合成 MDB 夹具（内存）", "muted", "small");
    private final VBox issueHost = Kit.box(6, null);
    private final VBox mappingHost = Kit.box(6, null);
    private final VBox targetHost = Kit.box(6, null);
    private final Label log = Kit.wrap("", "muted", "small");
    private LegacyMigration.Plan plan;

    public MigrationPreviewPane() {
        getStyleClass().add("kit-root");
        var banner = Kit.box(4, "callout", Kit.text("隔离预演 · 合成数据", "section-title"),
                Kit.wrap("可加载合成夹具或真实 Jet MDB（只读）；真实字段兼容未验证，ACCDB 不支持。"
                        + "不会修改正式账本或发行目录。", "muted", "small"));
        var actions = Kit.flow(
                Kit.button("选择旧库文件…", "migration-choose", "secondary", this::chooseFile),
                Kit.button("校验合成源", "migration-validate", "primary", this::validate),
                Kit.button("执行试迁", "migration-apply", "secondary", () -> apply(false)),
                Kit.button("模拟中途失败并回滚", "migration-rollback", "secondary", () -> apply(true)),
                Kit.button("对账", "migration-reconcile", "secondary", this::reconcile),
                Kit.button("重置", "migration-reset", "secondary", this::reset));
        var header = Kit.row(10, Kit.box(2, null, Kit.wrap("旧系统迁移预演", "page-title"),
                Kit.wrap("映射 → 校验/隔离 → 试迁 → 对账；真实字段兼容未验证。", "muted", "small")),
                Kit.stretch());
        page.getChildren().addAll(banner, actions, sourceLabel, summary,
                Kit.text("映射状态（结构）", "field-caption"), mappingHost,
                Kit.text("隔离记录", "field-caption"), issueHost,
                Kit.text("试迁目标（内存）", "field-caption"), targetHost, log);
        setTop(header);
        setCenter(Kit.scroll(page));
        validate();
    }

    /** 只读加载：合成夹具或真实 Jet MDB；ACCDB/符号链接/未知格式拒绝。 */
    public boolean load(Path file) {
        try {
            var probe = reader.probe(file);
            if (probe.syntheticFixture()) {
                return loadSynthetic(file);
            }
            if (probe.format().jet()) {
                return loadJet(file);
            }
            sourceLabel.setText("源：未加载（" + file.getFileName() + "，格式不支持）");
            log.setText("拒绝读取：" + file.getFileName() + " 为 " + probe.format()
                    + "；当前仅支持 Jet MDB 只读预演。");
            return false;
        } catch (MdbAccessException error) {
            sourceLabel.setText("源：未加载（" + file.getFileName() + "）");
            log.setText("加载失败：" + error.code() + " · " + error.getMessage());
            return false;
        }
    }

    private boolean loadSynthetic(Path file) {
        var mapping = LegacyMdbMapper.map(reader.read(file, List.of()), MdbMappingProfile.XGJ_V1);
        applyMapping(mapping, "源：" + file.getFileName() + "（合成夹具）");
        log.setText(mapping.clean() ? "已加载合成夹具，结构完整。" : "已加载合成夹具，存在结构问题。");
        return true;
    }

    private boolean loadJet(Path file) {
        var schema = realReader.describe(file);
        var wanted = List.of(MdbMappingProfile.XGJ_V1.skus().table(),
                        MdbMappingProfile.XGJ_V1.parties().table(),
                        MdbMappingProfile.XGJ_V1.stocks().table(),
                        MdbMappingProfile.XGJ_V1.openItems().table(),
                        MdbMappingProfile.XGJ_V1.vouchers().table()).stream()
                .filter(schema::hasTable).toList();
        var mapping = LegacyMdbMapper.map(realReader.read(file, wanted), MdbMappingProfile.XGJ_V1);
        applyMapping(mapping, "源：" + file.getFileName() + "（真实 MDB 只读 · 字段兼容未验证）");
        log.setText("真实 MDB 只读读取完成；字段兼容 NOT_VERIFIED，仅做隔离预演，禁止提交正式账本。");
        return true;
    }

    private void applyMapping(LegacyMdbMapper.MappingResult mapping, String label) {
        fixture = mapping;
        source = mapping.source();
        store.reset();
        targetHost.getChildren().clear();
        plan = null;
        sourceLabel.setText(label);
        validate();
    }

    private void chooseFile() {
        var chooser = new FileChooser();
        chooser.setTitle("选择旧库或合成夹具");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("旧库/夹具 (*.mdb, *.accdb)", "*.mdb", "*.accdb"),
                new FileChooser.ExtensionFilter("全部文件", "*.*"));
        var file = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (file != null) load(file.toPath());
    }

    public String statusText() {
        return log.getText();
    }

    public String sourceText() {
        return sourceLabel.getText();
    }

    public String summaryText() {
        return summary.getText();
    }

    private void validate() {
        plan = LegacyMigration.plan(source);
        summary.setText("源记录 SKU " + source.skus().size() + " · 往来 " + source.parties().size()
                + " · 库存 " + source.stocks().size() + " · 往来单 " + source.openItems().size()
                + " · 凭证 " + source.vouchers().size()
                + "；可迁入 " + plan.skus().size() + "/" + plan.parties().size() + "/"
                + plan.stocks().size() + "/" + plan.openItems().size() + "/" + plan.vouchers().size()
                + "；隔离 " + issues().size() + " 条。");
        var table = Kit.table(List.of(new Column("对象", 90), new Column("引用", 130),
                new Column("类型", 160), new Column("说明", 260)));
        table.getItems().setAll(issues().stream().map(issue -> new Record((Runnable) null,
                issue.object(), issue.reference(), issue.type(), issue.detail())).toList());
        issueHost.getChildren().setAll(issues().isEmpty()
                ? States.empty("没有隔离记录。", null) : table);
        log.setText(issues().isEmpty() ? "校验通过，可试迁。" : "存在隔离记录；试迁只写入合法记录。");
        refreshMapping();
    }

    /** 结构映射状态：表、源行数、结构问题数；真实库加载后先看这里。 */
    private void refreshMapping() {
        var rows = List.of(
                mappingRow("SKU", MdbMappingProfile.XGJ_V1.skus().table(), source.skus().size()),
                mappingRow("PARTY", MdbMappingProfile.XGJ_V1.parties().table(), source.parties().size()),
                mappingRow("STOCK", MdbMappingProfile.XGJ_V1.stocks().table(), source.stocks().size()),
                mappingRow("OPEN_ITEM", MdbMappingProfile.XGJ_V1.openItems().table(), source.openItems().size()),
                mappingRow("VOUCHER", MdbMappingProfile.XGJ_V1.vouchers().table(), source.vouchers().size()));
        var table = Kit.table(List.of(new Column("对象", 110), new Column("源表", 150),
                new Column("源行", 80), new Column("结构状态", 120)));
        table.getItems().setAll(rows);
        mappingHost.getChildren().setAll(table);
    }

    private Record mappingRow(String object, String table, int rows) {
        long issues = fixture.issues().stream().filter(issue -> issue.object().equals(object)).count();
        return new Record((Runnable) null, object, table, rows + " 行",
                issues == 0 ? "结构完整" : "结构问题 " + issues);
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
        targetHost.getChildren().setAll(Kit.text(result.balanced() ? "对账一致。" : "存在差异，禁止自动调平。",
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

    /** 映射结构问题 + 业务校验问题；两类都不静默丢弃。 */
    private List<LegacyMigration.Issue> issues() {
        var all = new java.util.ArrayList<LegacyMigration.Issue>(fixture.issues());
        if (plan != null) all.addAll(plan.issues());
        return List.copyOf(all);
    }
}
