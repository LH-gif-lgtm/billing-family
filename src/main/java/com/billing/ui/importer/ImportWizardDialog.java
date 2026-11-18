package com.billing.ui.importer;

import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.ColumnMapping;
import com.billing.ui.ToastCenter;
import com.billing.ui.control.EmptyState;
import com.billing.ui.UiErrors;
import com.billing.ui.viewmodel.ImportExportViewModel;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * 导入向导（P-19，五步）。
 *
 * <pre>
 *   ① 选文件            ② 映射列            ③ 预览            ④ 确认            ⑤ 结果
 * </pre>
 *
 * <h2>为什么必须走完五步（BR-902）</h2>
 * 导入会一次写进几百笔账单，而"系统是怎么理解我这个文件的"完全取决于第②步的映射：
 * 金额的正负方向搞反了，收入会全部变成支出。因此写库之前一定要有一屏把结果显示出来
 * （第③步），并且让用户明确点一次（第④步）——禁止"选文件即写库"。
 *
 * <h2>三步的状态都在视图模型里</h2>
 * 本类只负责界面摆放与前后切换；"改一次映射就重新预览""有错误行时不能继续"这类规则
 * 都在 {@link ImportExportViewModel} 与 {@code ImportPreview} 里，因此可以被测试钉住。
 */
public final class ImportWizardDialog extends Dialog<String> {

    private static final List<String> STEP_TITLES = List.of(
            "① 选择文件", "② 对应关系", "③ 预览", "④ 确认导入", "⑤ 结果");

    /** 预览最多列出的行数（几千行会卡住界面，也给不出有用信息）。 */
    private static final int PREVIEW_LIMIT = 200;

    private final ImportExportViewModel viewModel;
    private final Window owner;

    private final Label stepTitle = new Label();
    private final Label stepHint = new Label();
    private final StackPane stepBody = new StackPane();
    private final Button backButton = new Button("上一步");
    private final Button nextButton = new Button("下一步");
    private final Button finishButton = new Button("完成");
    /** 导入正在后台执行：期间对话框不接受关闭，避免用户误以为操作被取消。 */
    private boolean importing;

    private final VBox step1 = new VBox(8);
    private final VBox step2 = new VBox(8);
    private final VBox step3 = new VBox(8);
    private final VBox step4 = new VBox(8);
    private final VBox step5 = new VBox(8);

    // ① 选文件
    private final Label fileLabel = new Label("尚未选择文件");
    private final Spinner<Integer> headerRowSpinner = new Spinner<>();
    private final Label parseNotesLabel = new Label();

    // ② 映射
    private final ComboBox<String> dateColumn = new ComboBox<>();
    private final ComboBox<String> amountColumn = new ComboBox<>();
    private final ComboBox<ColumnMapping.AmountMode> amountMode = new ComboBox<>();
    private final ComboBox<String> typeColumn = new ComboBox<>();
    private final ComboBox<String> accountColumn = new ComboBox<>();
    private final ComboBox<String> categoryColumn = new ComboBox<>();
    private final ComboBox<String> memberColumn = new ComboBox<>();
    private final ComboBox<String> remarkColumn = new ComboBox<>();
    private final ComboBox<Account> defaultAccount = new ComboBox<>();
    private final ComboBox<Category> defaultCategory = new ComboBox<>();
    private final TextField dateFormatField = new TextField();

    // ③ 预览
    private final Label previewSummary = new Label();
    private final TableView<ImportExportViewModel.PreviewRow> previewTable = new TableView<>();
    private final ListView<String> issueList = new ListView<>();
    private final Label issueSummary = new Label();

    // ④ 确认
    private final Label confirmSummary = new Label();
    private final Label repeatWarning = new Label();
    private final CheckBox saveProfileCheck = new CheckBox("把这次的列映射保存为档案，下次直接套用");
    private final TextField profileNameField = new TextField();

    // ⑤ 结果
    private final Label resultLabel = new Label();
    private final Label resultDetail = new Label();

    private int step;

    public ImportWizardDialog(Window owner, ImportExportViewModel viewModel) {
        this.owner = owner;
        this.viewModel = viewModel;
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("导入账单");
        setResizable(true);

        stepTitle.getStyleClass().add("section-title");
        stepHint.getStyleClass().add("hint-label");
        stepHint.setWrapText(true);
        stepHint.setMaxWidth(680);

        buildStep1();
        buildStep2();
        buildStep3();
        buildStep4();
        buildStep5();

        VBox content = new VBox(10, stepTitle, stepHint, stepBody);
        content.setPadding(new Insets(10));
        content.setPrefWidth(820);
        content.setPrefHeight(560);
        getDialogPane().setContent(content);
        com.billing.ui.shell.ThemeManager.applyDialogSize(getDialogPane(), 900, 620);

        ButtonType closeType = new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().setAll(closeType);
        // 向导自己控制前后，不靠对话框按钮；「关闭」在最后一步才出现
        getDialogPane().lookupButton(closeType).setVisible(false);
        getDialogPane().lookupButton(closeType).setManaged(false);

        HBox navigation = new HBox(8, backButton, nextButton, finishButton);
        navigation.setAlignment(Pos.CENTER_RIGHT);
        content.getChildren().add(navigation);

        backButton.setOnAction(event -> goTo(step - 1));
        nextButton.setOnAction(event -> advance());
        finishButton.setOnAction(event -> closeWith(null));

        showStep(0);
    }

    // =====================================================================
    // 各步界面
    // =====================================================================

    private void buildStep1() {
        Button choose = new Button("选择文件…");
        choose.getStyleClass().add("primary-button");
        choose.setOnAction(event -> chooseFile());

        headerRowSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                -1, 50, -1));
        headerRowSpinner.setEditable(true);
        headerRowSpinner.setPrefWidth(90);
        headerRowSpinner.valueProperty().addListener((observable, was, now) -> {
            if (viewModel.file() != null && now != null && now != viewModel.headerRow()) {
                try {
                    viewModel.reselectHeaderRow(now);
                    refreshHeaderChoices();
                    parseNotesLabel.setText(String.join("\n", notesOf()));
                } catch (RuntimeException e) {
                    parseNotesLabel.setText(UiErrors.userMessageOf(e));
                }
            }
        });

        parseNotesLabel.setWrapText(true);
        parseNotesLabel.getStyleClass().add("hint-label");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.addRow(0, new Label("文件"), new HBox(8, choose, fileLabel));
        grid.addRow(1, new Label("表头在第几行"),
                new HBox(8, headerRowSpinner, new Label("（-1 = 自动识别；1 表示第一行是列名）")));

        Label formats = new Label("支持 Excel（.xlsx / .xls）与 CSV（自动识别 UTF-8 / GBK 编码与分隔符）。");
        formats.getStyleClass().add("hint-label");
        formats.setWrapText(true);

        step1.getChildren().setAll(grid, formats, parseNotesLabel);
    }

    private void buildStep2() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        int row = 0;
        grid.addRow(row++, new Label("日期列"), dateColumn);
        grid.addRow(row++, new Label("金额方式"), amountMode);
        grid.addRow(row++, new Label("金额列"), amountColumn);
        grid.addRow(row++, new Label("收支方向列"), typeColumn);
        grid.addRow(row++, new Label("账户列"), accountColumn);
        grid.addRow(row++, new Label("分类列"), categoryColumn);
        grid.addRow(row++, new Label("成员列"), memberColumn);
        grid.addRow(row++, new Label("备注列"), remarkColumn);
        grid.addRow(row++, new Label("日期格式"), new HBox(6, dateFormatField,
                new Label("（留空 = 自动识别 2026-09-15 / 2026/9/15 / 20260915 等）")));
        grid.addRow(row++, new Label("默认账户"), defaultAccount);
        grid.addRow(row, new Label("默认分类"), new HBox(6, defaultCategory,
                new Label("（支出必须有分类；找不到分类的行会用它）")));

        amountMode.setItems(FXCollections.observableArrayList(ColumnMapping.AmountMode.values()));
        amountMode.setPrefWidth(320);
        dateFormatField.setPromptText("例如 yyyy/MM/dd");
        dateFormatField.setPrefWidth(160);
        for (ComboBox<?> box : List.of(accountColumn, categoryColumn, memberColumn, remarkColumn,
                typeColumn)) {
            box.setPrefWidth(200);
        }
        dateColumn.setPrefWidth(200);
        amountColumn.setPrefWidth(200);
        defaultAccount.setPrefWidth(200);
        defaultCategory.setPrefWidth(200);

        Label hint = new Label("蓝色下拉里列出了文件的实际列名；选错列的后果会在下一步的预览里立刻看到。");
        hint.getStyleClass().add("hint-label");

        step2.getChildren().setAll(grid, hint);
    }

    private void buildStep3() {
        previewTable.setPlaceholder(EmptyState.forTable("import", "没有可预览的行",
                "这个文件里没有解析出可导入的账单，换一个文件或检查列映射。"));
        addColumn("行号", 60, row -> row.rowNumber());
        addColumn("日期时间", 150, row -> row.dateText());
        addColumn("类型", 70, row -> row.typeLabel());
        addColumn("金额", 110, row -> row.amountText());
        addColumn("账户", 90, row -> row.accountName());
        addColumn("分类", 130, row -> row.categoryPath());
        addColumn("备注", 180, row -> row.remark());
        previewTable.setPrefHeight(280);

        issueList.setPrefHeight(120);
        issueSummary.setWrapText(true);

        step3.getChildren().setAll(previewSummary, previewTable, issueSummary, issueList);
    }

    private void addColumn(String title, double width,
                           java.util.function.Function<ImportExportViewModel.PreviewRow, String> getter) {
        TableColumn<ImportExportViewModel.PreviewRow, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data ->
                new javafx.beans.property.ReadOnlyStringWrapper(getter.apply(data.getValue())));
        previewTable.getColumns().add(column);
    }

    private void buildStep4() {
        confirmSummary.setWrapText(true);
        repeatWarning.getStyleClass().add("warning-label");
        repeatWarning.setWrapText(true);
        profileNameField.setPromptText("档案名称，例如「招商银行流水」");
        profileNameField.setPrefWidth(240);
        profileNameField.disableProperty().bind(saveProfileCheck.selectedProperty().not());

        Label note = new Label("确认后会先自动生成一次数据快照，然后在单个事务里写入全部账单——"
                + "中途任何一行失败都会整体回滚，不会留下「导了一半」的状态。");
        note.setWrapText(true);
        note.getStyleClass().add("hint-label");

        step4.getChildren().setAll(confirmSummary, repeatWarning, note,
                new HBox(8, saveProfileCheck, profileNameField));
    }

    private void buildStep5() {
        resultLabel.setWrapText(true);
        resultLabel.getStyleClass().add("kpi-strong");
        resultDetail.setWrapText(true);
        resultDetail.getStyleClass().add("hint-label");
        step5.getChildren().setAll(resultLabel, resultDetail);
    }

    // =====================================================================
    // 流程控制
    // =====================================================================

    private void showStep(int index) {
        step = Math.max(0, Math.min(index, STEP_TITLES.size() - 1));
        stepTitle.setText(STEP_TITLES.get(step));
        stepBody.getChildren().setAll(List.of(step1, step2, step3, step4, step5).get(step));
        stepHint.setText(hintOf(step));
        backButton.setDisable(step == 0);
        backButton.setVisible(step < 4);
        backButton.setManaged(step < 4);
        nextButton.setVisible(step < 3);
        nextButton.setManaged(step < 3);
        finishButton.setVisible(step >= 3);
        finishButton.setManaged(step >= 3);
        finishButton.setText(step == 3 ? "确认导入" : "完成");
        finishButton.setDisable(step == 3 && !canImport());
    }

    private String hintOf(int index) {
        return switch (index) {
            case 0 -> "第①步：选择账单文件。表头行可以自动识别——银行导出的文件常有标题与说明行。";
            case 1 -> "第②步：告诉系统哪一列是什么。已经按列名自动猜过一次，请核对金额方向与日期列。";
            case 2 -> "第③步：这是系统对这个文件的理解。有效行会导入；有错误的行必须先修正文件。";
            case 3 -> "第④步：确认导入范围与默认值。";
            default -> "第⑤步：导入结果。如果导错了，可以到「导入」页整批撤销。";
        };
    }

    private void advance() {
        try {
            if (step == 0) {
                if (viewModel.file() == null) {
                    ToastCenter.show("请先选择要导入的文件");
                    return;
                }
                goTo(1);
            } else if (step == 1) {
                if (!refreshPreview()) {
                    return;
                }
                goTo(2);
            } else if (step == 2) {
                if (!canImport()) {
                    ToastCenter.show("有错误的行必须先修正文件，或回到上一步调整映射");
                    return;
                }
                prepareConfirm();
                goTo(3);
            }
        } catch (RuntimeException e) {
            UiErrors.show(owner, e);
        }
    }

    private boolean canImport() {
        return viewModel.hasPreview() && viewModel.preview().canImport();
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择要导入的账单文件");
        chooser.getExtensionFilters().setAll(
                new FileChooser.ExtensionFilter("账单文件（.xlsx / .xls / .csv）", "*.xlsx", "*.xls", "*.csv"),
                new FileChooser.ExtensionFilter("Excel", "*.xlsx", "*.xls"),
                new FileChooser.ExtensionFilter("CSV", "*.csv"));
        File selected = chooser.showOpenDialog(owner);
        if (selected == null) {
            return;
        }
        loadFile(selected.toPath());
    }

    /**
     * 载入一个已确定的文件：解析表头、展示解析说明、按列名自动预选映射。
     * 包内可见——自动化测试借此绕开系统文件选择框（无头环境无法操作原生对话框）。
     */
    void loadFile(Path selected) {
        try {
            viewModel.selectFile(selected, headerRowSpinner.getValue());
            fileLabel.setText(selected.getFileName().toString());
            parseNotesLabel.setText(String.join("\n", notesOf()));
            refreshHeaderChoices();
        } catch (RuntimeException e) {
            UiErrors.show(owner, e);
        }
    }

    private List<String> notesOf() {
        java.util.List<String> notes = new java.util.ArrayList<>();
        String text = viewModel.parseNotesProperty().get();
        if (text != null && !text.isBlank()) {
            notes.add(text);
        }
        return notes;
    }

    /** 把表头填进各个下拉，并按关键词预选一次。 */
    private void refreshHeaderChoices() {
        List<String> choices = viewModel.headerChoices();
        List<String> withNone = new java.util.ArrayList<>();
        withNone.add("（不使用）");
        withNone.addAll(choices);
        for (ComboBox<String> box : List.of(dateColumn, amountColumn, typeColumn, accountColumn,
                categoryColumn, memberColumn, remarkColumn)) {
            box.setItems(FXCollections.observableArrayList(withNone));
            box.getSelectionModel().selectFirst();
        }
        defaultAccount.setItems(FXCollections.observableArrayList(viewModel.selectableAccounts()));
        defaultAccount.getSelectionModel().selectFirst();
        defaultCategory.setItems(FXCollections.observableArrayList(
                viewModel.selectableExpenseCategories()));
        defaultCategory.getSelectionModel().selectFirst();

        Account account = defaultAccount.getValue();
        if (account == null) {
            return;
        }
        ColumnMapping suggested = viewModel.suggestMapping(account.id());
        select(dateColumn, suggested.dateColumn());
        select(amountColumn, suggested.amountColumn());
        select(typeColumn, suggested.typeColumn());
        select(accountColumn, suggested.accountColumn());
        select(categoryColumn, suggested.categoryColumn());
        select(memberColumn, suggested.memberColumn());
        select(remarkColumn, suggested.remarkColumn());
        amountMode.setValue(suggested.amountMode());
        if (suggested.defaultCategoryId() != null) {
            defaultCategory.getItems().stream()
                    .filter(category -> category.id().equals(suggested.defaultCategoryId()))
                    .findFirst()
                    .ifPresent(defaultCategory.getSelectionModel()::select);
        }
    }

    /** 下拉里下标 0 是「（不使用）」，因此列下标要 +1。 */
    private void select(ComboBox<String> box, Integer columnIndex) {
        box.getSelectionModel().select(columnIndex == null ? 0 : columnIndex + 1);
    }

    private Integer selectedColumn(ComboBox<String> box) {
        int index = box.getSelectionModel().getSelectedIndex();
        return index <= 0 ? null : index - 1;
    }

    private ColumnMapping currentMapping() {
        Account account = defaultAccount.getValue();
        Category category = defaultCategory.getValue();
        if (account == null) {
            throw new com.billing.infra.BusinessException("请选择一个默认账户。",
                    "导入的账单必须有账户；文件里没有账户列时用这个默认值。");
        }
        Integer date = selectedColumn(dateColumn);
        if (date == null) {
            throw new com.billing.infra.BusinessException("请指定哪一列是日期。",
                    "日期是账单必须有的信息，无法从文件名或其它列推断。");
        }
        Integer amount = selectedColumn(amountColumn);
        ColumnMapping.AmountMode mode = amountMode.getValue() == null
                ? ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE : amountMode.getValue();
        return new ColumnMapping(0, date, amount, null, null, mode, selectedColumn(typeColumn),
                selectedColumn(accountColumn), selectedColumn(categoryColumn),
                selectedColumn(memberColumn), selectedColumn(remarkColumn),
                dateFormatField.getText() == null || dateFormatField.getText().isBlank()
                        ? null : dateFormatField.getText().strip(),
                account.id(), category == null ? null : category.id(), null);
    }

    private boolean refreshPreview() {
        try {
            com.billing.domain.ImportPreview preview = viewModel.refreshPreview(currentMapping());
            previewSummary.setText(preview.describe());
            previewTable.setItems(FXCollections.observableArrayList(viewModel.previewRows(PREVIEW_LIMIT)));
            List<ImportExportViewModel.IssueRow> issues = viewModel.issueRows();
            issueList.setItems(FXCollections.observableArrayList(issues.stream()
                    .map(issue -> String.format("%s %s：%s", issue.rowText(), issue.severityLabel(),
                            issue.message()))
                    .toList()));
            issueSummary.setText(issues.isEmpty()
                    ? "没有发现问题，可以继续。"
                    : String.format("有 %d 条提示（其中错误 %d 条）：错误行必须先修正文件。",
                            issues.size(), issues.stream().filter(ImportExportViewModel.IssueRow::error)
                                    .count()));
            issueSummary.getStyleClass().setAll(preview.hasErrors() ? "overdue-label" : "hint-label");
            return true;
        } catch (RuntimeException e) {
            UiErrors.show(owner, e);
            return false;
        }
    }

    private void prepareConfirm() {
        com.billing.domain.ImportPreview preview = viewModel.preview();
        confirmSummary.setText(String.format("将导入 %d 笔账单%s。%s",
                preview.validCount(),
                preview.warningRowCount() == 0 ? "" : String.format("（%d 行带警告，仍会导入）",
                        preview.warningRowCount()),
                preview.importableRows().isEmpty() ? "" : String.format("时间范围：%s ~ %s。",
                        preview.importableRows().get(0).txnTime().toLocalDate(),
                        preview.importableRows().get(preview.importableRows().size() - 1)
                                .txnTime().toLocalDate())));
        repeatWarning.setText(importServiceRepeatedHint());
    }

    /** 同一份文件导过时提醒一句（重复导入是很常见的手误）。 */
    private String importServiceRepeatedHint() {
        return viewModel.batches().stream()
                .filter(row -> row.fileName().equals(viewModel.preview().fileName()))
                .filter(row -> row.canRevert() || row.statusLabel().contains("已导入"))
                .findFirst()
                .map(row -> String.format("注意：同名文件「%s」在 %s 已经导入过一次，请确认这次不是重复操作。",
                        row.fileName(), row.createdText()))
                .orElse("");
    }

    private void closeWith(String message) {
        if (step == 3) {
            try {
                Long profileId = null;
                if (saveProfileCheck.isSelected() && !profileNameField.getText().isBlank()) {
                    profileId = saveProfile();
                }
                var services = com.billing.app.AppContext.current().services();
                var verified = com.billing.ui.security.MemberLoginDialog.reverify(
                        owner, services.securitySession().requireCurrent());
                if (verified.isEmpty()) {
                    resultLabel.setText("已取消：导入前需要再次验证管理员身份。");
                    return;
                }
                services.securitySession().adoptReverified(verified.get());
                // R-P2-6 F-1：再验证后立即捕获发起者身份，随后台任务显式传递
                var importActor = services.securitySession().requireCurrent();
                // 写入在**后台线程**执行：几千行的导入会把界面卡住数秒。
                // 导入本身是一个数据库事务（解析层已把不合法的行整批拒绝），
                // 因此不存在"写了一半"的中间态；执行期间对话框不接受关闭，
                // 即使程序被强制结束，未提交事务也会在下次打开时由 SQLite 回滚，不会留下半批账单。
                importing = true;
                resultLabel.setText("正在导入…（请稍候，期间请不要关闭本窗口）");
                setOnCloseRequest(javafx.event.Event::consume);
                final Long profileForImport = profileId;
                com.billing.ui.FxBackgroundTasks.submit(
                    () -> viewModel.execute(importActor, profileForImport),
                    result -> {
                        importing = false;
                        setOnCloseRequest(null);
                        resultLabel.setText(result.describe());
                        resultDetail.setText(String.format(
                                "批次编号 %d。如果导错了，可以在「导入」页选中这个批次整批撤销。",
                                result.batchId()));
                        showStep(4);
                    },
                    error -> {
                        importing = false;
                        setOnCloseRequest(null);
                        UiErrors.show(owner, error);
                        // 失败时留在确认页，用户可以修正后重试
                    });
            } catch (RuntimeException e) {
                UiErrors.show(owner, e);
                // 失败时留在确认页，用户可以修正后重试
            }
            return;
        }
        setResult("");
        close();
    }

    private Long saveProfile() {
        String name = profileNameField.getText().strip();
        viewModel.saveProfile(name, currentMapping());
        return viewModel.profiles().stream()
                .filter(row -> row.name().equals(name))
                .findFirst()
                .map(ImportExportViewModel.ProfileRow::id)
                .orElse(null);
    }

    private void goTo(int index) {
        showStep(index);
    }
}
