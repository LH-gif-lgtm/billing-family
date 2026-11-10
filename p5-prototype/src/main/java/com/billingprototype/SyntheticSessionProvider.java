package com.billingprototype;

import com.billingprototype.Model.Role;

final class SyntheticSessionProvider {
    private Role role;
    Role current() { return role; }
    void switchTo(Role next) { role = next; }
}
