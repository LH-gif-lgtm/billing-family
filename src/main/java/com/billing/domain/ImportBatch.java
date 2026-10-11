package com.billing.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 导入批次（对应表 {@code import_batch}）。
 *
 * <p>它存在的意义是"整批可撤销"（BR-911）：导入进来的账单都带 {@code import_batch_id}，
 * 撤销 = 把这批账单全部作废（不是删除），因此半年后仍然能查到"这笔是当初导进来的、
 * 后来整批撤销了"。批次记录本身<b>连失败也要留</b>（{@link ImportBatchStatus#FAILED}），
 * 因为"昨天那次导入为什么没成功"是用户会问的问题。
 */
public record ImportBatch(
        Long id,
        String fileName,
        String filePath,
        String fileSha256,
        SourceFormat sourceFormat,
        Long profileId,
        int totalRows,
        int importedRows,
        int warningRows,
        int errorRows,
        ImportBatchStatus status,
        String backupFile,
        String message,
        LocalDateTime createdAt,
        LocalDateTime finishedAt,
        LocalDateTime revertedAt,
        String revertReason) {

    public ImportBatch {
        Objects.requireNonNull(fileName, "文件名不能为空");
        Objects.requireNonNull(sourceFormat, "文件格式不能为空");
        Objects.requireNonNull(status, "批次状态不能为空");
    }

    /** 新建一个"进行中"的批次（导入开始时写入，成功后更新）。 */
    public static ImportBatch running(String fileName, String filePath, String fileSha256,
                                      SourceFormat sourceFormat, Long profileId, int totalRows) {
        return new ImportBatch(null, fileName, filePath, fileSha256, sourceFormat, profileId,
                totalRows, 0, 0, 0, ImportBatchStatus.RUNNING, null, null, null, null, null, null);
    }

    /** 导入成功。 */
    public ImportBatch succeeded(int imported, int warnings, String backupFile, LocalDateTime finishedAt) {
        return new ImportBatch(id, fileName, filePath, fileSha256, sourceFormat, profileId, totalRows,
                imported, warnings, 0, ImportBatchStatus.SUCCESS, backupFile,
                String.format("已导入 %d 笔账单", imported), createdAt, finishedAt, null, null);
    }

    /** 导入失败（零写入）。 */
    public ImportBatch failed(int errorRows, String failureMessage, LocalDateTime finishedAt) {
        return new ImportBatch(id, fileName, filePath, fileSha256, sourceFormat, profileId, totalRows,
                0, warningRows, errorRows, ImportBatchStatus.FAILED, backupFile, failureMessage,
                createdAt, finishedAt, revertedAt, revertReason);
    }

    /** 整批撤销。 */
    public ImportBatch reverted(String reason, LocalDateTime revertedAt) {
        return new ImportBatch(id, fileName, filePath, fileSha256, sourceFormat, profileId, totalRows,
                importedRows, warningRows, errorRows, ImportBatchStatus.REVERTED, backupFile, message,
                createdAt, finishedAt, revertedAt, reason);
    }

    /**
     * 补上数据库分配的编号。
     *
     * <p>批次是"先落库拿到 id，再在同一个事务里写账单、回填结果"，因此需要这一步：
     * 状态变更方法都返回新对象，而它们是在拿到 id 之前构造的。
     */
    public ImportBatch withId(long newId) {
        return new ImportBatch(newId, fileName, filePath, fileSha256, sourceFormat, profileId,
                totalRows, importedRows, warningRows, errorRows, status, backupFile, message,
                createdAt, finishedAt, revertedAt, revertReason);
    }

    public boolean canRevert() {
        return status.canRevert();
    }

    /** 一个批次最多涉及多少行（用于界面提示"这一批共 N 行"）。 */
    public int describedRowCount() {
        return Math.max(totalRows, importedRows + warningRows + errorRows);
    }

    public String describe() {
        return String.format("%s（%s）：共 %d 行，导入 %d 笔，警告 %d，错误 %d",
                fileName, sourceFormat.label(), totalRows, importedRows, warningRows, errorRows);
    }
}
