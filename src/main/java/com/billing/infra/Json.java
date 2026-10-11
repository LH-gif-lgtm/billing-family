package com.billing.infra;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * JSON 序列化（唯一用途：审计日志的 before/after 快照、导入列映射配置）。
 *
 * <p>审计快照必须能安全落库：内容过长时不能直接截断（截断后的 JSON 非法，日后无法解析），
 * 而要换成一段<b>合法</b>的摘要 JSON。这样"这条审计记录被截断了"本身也是可读的事实。
 */
public final class Json {

    /** 单条审计快照的最大长度（超过则改为摘要）。 */
    private static final int MAX_LENGTH = 8_000;

    /** 摘要中保留的原文预览长度。 */
    private static final int PREVIEW_LENGTH = 2_000;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            // 允许直接读取私有字段：金额值对象 Money 只暴露业务方法、没有 getter，
            // 若只认 getter，快照里金额会变成空对象（甚至直接序列化失败）——
            // 那等于"审计记了这次改动，却记不下改了多少钱"。
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            // 账单时间、作废时间都是 LocalDateTime，没有这个模块会直接抛异常，
            // 整个快照退化成一条错误标记（实测踩过：审计里既没有金额也没有时间）。
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private Json() {
    }

    /**
     * 序列化为审计用的 JSON 文本；过长时返回合法摘要（而不是截断的非法 JSON）。
     *
     * @param value 待序列化对象；null 返回 null（数据库列允许为空）
     */
    public static String toAuditJson(Object value) {
        if (value == null) {
            return null;
        }
        String json;
        try {
            json = MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            // 序列化失败不能影响业务操作，退化为一条说明性 JSON
            return "{\"serializationError\":" + quote(e.getClass().getSimpleName()) + "}";
        }
        if (json.length() <= MAX_LENGTH) {
            return json;
        }
        String preview = json.substring(0, PREVIEW_LENGTH);
        return "{\"truncated\":true,\"originalLength\":" + json.length()
                + ",\"preview\":" + quote(preview) + "}";
    }

    /** 反序列化（读取导入配置等）。失败时抛出业务异常，而不是返回 null 让下游空指针。 */
    public static <T> T fromJson(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new AppException("配置内容无法解析，可能已损坏。", e);
        }
    }

    private static String quote(String text) {
        try {
            return MAPPER.writeValueAsString(text);
        } catch (JsonProcessingException e) {
            return "\"\"";
        }
    }
}
