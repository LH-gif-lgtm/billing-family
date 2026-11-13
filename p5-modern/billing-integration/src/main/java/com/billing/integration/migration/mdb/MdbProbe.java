package com.billing.integration.migration.mdb;

/** 文件头探测结果；syntheticFixture 为真表示该文件是我方测试夹具，不是真实旧库。 */
public record MdbProbe(MdbFormat format, boolean syntheticFixture, String detail) {
}
