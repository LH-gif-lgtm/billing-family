package com.billingmodern.inventory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * V4.7 决策追溯链：每条建议的 决策 ID / 快照时间 / 参数版本 / 算法版本 /
 * 输入摘要 / 结果 / 原因 / 风险 / 用户操作。
 *
 * <p>语义：追加式（append-only）。重新计算产生新决策 ID，绝不覆盖历史；
 * 用户操作（采纳/忽略/延后）记录在对应决策上；数据/参数变化后旧决策标记过期（stale）。
 * 采纳建议仍必须走正式业务权限（本层只记录操作意图，不执行业务写入）。
 */
public final class DecisionTrace {
    private DecisionTrace() {}

    public static final String ACTION_ADOPT = "采纳";
    public static final String ACTION_IGNORE = "忽略";
    public static final String ACTION_DEFER = "延后处理";

    public record Trace(String decisionId, String kind, String sku, String warehouse,
                        java.time.LocalDate snapshotDate, String parameterVersion,
                        String algorithmVersion, String inputDigest, String summary, String reason,
                        String risk, String action, LocalDateTime actedAt, boolean stale,
                        long generation) {}

    /** 追加式追溯存储（线程安全；隔离会话内使用，不入正式库）。 */
    public static final class Store {
        private final List<Trace> traces = new ArrayList<>();
        private final Deque<String> idPool = new ArrayDeque<>();
        private long sequence;
        private long generation = 1;

        public synchronized Trace append(String kind, String sku, String warehouse,
                                         java.time.LocalDate snapshotDate, String parameterVersion,
                                         String summary, String reason, String risk, String inputDigest) {
            var trace = new Trace(decisionId(kind), kind, sku, warehouse, snapshotDate,
                    parameterVersion, DecisionEngines.ALGORITHM_VERSION, inputDigest, summary,
                    reason, risk, null, null, false, generation);
            traces.add(trace);
            return trace;
        }

        /** 用户操作：采纳/忽略/延后处理（同一决策只保留最后一次操作语义，历史决策不可覆盖）。 */
        public synchronized Trace act(String decisionId, String action, LocalDateTime at) {
            if (!action.equals(ACTION_ADOPT) && !action.equals(ACTION_IGNORE)
                    && !action.equals(ACTION_DEFER)) {
                throw new IllegalArgumentException("未知操作：" + action);
            }
            for (int i = 0; i < traces.size(); i++) {
                var trace = traces.get(i);
                if (trace.decisionId().equals(decisionId)) {
                    var updated = new Trace(trace.decisionId(), trace.kind(), trace.sku(),
                            trace.warehouse(), trace.snapshotDate(), trace.parameterVersion(),
                            trace.algorithmVersion(), trace.inputDigest(), trace.summary(),
                            trace.reason(), trace.risk(), action, at, trace.stale(), trace.generation());
                    traces.set(i, updated);
                    return updated;
                }
            }
            throw new IllegalArgumentException("决策不存在：" + decisionId);
        }

        /** 数据/参数变化后调用：早于当前代次的全部决策标记过期（不删除，只置 stale）。 */
        public synchronized List<Trace> advanceGeneration() {
            generation++;
            var updated = new ArrayList<Trace>(traces.size());
            for (var trace : traces) {
                updated.add(trace.stale() ? trace : new Trace(trace.decisionId(), trace.kind(),
                        trace.sku(), trace.warehouse(), trace.snapshotDate(), trace.parameterVersion(),
                        trace.algorithmVersion(), trace.inputDigest(), trace.summary(), trace.reason(),
                        trace.risk(), trace.action(), trace.actedAt(), true, trace.generation()));
            }
            traces.clear();
            traces.addAll(updated);
            return all();
        }

        public synchronized List<Trace> all() {
            return List.copyOf(traces);
        }

        public synchronized List<Trace> pending() {
            return traces.stream().filter(t -> t.action() == null && !t.stale()).toList();
        }

        public synchronized Trace find(String decisionId) {
            return traces.stream().filter(t -> t.decisionId().equals(decisionId)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("决策不存在：" + decisionId));
        }

        private String decisionId(String kind) {
            return "DEC-" + kind + "-" + String.format("%06d", ++sequence);
        }
    }

    /** 输入摘要：输入字段 SHA-256 前 16 hex —— 追溯可比对"当时算的是什么"。 */
    public static String digest(InventoryIntelligence.Input input) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(input.sku().getBytes(StandardCharsets.UTF_8));
            digest.update(input.warehouse().getBytes(StandardCharsets.UTF_8));
            for (int value : input.history()) digest.update((byte) value);
            digest.update(longBytes(input.onHand()));
            digest.update(longBytes(input.incoming()));
            digest.update(longBytes(input.leadDays()));
            digest.update(longBytes(Double.doubleToLongBits(input.leadSigma())));
            digest.update(longBytes(input.moq()));
            digest.update(longBytes(input.pack()));
            if (input.unitCost() != null) {
                digest.update(input.unitCost().toPlainString().getBytes(StandardCharsets.UTF_8));
            }
            digest.update(longBytes(input.inspection()));
            digest.update(longBytes(input.damaged()));
            digest.update(longBytes(input.unsaleable()));
            return hex(digest.digest()).substring(0, 16);
        } catch (Exception error) {
            throw new IllegalStateException("输入摘要计算失败", error);
        }
    }

    private static byte[] longBytes(long value) {
        return new byte[]{(byte) value, (byte) (value >> 8), (byte) (value >> 16), (byte) (value >> 24),
                (byte) (value >> 32), (byte) (value >> 40), (byte) (value >> 48), (byte) (value >> 56)};
    }

    private static String hex(byte[] bytes) {
        var builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) builder.append(String.format("%02x", b));
        return builder.toString();
    }
}
