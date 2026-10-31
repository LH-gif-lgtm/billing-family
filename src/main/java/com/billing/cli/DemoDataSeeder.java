package com.billing.cli;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.db.Database;
import com.billing.db.DbStatistics;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.service.AccountService;
import com.billing.service.TransactionCommand;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 演示数据生成（V2 新增，**只用于空账本**）。
 *
 * <h2>为什么需要它</h2>
 * 一个空账本没法检验界面：图表是空的、进度条没有颜色、状态栏那行"待确认账单"永远是"无"。
 * 想看看"用了几个月之后长什么样"，就得先有几个月的数据。手工记 200 笔显然不现实。
 *
 * <h2>三条安全纪律</h2>
 * <ol>
 *   <li><b>只写空账本</b>：账本里只要已经有一笔账单，本类就<b>拒绝执行</b>并说明原因
 *       （`--force` 才能越过）。演示数据绝不能污染真实账本——这是它的第一原则，
 *       因为"生成演示数据"和"删掉你的账"之间只隔一次手滑。</li>
 *   <li><b>全部走 Service</b>：开户走 {@code AccountService}、记账走 {@code TransactionService}、
 *       预算与固定账单走各自的服务。**不直接写 SQL**——这样生成的数据在数据库约束、
 *       余额推导、审计日志上都是"真数据"，不是一份看起来像账本的假表。</li>
 *   <li><b>可预期</b>：数据量、时间范围、金额都在本类的常量里写死，不随机。
 *       同一份代码跑两次得到同一种账本，便于对照截图与排查问题。</li>
 * </ol>
 *
 * <h2>它生成什么</h2>
 * 一份"用了 8 个月的三口之家账本"：4 个账户 + 3 位成员 + 8 个月的工资房租 +
 * 最近 30 天的日常开销（让"近 30 天每日支出"那张图有形状）+ 预算 + 固定账单 +
 * 一笔转账、一笔余额调整、一笔已作废的账单、两笔待确认草稿。
 */
final class DemoDataSeeder {

    /** 生成几个月的数据（工资/房租按月，覆盖"近 12 个月收支"折线图的大半）。 */
    private static final int MONTHS = 8;

    /** 最近多少天每天都有小额开销（让"近 30 天每日支出"柱状图有形状）。 */
    private static final int RECENT_DAYS = 30;

    private DemoDataSeeder() {
    }

    /** 返回一句"做了什么"的摘要，供 CLI 打印。 */
    static String seed(Database database, AppPaths paths, boolean force) {
        long existing = DbStatistics.transactionCount(database.connections());
        if (existing > 0 && !force) {
            throw new IllegalStateException(String.format(
                    "这个账本里已经有 %d 笔账单，演示数据不会写进去（以免污染真实账本）。"
                            + "%n如果确实想在一个非空账本里加演示数据，请显式加 --force；"
                            + "%n更推荐的做法：先备份，或在一个空目录里重新 initdb。",
                    existing));
        }

        AppServices services = AppServices.create(database, paths, com.billing.app.AppVersion.VERSION);
        LocalDate today = LocalDate.now();

        Accounts accounts = createAccounts(services.accountService());
        createMembers(services);
        int txns = createTransactions(services, accounts, today);
        int budgets = createBudgets(services, today);
        int rules = createRecurring(services, accounts, today);
        int drafts = services.recurringService().generateDue(null, today).created();

        return String.format(
                "演示数据已写入：账户 %d 个、成员 2 位、账单 %d 笔（含 1 笔转账、1 笔余额调整、1 笔已作废）、"
                        + "预算 %d 条、固定账单 %d 条、待确认草稿 %d 笔。",
                accounts.all().size(), txns, budgets, rules, drafts);
    }

    // ==================================================================
    // 账户与成员
    // ==================================================================

    /** 四个账户的 id 集合（后续记账要用）。 */
    private record Accounts(long cash, long salaryCard, long wechat, long alipay) {

        List<Long> all() {
            return List.of(cash, salaryCard, wechat, alipay);
        }
    }

    /**
     * 建四个账户。
     *
     * <p>初始余额走 {@code AccountService.create}（会留审计），而不是"设一个余额"——
     * 账户余额在本项目里只能由流水推导，演示数据也不例外。
     */
    private static Accounts createAccounts(AccountService accounts) {
        // 首次运行已经建了「现金」，这里沿用它而不是再建一个同名的
        long cash = accounts.listActive().stream()
                .filter(account -> "现金".equals(account.name()))
                .map(Account::id)
                .findFirst()
                .orElseGet(() -> accounts.create(null, new AccountService.CreateCommand(
                        "现金", AccountType.CASH, Money.parse("800.00"), "日常零钱")));
        long card = accounts.create(null, new AccountService.CreateCommand(
                "工资卡", AccountType.BANK_CARD, Money.parse("26000.00"), "工资与固定支出"));
        long wechat = accounts.create(null, new AccountService.CreateCommand(
                "微信零钱", AccountType.WECHAT, Money.parse("1200.00"), "买菜与外卖"));
        long alipay = accounts.create(null, new AccountService.CreateCommand(
                "支付宝", AccountType.ALIPAY, Money.parse("3500.00"), "网购与水电费"));
        return new Accounts(cash, card, wechat, alipay);
    }

    private static void createMembers(AppServices services) {
        for (String name : List.of("爱人", "孩子")) {
            try {
                services.memberService().create(name, null);
            } catch (RuntimeException alreadyExists) {
                // 已经建过就跳过：重复执行本命令不应该因为"成员已存在"而失败
            }
        }
    }

    // ==================================================================
    // 账单
    // ==================================================================

    /** 记一笔支出/收入。 */
    private static void expense(AppServices services, long accountId, long categoryId,
                                String amount, LocalDateTime time, String remark) {
        services.transactionService().create(null, TransactionCommand
                .expense(Money.parse(amount), accountId, categoryId, time)
                .withRemark(remark)
                .confirmedByUser());
    }

    private static void income(AppServices services, long accountId, long categoryId,
                               String amount, LocalDateTime time, String remark) {
        services.transactionService().create(null, TransactionCommand
                .income(Money.parse(amount), accountId, categoryId, time)
                .withRemark(remark)
                .confirmedByUser());
    }

    /** 记账用的分类 id 集合。分类取不到就当场报错——宁可失败，也不要生成一份缺类的账本。 */
    private record Categories(long breakfast, long lunch, long dinner, long grocery, long takeout,
                             long bus, long subway, long taxi, long fuel,
                             long rent, long water, long power, long gas, long property, long internet,
                             long daily, long clothes, long appliance,
                             long medicine, long tuition, long books,
                             long movie, long trip, long gift,
                             long salary, long bonus, long partTime, long interest) {
    }

    private static Categories loadCategories(AppServices services) {
        return new Categories(
                cat(services, "早餐", CategoryType.EXPENSE),
                cat(services, "午餐", CategoryType.EXPENSE),
                cat(services, "晚餐", CategoryType.EXPENSE),
                cat(services, "买菜", CategoryType.EXPENSE),
                cat(services, "外卖", CategoryType.EXPENSE),
                cat(services, "公交", CategoryType.EXPENSE),
                cat(services, "地铁", CategoryType.EXPENSE),
                cat(services, "打车", CategoryType.EXPENSE),
                cat(services, "加油", CategoryType.EXPENSE),
                cat(services, "房租", CategoryType.EXPENSE),
                cat(services, "水费", CategoryType.EXPENSE),
                cat(services, "电费", CategoryType.EXPENSE),
                cat(services, "燃气", CategoryType.EXPENSE),
                cat(services, "物业", CategoryType.EXPENSE),
                cat(services, "宽带", CategoryType.EXPENSE),
                cat(services, "日用品", CategoryType.EXPENSE),
                cat(services, "衣物", CategoryType.EXPENSE),
                cat(services, "家电", CategoryType.EXPENSE),
                cat(services, "药品", CategoryType.EXPENSE),
                cat(services, "学费", CategoryType.EXPENSE),
                cat(services, "书籍", CategoryType.EXPENSE),
                cat(services, "电影", CategoryType.EXPENSE),
                cat(services, "住宿", CategoryType.EXPENSE),
                cat(services, "礼物", CategoryType.EXPENSE),
                cat(services, "工资", CategoryType.INCOME),
                cat(services, "奖金", CategoryType.INCOME),
                cat(services, "兼职", CategoryType.INCOME),
                cat(services, "利息", CategoryType.INCOME));
    }

    private static long cat(AppServices services, String name, CategoryType type) {
        return services.categoryService().resolveByName(name, type)
                .map(Category::id)
                .orElseThrow(() -> new IllegalStateException("缺少内置分类：" + name
                        + "（本命令依赖首次运行初始化的 66 个内置分类）"));
    }

    private static int createTransactions(AppServices services, Accounts accounts, LocalDate today) {
        Categories c = loadCategories(services);
        int count = 0;

        // ---------- ① 每月固定：工资、房租、水电燃气、物业宽带、话费 ----------
        for (int monthsAgo = MONTHS - 1; monthsAgo >= 0; monthsAgo--) {
            LocalDate month = today.minusMonths(monthsAgo);
            income(services, accounts.salaryCard(), c.salary(), "18500.00",
                    month.withDayOfMonth(10).atTime(9, 5), "月薪");
            expense(services, accounts.salaryCard(), c.rent(), "5200.00",
                    month.withDayOfMonth(5).atTime(10, 0), "房租");
            expense(services, accounts.alipay(), c.water(), "68.40",
                    month.withDayOfMonth(8).atTime(20, 10), "水费");
            expense(services, accounts.alipay(), c.power(), "186.70",
                    month.withDayOfMonth(8).atTime(20, 12), "电费");
            expense(services, accounts.alipay(), c.gas(), "52.30",
                    month.withDayOfMonth(8).atTime(20, 15), "燃气费");
            expense(services, accounts.salaryCard(), c.property(), "480.00",
                    month.withDayOfMonth(12).atTime(11, 0), "物业费");
            expense(services, accounts.alipay(), c.internet(), "129.00",
                    month.withDayOfMonth(15).atTime(19, 30), "宽带续费");
            count += 7;

            // 每月把生活费从工资卡转到微信与支付宝。
            // 没有这两笔，"零钱"类账户只出不进，几个月后会被记成负数——
            // 现实里它们不会透支，负余额会让演示数据看起来像算错了。
            services.transactionService().create(null, TransactionCommand
                    .transfer(Money.parse("3000.00"), accounts.salaryCard(), accounts.wechat(),
                            month.withDayOfMonth(11).atTime(9, 30))
                    .withRemark("转生活费到微信")
                    .confirmedByUser());
            services.transactionService().create(null, TransactionCommand
                    .transfer(Money.parse("2500.00"), accounts.salaryCard(), accounts.alipay(),
                            month.withDayOfMonth(11).atTime(9, 32))
                    .withRemark("转生活费到支付宝")
                    .confirmedByUser());
            count += 2;
        }
        // 额外收入：年终奖 / 兼职 / 利息，让"收入"不只是单调的月薪
        income(services, accounts.salaryCard(), c.bonus(), "12000.00",
                today.minusMonths(6).withDayOfMonth(20).atTime(16, 0), "年终奖");
        income(services, accounts.salaryCard(), c.partTime(), "2400.00",
                today.minusMonths(4).withDayOfMonth(18).atTime(21, 0), "周末兼职");
        income(services, accounts.salaryCard(), c.interest(), "316.40",
                today.minusMonths(2).withDayOfMonth(1).atTime(8, 30), "存款利息");
        count += 3;

        // ---------- ② 最近 30 天：每天的日常开销（让"近 30 天每日支出"有形状） ----------
        // 金额写成"看起来像真的"的两位数：固定模式会让柱状图变成一排等高的方块
        String[] mealAmounts = {"23.00", "31.50", "18.00", "42.00", "27.50", "35.00", "21.00"};
        for (int day = RECENT_DAYS - 1; day >= 0; day--) {
            LocalDate date = today.minusDays(day);
            int pattern = day % 7;
            // 早/午/晚餐轮着来，买菜每 3 天一次，外卖每 4 天一次
            expense(services, accounts.wechat(), switch (pattern % 3) {
                case 0 -> c.breakfast();
                case 1 -> c.lunch();
                default -> c.dinner();
            }, mealAmounts[pattern], date.atTime(8 + pattern % 3, 20), "早餐/午餐/晚餐");
            count++;
            if (day % 3 == 0) {
                expense(services, accounts.wechat(), c.grocery(), day % 2 == 0 ? "86.40" : "132.60",
                        date.atTime(18, 30), "超市买菜");
                count++;
            }
            if (day % 4 == 0) {
                expense(services, accounts.wechat(), c.takeout(), "48.00",
                        date.atTime(12, 40), "外卖");
                count++;
            }
            if (day % 5 == 0) {
                expense(services, accounts.wechat(), c.subway(), "6.00",
                        date.atTime(8, 5), "地铁");
                count++;
            }
            if (day % 9 == 0) {
                expense(services, accounts.wechat(), c.taxi(), "38.00",
                        date.atTime(22, 10), "打车");
                count++;
            }
        }

        // ---------- ③ 偶发开销：买衣服、家电、看病、孩子学费、看电影、礼物 ----------
        expense(services, accounts.alipay(), c.clothes(), "699.00",
                today.minusDays(12).atTime(15, 0), "换季买衣服");
        expense(services, accounts.alipay(), c.appliance(), "2899.00",
                today.minusDays(41).atTime(14, 20), "洗衣机坏了换新的");
        expense(services, accounts.alipay(), c.medicine(), "168.50",
                today.minusDays(23).atTime(10, 30), "感冒药");
        expense(services, accounts.salaryCard(), c.tuition(), "3800.00",
                today.minusMonths(2).withDayOfMonth(3).atTime(9, 0), "孩子幼儿园学费");
        expense(services, accounts.alipay(), c.books(), "126.80",
                today.minusDays(17).atTime(21, 15), "给孩子买的绘本");
        expense(services, accounts.wechat(), c.movie(), "98.00",
                today.minusDays(9).atTime(19, 45), "一家三口看电影");
        expense(services, accounts.wechat(), c.gift(), "520.00",
                today.minusMonths(3).withDayOfMonth(22).atTime(11, 0), "长辈生日礼物");
        expense(services, accounts.alipay(), c.fuel(), "420.00",
                today.minusMonths(1).withDayOfMonth(14).atTime(17, 30), "加油（回老家）");
        expense(services, accounts.salaryCard(), c.trip(), "3260.00",
                today.minusMonths(5).withDayOfMonth(2).atTime(8, 0), "假期旅游住宿");
        count += 9;

        // ---------- ④ 转账：除每月的固定转账外，再补一笔大额（买家电时从卡里转到支付宝） ----------
        services.transactionService().create(null, TransactionCommand
                .transfer(Money.parse("3000.00"), accounts.alipay(), accounts.wechat(),
                        today.minusDays(20).atTime(21, 0))
                .withRemark("支付宝转微信（发红包）")
                .confirmedByUser());
        count++;

        // ---------- ⑤ 余额调整：现金对账（不计入收支统计，专门用来验证这一点） ----------
        services.transactionService().adjustBalance(null, accounts.cash(), Money.parse("635.00"),
                "月底对账：钱包里实际有 635 元");
        count++;

        // ---------- ⑥ 一笔已作废的账单：用来验证"作废行整体灰化" ----------
        var duplicated = services.transactionService().create(null, TransactionCommand
                .expense(Money.parse("2899.00"), accounts.alipay(), c.appliance(),
                        today.minusDays(41).atTime(14, 25))
                .withRemark("（重复录入）洗衣机")
                .confirmedByUser());
        services.transactionService().voidTxn(null, duplicated.txnId(), "重复录入，作废这一笔");
        count++;

        return count;
    }

    // ==================================================================
    // 预算与固定账单
    // ==================================================================

    private static int createBudgets(AppServices services, LocalDate today) {
        Categories c = loadCategories(services);
        services.budgetService().save(null, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("12000.00"), 80, 100, 120, "本月总预算");
        services.budgetService().save(null, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today),
                c.grocery(), Money.parse("1500.00"), 80, 100, 120, "买菜");
        services.budgetService().save(null, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today),
                c.takeout(), Money.parse("600.00"), 80, 100, 120, "外卖");
        services.budgetService().save(null, BudgetPeriod.YEAR, BudgetPeriod.YEAR.keyOf(today), null,
                Money.parse("150000.00"), 80, 100, 120, "年度总预算");
        return 4;
    }

    /**
     * 固定账单规则。
     *
     * <p>「水费」的起始日刻意放在几周前，因此 {@code generateDue} 一定会生成草稿——
     * 用户打开界面时状态栏那行就是"待确认账单 N 笔（点击处理）"，而不是"无"。
     */
    private static int createRecurring(AppServices services, Accounts accounts, LocalDate today) {
        Categories c = loadCategories(services);
        List<String> created = new ArrayList<>();
        services.recurringService().createRule(null, "房租", TxnType.EXPENSE, Money.parse("5200.00"),
                accounts.salaryCard(), c.rent(), null, RecurrenceFrequency.MONTHLY, 5,
                today.minusMonths(MONTHS).withDayOfMonth(5), null, "每月 5 号自动到期");
        created.add("房租");
        services.recurringService().createRule(null, "水费", TxnType.EXPENSE, Money.parse("68.40"),
                accounts.alipay(), c.water(), null, RecurrenceFrequency.MONTHLY,
                today.minusDays(28).getDayOfMonth(), today.minusMonths(1), null, "金额每月不同，到期后请改金额再确认");
        created.add("水费");
        services.recurringService().createRule(null, "宽带", TxnType.EXPENSE, Money.parse("129.00"),
                accounts.alipay(), c.internet(), null, RecurrenceFrequency.MONTHLY, 15,
                today.minusMonths(3), null, "包年更便宜，先按月");
        created.add("宽带");
        return created.size();
    }
}
