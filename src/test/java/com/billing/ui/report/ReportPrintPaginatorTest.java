package com.billing.ui.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** H3：多页分页、跨页表格与重复表头的纯逻辑验证。 */
class ReportPrintPaginatorTest {

    private static final List<ReportPrintPaginator.Column> COLUMNS = List.of(
            new ReportPrintPaginator.Column("名称", 0.6, false),
            new ReportPrintPaginator.Column("金额", 0.4, true));

    @Test
    @DisplayName("H3-01：超过每页行数的表格会分页，并在续页重复列定义")
    void splitsLongTableAndRepeatsHeaders() {
        List<ReportPrintPaginator.Section> sections = List.of(
                section("支出分类", 12),
                section("成员分析", 9));
        List<ReportPrintPaginator.Page> pages = ReportPrintPaginator.paginate(sections, 6);

        assertEquals(4, pages.size());
        assertEquals(6, rowCount(pages.get(0)));
        assertEquals(6, rowCount(pages.get(1)));
        assertEquals(6, rowCount(pages.get(2)));
        assertEquals(3, rowCount(pages.get(3)));

        assertTrue(pages.get(0).chunks().getFirst().title().equals("支出分类"));
        assertTrue(pages.get(1).chunks().getFirst().title().contains("支出分类（续）"));
        assertTrue(pages.get(2).chunks().getFirst().title().equals("成员分析"));
        assertTrue(pages.get(3).chunks().getFirst().title().contains("成员分析（续）"));
        for (ReportPrintPaginator.Page page : pages) {
            for (ReportPrintPaginator.Chunk chunk : page.chunks()) {
                assertEquals(COLUMNS, chunk.columns(), "每一页的表格必须重复同一组列定义");
            }
        }
    }

    @Test
    @DisplayName("H3-02：多个短表可同页，超过页容量时在表格边界分页")
    void packsShortSectionsAndSplitsAtBoundary() {
        List<ReportPrintPaginator.Section> sections = List.of(
                section("A", 3),
                section("B", 4),
                section("C", 3));
        List<ReportPrintPaginator.Page> pages = ReportPrintPaginator.paginate(sections, 5);

        assertEquals(2, pages.size());
        assertEquals(5, rowCount(pages.get(0)));
        assertEquals(5, rowCount(pages.get(1)));
        assertEquals(2, pages.get(0).chunks().size());
        assertEquals(2, pages.get(1).chunks().size());
        assertTrue(pages.get(1).chunks().getFirst().title().contains("B（续）"));
    }

    @Test
    @DisplayName("H3-03：小表过多时按表格块数分页，避免表头把页脚挤出页面")
    void limitsChunksPerPage() {
        List<ReportPrintPaginator.Section> sections = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            sections.add(section("表" + index, 1));
        }
        List<ReportPrintPaginator.Page> pages = ReportPrintPaginator.paginate(sections, 10, 3);
        assertEquals(4, pages.size());
        assertTrue(pages.stream().allMatch(page -> page.chunks().size() <= 3));
    }

    private static ReportPrintPaginator.Section section(String title, int rows) {
        List<ReportPrintPaginator.Row> data = new ArrayList<>();
        for (int index = 0; index < rows; index++) {
            data.add(new ReportPrintPaginator.Row(List.of(title + "-" + index, "1.00")));
        }
        return new ReportPrintPaginator.Section(title, COLUMNS, data);
    }

    private static int rowCount(ReportPrintPaginator.Page page) {
        return page.chunks().stream().mapToInt(chunk -> chunk.rows().size()).sum();
    }
}
