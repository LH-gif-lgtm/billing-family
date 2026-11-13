import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.lang.model.element.*;
import javax.tools.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Supplemental, conservative JDBC query-text check over attributed Java source. */
public class R7SqlCheck {
    record Value(ExpressionTree expression, TreePath path) {}
    record Sink(Value value, String file, long line) {}
    final Map<Element,List<Value>> writes = new HashMap<>();
    final Map<Element,List<Value>> returns = new HashMap<>();
    final Map<Element,List<Value>> actuals = new HashMap<>();
    final List<Sink> sinks = new ArrayList<>();
    Trees trees;

    static void add(Map<Element,List<Value>> map, Element key, Value value) {
        if (key != null) map.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
    }

    void read(JavacTask task, CompilationUnitTree unit, Path root) {
        new TreePathScanner<Void,ExecutableElement>() {
            Value value(ExpressionTree tree) { return new Value(tree, new TreePath(getCurrentPath(), tree)); }
            Element element(Tree tree) { return trees.getElement(new TreePath(getCurrentPath(), tree)); }
            @Override public Void visitMethod(MethodTree tree, ExecutableElement ignored) {
                return super.visitMethod(tree, (ExecutableElement) trees.getElement(getCurrentPath()));
            }
            @Override public Void visitVariable(VariableTree tree, ExecutableElement owner) {
                if (tree.getInitializer() != null)
                    add(writes, trees.getElement(getCurrentPath()), value(tree.getInitializer()));
                return super.visitVariable(tree, owner);
            }
            @Override public Void visitAssignment(AssignmentTree tree, ExecutableElement owner) {
                add(writes, element(tree.getVariable()), value(tree.getExpression()));
                return super.visitAssignment(tree, owner);
            }
            @Override public Void visitCompoundAssignment(CompoundAssignmentTree tree, ExecutableElement owner) {
                // A mutated query accumulator is not a proven literal.
                add(writes, element(tree.getVariable()), new Value(null, getCurrentPath()));
                return super.visitCompoundAssignment(tree, owner);
            }
            @Override public Void visitReturn(ReturnTree tree, ExecutableElement owner) {
                if (tree.getExpression() != null) add(returns, owner, value(tree.getExpression()));
                return super.visitReturn(tree, owner);
            }
            @Override public Void visitMethodInvocation(MethodInvocationTree tree, ExecutableElement owner) {
                if (trees.getElement(getCurrentPath()) instanceof ExecutableElement method) {
                    var args = tree.getArguments();
                    for (int i = 0; i < Math.min(args.size(), method.getParameters().size()); i++)
                        add(actuals, method.getParameters().get(i), value(args.get(i)));
                    var types = task.getTypes();
                    var elements = task.getElements();
                    String name = method.getSimpleName().toString();
                    var receiver = method.getEnclosingElement().asType();
                    var connection = elements.getTypeElement("java.sql.Connection").asType();
                    var statement = elements.getTypeElement("java.sql.Statement").asType();
                    boolean jdbc = (types.isSubtype(receiver, connection) && Set.of("prepareStatement", "prepareCall").contains(name))
                            || (types.isSubtype(receiver, statement) && Set.of("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "addBatch").contains(name));
                    if (jdbc && !args.isEmpty()) {
                        long offset = trees.getSourcePositions().getStartPosition(unit, tree);
                        sinks.add(new Sink(value(args.getFirst()),
                                root.relativize(Path.of(unit.getSourceFile().toUri())).toString(),
                                unit.getLineMap().getLineNumber(offset)));
                    }
                }
                return super.visitMethodInvocation(tree, owner);
            }
        }.scan(unit, null);
    }

    boolean proven(Value value, Map<Element,Value> bindings, Set<Tree> active, int depth) {
        if (value.expression == null || depth > 48 || !active.add(value.expression)) return false;
        try {
            ExpressionTree tree = value.expression;
            java.util.function.Function<ExpressionTree,Boolean> child =
                    next -> proven(new Value(next, new TreePath(value.path, next)), bindings, active, depth + 1);
            return switch (tree) {
                case LiteralTree ignored -> true;
                case ParenthesizedTree p -> child.apply(p.getExpression());
                case TypeCastTree cast -> child.apply(cast.getExpression());
                case BinaryTree b when b.getKind() == Tree.Kind.PLUS ->
                        child.apply(b.getLeftOperand()) && child.apply(b.getRightOperand());
                case ConditionalExpressionTree c -> child.apply(c.getTrueExpression()) && child.apply(c.getFalseExpression());
                case SwitchExpressionTree s -> s.getCases().stream().allMatch(c -> {
                    // Expression arms select only their fixed output, not the untrusted selector.
                    if (!(c.getBody() instanceof ExpressionTree arm)) return false;
                    return proven(new Value(arm, new TreePath(new TreePath(value.path, c), arm)), bindings, active, depth + 1);
                });
                case IdentifierTree ignored -> symbol(value, bindings, active, depth);
                case MemberSelectTree ignored -> symbol(value, bindings, active, depth);
                case MethodInvocationTree call -> {
                    Element el = trees.getElement(value.path);
                    if (!(el instanceof ExecutableElement m) || !returns.containsKey(m)) yield false;
                    // A virtual implementation outside this source snapshot must not be assumed safe.
                    var mods = m.getModifiers();
                    if (!mods.contains(Modifier.STATIC) && !mods.contains(Modifier.PRIVATE)
                            && !mods.contains(Modifier.FINAL)
                            && !m.getEnclosingElement().getModifiers().contains(Modifier.FINAL)) yield false;
                    var next = new HashMap<>(bindings);
                    for (int i = 0; i < Math.min(call.getArguments().size(), m.getParameters().size()); i++) {
                        var arg = call.getArguments().get(i);
                        next.put(m.getParameters().get(i), new Value(arg, new TreePath(value.path, arg)));
                    }
                    yield returns.get(m).stream().allMatch(v -> proven(v, next, active, depth + 1));
                }
                default -> false;
            };
        } finally { active.remove(value.expression); }
    }

    boolean symbol(Value value, Map<Element,Value> bindings, Set<Tree> active, int depth) {
        Element el = trees.getElement(value.path);
        if (!(el instanceof VariableElement variable)) return false;
        if (variable.getConstantValue() != null) return true;
        if (bindings.containsKey(el)) return proven(bindings.get(el), bindings, active, depth + 1)
                && writes.getOrDefault(el, List.of()).stream().allMatch(v -> proven(v, bindings, active, depth + 1));
        List<Value> origins = writes.get(el);
        if (variable.getKind() == ElementKind.PARAMETER) {
            // Public/overridable methods may also have callers beyond the scanned source.
            if (!(variable.getEnclosingElement() instanceof ExecutableElement m)
                    || !m.getModifiers().contains(Modifier.PRIVATE)) return false;
            origins = new ArrayList<>(actuals.getOrDefault(el, List.of()));
            origins.addAll(writes.getOrDefault(el, List.of()));
        }
        if (variable.getKind().isField() && !variable.getModifiers().contains(Modifier.FINAL)) return false;
        return origins != null && !origins.isEmpty()
                && origins.stream().allMatch(v -> proven(v, bindings, active, depth + 1));
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath();
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var check = new R7SqlCheck();
        try (var walk = Files.walk(root);
             var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            var files = walk.filter(p -> p.toString().endsWith(".java") && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted().toList();
            if (files.isEmpty()) throw new IllegalArgumentException("No Java source files");
            var task = (JavacTask) compiler.getTask(null, manager, diagnostics,
                    List.of("-proc:none", "--release", "21", "-classpath", args[1]), null,
                    manager.getJavaFileObjectsFromPaths(files));
            var units = new ArrayList<CompilationUnitTree>();
            task.parse().forEach(units::add);
            task.analyze();
            long errors = diagnostics.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR).count();
            if (errors != 0) throw new IllegalStateException("Javac attribution failed; errors=" + errors);
            check.trees = Trees.instance(task);
            units.forEach(unit -> check.read(task, unit, root));
            long flagged = 0;
            for (Sink sink : check.sinks) {
                if (!check.proven(sink.value, Map.of(), Collections.newSetFromMap(new IdentityHashMap<>()), 0)) {
                    flagged++;
                    System.out.println("REVIEW " + sink.file + ":" + sink.line + " JDBC query text not proven constant");
                }
            }
            System.out.println("R7_SQL_COMPLETE " + files.size() + " " + check.sinks.size() + " " + flagged);
            if (flagged != 0) System.exit(2);
        }
    }
}
