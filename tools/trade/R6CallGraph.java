import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.tools.*;

/**
 * Bounded source audit. The project graph uses attributed Javac symbols, not textual name guesses.
 * Fixture dataflow is deliberately limited to straight-line calls, assignment, returns and concat.
 */
public class R6CallGraph {
    record Method(String key, String file, long line, MethodTree tree) {}
    record Edge(String from, String to, String file, long line, String args, boolean lambda) {}
    final Map<String, Method> methods = new TreeMap<>();
    final Map<String, List<Edge>> outgoing = new HashMap<>();
    final Map<Tree, String> targets = new IdentityHashMap<>();
    int files, unresolved;

    static String key(ExecutableElement method) {
        if (!(method.getEnclosingElement() instanceof TypeElement owner)) return null;
        return owner.getQualifiedName() + "#" + method;
    }

    void extract(Path root, String classpath) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, java.nio.charset.StandardCharsets.UTF_8);
             var walk = Files.walk(root)) {
            var inputs = walk.filter(p -> p.getFileName().toString().endsWith(".java")
                    && Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)).sorted().toList();
            var task = (JavacTask) compiler.getTask(null, manager, diagnostics,
                    List.of("-proc:none", "--release", "21", "-classpath", classpath), null,
                    manager.getJavaFileObjectsFromPaths(inputs));
            var units = new ArrayList<CompilationUnitTree>();
            task.parse().forEach(units::add);
            task.analyze();
            var errors = diagnostics.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR).toList();
            if (!errors.isEmpty()) throw new IOException("Attribution failed: " + errors.subList(0, Math.min(5, errors.size())));
            files = units.size();
            var trees = Trees.instance(task);
            for (var unit : units) {
                String file = root.relativize(Path.of(unit.getSourceFile().toUri())).toString().replace('\\', '/');
                new TreePathScanner<Void, String>() {
                    long line(Tree tree) {
                        long position = trees.getSourcePositions().getStartPosition(unit, tree);
                        return position < 0 ? -1 : unit.getLineMap().getLineNumber(position);
                    }
                    @Override public Void visitMethod(MethodTree tree, String outer) {
                        var element = trees.getElement(getCurrentPath());
                        String id = element instanceof ExecutableElement method ? key(method) : null;
                        if (id != null && line(tree) > 0) methods.put(id, new Method(id, file, line(tree), tree));
                        return super.visitMethod(tree, id);
                    }
                    void record(Tree call, List<? extends ExpressionTree> args, String from) {
                        if (from == null || line(call) < 0) return;
                        var element = trees.getElement(getCurrentPath());
                        String to = element instanceof ExecutableElement method ? key(method) : null;
                        if (to == null) { unresolved++; return; }
                        targets.put(call, to);
                        boolean lambda = false;
                        for (TreePath path = getCurrentPath().getParentPath(); path != null; path = path.getParentPath()) {
                            if (path.getLeaf() instanceof LambdaExpressionTree || path.getLeaf() instanceof MemberReferenceTree) lambda = true;
                            if (path.getLeaf() instanceof MethodTree) break;
                        }
                        outgoing.computeIfAbsent(from, x -> new ArrayList<>()).add(
                                new Edge(from, to, file, line(call), args.toString().replaceAll("\\s+", " "), lambda));
                    }
                    @Override public Void visitMethodInvocation(MethodInvocationTree call, String from) {
                        record(call, call.getArguments(), from);
                        return super.visitMethodInvocation(call, from);
                    }
                    @Override public Void visitNewClass(NewClassTree call, String from) {
                        record(call, call.getArguments(), from);
                        return super.visitNewClass(call, from);
                    }
                    @Override public Void visitMemberReference(MemberReferenceTree call, String from) {
                        record(call, List.of(), from);
                        return super.visitMemberReference(call, from);
                    }
                }.scan(unit, null);
            }
        }
    }

    static boolean source(Edge e) {
        return (e.to.startsWith("javafx.scene.control.") && (e.to.contains("#getText()") || e.to.contains("#getValue()")))
                || e.to.startsWith("javafx.stage.FileChooser#show");
    }
    static boolean sink(Edge e) {
        return e.to.startsWith("java.sql.Connection#prepareStatement") || e.to.startsWith("java.sql.Statement#execute")
                || e.to.startsWith("java.nio.file.Files#move") || e.to.startsWith("java.nio.file.Files#newBufferedWriter")
                || e.to.startsWith("java.nio.file.Files#write");
    }

    void report(Path output) throws IOException {
        var edges = outgoing.values().stream().flatMap(Collection::stream)
                .sorted(Comparator.comparing(Edge::file).thenComparingLong(Edge::line).thenComparing(Edge::to)).toList();
        var internal = edges.stream().filter(e -> methods.containsKey(e.from) && methods.containsKey(e.to)).toList();
        long crossFile = internal.stream().filter(e -> !e.file.equals(methods.get(e.to).file)).count();
        long internalPairs = internal.stream().map(e -> List.of(e.from, e.to)).distinct().count();
        long crossFilePairs = internal.stream().filter(e -> !e.file.equals(methods.get(e.to).file))
                .map(e -> List.of(e.from, e.to)).distinct().count();
        var summary = new ArrayList<String>();
        summary.add("files=" + files + " methods=" + methods.size() + " attributedCallSites=" + edges.size()
                + " internalCallSites=" + internal.size() + " crossFileCallSites=" + crossFile
                + " uniqueInternalEdges=" + internalPairs + " uniqueCrossFileEdges=" + crossFilePairs
                + " unresolvedCallSites=" + unresolved + " candidateSourceSites=" + edges.stream().filter(R6CallGraph::source).count()
                + " candidateSinkSites=" + edges.stream().filter(R6CallGraph::sink).count());
        for (Edge e : edges) {
            if (e.from.contains(".trade.") && (source(e) || sink(e))) {
                summary.add((source(e) ? "SOURCE " : "SINK ") + e.file + ":" + e.line + " " + e.from + " -> " + e.to);
            }
        }
        for (String[] path : List.of(
                new String[]{"TradeActionDialogs#inventoryLedger", "TradeInventoryLedgerRepository#ledger"},
                new String[]{"TradeInventoryLedgerService#exportCsv", "java.nio.file.Files#move"},
                new String[]{"TradeFinancialReportService#costEntriesForDocument", "TradeCostRepository#costEntriesForOperatorDocument"},
                new String[]{"TradeWorkbenchReadService#postedVouchers", "TradeVoucherRepository#findByStatus"},
                new String[]{"TradeInventoryOperationService#movementPreview", "TradeInventoryOperationRepository#visibleMoves"},
                new String[]{"TradeQualityService#detail", "TradeQualityRepository#visibleEvents"},
                new String[]{"TradeReadAccess#<T>read(", "TradeAuthorizationService#requireBound"},
                new String[]{"TradeAuthorizationService#requireCurrentOperator", "SecuritySession#requireCurrent"},
                new String[]{"TradeInventoryAccessService#<T>readStable(", "TradeAuthorizationService#requireUnchangedSession"},
                new String[]{"TradeWorkbenchReadService#fundEntries", "TradeFundLedgerRepository#listEntries"},
                new String[]{"TradeWorkbenchReadService#recentPayables", "TradePayableRepository#listAll"},
                new String[]{"TradeWorkbenchReadService#receivableTotals", "TradeSettlementRepository#receivableTotals"},
                new String[]{"TradeReturnService#searchReturns", "TradeDocumentRepository#searchReturns"},
                new String[]{"TradePayableService#disbursements", "TradePayableRepository#searchDisbursements"},
                new String[]{"TradeWorkbenchReadService#currentOperatorId", "TradeAuthorizationService#currentOperator"})) {
            summary.add("PATH " + path[0] + " -> " + path[1]);
            var trace = trace(path[0], path[1]);
            if (trace.isEmpty()) summary.add("NOT_RESOLVED");
            for (Edge edge : trace) summary.add("  " + edge.file + ":" + edge.line + " " + edge.from + " -> "
                    + edge.to + " arguments=[" + edge.args + "]" + (edge.lambda ? " [lexical lambda]" : ""));
        }
        Files.write(output.resolve("javac-audit.txt"), summary);
        Files.write(output.resolve("internal-call-sites.tsv"), internal.stream()
                .map(e -> e.file + "\t" + e.line + "\t" + e.from + "\t" + e.to).toList());
        System.out.println(summary.getFirst());
    }

    List<Edge> trace(String from, String to) {
        record Hop(String key, List<Edge> path) {}
        var queue = new ArrayDeque<Hop>();
        var visited = new HashSet<String>();
        methods.keySet().stream().filter(key -> key.contains(from)).forEach(key -> queue.add(new Hop(key, List.of())));
        while (!queue.isEmpty()) {
            var hop = queue.removeFirst();
            if (!visited.add(hop.key)) continue;
            for (var edge : outgoing.getOrDefault(hop.key, List.of())) {
                var path = new ArrayList<>(hop.path);
                path.add(edge);
                if (edge.to.contains(to)) return path;
                if (methods.containsKey(edge.to)) queue.add(new Hop(edge.to, path));
            }
        }
        return List.of();
    }

    record Value(List<String> provenance) {
        boolean tainted() { return !provenance.isEmpty(); }
        Value step(String evidence) {
            if (!tainted()) return this;
            var path = new ArrayList<>(provenance); path.add(evidence);
            return new Value(path);
        }
    }
    static final Value CLEAN = new Value(List.of());
    final List<String> hits = new ArrayList<>();
    final Deque<String> fixtureStack = new ArrayDeque<>();

    Value evaluate(Method method, List<Value> arguments, Set<String> guards, int depth) {
        if (depth > 15 || method.tree.getBody() == null) throw new IllegalStateException("Unsupported fixture flow");
        var values = new HashMap<String, Value>();
        for (int i = 0; i < method.tree.getParameters().size(); i++) {
            values.put(method.tree.getParameters().get(i).getName().toString(),
                    arguments.get(i).step(method.file + ":" + method.line + " parameter " + i));
        }
        for (var statement : method.tree.getBody().getStatements()) {
            switch (statement) {
                case VariableTree var -> values.put(var.getName().toString(), value(var.getInitializer(), values, guards, depth, method));
                case ReturnTree result -> { return value(result.getExpression(), values, guards, depth, method)
                        .step(method.file + ":" + method.line + " return " + method.key); }
                case ExpressionStatementTree stmt -> value(stmt.getExpression(), values, guards, depth, method);
                default -> throw new IllegalStateException("Unsupported fixture statement " + statement.getKind());
            }
        }
        return CLEAN;
    }

    Value value(ExpressionTree expr, Map<String, Value> values, Set<String> guards, int depth, Method owner) {
        return switch (expr) {
            case null -> CLEAN;
            case IdentifierTree id -> values.getOrDefault(id.getName().toString(), CLEAN);
            case LiteralTree ignored -> CLEAN;
            case ParenthesizedTree p -> value(p.getExpression(), values, guards, depth, owner);
            case BinaryTree bin -> {
                var left = value(bin.getLeftOperand(), values, guards, depth, owner);
                var right = value(bin.getRightOperand(), values, guards, depth, owner);
                yield left.tainted() ? left.step("expression " + bin.getKind()) : right.step("expression " + bin.getKind());
            }
            case AssignmentTree assign -> {
                var result = value(assign.getExpression(), values, guards, depth, owner);
                values.put(assign.getVariable().toString(), result);
                yield result;
            }
            case MethodInvocationTree call -> {
                String to = Objects.requireNonNull(targets.get(call));
                var args = call.getArguments().stream().map(a -> value(a, values, guards, depth, owner)).toList();
                var edge = outgoing.get(owner.key).stream().filter(e -> e.to.equals(to)).findFirst().orElseThrow();
                String at = edge.file + ":" + edge.line;
                if (to.startsWith("r6probe.ProbeInput#untrusted")) yield new Value(List.of(at + " " + to));
                if (to.startsWith("r6probe.ProbeGate#require")) {
                    guards.add(to.substring(to.indexOf("#") + 8, to.indexOf("(")));
                    yield CLEAN;
                }
                if (to.startsWith("java.sql.Connection#prepareStatement")) {
                    if (args.getFirst().tainted()) hits.add("SQL " + args.getFirst().step(at + " " + to).provenance);
                    yield CLEAN;
                }
                if (to.startsWith("r6probe.ProbeRows#read")) {
                    String required = to.substring(to.indexOf("#") + 5, to.indexOf("("));
                    if (!guards.contains(required)) hits.add(required.toUpperCase(Locale.ROOT) + " "
                            + fixtureStack + " -> " + at + " " + to);
                    yield CLEAN;
                }
                if (methods.containsKey(to)) {
                    fixtureStack.addLast(at + " call " + to);
                    try {
                        yield evaluate(methods.get(to), args.stream().map(v -> v.step(at + " call " + to)).toList(), guards, depth + 1);
                    } finally { fixtureStack.removeLast(); }
                }
                yield CLEAN; // JDBC binding is intentionally not a SQL grammar sink.
            }
            default -> throw new IllegalStateException("Unsupported fixture expression " + expr.getKind());
        };
    }

    static void fixtures(Path root) throws IOException {
        if (Files.exists(root)) throw new IOException("Refusing to overwrite fixture directory");
        Files.createDirectories(root);
        Files.writeString(root.resolve("ProbeController.java"), """
                package r6probe;
                class ProbeController {
                  void sql(java.sql.Connection c) throws Exception { ProbeService.sql(c, ProbeInput.untrusted()); }
                  void binding(java.sql.Connection c) throws Exception { ProbeService.binding(c, ProbeInput.untrusted()); }
                  void session() { ProbeService.session(); }
                  void warehouse() { ProbeService.warehouse(); }
                  void cost() { ProbeService.cost(); }
                  void authorized() { ProbeService.authorized(); }
                }
                """);
        Files.writeString(root.resolve("ProbeService.java"), """
                package r6probe;
                class ProbeService {
                  static String forward(String arg) { return arg; }
                  static void sql(java.sql.Connection c, String raw) throws Exception { ProbeRepository.sql(c, forward(raw)); }
                  static void binding(java.sql.Connection c, String raw) throws Exception { ProbeRepository.binding(c, forward(raw)); }
                  static void session() { ProbeRepository.session(); }
                  static void warehouse() { ProbeGate.requireSession(); ProbeRepository.warehouse(); }
                  static void cost() { ProbeGate.requireSession(); ProbeGate.requireWarehouse(); ProbeRepository.cost(); }
                  static void authorized() {
                    ProbeGate.requireSession(); ProbeGate.requireWarehouse(); ProbeGate.requireCost();
                    ProbeRepository.session(); ProbeRepository.warehouse(); ProbeRepository.cost();
                  }
                }
                """);
        Files.writeString(root.resolve("ProbeRepository.java"), """
                package r6probe;
                class ProbeRepository {
                  static void sql(java.sql.Connection c, String arg) throws Exception { c.prepareStatement("SELECT * FROM demo WHERE label='" + arg + "'"); }
                  static void binding(java.sql.Connection c, String arg) throws Exception {
                    var p = c.prepareStatement("SELECT * FROM demo WHERE label=?"); p.setString(1, arg);
                  }
                  static void session() { ProbeRows.readSession(); }
                  static void warehouse() { ProbeRows.readWarehouse(); }
                  static void cost() { ProbeRows.readCost(); }
                }
                """);
        Files.writeString(root.resolve("ProbeBoundary.java"), """
                package r6probe;
                class ProbeInput { static String untrusted() { return System.getProperty("fixture"); } }
                class ProbeGate {
                  static void requireSession() { if (!Boolean.getBoolean("fixture.session")) throw new SecurityException(); }
                  static void requireWarehouse() { if (!Boolean.getBoolean("fixture.warehouse")) throw new SecurityException(); }
                  static void requireCost() { if (!Boolean.getBoolean("fixture.cost")) throw new SecurityException(); }
                }
                class ProbeRows { static void readSession() {} static void readWarehouse() {} static void readCost() {} }
                """);
    }

    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]).toAbsolutePath();
        var output = Files.createTempDirectory("billing-r6-attribution-");
        System.out.println("auditOutput=" + output);
        var auditor = new R6CallGraph();
        auditor.extract(root, args[1]);
        auditor.report(output);
        var fixture = output.resolve("isolated-fixture");
        fixtures(fixture);
        var probe = new R6CallGraph();
        probe.extract(fixture, ".");
        var results = new ArrayList<String>();
        for (var expected : Map.of("sql", "SQL", "session", "SESSION", "warehouse", "WAREHOUSE", "cost", "COST",
                "binding", "CLEAN", "authorized", "CLEAN").entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            probe.hits.clear();
            Method method = probe.methods.values().stream().filter(m -> m.key.contains("ProbeController#" + expected.getKey() + "("))
                    .findFirst().orElseThrow();
            var argsForProbe = Collections.nCopies(method.tree.getParameters().size(), CLEAN);
            probe.evaluate(method, argsForProbe, new HashSet<>(), 0);
            String actual = probe.hits.isEmpty() ? "CLEAN" : probe.hits.getFirst().split(" ")[0];
            results.add(expected.getKey() + " expected=" + expected.getValue() + " actual=" + actual + " " + probe.hits);
            if (!expected.getValue().equals(actual) || probe.hits.size() > 1) throw new IllegalStateException(results.toString());
        }
        Files.write(output.resolve("fixture-calibration.txt"), results);
        System.out.println(String.join(System.lineSeparator(), results));
    }
}
