package com.billing.trade.security;

/** R5 actions stored in the existing INVENTORY permission module, not a separate role system. */
public enum InventoryAction {
    OVERVIEW(false), DETAIL(false), LEDGER(false), COST(false), EXPORT(false),
    TRANSFER_CREATE(true), TRANSFER_SUBMIT(true), TRANSFER_APPROVE(true),
    TRANSFER_EXECUTE(true), TRANSFER_REVERSE(true),
    STOCKTAKE_CREATE(true), STOCKTAKE_APPROVE(true), STOCKTAKE_POST(true),
    SCRAP_CREATE(true), SCRAP_APPROVE(true), SCRAP_POST(true), SCRAP_REVERSE(true),
    MATERIAL_CREATE(true), MATERIAL_APPROVE(true), MATERIAL_ISSUE(true),
    MATERIAL_RETURN(true), QUALITY_SCRAP(true);

    private final boolean writes;

    InventoryAction(boolean writes) { this.writes = writes; }
    public boolean writes() { return writes; }
}
