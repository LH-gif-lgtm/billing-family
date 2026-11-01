package com.billing.ui.report;

import java.util.ArrayList;
import java.util.List;

/**
 * 打印分页的纯逻辑：不创建 JavaFX 节点，因此可以在无界面测试中验证
 * “跨页表格、每页重复表头、页码总数”这些规则。
 */
public final class ReportPrintPaginator {

    private ReportPrintPaginator() {
    }

    public record Column(String title, double weight, boolean rightAligned) {
    }

    public record Row(List<String> cells) {
        public Row {
            cells = List.copyOf(cells);
        }
    }

    public record Section(String title, List<Column> columns, List<Row> rows) {
        public Section {
            columns = List.copyOf(columns);
            rows = List.copyOf(rows);
        }
    }

    public record Chunk(String title, List<Column> columns, List<Row> rows, boolean continued) {
        public Chunk {
            columns = List.copyOf(columns);
            rows = List.copyOf(rows);
        }
    }

    public record Page(List<Chunk> chunks) {
        public Page {
            chunks = List.copyOf(chunks);
        }
    }

    public static List<Page> paginate(List<Section> sections, int rowsPerPage) {
        return paginate(sections, rowsPerPage, Integer.MAX_VALUE);
    }

    /**
     * 每个页面最多放 {@code rowsPerPage} 行数据，并且最多放 {@code maxChunksPerPage}
     * 个表格块。表格块本身有标题和表头高度；只限制行数会让“很多小表”把页脚挤出页面。
     * 一个表格跨页时，下一页会生成带“（续）”的 chunk，并携带同一组列定义。
     */
    public static List<Page> paginate(List<Section> sections, int rowsPerPage,
            int maxChunksPerPage) {
        if (rowsPerPage < 1) {
            throw new IllegalArgumentException("rowsPerPage must be positive");
        }
        if (maxChunksPerPage < 1) {
            throw new IllegalArgumentException("maxChunksPerPage must be positive");
        }
        List<Page> pages = new ArrayList<>();
        List<Chunk> currentChunks = new ArrayList<>();
        int currentRows = 0;
        for (Section section : sections) {
            if (section.rows().isEmpty()) {
                continue;
            }
            int index = 0;
            boolean continued = false;
            while (index < section.rows().size()) {
                if (currentRows >= rowsPerPage || currentChunks.size() >= maxChunksPerPage) {
                    pages.add(new Page(currentChunks));
                    currentChunks = new ArrayList<>();
                    currentRows = 0;
                }
                int capacity = rowsPerPage - currentRows;
                int count = Math.min(capacity, section.rows().size() - index);
                if (count <= 0) {
                    pages.add(new Page(currentChunks));
                    currentChunks = new ArrayList<>();
                    currentRows = 0;
                    continue;
                }
                String title = continued ? section.title() + "（续）" : section.title();
                currentChunks.add(new Chunk(title, section.columns(),
                        section.rows().subList(index, index + count), continued));
                currentRows += count;
                index += count;
                continued = true;
                if (currentRows >= rowsPerPage || currentChunks.size() >= maxChunksPerPage) {
                    pages.add(new Page(currentChunks));
                    currentChunks = new ArrayList<>();
                    currentRows = 0;
                }
            }
        }
        if (!currentChunks.isEmpty()) {
            pages.add(new Page(currentChunks));
        }
        return List.copyOf(pages);
    }
}
