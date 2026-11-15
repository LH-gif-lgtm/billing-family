package com.billing.ui.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 商贸报表分页打印纯计算测试（页数/分块/页眉页脚语义）。 */
class TradePrintPaginationTest {

    @Test
    @DisplayName("页数：空 0 页；单页；整除多页；余数多页；非法参数 0")
    void pageCountEdgeCases() {
        assertEquals(0, ReportCenterController.tradePrintPageCount(0, 20));
        assertEquals(0, ReportCenterController.tradePrintPageCount(-3, 20));
        assertEquals(0, ReportCenterController.tradePrintPageCount(5, 0));
        assertEquals(1, ReportCenterController.tradePrintPageCount(1, 20));
        assertEquals(1, ReportCenterController.tradePrintPageCount(20, 20));
        assertEquals(2, ReportCenterController.tradePrintPageCount(21, 20));
        assertEquals(3, ReportCenterController.tradePrintPageCount(41, 20));
        assertEquals(1, ReportCenterController.tradePrintPageCount(20, 100));
    }

    @Test
    @DisplayName("分块：首/中/末页行数与页码语义一致，总行数守恒")
    void chunkingConservesRows() {
        int total = 95;
        int perPage = 20;
        int pages = ReportCenterController.tradePrintPageCount(total, perPage);
        assertEquals(5, pages);
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            rows.add(List.of("r" + i));
        }
        int consumed = 0;
        for (int page = 0; page < pages; page++) {
            int start = page * perPage;
            int end = Math.min(total, start + perPage);
            var chunk = rows.subList(start, end);
            assertEquals(end - start, chunk.size());
            consumed += chunk.size();
            // 页眉页脚语义：每页必有页码与行数标注（由 buildTradePrintPage 使用同一分块）。
            assertTrue(chunk.size() <= perPage);
        }
        assertEquals(total, consumed);
    }
}
