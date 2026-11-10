package com.billing.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.billing.repository.StatsScope;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 架构约束测试（TEST_PLAN §6）。
 *
 * <p>把"约定"变成"可自动验证的约束"：这些规则一旦被破坏，构建就会失败。
 * 阶段 2 先落地与骨架相关的三条（离线硬约束、UI 层不碰数据库、金额类型约束的前置检查），
 * 其余在对应阶段加入。
 */
class ArchitectureTest {

    private static final Path MAIN_SOURCES = Path.of("src", "main", "java");

    /**
     * 网络能力的禁用词（T-Arch-05）。允许 java.net.URL 仅用于类路径资源定位。
     *
     * <p>{@code openConnection} 写成方法调用形态（{@code .openConnection(}）而不是光秃秃的关键词：
     * 阶段 13 的 {@code reopenConnections}（重新打开数据库连接）明明与网络无关，
     * 却因为包含这个子串被判为违规。<b>规则宁可精确也不要误报</b>——
     * 一个会误报的检查很快就会被无视，然后被删掉，那才是真正的损失。
     */
    private static final List<String> NETWORK_TOKENS = List.of(
            "java.net.http", "HttpClient", "URLConnection", ".openconnection(",
            "new Socket", "ServerSocket", "DatagramSocket", "InetAddress",
            "http://", "https://");

    @Test
    @DisplayName("T-Arch-10：统计口径单点定义（聚合 SQL 必须带明确口径，且不在界面/业务层自行拼口径）")
    void statsCriteriaIsDefinedOnce() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (String literal : sqlLiterals(source)) {
                boolean aggregatesMoney = literal.contains("SUM(");
                boolean readsReportingView = literal.contains(StatsScope.REPORTING_VIEW);
                if (!aggregatesMoney || !readsReportingView) {
                    continue;
                }
                if (!StatsScope.hasExplicitCriteria(literal) && !isListFooterQuery(literal)) {
                    violations.add(path + " 的聚合 SQL 没有明确口径: " + brief(literal));
                }
            }
            // 口径不得出现在界面层与业务层：那里只允许调用统计方法，不允许自己拼条件。
            // 只扫描代码——Javadoc 里说明"余额调整带 exclude_from_stats=1"是文档，不是拼口径。
            if (path.contains("/ui/") || path.contains("/service/")) {
                if (stripComments(source).contains("exclude_from_stats")) {
                    violations.add(path + " 在界面/业务层自行拼统计口径（exclude_from_stats）");
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "统计口径必须只在 " + StatsScope.class.getSimpleName()
                        + " 定义、并在数据访问层使用（INV-5）：\n" + String.join("\n", violations));
    }

    /**
     * 账单列表页脚的合计是唯一允许不带统计口径的聚合。
     *
     * <p>它回答"这一屏列出来的账单加起来是多少"，列的每一行都看得见，合计却把转账与余额调整
     * 排除掉才是错的（见 {@code StatsScope.LIST_FOOTER_METHOD}）。用"带筛选占位符"这个特征识别它，
     * 而不是按方法名——那样只要方法被重命名，这条豁免就会悄悄失效或误伤。
     */
    private boolean isListFooterQuery(String literal) {
        return literal.contains("IFNULL(status IN (");
    }

    /** 从源码里抽出所有字符串字面量（只处理常规转义，够用于识别 SQL）。 */
    private List<String> sqlLiterals(String source) {
        List<String> literals = new ArrayList<>();
        java.util.regex.Matcher matcher = Pattern
                .compile("(?s)\"\"\"(.*?)\"\"\"|\"((?:[^\"\\\\]|\\\\.)*+)\"")
                .matcher(source);
        while (matcher.find()) {
            literals.add(matcher.group(1) == null ? matcher.group(2) : matcher.group(1));
        }
        return literals;
    }

    private String brief(String literal) {
        return literal.length() <= 90 ? literal : literal.substring(0, 90) + "…";
    }

    @Test
    @DisplayName("T-Arch-05 程序不含任何网络能力（离线优先是根本原则）")
    void noNetworkCode() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            String lower = source.toLowerCase(Locale.ROOT);
            for (String token : NETWORK_TOKENS) {
                if (lower.contains(token.toLowerCase(Locale.ROOT))) {
                    violations.add(file + " 出现禁用网络标识: " + token);
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "程序必须完全离线，发现网络相关代码：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-04 UI 层不出现数据库访问（UI 只能调用 Service）")
    void uiLayerHasNoDatabaseAccess() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            if (!file.toString().replace('\\', '/').contains("/ui/")) {
                continue;
            }
            String source = Files.readString(file, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            for (String token : List.of("java.sql", "javax.sql", "drivermanager",
                    "preparedstatement", "select ", "insert into", "update ", "delete from")) {
                if (source.contains(token)) {
                    violations.add(file + " 出现数据库访问标识: " + token);
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "UI 层必须与数据访问解耦：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-01：金额相关字段不得使用 double/float（INV-4）")
    void noFloatingPointMoneyFields() throws IOException {
        List<String> moneyWords = List.of("amount", "balance", "money", "minor", "price", "fee",
                "total", "sum", "budget", "cost", "salary", "income", "expense");
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (String line : source.split("\\R")) {
                String trimmed = line.strip();
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                    continue;
                }
                String lower = trimmed.toLowerCase(Locale.ROOT);
                boolean usesFloatingPoint = lower.contains("double ") || lower.contains("float ")
                        || lower.contains("(double)") || lower.contains("(float)");
                if (usesFloatingPoint && moneyWords.stream().anyMatch(lower::contains)) {
                    violations.add(file + ": " + trimmed);
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "金额一律使用 Money（内部为整数分），发现浮点金额：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-09：元↔分转换只允许出现在 Money 与 repository 层（避免各处自转）")
    void moneyConversionOnlyInMoneyAndRepositories() throws IOException {
        // 允许：Money 自身（家庭金额换算）、repository 包（数据库存取边界）、
        // 商贸三个精度值对象（金额/数量/单价的唯一换算入口）。
        List<String> allowedMarkers = List.of("/domain/Money.java", "/repository/",
                "/trade/domain/TradeAmount.java", "/trade/domain/Quantity.java",
                "/trade/domain/UnitPrice.java");
        // 金额相关标识：只有在同一行出现这些词时，才把 /100、*100 当作"金额换算"处理。
        // 否则相似度阈值这类"乘 100 变百分比"的普通运算会被误判（已踩过一次）。
        List<String> moneyWords = List.of("amount", "balance", "money", "minor", "price", "fee",
                "total", "sum", "budget", "cost", "yuan", "cent");
        List<Pattern> conversionPatterns = List.of(
                Pattern.compile("[/\\*]\\s*100(?![0-9%])"),
                Pattern.compile("movePoint"),
                Pattern.compile("BigDecimal\\.valueOf\\([^)]*,\\s*(2|SCALE)\\b"));
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (allowedMarkers.stream().anyMatch(path::contains)) {
                continue;
            }
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (String line : source.split("\\R")) {
                String trimmed = line.strip();
                if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.contains("%")) {
                    // 跳过注释；也跳过含百分号的行——"80% / 100%" 这类文案不是金额换算
                    continue;
                }
                String lower = trimmed.toLowerCase(Locale.ROOT);
                boolean moneyLine = moneyWords.stream().anyMatch(lower::contains);
                for (Pattern pattern : conversionPatterns) {
                    boolean isShorthand = pattern.pattern().startsWith("[/");
                    if ((!isShorthand || moneyLine) && pattern.matcher(trimmed).find()) {
                        violations.add(path + ": " + trimmed);
                        break;
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "金额换算必须集中在 Money（元↔分转换的唯一入口），发现散落的换算：\n"
                        + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-03：SQL 只允许出现在 repository / db / backup（数据访问层）")
    void sqlOnlyInAllowedLayers() throws IOException {
        List<String> allowedMarkers = List.of("/repository/", "/db/", "/backup/");
        List<String> sqlTokens = List.of("select ", "insert into ", "update ", "delete from ",
                "create table ", "create index ", "create trigger ", "pragma ", "vacuum into");
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (allowedMarkers.stream().anyMatch(path::contains)) {
                continue;
            }
            // 只扫描代码，不扫描注释与 Javadoc —— 注释里提到 "PRAGMA" 是说明，不是 SQL 执行
            String source = stripComments(Files.readString(file, StandardCharsets.UTF_8))
                    .toLowerCase(Locale.ROOT);
            for (String token : sqlTokens) {
                if (source.contains(token)) {
                    violations.add(path + " 出现 SQL 标识: " + token);
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "SQL 必须集中在数据访问层：\n" + String.join("\n", violations));
    }

    /** 去掉行注释与块注释（含 Javadoc），避免"注释里提到 SQL"被误判为"代码里有 SQL"。 */
    private String stripComments(String source) {
        String withoutBlockComments = source.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder builder = new StringBuilder(withoutBlockComments.length());
        for (String line : withoutBlockComments.split("\\R", -1)) {
            int lineComment = line.indexOf("//");
            builder.append(lineComment < 0 ? line : line.substring(0, lineComment)).append('\n');
        }
        return builder.toString();
    }

    @Test
    @DisplayName("T-Arch-11：domain 包不依赖 UI、数据库与外部框架（纯领域模型）")
    void domainLayerIsDependencyFree() throws IOException {
        List<String> forbiddenImports = List.of("javafx.", "java.sql", "javax.sql", "java.net.",
                "javax.net.", "org.apache.http", "okhttp3.",
                "com.fasterxml.jackson", "org.apache.poi", "com.billing.db",
                "com.billing.repository", "com.billing.ui");
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (!path.contains("/domain/")) {
                continue;
            }
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (String line : source.split("\\R")) {
                String trimmed = line.strip();
                if (!trimmed.startsWith("import ")) {
                    continue;
                }
                for (String forbidden : forbiddenImports) {
                    if (trimmed.contains(forbidden)) {
                        violations.add(path + ": " + trimmed);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "domain 包必须保持无依赖（见 docs/DESIGN.md §14）：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-12：智能算法引擎保持纯计算，不依赖数据库、UI、会话或全局上下文")
    void intelligenceEnginesArePure() throws IOException {
        List<String> forbiddenImports = List.of("javafx.", "java.sql", "javax.sql",
                "com.billing.db", "com.billing.repository", "com.billing.ui",
                "com.billing.security", "com.billing.app.AppContext");
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (!path.contains("/intelligence/engine/")) {
                continue;
            }
            String source = Files.readString(file, StandardCharsets.UTF_8);
            for (String line : source.split("\\R")) {
                String trimmed = line.strip();
                if (!trimmed.startsWith("import ")) {
                    continue;
                }
                for (String forbidden : forbiddenImports) {
                    if (trimmed.contains(forbidden)) {
                        violations.add(path + ": " + trimmed);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "智能算法引擎必须是可重复测试的纯计算：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("T-Arch-13：生产 UI 不得调用无 actor 的旧报表服务")
    void uiDoesNotUseLegacyReportServices() throws IOException {
        List<String> forbidden = List.of(
                ".reportService()", ".dashboardService()",
                "new ReportService", "new DashboardService", "new StatsQueries", "StatsQueries.");
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (!path.contains("/ui/")) {
                continue;
            }
            String source = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            for (String token : forbidden) {
                if (source.contains(token)) {
                    violations.add(path + " 依赖旧报表路径：" + token);
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "第五阶段报表必须走 FamilyFinanceService/Authorized* 边界，不能回到无 actor 的旧服务：\n"
                        + String.join("\n", violations));
    }

    @Test
    @DisplayName("商贸 UI 不得绕过授权读取库存原始成本")
    void tradeUiDoesNotUseRawCostReaders() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            String path = file.toString().replace('\\', '/');
            if (!path.contains("/ui/trade/")) continue;
            String source = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            for (String token : List.of(".costService()", ".inventoryLedgerRepository()",
                    "new TradeCostRepository", "new TradeInventoryLedgerRepository")) {
                if (source.contains(token)) violations.add(path + " : " + token);
            }
        }
        assertTrue(violations.isEmpty(), String.join("\n", violations));
    }

    @Test
    @DisplayName("src/main/java 存在且可扫描（防止测试因路径变化而假通过）")
    void sourcesAreScannable() throws IOException {
        List<Path> files = javaFiles();
        if (files.isEmpty()) {
            fail("未找到任何 main 源码，架构测试的路径假设可能已失效：" + MAIN_SOURCES);
        }
        assertTrue(files.size() >= 5, "源码数量异常，架构测试可能扫描到了错误的位置");
    }

    private List<Path> javaFiles() throws IOException {
        if (!Files.isDirectory(MAIN_SOURCES)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(MAIN_SOURCES)) {
            return walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }
}
