package com.billing.domain;

public enum FamilyRole {
    ADMIN,
    MEMBER,
    GUEST;

    public boolean canManageMembers() {
        return this == ADMIN;
    }

    public boolean canWrite() {
        return this != GUEST;
    }
}
