# P5-0 R5：接管基线

- 分支：`feature/trade-fusion-p4-r1-closure`；起点 `0de72f473c3be573ead1778f930bf17b654174d1`。起点无已跟踪文件修改；已有验收目录、旧证据及 P5 设计草案等未跟踪内容未清理、未暂存。
- 数据库定义仍为 V17；保留原 `MOVING_AVERAGE` 和传统 FIFO。本轮只修改读取与安全展示，不执行真实数据迁移、不打开账本或发行程序。
- 前一轮 [Gate 0 范围裁定](../P5_GATE0_SCOPE_AND_RISK_DECISION.md) 隔离复现：同一 A 仓成员直接打开 A→B 母单被拒，流水却返回母单号及来源 ID。原严格 Gate 0 为 BLOCKED。
- 历史 1288 项及 R2/R4 证据仅作比较。此次所有命令在只含源码、测试和构建材料的临时镜像运行，测试数据库由夹具另建，不复制原账本、备份、配置、发行包或保护资产。
- 核心复核对象：V17 两个读模型与 V15 移动表、库存权限表、流水及原单 SQL、成本分录与层、SKU 卡片和质量事件、CSV、JavaFX 详情、权限撤销及全局复算入口。

关联审计见 [原始调用链](P5_R5_INVENTORY_LINKAGE_AUTH_AUDIT.md)，本次结果见 [最终验收](P5_R5_FINAL_ACCEPTANCE.md)。
