package com.billing.domain;

import java.util.List;

/**
 * 分页结果。
 *
 * <p>把"这一页的数据"与"满足条件的总数"一起返回：账单列表要在页脚显示"共 N 笔、合计 ¥X"，
 * 只返回当页数据的话界面会显示错误的总数，或者被迫再查一次。
 *
 * @param items      当前页数据
 * @param page       页码（从 1 开始）
 * @param pageSize   每页条数
 * @param totalCount 满足条件的总条数
 */
public record PageResult<T>(List<T> items, int page, int pageSize, long totalCount) {

    public PageResult {
        items = List.copyOf(items);
        if (page < 1) {
            throw new DomainException("页码从 1 开始");
        }
        if (pageSize < 1) {
            // 每页 0 条会让"总页数 = 总数 / 0"抛 ArithmeticException，
            // 而那条错误信息只有一句"除以零"，完全看不出是分页参数错了
            throw new DomainException("每页条数必须大于 0");
        }
    }

    /** 空结果。 */
    public static <T> PageResult<T> empty(int page, int pageSize) {
        return new PageResult<>(List.of(), page, pageSize, 0);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public int size() {
        return items.size();
    }

    /** 总页数（无数据时为 0）。 */
    public int totalPages() {
        return totalCount == 0 ? 0 : (int) ((totalCount + pageSize - 1) / pageSize);
    }

    public boolean hasPrevious() {
        return page > 1;
    }

    public boolean hasNext() {
        return page < totalPages();
    }

    /** 当前页在总数中的区间描述，如"第 51-100 笔，共 326 笔"。 */
    public String rangeDescription() {
        if (totalCount == 0) {
            return "共 0 笔";
        }
        long from = (long) (page - 1) * pageSize + 1;
        long to = from + items.size() - 1;
        return String.format("第 %d-%d 笔，共 %d 笔", from, to, totalCount);
    }
}
