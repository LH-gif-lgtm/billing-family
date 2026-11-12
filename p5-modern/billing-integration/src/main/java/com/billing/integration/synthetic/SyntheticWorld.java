package com.billing.integration.synthetic;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 四大闭环共用的唯一合成业务状态。全部内存、确定性；不连接正式数据库/账本。
 * 数量守恒与资金平衡由闭环操作维护，测试逐项断言。
 */
public final class SyntheticWorld {
    public enum Status {
        REVIEW("待审核"), APPROVED("已审核"), PARTIAL("部分执行"), DONE("已完成");
        public final String label;
        Status(String label) { this.label = label; }
    }

    public static final class Line {
        final String sku;
        final int quantity;
        final BigDecimal price;
        int fulfilled;
        Line(String sku, int quantity, BigDecimal price, int fulfilled) {
            this.sku = sku; this.quantity = quantity; this.price = price; this.fulfilled = fulfilled;
        }
        public String sku() { return sku; }
        public int quantity() { return quantity; }
        public BigDecimal price() { return price; }
        public int fulfilled() { return fulfilled; }
        public int remaining() { return quantity - fulfilled; }
    }

    public static final class Order {
        final long id;
        final String number;
        final boolean purchase;
        final String party;
        final long warehouseId;
        Status status;
        final String date;
        final List<Line> lines;
        Order(long id, String number, boolean purchase, String party, long warehouseId, Status status,
              String date, List<Line> lines) {
            this.id = id; this.number = number; this.purchase = purchase; this.party = party;
            this.warehouseId = warehouseId; this.status = status; this.date = date;
            this.lines = new ArrayList<>(lines);
        }
        public long id() { return id; }
        public String number() { return number; }
        public boolean purchase() { return purchase; }
        public String party() { return party; }
        public long warehouseId() { return warehouseId; }
        public Status status() { return status; }
        public String date() { return date; }
        public List<Line> lines() { return List.copyOf(lines); }
        public BigDecimal amount() {
            return lines.stream().map(line -> line.price.multiply(BigDecimal.valueOf(line.quantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        }
        public int planned() { return lines.stream().mapToInt(Line::quantity).sum(); }
        public int completed() { return lines.stream().mapToInt(Line::fulfilled).sum(); }
    }

    public static final class Stock {
        final String sku;
        final String name;
        final long warehouseId;
        int onHand;
        int reserved;
        int inspection;
        int damaged;
        int unsaleable;
        int inTransit;
        final BigDecimal unitCost;
        Stock(String sku, String name, long warehouseId, int onHand, int reserved, int inspection,
              int damaged, int unsaleable, int inTransit, BigDecimal unitCost) {
            this.sku = sku; this.name = name; this.warehouseId = warehouseId; this.onHand = onHand;
            this.reserved = reserved; this.inspection = inspection; this.damaged = damaged;
            this.unsaleable = unsaleable; this.inTransit = inTransit; this.unitCost = unitCost;
        }
        public String sku() { return sku; }
        public String name() { return name; }
        public long warehouseId() { return warehouseId; }
        public int onHand() { return onHand; }
        public int reserved() { return reserved; }
        public int inspection() { return inspection; }
        public int damaged() { return damaged; }
        public int unsaleable() { return unsaleable; }
        public int inTransit() { return inTransit; }
        public BigDecimal unitCost() { return unitCost; }
        public int physical() { return onHand + reserved + inspection + damaged + unsaleable; }
    }

    public static final class OpenItem {
        final long id;
        final String party;
        final boolean receivable;
        final BigDecimal original;
        BigDecimal remaining;
        final String date;
        OpenItem(long id, String party, boolean receivable, BigDecimal original, BigDecimal remaining, String date) {
            this.id = id; this.party = party; this.receivable = receivable; this.original = original;
            this.remaining = remaining; this.date = date;
        }
        public long id() { return id; }
        public String party() { return party; }
        public boolean receivable() { return receivable; }
        public BigDecimal original() { return original; }
        public BigDecimal remaining() { return remaining; }
        public String date() { return date; }
        public BigDecimal settled() { return original.subtract(remaining).setScale(2, RoundingMode.HALF_UP); }
    }

    public static final class Movement {
        final long id;
        final String sku;
        final String type;
        final long warehouseId;
        final int quantity;
        final String reference;
        Movement(long id, String sku, String type, long warehouseId, int quantity, String reference) {
            this.id = id; this.sku = sku; this.type = type; this.warehouseId = warehouseId;
            this.quantity = quantity; this.reference = reference;
        }
        public long id() { return id; }
        public String sku() { return sku; }
        public String type() { return type; }
        public long warehouseId() { return warehouseId; }
        public int quantity() { return quantity; }
        public String reference() { return reference; }
    }

    public static final class VoucherLine {
        final String account;
        final BigDecimal debit;
        final BigDecimal credit;
        final String summary;
        VoucherLine(String account, BigDecimal debit, BigDecimal credit, String summary) {
            this.account = account; this.debit = debit; this.credit = credit; this.summary = summary;
        }
        public String account() { return account; }
        public BigDecimal debit() { return debit; }
        public BigDecimal credit() { return credit; }
        public String summary() { return summary; }
    }

    public static final class Voucher {
        final long id;
        final String number;
        final String date;
        final String status;
        final long warehouseId;
        final String sourceRef;
        final List<VoucherLine> lines;
        Voucher(long id, String number, String date, String status, long warehouseId, String sourceRef,
                List<VoucherLine> lines) {
            this.id = id; this.number = number; this.date = date; this.status = status;
            this.warehouseId = warehouseId; this.sourceRef = sourceRef; this.lines = List.copyOf(lines);
        }
        public long id() { return id; }
        public String number() { return number; }
        public String date() { return date; }
        public String status() { return status; }
        public long warehouseId() { return warehouseId; }
        public String sourceRef() { return sourceRef; }
        public List<VoucherLine> lines() { return lines; }
        public BigDecimal debitTotal() {
            return lines.stream().map(VoucherLine::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        public BigDecimal creditTotal() {
            return lines.stream().map(VoucherLine::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    public static final class Flow {
        final long id;
        final String account;
        final String reference;
        final BigDecimal amount;
        final String description;
        Flow(long id, String account, String reference, BigDecimal amount, String description) {
            this.id = id; this.account = account; this.reference = reference; this.amount = amount;
            this.description = description;
        }
        public long id() { return id; }
        public String account() { return account; }
        public String reference() { return reference; }
        public BigDecimal amount() { return amount; }
        public String description() { return description; }
    }

    public static final class Prepayment {
        final long id;
        final String party;
        final String type;
        final BigDecimal amount;
        final BigDecimal unused;
        Prepayment(long id, String party, String type, BigDecimal amount, BigDecimal unused) {
            this.id = id; this.party = party; this.type = type; this.amount = amount; this.unused = unused;
        }
        public long id() { return id; }
        public String party() { return party; }
        public String type() { return type; }
        public BigDecimal amount() { return amount; }
        public BigDecimal unused() { return unused; }
    }

    public static final class Transfer {
        final long id;
        final String sku;
        final long source;
        final long target;
        final int quantity;
        int arrived;
        Transfer(long id, String sku, long source, long target, int quantity, int arrived) {
            this.id = id; this.sku = sku; this.source = source; this.target = target;
            this.quantity = quantity; this.arrived = arrived;
        }
        public long id() { return id; }
        public String sku() { return sku; }
        public long source() { return source; }
        public long target() { return target; }
        public int quantity() { return quantity; }
        public int arrived() { return arrived; }
        public int inTransit() { return quantity - arrived; }
    }

    public static final String[] SKU = {"SKU-01", "SKU-02", "SKU-03", "SKU-04", "SKU-05", "SKU-06", "SKU-07", "SKU-08"};
    public static final String[] GOODS = {"折叠周转箱", "缓冲蜂窝纸", "晨雾保温杯", "便携打包机",
            "防潮收纳袋", "原木展示架", "捆扎带", "标签纸卷"};
    public static final String[] SUPPLIERS = {"北屿物料", "澄禾包装", "栖湾器具"};
    public static final String[] CUSTOMERS = {"云岫零售", "谷雨集市", "青麓工坊"};
    public static final String[] WAREHOUSES = {"A · 星港主仓", "B · 云桥分仓"};
    public static final int[] LEAD_DAYS = {7, 12, 5};
    public static final double[] LEAD_SIGMA = {1.5, 2.5, 1.0};
    public static final int[] MOQ = {10, 20, 5};
    public static final int[] PACK = {5, 10, 1};

    public static final String ACCOUNT = "DEMO · 经营账户";
    public static final BigDecimal OPENING = new BigDecimal("200000.00");

    private final List<Order> orders = new ArrayList<>();
    private final List<Stock> stock = new ArrayList<>();
    private final List<OpenItem> openItems = new ArrayList<>();
    private final List<Movement> movements = new ArrayList<>();
    private final List<Flow> flows = new ArrayList<>();
    private final List<Voucher> vouchers = new ArrayList<>();
    private final List<Transfer> transfers = new ArrayList<>();
    private final List<Prepayment> prepayments = new ArrayList<>();
    private long sequence = 1000;

    public SyntheticWorld() {
        for (long wh = 1; wh <= 2; wh++) {
            for (int i = 0; i < SKU.length; i++) {
                int onHand = i == 0 ? (wh == 1 ? 300 : 3)
                        : 20 + (i * 17 + (int) wh * 9) % 65;
                stock.add(new Stock(SKU[i], GOODS[i], wh, onHand,
                        i % 3, i % 4, i % 5 == 0 ? 2 : 0, i == 7 ? 3 : 0, i == 2 ? 8 : 0,
                        money(12 + i * 7)));
            }
        }
        int day = 3;
        for (int i = 0; i < 8; i++) {
            orders.add(new Order(++sequence, "DEMO-PO-" + (100 + i), true,
                    SUPPLIERS[i % 3], (i % 2) + 1,
                    i % 4 == 0 ? Status.REVIEW : i % 4 == 1 ? Status.APPROVED : Status.PARTIAL,
                    "2026-11-" + String.format("%02d", day),
                    List.of(new Line(SKU[i], 20 + i * 5, money(18 + i * 4), i % 4 == 2 ? 6 : 0))));
        }
        for (int i = 0; i < 8; i++) {
            orders.add(new Order(++sequence, "DEMO-SO-" + (100 + i), false,
                    CUSTOMERS[i % 3], (i % 2) + 1,
                    i % 4 == 0 ? Status.REVIEW : i % 4 == 1 ? Status.APPROVED : Status.DONE,
                    "2026-11-" + String.format("%02d", day + 1),
                    List.of(new Line(SKU[(i + 2) % SKU.length], 10 + i * 3, money(40 + i * 6),
                            i % 4 == 2 ? 10 : i % 4 == 3 ? 10 + i * 3 : 0))));
        }
        openItems.add(new OpenItem(++sequence, CUSTOMERS[0], true, money(12400), money(8400), "2026-09-25"));
        openItems.add(new OpenItem(++sequence, CUSTOMERS[1], true, money(18400), money(18400), "2026-10-28"));
        openItems.add(new OpenItem(++sequence, SUPPLIERS[0], false, money(9800), money(9800), "2026-10-15"));
        openItems.add(new OpenItem(++sequence, SUPPLIERS[1], false, money(15260), money(6260), "2026-08-30"));
        flows.add(new Flow(++sequence, ACCOUNT, "DEMO-AR-1001", money(4000), "客户收款"));
        flows.add(new Flow(++sequence, ACCOUNT, "DEMO-AP-1003", money(-9000), "供应商付款"));
        prepayments.add(new Prepayment(++sequence, CUSTOMERS[2], "预收款", money(3500), money(2300)));
        prepayments.add(new Prepayment(++sequence, SUPPLIERS[2], "预付款", money(7000), money(3200)));
        vouchers.add(new Voucher(++sequence, "VCH-2026-001", "2026-11-05", "POSTED", 1, "DEMO-PO-100",
                List.of(new VoucherLine("1401 库存商品", money(720), BigDecimal.ZERO, "采购入库"),
                        new VoucherLine("2202 应付账款", BigDecimal.ZERO, money(720), "采购入库"))));
        vouchers.add(new Voucher(++sequence, "VCH-2026-002", "2026-11-06", "POSTED", 2, "DEMO-SO-101",
                List.of(new VoucherLine("1122 应收账款", money(520), BigDecimal.ZERO, "销售出库"),
                        new VoucherLine("6001 主营业务收入", BigDecimal.ZERO, money(520), "销售出库"))));
        vouchers.add(new Voucher(++sequence, "VCH-2026-003", "2026-11-07", "POSTED", 1, "DEMO-AR-1001",
                List.of(new VoucherLine("1001 库存现金", money(400), BigDecimal.ZERO, "客户收款"),
                        new VoucherLine("1122 应收账款", BigDecimal.ZERO, money(400), "客户收款"))));
        vouchers.add(new Voucher(++sequence, "VCH-2026-004", "2026-11-08", "REVERSED", 2, "DEMO-SO-102",
                List.of(new VoucherLine("1122 应收账款", money(300), BigDecimal.ZERO, "销售冲正"),
                        new VoucherLine("6001 主营业务收入", BigDecimal.ZERO, money(300), "销售冲正"))));
        movements.add(new Movement(++sequence, SKU[0], "采购入库", 1, 40, "DEMO-PO-100"));
        movements.add(new Movement(++sequence, SKU[1], "销售出库", 1, -12, "DEMO-SO-101"));
        movements.add(new Movement(++sequence, SKU[2], "采购入库", 2, 25, "DEMO-PO-102"));
        movements.add(new Movement(++sequence, SKU[0], "调拨出库", 1, -5, "DEMO-TR-103"));
    }

    public List<Order> orders() { return List.copyOf(orders); }
    public List<Stock> stock() { return stock; }
    public List<OpenItem> openItems() { return List.copyOf(openItems); }
    public List<Movement> movements() { return List.copyOf(movements); }
    public List<Flow> flows() { return List.copyOf(flows); }
    public List<Transfer> transfers() { return List.copyOf(transfers); }
    public List<Prepayment> prepayments() { return List.copyOf(prepayments); }
    public List<Voucher> vouchers() { return List.copyOf(vouchers); }
    public String warehouseName(long id) { return id >= 1 && id <= 2 ? WAREHOUSES[(int) id - 1] : "未知仓"; }
    public String skuName(String sku) {
        for (int i = 0; i < SKU.length; i++) if (SKU[i].equals(sku)) return GOODS[i];
        return sku;
    }
    public Stock stockAt(String sku, long warehouseId) {
        return stock.stream().filter(s -> s.sku.equals(sku) && s.warehouseId == warehouseId)
                .findFirst().orElseThrow(() -> new IllegalStateException("库存行不存在：" + sku + "@" + warehouseId));
    }
    public Order order(long id) {
        return orders.stream().filter(o -> o.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("订单不存在：" + id));
    }
    public OpenItem openItem(long id) {
        return openItems.stream().filter(i -> i.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("往来单据不存在：" + id));
    }
    public BigDecimal accountBalance() {
        return flows.stream().map(Flow::amount).reduce(OPENING, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    // ---------- 闭环操作 ----------

    public Order approve(long orderId) {
        var order = order(orderId);
        if (order.status != Status.REVIEW) throw new IllegalStateException("只有待审核单据可以审核。");
        order.status = Status.APPROVED;
        return order;
    }

    public synchronized void receive(long orderId, int lineIndex, int quantity) {
        var order = order(orderId);
        if (!order.purchase) throw new IllegalArgumentException("不是采购订单。");
        if (order.status != Status.APPROVED && order.status != Status.PARTIAL) {
            throw new IllegalStateException("订单状态不允许收货：" + order.status.label);
        }
        if (lineIndex < 0 || lineIndex >= order.lines.size()) throw new IllegalArgumentException("明细行无效。");
        var line = order.lines.get(lineIndex);
        if (quantity <= 0 || quantity > line.remaining()) throw new IllegalArgumentException("收货数量不合法。");
        line.fulfilled += quantity;
        var target = stockAt(line.sku, order.warehouseId);
        target.onHand += quantity;
        movements.add(new Movement(++sequence, line.sku, "采购入库", order.warehouseId, quantity, order.number));
        BigDecimal amount = line.price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        var payable = openItems.stream().filter(item -> !item.receivable
                && item.party.equals(order.party)).findFirst().orElse(null);
        if (payable == null) {
            openItems.add(new OpenItem(++sequence, order.party, false, amount, amount, order.date));
        } else {
            var merged = new OpenItem(payable.id, payable.party, false, payable.original.add(amount),
                    payable.remaining.add(amount), payable.date);
            openItems.set(openItems.indexOf(payable), merged);
        }
        order.status = order.completed() >= order.planned() ? Status.DONE : Status.PARTIAL;
    }

    public synchronized void ship(long orderId, int lineIndex, int quantity) {
        var order = order(orderId);
        if (order.purchase) throw new IllegalArgumentException("不是销售订单。");
        if (order.status != Status.APPROVED && order.status != Status.PARTIAL) {
            throw new IllegalStateException("订单状态不允许出库：" + order.status.label);
        }
        if (lineIndex < 0 || lineIndex >= order.lines.size()) throw new IllegalArgumentException("明细行无效。");
        var line = order.lines.get(lineIndex);
        if (quantity <= 0 || quantity > line.remaining()) throw new IllegalArgumentException("出库数量不合法。");
        var source = stockAt(line.sku, order.warehouseId);
        if (source.onHand < quantity) throw new IllegalStateException("可用库存不足。");
        source.onHand -= quantity;
        line.fulfilled += quantity;
        movements.add(new Movement(++sequence, line.sku, "销售出库", order.warehouseId, -quantity, order.number));
        BigDecimal amount = line.price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        openItems.add(new OpenItem(++sequence, order.party, true, amount, amount, order.date));
        order.status = order.completed() >= order.planned() ? Status.DONE : Status.PARTIAL;
    }

    public synchronized void settle(long openItemId, BigDecimal amount) {
        var item = openItem(openItemId);
        if (amount == null || amount.signum() <= 0 || amount.compareTo(item.remaining) > 0) {
            throw new IllegalArgumentException("核销金额必须大于零且不超过未结金额。");
        }
        BigDecimal scaled = amount.setScale(2, RoundingMode.UNNECESSARY);
        item.remaining = item.remaining.subtract(scaled).setScale(2, RoundingMode.HALF_UP);
        flows.add(new Flow(++sequence, ACCOUNT, "OPEN-" + item.id, item.receivable ? scaled : scaled.negate(),
                item.receivable ? "客户收款核销" : "供应商付款核销"));
    }

    public synchronized Transfer transfer(String sku, long sourceId, long targetId, int quantity) {
        if (sourceId == targetId) throw new IllegalArgumentException("来源仓与目标仓不能相同。");
        if (quantity <= 0) throw new IllegalArgumentException("调拨数量必须大于零。");
        var source = stockAt(sku, sourceId);
        if (source.onHand < quantity) throw new IllegalStateException("来源仓可用库存不足。");
        source.onHand -= quantity;
        var target = stockAt(sku, targetId);
        target.inTransit += quantity;
        var transfer = new Transfer(++sequence, sku, sourceId, targetId, quantity, 0);
        transfers.add(transfer);
        movements.add(new Movement(++sequence, sku, "调拨出库", sourceId, -quantity, "TRF-" + transfer.id));
        return transfer;
    }

    public synchronized void arrive(long transferId, int quantity) {
        var transfer = transfers.stream().filter(t -> t.id == transferId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("调拨单不存在。"));
        if (quantity <= 0 || quantity > transfer.inTransit()) throw new IllegalArgumentException("到货数量不合法。");
        transfer.arrived += quantity;
        stockAt(transfer.sku, transfer.target).inTransit -= quantity;
        stockAt(transfer.sku, transfer.target).onHand += quantity;
        movements.add(new Movement(++sequence, transfer.sku, "调拨入库", transfer.target, quantity, "TRF-" + transfer.id));
    }

    // ---------- 需求历史（确定性，仅契约演示） ----------

    public int[] demand(String sku, long warehouseId, int days) {
        int skuIndex = List.of(SKU).indexOf(sku);
        long seed = skuIndex * 97L + warehouseId * 7919L + 20261111L;
        int[] series = new int[days];
        double base = 4 + (skuIndex % 4) * 1.5 + (warehouseId == 1 ? 2 : 0);
        for (int d = 0; d < days; d++) {
            long next = splitmix(seed + d * 131L);
            double u = ((next >>> 11) & ((1L << 53) - 1)) / (double) (1L << 53);
            double seasonal = 1 + 0.25 * Math.sin(2 * Math.PI * d / 60.0);
            double weekly = d % 7 == 5 ? 1.4 : d % 7 == 6 ? 0.6 : 1.0;
            series[d] = (int) Math.max(0, Math.round(base * seasonal * weekly * (0.6 + 0.8 * u)));
        }
        return series;
    }

    private static long splitmix(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static BigDecimal money(long amount) { return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP); }
}
