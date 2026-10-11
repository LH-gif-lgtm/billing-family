package com.billing.domain;

import java.time.LocalDateTime;

/**
 * 导入档案（对应表 {@code import_profile}）：把"哪一列是什么"的映射存下来复用（BR-913）。
 *
 * <p>家庭记账的导入往往是"每月从同一个地方导一次"，每次都重新映射列是纯粹的浪费——
 * 而且用户第二次做的时候多半已经忘了上次是怎么映射的。因此映射可以命名保存，下次一键套用。
 *
 * <p>映射与选项以 JSON 存储：列的数量与含义会随来源变化，用固定列存不下，
 * 而且将来加一个选项不需要动数据库结构（`mapping_json` 本就是为扩展留的）。
 */
public record ImportProfile(
        Long id,
        String name,
        SourceFormat sourceFormat,
        String mappingJson,
        String optionsJson,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    /** 档案名称上限（与数据库 CHECK 一致）。 */
    public static final int MAX_NAME_LENGTH = 60;

    public ImportProfile {
        java.util.Objects.requireNonNull(name, "档案名称不能为空");
        java.util.Objects.requireNonNull(sourceFormat, "文件格式不能为空");
        java.util.Objects.requireNonNull(mappingJson, "映射内容不能为空");
    }

    public static ImportProfile create(String name, SourceFormat sourceFormat, String mappingJson,
                                       String optionsJson) {
        return new ImportProfile(null, name.strip(), sourceFormat, mappingJson, optionsJson,
                null, null);
    }

    public ImportProfile withMapping(String newMappingJson, String newOptionsJson) {
        return new ImportProfile(id, name, sourceFormat, newMappingJson, newOptionsJson,
                createdAt, updatedAt);
    }

    public ImportProfile withName(String newName) {
        return new ImportProfile(id, newName.strip(), sourceFormat, mappingJson, optionsJson,
                createdAt, updatedAt);
    }

    /** 是否适用于某个文件格式（档案跨格式复用没有意义：列结构完全不同）。 */
    public boolean matches(SourceFormat format) {
        return sourceFormat == format;
    }
}
