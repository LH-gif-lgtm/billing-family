package com.billing.app;

import com.billing.db.Database;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.platform.idempotency.repository.SqliteIdempotencyStore;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAuditRepository;
import com.billing.trade.repository.TradeAccountingEventRepository;
import com.billing.trade.repository.TradeAccountingOperationEventRepository;
import com.billing.trade.repository.TradeAccountingSettingRepository;
import com.billing.trade.repository.TradeAccountRepository;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeDocumentSequenceRepository;
import com.billing.trade.repository.TradeFundLedgerRepository;
import com.billing.trade.repository.TradeFundTransferRepository;
import com.billing.trade.repository.TradeInventoryOperationRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeOffsetRepository;
import com.billing.trade.repository.TradeOperatorRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradePeriodCloseRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.repository.TradeRefundPaymentRepository;
import com.billing.trade.repository.TradeRefundRepository;
import com.billing.trade.repository.TradeReversalRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.repository.TradeStocktakeRepository;
import com.billing.trade.repository.TradeVoucherFailureRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.service.TradeAccountingEventService;
import com.billing.trade.service.TradeAccountingOperationEventService;
import com.billing.trade.service.TradeCostService;
import com.billing.trade.service.TradeCostAdjustmentService;
import com.billing.trade.service.TradeCostReconciliationService;
import com.billing.trade.service.TradeVoucherService;
import com.billing.trade.service.TradeLedgerService;
import com.billing.trade.service.TradeAccountingPolicyService;
import com.billing.trade.service.TradeFinancialReportService;
import com.billing.trade.service.TradeReceivableAgingService;
import com.billing.trade.service.TradePayableAgingService;
import com.billing.trade.service.TradeVoucherTraceService;
import com.billing.trade.service.TradeGrossProfitService;
import com.billing.trade.service.TradeWorkbenchReadService;
import com.billing.trade.service.TradeReadAccess;
import com.billing.trade.service.TradeManualVoucherService;
import com.billing.trade.service.TradeVoucherWorkflowService;
import com.billing.trade.service.TradeDocumentNumberService;
import com.billing.trade.service.TradeDocumentService;
import com.billing.trade.service.TradeFundTransferService;
import com.billing.trade.service.TradeMasterDataService;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeInventoryOperationService;
import com.billing.trade.service.TradeOffsetService;
import com.billing.trade.service.TradeOrderFulfillmentService;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeQualityService;
import com.billing.trade.service.TradeReturnService;
import com.billing.trade.service.TradePayableService;
import com.billing.trade.service.TradeRefundService;
import com.billing.trade.service.TradeReversalService;
import com.billing.trade.service.TradeSettlementService;
import com.billing.trade.service.TradeStockTransferService;
import com.billing.trade.service.TradeStocktakeService;
import java.time.Clock;
import com.billing.trade.repository.TradeGoodsCategoryRepository;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.service.TradeGoodsCategoryService;
import com.billing.trade.service.TradeInventoryAccessService;

/**
 * 商贸服务装配点。与家庭 AppServices 分开，但共享同一个 Database/TxManager/连接边界。
 *
 * <p>不把商贸服务塞进 AppServices 的构造器，避免家庭启动路径被迫依赖尚未使用的商贸表；
 * 商贸命令/测试/后续 UI 通过本类显式取服务。
 */
public final class TradeServices {

    private final TradeOperatorRepository operators;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeMasterDataRepository masterData;
    private final TradeDocumentRepository documents;
    private final TradeStockRepository stock;
    private final TradeStocktakeRepository stocktakes;
    private final TradeSettlementRepository settlements;
    private final TradeFundLedgerRepository fundLedger;
    private final TradePayableRepository payables;
    private final TradeRefundRepository refunds;
    private final TradeRefundPaymentRepository refundPayments;
    private final TradeQualityRepository qualities;
    private final TradeOrderRepository orders;
    private final TradePeriodRepository periods;
    private final IdempotencyService idempotency;
    private final TradeDocumentService documentService;
    private final TradeSettlementService settlementService;
    private final TradePayableService payableService;
    private final TradeRefundService refundService;
    private final TradeOrderService orderService;
    private final TradeOrderFulfillmentService fulfillmentService;
    private final TradeReturnService returnService;
    private final TradeQualityService qualityService;
    private final TradeInventoryOperationService inventoryOperationService;
    private final TradeStockTransferService transferService;
    private final TradeStocktakeService stocktakeService;
    private final TradeMasterDataService masterDataService;
    private final TradeOffsetService offsetService;
    private final TradeFundTransferService fundTransferService;
    private final TradeReversalService reversalService;
    private final TradeAccountingEventService accountingEventService;
    private final TradeAccountingOperationEventService operationEventService;
    private final TradeCostAdjustmentService costAdjustmentService;
    private final TradeCostService costService;
    private final TradeOpeningBalanceService openingBalanceService;
    private final TradeCostReconciliationService costReconciliationService;
    private final TradeAccountRepository accountRepository;
    private final TradeVoucherRepository voucherRepository;
    private final TradePeriodCloseRepository periodCloseRepository;
    private final TradeVoucherService voucherService;
    private final TradeLedgerService ledgerService;
    private final TradeFinancialReportService financialReportService;
    private final TradeReceivableAgingService receivableAgingService;
    private final TradePayableAgingService payableAgingService;
    private final TradeVoucherTraceService voucherTraceService;
    private final TradeGrossProfitService grossProfitService;
    private final TradeWorkbenchReadService workbenchReadService;
    private final TradeAccountingSettingRepository accountingSettingRepository;
    private final TradeVoucherWorkflowService voucherWorkflowService;
    private final TradeManualVoucherService manualVoucherService;
    private final TradeAccountingPolicyService accountingPolicyService;
    private final TradeGoodsCategoryService goodsCategoryService;
    private final TradeInventoryAccessService inventoryAccessService;
    private final com.billing.trade.service.TradeInventoryLedgerService inventoryLedgerService;
    private final com.billing.trade.repository.TradeInventoryReconcileRepository inventoryReconcileRepository;
    private final com.billing.trade.service.TradeInventoryReconcileService inventoryReconcileService;

    private TradeServices(TradeOperatorRepository operators,
                          TradeAuthorizationService authorization, TradeAuditService audit,
                          TradeMasterDataRepository masterData, TradeDocumentRepository documents,
                          TradeStockRepository stock, TradeStocktakeRepository stocktakes,
                          TradeSettlementRepository settlements,
                          TradeFundLedgerRepository fundLedger,
                          TradePayableRepository payables, TradeRefundRepository refunds,
                          TradeRefundPaymentRepository refundPayments,
                          TradeQualityRepository qualities,
                          TradeOrderRepository orders, TradePeriodRepository periods,
                          IdempotencyService idempotency, TradeDocumentService documentService,
                          TradeSettlementService settlementService,
                          TradePayableService payableService, TradeRefundService refundService,
                          TradeOrderService orderService,
                          TradeOrderFulfillmentService fulfillmentService,
                          TradeReturnService returnService,
                          TradeQualityService qualityService,
                          TradeInventoryOperationService inventoryOperationService,
                          TradeStockTransferService transferService,
                          TradeStocktakeService stocktakeService,
                          TradeMasterDataService masterDataService,
                          TradeOffsetService offsetService,
                          TradeFundTransferService fundTransferService,
                          TradeReversalService reversalService,
                          TradeAccountingEventService accountingEventService,
                          TradeAccountingOperationEventService operationEventService,
                          TradeCostAdjustmentService costAdjustmentService,
                          TradeCostService costService,
                          TradeCostReconciliationService costReconciliationService,
                          TradeAccountRepository accountRepository,
                          TradeVoucherRepository voucherRepository,
                          TradePeriodCloseRepository periodCloseRepository,
                          TradeVoucherService voucherService,
                          TradeLedgerService ledgerService,
                          TradeFinancialReportService financialReportService,
                          TradeReceivableAgingService receivableAgingService,
                          TradePayableAgingService payableAgingService,
                          TradeVoucherTraceService voucherTraceService,
                          TradeGrossProfitService grossProfitService,
                          TradeWorkbenchReadService workbenchReadService,
                          TradeAccountingSettingRepository accountingSettingRepository,
                          TradeVoucherWorkflowService voucherWorkflowService,
                          TradeManualVoucherService manualVoucherService,
                          TradeAccountingPolicyService accountingPolicyService,
                          TradeGoodsCategoryService goodsCategoryService,
                          TradeInventoryAccessService inventoryAccessService,
                          TradeOpeningBalanceService openingBalanceService,
                          com.billing.trade.service.TradeInventoryLedgerService inventoryLedgerService,
                          com.billing.trade.repository.TradeInventoryReconcileRepository inventoryReconcileRepository,
                          com.billing.trade.service.TradeInventoryReconcileService inventoryReconcileService) {
        this.operators = operators;
        this.authorization = authorization;
        this.audit = audit;
        this.masterData = masterData;
        this.documents = documents;
        this.stock = stock;
        this.stocktakes = stocktakes;
        this.settlements = settlements;
        this.fundLedger = fundLedger;
        this.payables = payables;
        this.refunds = refunds;
        this.refundPayments = refundPayments;
        this.qualities = qualities;
        this.orders = orders;
        this.periods = periods;
        this.idempotency = idempotency;
        this.documentService = documentService;
        this.settlementService = settlementService;
        this.payableService = payableService;
        this.refundService = refundService;
        this.orderService = orderService;
        this.fulfillmentService = fulfillmentService;
        this.returnService = returnService;
        this.qualityService = qualityService;
        this.inventoryOperationService = inventoryOperationService;
        this.transferService = transferService;
        this.stocktakeService = stocktakeService;
        this.masterDataService = masterDataService;
        this.offsetService = offsetService;
        this.fundTransferService = fundTransferService;
        this.reversalService = reversalService;
        this.accountingEventService = accountingEventService;
        this.operationEventService = operationEventService;
        this.costAdjustmentService = costAdjustmentService;
        this.costService = costService;
        this.openingBalanceService = openingBalanceService;
        this.costReconciliationService = costReconciliationService;
        this.accountRepository = accountRepository;
        this.voucherRepository = voucherRepository;
        this.periodCloseRepository = periodCloseRepository;
        this.voucherService = voucherService;
        this.ledgerService = ledgerService;
        this.financialReportService = financialReportService;
        this.receivableAgingService = receivableAgingService;
        this.payableAgingService = payableAgingService;
        this.voucherTraceService = voucherTraceService;
        this.grossProfitService = grossProfitService;
        this.workbenchReadService = workbenchReadService;
        this.accountingSettingRepository = accountingSettingRepository;
        this.voucherWorkflowService = voucherWorkflowService;
        this.manualVoucherService = manualVoucherService;
        this.accountingPolicyService = accountingPolicyService;
        this.goodsCategoryService = goodsCategoryService;
        this.inventoryAccessService = inventoryAccessService;
        this.inventoryLedgerService = inventoryLedgerService;
        this.inventoryReconcileRepository = inventoryReconcileRepository;
        this.inventoryReconcileService = inventoryReconcileService;
    }

    public static TradeServices create(Database database) {
        return create(database, null);
    }

    /** R5 entry points share the actual family authentication/session lifecycle. */
    public static TradeServices create(Database database, AppServices family) {
        Clock clock = Clock.systemDefaultZone();
        TradeOperatorRepository operators = new TradeOperatorRepository(database.connections());
        TradeAuthorizationService authorization = new TradeAuthorizationService(operators);
        TradeAuditRepository auditRepository = new TradeAuditRepository(database.connections());
        TradeAuditService audit = new TradeAuditService(auditRepository,
                database.transactions(), clock);
        TradeMasterDataRepository masterData = new TradeMasterDataRepository(database.connections());
        TradeDocumentRepository documents = new TradeDocumentRepository(database.connections());
        TradeStockRepository stock = new TradeStockRepository(database.connections());
        TradeStocktakeRepository stocktakes = new TradeStocktakeRepository(database.connections());
        TradeSettlementRepository settlements = new TradeSettlementRepository(database.connections());
        TradePayableRepository payables = new TradePayableRepository(database.connections());
        TradeRefundRepository refunds = new TradeRefundRepository(database.connections());
        TradeRefundPaymentRepository refundPayments = new TradeRefundPaymentRepository(
                database.connections());
        TradeQualityRepository qualities = new TradeQualityRepository(database.connections());
        TradeOrderRepository orders = new TradeOrderRepository(database.connections());
        TradePeriodRepository periods = new TradePeriodRepository(database.connections());
        IdempotencyService idempotency = new IdempotencyService(
                new SqliteIdempotencyStore(database.connections()), database.transactions(), clock);
        TradeDocumentNumberService numbers = new TradeDocumentNumberService(
                new TradeDocumentSequenceRepository(database.connections()));
        TradeAccountingEventRepository accountingEventRepository =
                new TradeAccountingEventRepository(database.connections());
        TradeAccountingEventService accountingEventService = new TradeAccountingEventService(
                accountingEventRepository, database.transactions());
        TradeAccountingOperationEventRepository operationEventRepository =
                new TradeAccountingOperationEventRepository(database.connections());
        TradeAccountingOperationEventService operationEventService =
                new TradeAccountingOperationEventService(operationEventRepository,
                        database.transactions());
        TradeCostRepository costRepository = new TradeCostRepository(database.connections());
        TradeCostService costService = new TradeCostService(costRepository,
                database.transactions());
        TradeCostAdjustmentService costAdjustmentService = new TradeCostAdjustmentService(
                costService, authorization, audit, periods, idempotency,
                operationEventService);
        TradeAccountRepository accountRepository = new TradeAccountRepository(
                database.connections());
        TradeVoucherRepository voucherRepository = new TradeVoucherRepository(
                database.connections());
        TradeVoucherFailureRepository voucherFailureRepository =
                new TradeVoucherFailureRepository(database.connections());
        TradePeriodCloseRepository periodCloseRepository = new TradePeriodCloseRepository(
                database.connections());
        TradeCostReconciliationService costReconciliationService =
                new TradeCostReconciliationService(costRepository);
        TradeAccountingSettingRepository accountingSettingRepository =
                new TradeAccountingSettingRepository(database.connections());
        TradeVoucherService voucherService = new TradeVoucherService(voucherRepository,
                voucherFailureRepository, accountRepository, documents, costRepository,
                masterData, accountingEventRepository, operationEventRepository, numbers,
                database.transactions(), authorization, accountingSettingRepository);
        TradeFundLedgerRepository fundLedgerRepository =
                new TradeFundLedgerRepository(database.connections());
        TradeReadAccess readAccess = new TradeReadAccess(authorization,
                family == null ? null : family.securitySession(), database.transactions());
        TradeInventoryAccessService inventoryAccess = family == null ? null
                : new TradeInventoryAccessService(
                        new TradeInventoryPermissionRepository(database.connections()), masterData,
                        authorization, family.securitySession(),
                        family.authenticationService(), database.transactions(), audit);
        TradeLedgerService ledgerService = new TradeLedgerService(voucherRepository,
                voucherFailureRepository, voucherService, periods, periodCloseRepository,
                settlements, payables, fundLedgerRepository,
                masterData, costReconciliationService, authorization, audit,
                database.transactions(), readAccess, inventoryAccess);
        TradeVoucherWorkflowService voucherWorkflowService = new TradeVoucherWorkflowService(
                voucherRepository, accountRepository, periods, voucherService, authorization,
                audit, database.transactions());
        TradeManualVoucherService manualVoucherService = new TradeManualVoucherService(
                voucherRepository, accountRepository, periods, numbers, idempotency,
                authorization, audit, accountingSettingRepository, voucherWorkflowService,
                database.transactions());
        TradeAccountingPolicyService accountingPolicyService =
                new TradeAccountingPolicyService(accountingSettingRepository);
        TradeInventoryOperationRepository inventoryOperations =
                new TradeInventoryOperationRepository(database.connections());
        TradeFinancialReportService financialReportService = new TradeFinancialReportService(
                voucherRepository, costRepository, authorization,
                family == null ? null : family.securitySession(), inventoryAccess,
                database.transactions());
        TradeReceivableAgingService receivableAgingService =
                new TradeReceivableAgingService(settlements, authorization);
        TradePayableAgingService payableAgingService =
                new TradePayableAgingService(payables, authorization);
        TradeGrossProfitService grossProfitService =
                new TradeGrossProfitService(voucherRepository, authorization, inventoryAccess);
        TradeDocumentService documentService = new TradeDocumentService(documents, stock, stocktakes,
                settlements, payables, refunds, qualities, inventoryOperations, orders, periods,
                authorization, audit, numbers, idempotency, accountingEventService, costService,
                family == null ? null : family.securitySession());
        TradeSettlementService settlementService = new TradeSettlementService(settlements,
                masterData, authorization, audit, numbers, idempotency,
                database.transactions(), operationEventService, readAccess);
        TradePayableService payableService = new TradePayableService(payables, masterData,
                authorization, audit, numbers, idempotency, operationEventService, readAccess);
        TradeRefundService refundService = new TradeRefundService(refunds, refundPayments,
                masterData, authorization, audit, idempotency, operationEventService, numbers,
                database.transactions(), readAccess);
        TradeOrderService orderService = new TradeOrderService(orders, masterData,
                authorization, audit, numbers, idempotency, database.transactions(), readAccess, inventoryAccess);
        TradeOrderFulfillmentService fulfillmentService = new TradeOrderFulfillmentService(
                orders, masterData, documents, documentService, idempotency,
                database.transactions());
        TradeReturnService returnService = new TradeReturnService(documents, masterData,
                documentService, database.transactions(), readAccess, inventoryAccess);
        TradeStockTransferService transferService = new TradeStockTransferService(
                documentService, documents, idempotency, database.transactions());
        TradeQualityService qualityService = new TradeQualityService(qualities, documents,
                masterData, transferService, periods, authorization, audit, idempotency,
                database.transactions(), inventoryAccess);
        TradeStocktakeService stocktakeService = new TradeStocktakeService(stocktakes,
                inventoryOperations, stock, documents, documentService, idempotency,
                database.transactions(), costService, inventoryAccess);
        TradeInventoryOperationService inventoryOperationService =
                new TradeInventoryOperationService(documentService, documents, transferService,
                        costService, masterData, inventoryOperations,
                        qualities, periods, authorization, audit, idempotency,
                        database.transactions(), stocktakeService, inventoryAccess);
        TradeMasterDataService masterDataService = new TradeMasterDataService(masterData,
                database.transactions(), audit);
        TradeOffsetService offsetService = new TradeOffsetService(
                new TradeOffsetRepository(database.connections()), settlements, payables, periods,
                authorization, audit, numbers, idempotency, operationEventService);
        TradeFundTransferRepository fundTransferRepository =
                new TradeFundTransferRepository(database.connections());
        TradeFundTransferService fundTransferService = new TradeFundTransferService(
                fundTransferRepository, periods, authorization,
                audit, numbers, idempotency, operationEventService);
        TradeVoucherTraceService voucherTraceService =
                new TradeVoucherTraceService(voucherRepository, documents, fundTransferRepository,
                        operationEventRepository, authorization);
        TradeOpeningBalanceService openingBalanceService = new TradeOpeningBalanceService(
                documents, stock, costService, settlements, payables,
                fundTransferRepository, voucherService, periods, authorization, audit,
                numbers, idempotency);
        TradeReversalService reversalService = new TradeReversalService(
                new TradeReversalRepository(database.connections()), settlements, payables,
                refunds, refundPayments, periods, authorization, audit, numbers, idempotency,
                operationEventService);
        TradeGoodsCategoryService categories = family == null ? null : new TradeGoodsCategoryService(
                new TradeGoodsCategoryRepository(database.connections()), masterData, authorization,
                family.securitySession(), database.transactions(), audit);
        com.billing.trade.repository.TradeInventoryLedgerRepository inventoryLedgerRepository =
                new com.billing.trade.repository.TradeInventoryLedgerRepository();
        com.billing.trade.service.TradeInventoryLedgerService inventoryLedgerService =
                inventoryAccess == null ? null
                        : new com.billing.trade.service.TradeInventoryLedgerService(stock,
                                inventoryLedgerRepository, inventoryAccess, audit);
        com.billing.trade.repository.TradeInventoryReconcileRepository inventoryReconcileRepository =
                new com.billing.trade.repository.TradeInventoryReconcileRepository();
        com.billing.trade.service.TradeInventoryReconcileService inventoryReconcileService =
                inventoryAccess == null ? null
                        : new com.billing.trade.service.TradeInventoryReconcileService(stock,
                                inventoryReconcileRepository, inventoryAccess);
        return new TradeServices(operators, authorization, audit, masterData, documents, stock,
                stocktakes, settlements, fundLedgerRepository, payables, refunds,
                refundPayments, qualities, orders, periods,
                idempotency, documentService,
                settlementService, payableService, refundService, orderService, fulfillmentService,
                returnService, qualityService, inventoryOperationService, transferService,
                stocktakeService, masterDataService,
                offsetService,
                fundTransferService, reversalService, accountingEventService,
                operationEventService, costAdjustmentService, costService,
                costReconciliationService, accountRepository, voucherRepository,
                periodCloseRepository, voucherService, ledgerService,
                financialReportService, receivableAgingService, payableAgingService, voucherTraceService,
                grossProfitService,
                family == null ? null : new TradeWorkbenchReadService(
                        authorization, family.securitySession(), inventoryAccess, inventoryLedgerService,
                        orderService, settlements, payables, readAccess, masterData, fundLedgerRepository,
                        voucherRepository),
                accountingSettingRepository, voucherWorkflowService,
                manualVoucherService, accountingPolicyService, categories, inventoryAccess,
                openingBalanceService,
                inventoryLedgerService,
                inventoryReconcileRepository, inventoryReconcileService);
    }

    public TradeOperatorRepository operators() {
        return operators;
    }

    public TradeAuthorizationService authorization() {
        return authorization;
    }

    public TradeAuditService audit() {
        return audit;
    }

    public TradeMasterDataRepository masterData() {
        return masterData;
    }

    public TradeDocumentRepository documents() {
        return documents;
    }

    public TradeStockRepository stock() {
        return stock;
    }

    public TradeStocktakeRepository stocktakes() {
        return stocktakes;
    }

    public TradeStocktakeService stocktakeService() {
        return stocktakeService;
    }

    public TradeSettlementRepository settlements() {
        return settlements;
    }

    public TradeFundLedgerRepository fundLedger() {
        return fundLedger;
    }

    public TradePayableRepository payables() {
        return payables;
    }

    public TradeRefundRepository refunds() {
        return refunds;
    }

    public TradeRefundPaymentRepository refundPayments() {
        return refundPayments;
    }

    public TradeOrderRepository orders() {
        return orders;
    }

    public TradeOrderService orderService() {
        return orderService;
    }

    public TradeOrderFulfillmentService fulfillmentService() {
        return fulfillmentService;
    }

    public TradeReturnService returnService() {
        return returnService;
    }

    public TradeQualityService qualityService() {
        return qualityService;
    }

    public TradeInventoryOperationService inventoryOperationService() {
        return inventoryOperationService;
    }

    public TradeQualityRepository qualities() {
        return qualities;
    }

    public TradeStockTransferService transferService() {
        return transferService;
    }

    public TradePeriodRepository periods() {
        return periods;
    }

    public IdempotencyService idempotency() {
        return idempotency;
    }

    public TradeDocumentService documentService() {
        return documentService;
    }

    public TradeSettlementService settlementService() {
        return settlementService;
    }

    public TradePayableService payableService() {
        return payableService;
    }

    public TradeRefundService refundService() {
        return refundService;
    }

    public TradeMasterDataService masterDataService() {
        return masterDataService;
    }

    public TradeOffsetService offsetService() {
        return offsetService;
    }

    public TradeFundTransferService fundTransferService() {
        return fundTransferService;
    }

    public TradeReversalService reversalService() {
        return reversalService;
    }

    public TradeAccountingEventService accountingEventService() {
        return accountingEventService;
    }

    public TradeAccountingOperationEventService operationEventService() {
        return operationEventService;
    }

    public TradeCostAdjustmentService costAdjustmentService() {
        return costAdjustmentService;
    }

    public TradeCostService costService() {
        return costService;
    }

    public TradeOpeningBalanceService openingBalanceService() {
        return openingBalanceService;
    }

    public TradeCostReconciliationService costReconciliationService() {
        return costReconciliationService;
    }

    public TradeAccountRepository accountRepository() {
        return accountRepository;
    }

    public TradeVoucherRepository voucherRepository() {
        return voucherRepository;
    }

    public TradePeriodCloseRepository periodCloseRepository() {
        return periodCloseRepository;
    }

    public TradeVoucherService voucherService() {
        return voucherService;
    }

    public TradeLedgerService ledgerService() {
        return ledgerService;
    }

    public TradeFinancialReportService financialReportService() {
        return financialReportService;
    }

    public TradeReceivableAgingService receivableAgingService() {
        return receivableAgingService;
    }

    public TradePayableAgingService payableAgingService() {
        return payableAgingService;
    }

    public TradeVoucherTraceService voucherTraceService() {
        return voucherTraceService;
    }

    public TradeGrossProfitService grossProfitService() {
        return grossProfitService;
    }

    public TradeAccountingSettingRepository accountingSettingRepository() {
        return accountingSettingRepository;
    }

    public TradeVoucherWorkflowService voucherWorkflowService() {
        return voucherWorkflowService;
    }

    public TradeManualVoucherService manualVoucherService() {
        return manualVoucherService;
    }

    public TradeAccountingPolicyService accountingPolicyService() {
        return accountingPolicyService;
    }

    public TradeGoodsCategoryService goodsCategoryService() {
        if (goodsCategoryService == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException("商品分类服务未绑定家庭登录会话。");
        }
        return goodsCategoryService;
    }

    public TradeInventoryAccessService inventoryAccessService() {
        if (inventoryAccessService == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException("库存授权服务未绑定家庭登录会话。");
        }
        return inventoryAccessService;
    }

    public TradeWorkbenchReadService workbenchReadService() {
        if (workbenchReadService == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException("工作台未绑定家庭登录会话。");
        }
        return workbenchReadService;
    }

    public com.billing.trade.service.TradeInventoryLedgerService inventoryLedgerService() {
        if (inventoryLedgerService == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException("库存台账服务未绑定家庭登录会话。");
        }
        return inventoryLedgerService;
    }

    public com.billing.trade.repository.TradeInventoryReconcileRepository inventoryReconcileRepository() {
        return inventoryReconcileRepository;
    }

    public com.billing.trade.service.TradeInventoryReconcileService inventoryReconcileService() {
        if (inventoryReconcileService == null) {
            throw new com.billing.trade.security.TradeAccessDeniedException("库存复算服务未绑定家庭登录会话。");
        }
        return inventoryReconcileService;
    }
}
