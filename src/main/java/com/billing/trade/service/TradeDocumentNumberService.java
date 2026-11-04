package com.billing.trade.service;

import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeDocumentSequenceRepository;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 编号分配服务。SQL 与事务连接细节在 repository 层；本类只决定序列键与编号前缀。
 *
 * <p>调用方必须已开启事务；本类不提交。
 */
public final class TradeDocumentNumberService {

    private final TradeDocumentSequenceRepository sequences;

    public TradeDocumentNumberService(TradeDocumentSequenceRepository sequences) {
        this.sequences = Objects.requireNonNull(sequences);
    }

    public String next(TradeDocumentType type, LocalDate documentDate) {
        return sequences.next(type.name(), type.numberPrefix(), documentDate);
    }

    public String next(String sequenceKey, String prefix, LocalDate documentDate) {
        return sequences.next(sequenceKey, prefix, documentDate);
    }
}
