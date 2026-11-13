package com.billing.integration.migration.mdb;

/** 旧库容器格式探测结果；只描述文件头事实，不代表解码能力。 */
public enum MdbFormat {
    /** Jet 3（Access 97 时代） */
    JET3,
    /** Jet 4（Access 2000+ .mdb） */
    JET4,
    /** ACE（.accdb） */
    ACE,
    /** 文件头无法识别 */
    UNKNOWN,
    /** 不是可读文件（缺失、目录、空文件等） */
    NOT_A_DATABASE;

    public boolean jet() {
        return this == JET3 || this == JET4;
    }
}
