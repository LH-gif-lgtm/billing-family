package com.billing.db;

import com.billing.infra.AppException;
import java.util.List;

/**
 * 数据访问层异常。
 *
 * <p>继承 {@link AppException}，因此与领域异常共享同一套"用户文案 + 建议动作 + 错误编号"结构：
 * 界面只需要一种异常处理路径，不会出现"某种异常没有中文说明、直接把 SQL 报错弹给用户"的情况（G-45）。
 *
 * <p>绝大多数写操作失败都会回滚，因此 {@link #isDataUnchanged()} 默认为 true，
 * 界面据此提示"数据没有被修改"。
 */
public class DbException extends AppException {

    private static final long serialVersionUID = 1L;

    private final boolean dataUnchanged;

    public DbException(String userMessage) {
        this(userMessage, null, true);
    }

    public DbException(String userMessage, Throwable cause) {
        this(userMessage, cause, true);
    }

    public DbException(String userMessage, Throwable cause, boolean dataUnchanged) {
        super(userMessage, List.of(), cause, null);
        this.dataUnchanged = dataUnchanged;
    }

    /** 失败后数据是否保持原样（供界面提示"数据没有被修改"）。 */
    public boolean isDataUnchanged() {
        return dataUnchanged;
    }
}
