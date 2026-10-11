package com.billing.domain;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 枚举与数据库文本值之间的转换辅助（避免每个枚举各写一份、也避免悄悄返回 null）。
 *
 * <p>数据库中枚举一律以 TEXT 存储（docs/DATABASE_DESIGN.md §1），换来的可读性必须配一条纪律：
 * 遇到不认识的值要<b>立刻报错并指出具体值</b>，而不是返回 null 或默认值——后者会让"数据库被
 * 外部工具改坏"这类问题以难以追踪的方式扩散。
 */
final class EnumValues {

    private EnumValues() {
    }

    static <E extends Enum<E>> E parse(Class<E> type, String value, String what) {
        if (value == null) {
            throw new DomainException(String.format("%s不能为空", what));
        }
        for (E candidate : type.getEnumConstants()) {
            if (candidate.name().equalsIgnoreCase(value.strip())) {
                return candidate;
            }
        }
        throw new DomainException(String.format("%s的值「%s」无法识别（可用值：%s）",
                what, value, Arrays.stream(type.getEnumConstants())
                        .map(Enum::name).collect(Collectors.joining("/"))));
    }
}
