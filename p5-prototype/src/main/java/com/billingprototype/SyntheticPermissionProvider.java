package com.billingprototype;

import static com.billingprototype.Model.*;

final class SyntheticPermissionProvider {
    boolean canRead(Role role, Center center) {
        return role != null && (!isWarehouse(role)
                || center == Center.HOME || center == Center.INTELLIGENCE || center == Center.DECISIONS
                || center == Center.REPORTS
                || center == Center.INVENTORY
                || center == Center.PURCHASE || center == Center.SALES || center == Center.RETURNS);
    }

    boolean canSee(Role role, Warehouse warehouse) {
        return role != null && warehouse != null
                && (role != Role.A || warehouse == Warehouse.A)
                && (role != Role.B || warehouse == Warehouse.B);
    }

    boolean canWrite(Role role, Center center) {
        return canRead(role, center) && role != Role.READ_ONLY;
    }

    boolean canCost(Role role) { return role == Role.ADMIN || role == Role.BUSINESS; }

    boolean canExport(Role role) { return role != null && role != Role.READ_ONLY; }

    private static boolean isWarehouse(Role role) { return role == Role.A || role == Role.B; }
}
