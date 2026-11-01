package com.billing.ui;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.concurrent.Task;

/** Serial background worker for long-running local database and file operations. */
public final class FxBackgroundTasks {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "billing-background-worker");
        thread.setDaemon(true);
        return thread;
    });

    private FxBackgroundTasks() {
    }

    public static <T> void submit(Supplier<T> work, Consumer<T> onSuccess,
            Consumer<Throwable> onFailure) {
        submitTask(work, onSuccess, onFailure);
    }

    /**
     * 与 {@link #submit} 相同，但返回 Task 供调用方取消。
     *
     * <p>取消是协作式的：任务被标记取消后不再交付结果；当前 JDBC 查询本身不会因此中断。
     * 报表装载在查询之间检查中断标记，至少避免继续装载后续报表。
     */
    public static <T> Task<T> submitTask(Supplier<T> work, Consumer<T> onSuccess,
            Consumer<Throwable> onFailure) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() {
                return work.get();
            }
        };
        task.setOnSucceeded(event -> {
            if (!task.isCancelled()) {
                onSuccess.accept(task.getValue());
            }
        });
        task.setOnFailed(event -> {
            if (!task.isCancelled()) {
                onFailure.accept(task.getException());
            }
        });
        WORKER.execute(task);
        return task;
    }
}
