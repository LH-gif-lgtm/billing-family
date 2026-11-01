package com.billing.ui.viewmodel;

import com.billing.domain.DateRange;
import com.billing.domain.Money;
import com.billing.domain.TrendPoint;
import com.billing.repository.AuthorizedFamilyFinanceRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把授权日聚合结果补齐为完整日期轴，避免图表把“没有账单”画成“没有数据”。 */
final class TrendSeries {

    private TrendSeries() {
    }

    /**
     * 每天一个点；没有账单的日期为 0。
     *
     * <p>SQL 只返回有账单的日期，直接喂给折线图会让相邻两个有数据的日期直接相连，
     * 用户无法区分“中间没有消费”和“中间没有数据”。这里用 {@link DateRange#eachDay()}
     * 生成完整轴，并由调用方保证 rows 来自当前 actor 的授权聚合。
     */
    static List<TrendPoint> daily(DateRange range,
            List<AuthorizedFamilyFinanceRepository.AggregateRow> rows) {
        Map<String, AuthorizedFamilyFinanceRepository.AggregateRow> byKey = new LinkedHashMap<>();
        for (AuthorizedFamilyFinanceRepository.AggregateRow row : rows) {
            byKey.put(row.key(), row);
        }
        return range.eachDay().stream().map(day -> {
            AuthorizedFamilyFinanceRepository.AggregateRow row = byKey.get(day.toString());
            String label = day.getDayOfMonth() + " 日";
            return row == null
                    ? TrendPoint.empty(label)
                    : TrendPoint.of(label, Money.ofMinor(row.firstMinor()),
                            Money.ofMinor(row.secondOrCount()));
        }).toList();
    }
}
