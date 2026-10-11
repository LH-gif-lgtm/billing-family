package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 设计系统约束测试（V2 Phase A）。
 *
 * <h2>为什么"设计系统"需要测试</h2>
 * 一条规则如果只写在文档里，三个月后必然走样：有人为了"这个标签小一点"加一个 13.5px，
 * 有人为了"这里圆一点"加一个 20px 圆角。走样是累积的，等发现时界面已经回到「每个元素尺寸都不一样」的状态。
 * 把这些规则变成<b>构建期失败的断言</b>，就不需要靠人的记性。
 *
 * <p>本测试只读源码文本，不启动 JavaFX——因此它在任何环境下都会真正执行（不会被跳过）。
 */
class DesignSystemTest {

    private static final Path BASE_CSS = Path.of("src", "main", "resources", "css", "base.css");
    private static final Path THEME_LIGHT = Path.of("src", "main", "resources", "css", "theme-light.css");
    private static final Path THEME_DARK = Path.of("src", "main", "resources", "css", "theme-dark.css");

    /** 允许的字号（V2 排版刻度：6 级 + 2 特殊，见 base.css 头部注释）。 */
    private static final Set<String> ALLOWED_FONT_SIZES = Set.of(
            "0.846", "0.962", "1.077", "1.154", "1.462", "1.692", "2", "2.615");

    /** 允许的圆角（徽章 6 / 按钮输入框表格 8 / 卡片 12 / 对话框 16 / 进度条胶囊 4 / 直角 0）。 */
    private static final Set<String> ALLOWED_RADII = Set.of("0", "4", "6", "8", "12", "16");

    /** 允许的间距（V2 间距刻度，见 V2_UI_DESIGN.md）。 */
    private static final Set<Integer> ALLOWED_SPACING = Set.of(0, 4, 8, 12, 16, 20, 24, 32, 40, 48);

    @Test
    @DisplayName("排版刻度：base.css 的字号只能来自 8 个允许值")
    void fontSizesStayOnScale() {
        List<String> found = new ArrayList<>();
        for (String size : fontSizesIn(css(BASE_CSS))) {
            if (!ALLOWED_FONT_SIZES.contains(size)) {
                found.add(size);
            }
        }
        assertTrue(found.isEmpty(),
                "出现了刻度之外的字号（会把界面拉回「每个元素尺寸都不一样」的状态）：" + found
                        + "；允许值：" + ALLOWED_FONT_SIZES);
    }

    @Test
    @DisplayName("字号一律用 em：写死 px 会让「设置里的字号缩放」只生效一半")
    void fontSizesUseEmExceptBase() {
        Matcher matcher = Pattern.compile("-fx-font-size:\\s*([0-9.]+)px").matcher(css(BASE_CSS));
        List<String> px = new ArrayList<>();
        while (matcher.find()) {
            px.add(matcher.group(1));
        }
        // 唯一允许的绝对字号是 .root 上的基准字号（字号缩放就是改它）
        assertEquals(List.of("13"), px,
                "除基准字号外不允许写 px 字号（缩放会失效一半）：" + px);
    }

    @Test
    @DisplayName("颜色零硬编码：base.css 只允许引用 -color-* 语义变量")
    void noHardcodedColorsInBaseCss() {
        // 先把注释整段去掉再检查：注释里出现的 "#fff" 是"解释为什么不能用某个色值"，
        // 它本身不是硬编码色值。逐行跳过注释头是不够的——多行注释的中间行看起来像普通代码。
        String source = css(BASE_CSS).replaceAll("(?s)/\\*.*?\\*/", "");
        List<String> offenders = new ArrayList<>();
        for (String line : lines(source)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            // rgba(...) 是 -fx-effect 阴影的写法，JavaFX 的阴影颜色无法用 looked-up color 表达
            String withoutShadows = trimmed.replaceAll("dropshadow\\([^)]*\\)", "");
            if (Pattern.compile("#[0-9a-fA-F]{3,8}").matcher(withoutShadows).find()) {
                offenders.add(trimmed);
            }
        }
        assertTrue(offenders.isEmpty(),
                "base.css 里出现硬编码色值（应改用语义色，由主题文件定义）：\n"
                        + String.join("\n", offenders));
    }

    @Test
    @DisplayName("浅色与深色主题必须定义同一组 token（少一个就会让某个控件在深色下失去颜色）")
    void themesDefineTheSameTokens() {
        Set<String> light = tokenNames(css(THEME_LIGHT));
        Set<String> dark = tokenNames(css(THEME_DARK));

        assertFalse(light.isEmpty(), "浅色主题没有解析到任何 token，检查文件路径");
        List<String> missingInDark = light.stream().filter(name -> !dark.contains(name)).sorted().toList();
        List<String> missingInLight = dark.stream().filter(name -> !light.contains(name)).sorted().toList();

        assertTrue(missingInDark.isEmpty(), "深色主题缺少这些 token：" + missingInDark);
        assertTrue(missingInLight.isEmpty(), "浅色主题缺少这些 token：" + missingInLight);
        assertTrue(light.containsAll(List.of("-color-primary", "-color-income", "-color-expense",
                        "-color-transfer", "-color-bg", "-color-surface", "-color-surface-alt",
                        "-color-border", "-color-text-primary", "-color-text-secondary")),
                "关键语义色必须齐备：" + light);
    }

    @Test
    @DisplayName("圆角只用 4/6/8/12/16（避免「所有东西都 20px 圆角」的廉价感）")
    void radiiStayOnScale() {
        List<String> offenders = new ArrayList<>();
        Matcher matcher = Pattern.compile("radius:\\s*([0-9]+)").matcher(css(BASE_CSS));
        while (matcher.find()) {
            if (!ALLOWED_RADII.contains(matcher.group(1))) {
                offenders.add(matcher.group(1));
            }
        }
        assertTrue(offenders.isEmpty(), "出现了刻度之外的圆角：" + offenders + "；允许值：" + ALLOWED_RADII);
    }

    @Test
    @DisplayName("间距刻度：base.css 的 padding 值来自允许集合")
    void paddingsStayOnScale() {
        List<String> offenders = new ArrayList<>();
        for (CssRule rule : rules(css(BASE_CSS))) {
            if (EXEMPT_FROM_SPACING_SCALE.contains(rule.selector())) {
                continue;
            }
            Matcher matcher = Pattern.compile("-fx-padding:\\s*([0-9 ]+);").matcher(rule.body());
            while (matcher.find()) {
                for (String value : matcher.group(1).strip().split("\s+")) {
                    if (!ALLOWED_SPACING.contains(Integer.parseInt(value))) {
                        offenders.add(value + "（" + rule.selector() + "）");
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "出现了刻度之外的间距：" + offenders + "；允许值：" + ALLOWED_SPACING);
    }

    /**
     * 不参与间距刻度的选择器。
     *
     * <p>这些地方的数字表达的是"线的粗细"而不是"间距"：分栏分隔条就是 1px，
     * 硬套 4px 刻度会让它变成一条粗杠。豁免必须<b>写名字列出来</b>，
     * 而不是放宽整个检查——否则刻度就形同虚设。
     */
    private static final Set<String> EXEMPT_FROM_SPACING_SCALE = Set.of(".page-split > .split-pane-divider");

    @Test
    @DisplayName("按钮四级齐备，且危险按钮不实心（实心红会跟主按钮抢注意力）")
    void buttonHierarchyExists() {
        String css = css(BASE_CSS);
        for (String styleClass : List.of("primary-button", "secondary-button", "ghost-button",
                "danger-button")) {
            assertTrue(css.contains("." + styleClass), "缺少按钮层级样式：" + styleClass);
        }
        // 危险按钮：描边 + 文字用危险色，背景用表面色
        Matcher danger = Pattern.compile("\\.danger-button\\s*\\{([^}]*)\\}").matcher(css);
        assertTrue(danger.find(), "找不到 .danger-button 规则");
        String body = danger.group(1);
        assertTrue(body.contains("-fx-background-color: -color-surface"),
                "危险按钮必须是描边样式（背景用 surface），实际：" + body);
        assertTrue(body.contains("-fx-text-fill: -color-danger"), "危险按钮文字应为危险色");
    }

    @Test
    @DisplayName("图表配色已接入主题（不再使用 JavaFX 默认调色板）")
    void chartsUseThemeColors() {
        String css = css(BASE_CSS);
        assertTrue(css.contains(".default-color0.chart-pie"),
                "饼图必须使用主题色板（否则会用 JavaFX 默认的 8 色，与主题不搭）");
        assertTrue(css.contains(".series-income") && css.contains(".series-expense"),
                "折线/柱状图必须有收入与支出的语义序列色");
        assertTrue(css.contains("-color-chart-1"), "图表色板应来自主题 token");
    }

    @Test
    @DisplayName("金额方向色与徽章样式齐备（账单列表与状态表达依赖它们）")
    void moneyAndBadgeStylesExist() {
        String css = css(BASE_CSS);
        for (String styleClass : List.of("money-in", "money-out", "money-transfer",
                "badge-ok", "badge-warn", "badge-danger", "badge-muted")) {
            assertTrue(css.contains("." + styleClass), "缺少样式：" + styleClass);
        }
    }

    // ================= 读取与解析工具 =================

    private static String css(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("读取失败：" + path + " -> " + e.getMessage(), e);
        }
    }

    private static List<String> lines(String text) {
        return List.of(text.split("\\R"));
    }

    /** 抽出所有 em 字号数值（去掉末尾的 0，便于与刻度比较）。 */
    private static List<String> fontSizesIn(String css) {
        List<String> sizes = new ArrayList<>();
        Matcher matcher = Pattern.compile("-fx-font-size:\\s*([0-9.]+)em").matcher(css);
        while (matcher.find()) {
            String value = matcher.group(1);
            if (value.endsWith(".")) {
                value = value.substring(0, value.length() - 1);
            }
            sizes.add(value);
        }
        return sizes;
    }

    /** 一条 CSS 规则：选择器 + 声明体（已去掉注释）。 */
    private record CssRule(String selector, String body) {
    }

    /** 解析 CSS 规则块（够用即可：本项目不使用嵌套规则与 @media）。 */
    private static List<CssRule> rules(String css) {
        String withoutComments = css.replaceAll("(?s)/\\*.*?\\*/", "");
        List<CssRule> rules = new ArrayList<>();
        for (String block : withoutComments.split("}")) {
            int brace = block.indexOf('{');
            if (brace < 0) {
                continue;
            }
            rules.add(new CssRule(block.substring(0, brace).strip(), block.substring(brace + 1)));
        }
        return rules;
    }

    /** 抽出主题文件里定义的全部 token 名。 */
    private static Set<String> tokenNames(String css) {
        Set<String> names = new java.util.TreeSet<>();
        Matcher matcher = Pattern.compile("(-color-[a-z0-9-]+)\\s*:").matcher(css);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    // ==================================================================
    // 导航（V2：分组 + 图标）
    // ==================================================================

    @Test
    @DisplayName("十二个一级菜单都有图标，且图标名在 AppIcon 里真实存在")
    void everyNavItemHasARealIcon() {
        List<String> missing = new ArrayList<>();
        for (com.billing.ui.shell.NavItem item : com.billing.ui.shell.NavItem.values()) {
            String icon = item.icon();
            if (icon == null || !com.billing.ui.control.AppIcon.exists(icon)) {
                // 名字写错的后果是"图标位置空一块"，肉眼很难发现；这里直接拦下
                missing.add(item.label() + " -> " + icon);
            }
        }
        assertTrue(missing.isEmpty(), "这些菜单项的图标名不存在（可用图标："
                + com.billing.ui.control.AppIcon.names() + "）：" + missing);
    }

    @Test
    @DisplayName("十二个一级菜单都归入了分组，且三组都不是空的（避免出现没有标题的孤立菜单）")
    void everyNavItemBelongsToANonEmptyGroup() {
        Map<com.billing.ui.shell.NavItem.NavGroup, Integer> counts = new java.util.EnumMap<>(
                com.billing.ui.shell.NavItem.NavGroup.class);
        for (com.billing.ui.shell.NavItem item : com.billing.ui.shell.NavItem.values()) {
            assertTrue(item.group() != null, item.label() + " 没有分组");
            counts.merge(item.group(), 1, Integer::sum);
        }
        for (com.billing.ui.shell.NavItem.NavGroup group : com.billing.ui.shell.NavItem.NavGroup.values()) {
            assertTrue(counts.getOrDefault(group, 0) > 0,
                    "分组「" + group.label() + "」是空的——侧边栏会出现一个下面什么都没有的标题");
        }
        assertEquals(com.billing.ui.shell.NavItem.values().length,
                counts.values().stream().mapToInt(Integer::intValue).sum(),
                "分组统计的总数必须等于菜单总数");
    }

    @Test
    @DisplayName("每个页面（含每个页签）至多一个 Primary 按钮：否则「哪个是主操作」就没人能一眼看出")
    void atMostOnePrimaryButtonPerScreen() {
        List<String> offenders = new ArrayList<>();
        for (Path fxml : fxmlFiles()) {
            String text = css(fxml);
            String name = fxml.getFileName().toString();

            // 页面头（页签之外）的部分在任何一个页签下都可见
            int headerPrimaries = countPrimary(text.substring(0, tabStart(text)));
            if (headerPrimaries > 1) {
                offenders.add(name + " 页面头有 " + headerPrimaries + " 个 Primary");
            }
            for (String tab : tabBodies(text)) {
                int inTab = countPrimary(tab);
                if (inTab > 1) {
                    offenders.add(name + " 某个页签内有 " + inTab + " 个 Primary");
                }
                // 页面头的主按钮在页签内也看得见，两者相加才是"同一屏上的数量"
                if (headerPrimaries + inTab > 1) {
                    offenders.add(name + " 同一屏上同时可见 " + (headerPrimaries + inTab) + " 个 Primary");
                }
            }
            if (tabStart(text) == text.length() && headerPrimaries > 1) {
                offenders.add(name + " 有 " + headerPrimaries + " 个 Primary");
            }
        }
        assertTrue(offenders.isEmpty(),
                "同一屏上出现多个主色实心按钮会让「哪个是主操作」变得要靠猜：" + offenders);
    }

    private static List<Path> fxmlFiles() {
        try (var walk = Files.walk(Path.of("src", "main", "resources", "fxml"))) {
            return walk.filter(path -> path.toString().endsWith(".fxml")).sorted().toList();
        } catch (java.io.IOException e) {
            throw new AssertionError("读不到 FXML 目录", e);
        }
    }

    private static int tabStart(String fxml) {
        int at = fxml.indexOf("<Tab ");
        return at < 0 ? fxml.length() : at;
    }

    /** 每个 {@code <Tab>} 各自的内容（截到下一个 Tab 或 TabPane 结束）。 */
    private static List<String> tabBodies(String fxml) {
        List<String> bodies = new ArrayList<>();
        int cursor = fxml.indexOf("<Tab ");
        while (cursor >= 0) {
            int next = fxml.indexOf("<Tab ", cursor + 1);
            bodies.add(fxml.substring(cursor, next < 0 ? fxml.length() : next));
            cursor = next;
        }
        return bodies;
    }

    /** 某个片段里 {@code primary-button} 出现的次数（样式类可能写作 "card, primary-button"）。 */
    private static int countPrimary(String fragment) {
        int count = 0;
        int at = fragment.indexOf("primary-button");
        while (at >= 0) {
            count++;
            at = fragment.indexOf("primary-button", at + 1);
        }
        return count;
    }

    @Test
    @DisplayName("侧边栏用到的样式类都在 base.css 里有定义（写错类名的后果是「看起来完全没生效」）")
    void sidebarStyleClassesExist() {
        String css = css(BASE_CSS);
        Set<String> defined = Set.copyOf(rules(css).stream()
                .flatMap(rule -> List.of(rule.selector().split(",")).stream())
                .map(String::strip)
                .toList());
        // 只查"整条规则以该选择器开头"的情况，够用即可
        for (String required : List.of(".nav-item", ".nav-primary-action", ".nav-section",
                ".nav-status", ".nav-footer", ".brand-box", ".topbar-title", ".kpi-group",
                ".sidebar", ".topbar", ".statusbar", ".content", ".toast-layer")) {
            assertTrue(defined.stream().anyMatch(selector -> selector.startsWith(required)),
                    "base.css 里缺少 " + required + " 的定义（界面会静默地不加样式）");
        }
    }
}
