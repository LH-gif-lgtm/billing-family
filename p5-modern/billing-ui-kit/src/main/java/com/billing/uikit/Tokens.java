package com.billing.uikit;

/** 设计令牌：颜色、间距、圆角、字号。与业务无关，不依赖数据库或正式服务。 */
public final class Tokens {
    private Tokens() {}

    public static final double GAP_XS = 4, GAP_S = 8, GAP_M = 12, GAP_L = 16, GAP_XL = 24;
    public static final double RADIUS_S = 7, RADIUS_M = 11, RADIUS_L = 16;
    public static final double FONT_CAPTION = 11.5, FONT_BODY = 13, FONT_TITLE = 17, FONT_HERO = 26;

    public static final String BG = "#f4f6fb", SURFACE = "#ffffff", BORDER = "#e4e8f2";
    public static final String TEXT = "#20263a", MUTED = "#687089";
    public static final String PRIMARY = "#5566f6", PRIMARY_SOFT = "#eceefe";
    public static final String POSITIVE = "#12805c", WARNING = "#b06a00", NEGATIVE = "#c0392b";
    public static final String DARK_BG = "#0f121b", DARK_SURFACE = "#171b26", DARK_BORDER = "#2a3042";
    public static final String DARK_TEXT = "#e8ecf7", DARK_MUTED = "#9aa3ba";

    public static String sheet() { return Tokens.class.getResource("/com/billing/uikit/ui-kit.css").toExternalForm(); }
}
