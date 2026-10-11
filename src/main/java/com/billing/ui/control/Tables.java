package com.billing.ui.control;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;

/**
 * 表格的样式约定（V2/V3）。
 *
 * <h2>关于列宽：为什么**不用**"列宽自动铺满"</h2>
 * 表格默认（{@code UNCONSTRAINED}）的列宽就是各列声明的宽度；列加起来比表格窄时，
 * 右侧会留下一块没有内容的区域。这块区域一度看起来"像没画完"——
 * 因此试过改成 {@code CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN}（列宽自动拉伸铺满），
 * 但**它在窄窗口下会把宽表挤垮**：账单页 8 列在最小窗口（980px）下每列只剩约 90px，
 * 「2026-09-22 10:20」被截成「2026-09-22 1...」，数据安全页的 8 列表格更糟。
 *
 * <p>结论：**列宽必须保持"够读"**，宁可让表格横向滚动，也不要为了"看起来完整"把内容挤没。
 * 右侧那块区域改用"表头底色铺满 + 一条底边框"处理（见 {@code base.css} 里的
 * {@code .table-view .filler}），既没有白块、也不会出现孤立的线。
 *
 * <h2>表头对齐</h2>
 * JavaFX 默认把表头文字居中，而单元格是左对齐/右对齐，列一宽两者就差出几十像素。
 * 表头统一左对齐（CSS）与文本列一致；**金额这类右对齐的列**用
 * {@link #rightAlignedHeader} 把表头也右对齐——因为
 * {@code column.setStyle("-fx-alignment: ...")} 只影响单元格、**不影响表头**。
 */
public final class Tables {

    private Tables() {
    }

    /**
     * 让某一列的表头也右对齐（用于右对齐的金额列）。
     *
     * <p>做法是把表头文字换成一个撑满宽度、自己右对齐的 Label——这是 JavaFX 里
     * 唯一能做到"逐列表头对齐"的办法。颜色与字号由 CSS（{@code .column-header-label}）决定。
     */
    public static void rightAlignedHeader(TableColumn<?, ?> column, String headerText) {
        Label header = new Label(headerText);
        header.setMaxWidth(Double.MAX_VALUE);
        header.setAlignment(Pos.CENTER_RIGHT);
        header.getStyleClass().add("column-header-label");
        column.setText("");
        column.setGraphic(header);
    }
}
