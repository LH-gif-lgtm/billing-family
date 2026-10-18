package com.billing.ui.control;

import javafx.collections.ListChangeListener;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;

/**
 * Keeps short planning lists compact while preserving an internal scroll area for longer data sets.
 * The empty state intentionally receives a little more room than a single row so its guidance remains readable.
 */
public final class ContentDrivenHeight {

    private static final double TABLE_HEADER = 42;
    private static final double TABLE_ROW = 40;
    private static final double TABLE_EMPTY = 156;
    private static final double LIST_ROW = 48;
    private static final double LIST_EMPTY = 92;

    private ContentDrivenHeight() {
    }

    public static void bindTable(TableView<?> table, int maxVisibleRows) {
        bindTable(table, maxVisibleRows, TABLE_EMPTY);
    }

    public static void bindTable(TableView<?> table, int maxVisibleRows, double emptyHeight) {
        Runnable refreshHeight = () -> {
            int count = table.getItems() == null ? 0 : table.getItems().size();
            double height = count == 0
                    ? emptyHeight
                    : TABLE_HEADER + Math.min(count, maxVisibleRows) * TABLE_ROW + 2;
            table.setMinHeight(height);
            table.setPrefHeight(height);
            table.setMaxHeight(height);
        };
        if (table.getItems() != null) {
            table.getItems().addListener((ListChangeListener<Object>) change -> refreshHeight.run());
        }
        refreshHeight.run();
    }

    public static void bindList(ListView<?> list, int maxVisibleRows) {
        Runnable refreshHeight = () -> {
            int count = list.getItems() == null ? 0 : list.getItems().size();
            double height = count == 0 ? LIST_EMPTY : Math.min(count, maxVisibleRows) * LIST_ROW + 8;
            list.setMinHeight(height);
            list.setPrefHeight(height);
            list.setMaxHeight(height);
        };
        if (list.getItems() != null) {
            list.getItems().addListener((ListChangeListener<Object>) change -> refreshHeight.run());
        }
        refreshHeight.run();
    }
}
