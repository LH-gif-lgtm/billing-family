package com.billingprototype;

import static com.billingprototype.Model.*;

import java.util.ArrayList;
import java.util.List;

final class PrototypeStateStore {
    final List<Stock> stock = new ArrayList<>();
    final List<Order> orders = new ArrayList<>();
    final List<Move> moves = new ArrayList<>();
    final List<Transfer> transfers = new ArrayList<>();
    final List<OpenItem> openItems = new ArrayList<>();
    final List<FundFlow> funds = new ArrayList<>();
    final List<Contact> suppliers = new ArrayList<>();
    final List<Contact> customers = new ArrayList<>();
    final List<Prepayment> prepayments = new ArrayList<>();
    final List<ReturnItem> returns = new ArrayList<>();
    final List<RefundBatch> refunds = new ArrayList<>();
    final List<SavedReport> reportHistory = new ArrayList<>();
    private int sequence = 120;

    String nextId(String prefix) { return "DEMO-" + prefix + "-" + (++sequence); }
}
