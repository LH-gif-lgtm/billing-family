package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.Money;
import com.billing.infra.ValidationException;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 错误编号、应用设置与字段校验的测试。
 */
class ErrorCodesAndSettingsTest extends ServiceTestBase {

    // ================= 错误编号 =================

    @Test
    @DisplayName("错误编号格式为 BILL-年份-六位序号，且逐次递增")
    void errorCodeFormatAndIncrement() {
        String first = errorCodes.next();
        String second = errorCodes.next();

        int year = java.time.LocalDate.now().getYear();
        assertTrue(first.matches("BILL-" + year + "-\\d{6}"), "格式不符：" + first);
        assertEquals("BILL-" + year + "-000001", first);
        assertEquals("BILL-" + year + "-000002", second);
        assertNotEquals(first, second);
    }

    @Test
    @DisplayName("序号持久化：新的分配器接着已有高水位继续，避免跨重启重复编号")
    void sequencePersistsAcrossAllocators() {
        errorCodes.next();
        errorCodes.next();
        errorCodes.next();

        com.billing.infra.ErrorCodes reopened = new com.billing.infra.ErrorCodes(settings);
        String nextAfterRestart = reopened.next();

        assertTrue(nextAfterRestart.endsWith("-000004"),
                "重启后应从已记录的高水位继续，实际：" + nextAfterRestart);
    }

    @Test
    @DisplayName("持久化失败不影响报错：数据库不可用时仍能拿到编号")
    void errorCodeSurvivesBrokenStore() {
        com.billing.infra.ErrorCodes resilient = new com.billing.infra.ErrorCodes(
                new com.billing.infra.ErrorCodes.SequenceStore() {
                    @Override
                    public long loadSequence(int year) {
                        throw new IllegalStateException("模拟数据库不可用");
                    }

                    @Override
                    public void saveSequence(int year, long value) {
                        throw new IllegalStateException("模拟数据库不可用");
                    }
                });

        String code = resilient.next();

        assertTrue(code.startsWith("BILL-"), "数据库不可用时也必须能报错并给出编号：" + code);
        assertTrue(code.endsWith("-000001"));
    }

    // ================= 设置 =================

    @Test
    @DisplayName("设置的读写与类型转换；缺失或非法时回退到默认值")
    void settingsReadWriteAndFallback() {
        assertEquals(50, settings.getInt("不存在的键", 50), "缺失时用默认值");
        assertEquals("LIGHT", settings.getString("ui.theme", "LIGHT"), "种子里的默认主题");

        settings.setInt("txn.list.page.size", 100);
        settings.setBoolean("backup.daily.enabled", false);
        settings.set("自定义键", "自定义值", "STRING", "测试用");

        assertEquals(100, settings.getInt("txn.list.page.size", 50));
        assertFalse(settings.getBoolean("backup.daily.enabled", true));
        assertEquals("自定义值", settings.getString("自定义键", null));
        assertTrue(settings.exists("自定义键"));
        assertTrue(settings.all().size() >= 16);
    }

    @Test
    @DisplayName("设置格式非法时回退默认值，不让一处坏数据打不开界面")
    void invalidSettingFallsBack() {
        settings.set("看起来是数字", "not-a-number", "STRING", null);

        assertEquals(7, settings.getInt("看起来是数字", 7));
    }

    @Test
    @DisplayName("写入设置会留下审计记录，且记录变更前后值")
    void settingChangeIsAudited() {
        long before = audit.count();

        settings.setInt("txn.list.page.size", 200);

        assertEquals(before + 1, audit.count(), "修改设置必须留痕");
        var entries = audit.query(null, null, com.billing.domain.AuditAction.SETTING_UPDATE,
                null, null, 1, 10).items();
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).afterJson().contains("200"), entries.get(0).afterJson());
        assertTrue(entries.get(0).beforeJson().contains("50"), "应记录修改前的值");
    }

    // ================= 字段校验 =================

    @Test
    @DisplayName("校验结果收集全部错误后一次性抛出（用户一次改完，而不是改一处报一处）")
    void validationCollectsAllErrors() {
        ValidationResult result = new ValidationResult();
        Validators.name(result, null, "账户名称");
        Validators.remark(result, "备".repeat(201));
        Validators.amount(result, Money.ZERO);

        assertFalse(result.isValid());
        assertEquals(3, result.errors().size());

        ValidationException failure = assertThrows(ValidationException.class, result::throwIfInvalid);
        assertTrue(failure.userMessage().contains("3 处需要修改"), failure.userMessage());
        assertEquals(3, failure.fieldErrors().size());
        assertTrue(result.errorOf("name").isPresent());
        assertTrue(result.errorOf("amount").isPresent());
    }

    @Test
    @DisplayName("名称长度上限与数据库 CHECK 一致（30 字）")
    void nameLengthMatchesDatabaseConstraint() {
        ValidationResult ok = new ValidationResult();
        Validators.name(ok, "名".repeat(30), "分类名称");
        assertTrue(ok.isValid(), "30 个字应当通过（与数据库 CHECK 一致）");

        ValidationResult tooLong = new ValidationResult();
        Validators.name(tooLong, "名".repeat(31), "分类名称");
        assertFalse(tooLong.isValid());
        assertTrue(tooLong.errorOf("name").orElseThrow().contains("最多 30 个字"));
    }

    @Test
    @DisplayName("金额校验：必填、必须为正、不超单笔上限")
    void amountValidation() {
        ValidationResult missing = new ValidationResult();
        Validators.amount(missing, null);
        assertTrue(missing.errorOf("amount").orElseThrow().contains("请填写金额"));

        ValidationResult zero = new ValidationResult();
        Validators.amount(zero, Money.ZERO);
        assertTrue(zero.errorOf("amount").orElseThrow().contains("大于 0"));

        ValidationResult tooBig = new ValidationResult();
        Validators.amount(tooBig, Money.ofMinor(Money.MAX_TXN_MINOR + 1));
        assertTrue(tooBig.errorOf("amount").orElseThrow().contains("99,999,999.99"));

        ValidationResult fine = new ValidationResult();
        Validators.amount(fine, Money.parse("68.5"));
        assertTrue(fine.isValid());
    }

    @Test
    @DisplayName("时间与区间校验")
    void timeAndRangeValidation() {
        ValidationResult missing = new ValidationResult();
        Validators.txnTime(missing, null);
        assertFalse(missing.isValid());

        ValidationResult reversed = new ValidationResult();
        Validators.dateRange(reversed, java.time.LocalDateTime.of(2026, 9, 2, 0, 0),
                java.time.LocalDateTime.of(2026, 9, 1, 0, 0));
        assertFalse(reversed.isValid());
    }
}
