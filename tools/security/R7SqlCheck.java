import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Supplemental, conservative JDBC query-text check over attributed Java source.
 *
 * <p>Layer position (G0V2-14): this is the semantic, whole-source "proven
 * constant" layer. A JDBC query-text argument is accepted only when every
 * possible producer traces to literals, compile-time constants, private
 * literal-only helper returns, numeric sanitizers, constant format/join
 * compositions, or local builders whose complete mutation history is in the
 * scanned source. Anything else is REVIEW (exit 2); there is no allowlist and
 * no suppression mechanism.
 */
public class R7SqlCheck {
    record Value(ExpressionTree expression, TreePath path) {}
    record Sink(Value value, String file, long line) {}
    final Map<Element,List<Value>> writes = new HashMap<>();
    final Map<Element,List<Value>> returns = new HashMap<>();
    final Map<Element,List<Value>> actuals = new HashMap<>();
    /** Builder-only mutation history: append operands (proven via proven()) or null (escaped/unknown). */
    final Map<Element,List<Value>> mutations = new HashMap<>();
    /** Values proven constant-by-construction (e.g. elements of a constant string split / List.of literals). */
    final Map<Element,List<Value>> derived = new HashMap<>();
    final List<Sink> sinks = new ArrayList<>();
    Trees trees;
    Types types;
    Elements elements;

    /** Pure numeric/boolean normalizers: output cannot carry SQL syntax. */
    static final Set<String> SANITIZERS = Set.of(
            "java.lang.Integer.parseInt", "java.lang.Integer.valueOf",
            "java.lang.Long.parseLong", "java.lang.Long.valueOf",
            "java.lang.Short.parseShort", "java.lang.Short.valueOf",
            "java.lang.Byte.parseByte", "java.lang.Byte.valueOf",
            "java.lang.Boolean.parseBoolean",
            "java.lang.Double.parseDouble", "java.lang.Double.valueOf",
            "java.lang.Float.parseFloat", "java.lang.Float.valueOf",
            "java.math.BigDecimal.valueOf", "java.math.BigInteger.valueOf",
            "java.util.UUID.fromString");
    static final Set<String> NUMERIC_OWNERS = Set.of("java.math.BigDecimal", "java.math.BigInteger");
    static final Set<String> BUILDERS = Set.of("java.lang.StringBuilder", "java.lang.StringBuffer");
    static final Set<String> BUILDER_READONLY = Set.of("toString", "length", "charAt", "substring",
            "indexOf", "lastIndexOf", "isEmpty", "chars", "codePoints", "capacity", "compareTo");

    static void add(Map<Element,List<Value>> map, Element key, Value value) {
        if (key != null) map.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
    }

    static void addDerived(Map<Element,List<Value>> map, Element key, List<Value> value) {
        if (key != null) map.put(key, value);
    }

    static String owner(Element element) {
        Element enclosing = element == null ? null : element.getEnclosingElement();
        if (enclosing instanceof TypeElement type) return type.getQualifiedName().toString();
        return enclosing == null ? "" : enclosing.toString();
    }

    boolean isBuilderType(TypeMirror type) {
        for (String name : BUILDERS) {
            TypeElement element = elements.getTypeElement(name);
            if (element != null && types.isSubtype(type, element.asType())) return true;
        }
        return false;
    }

    void read(JavacTask task, CompilationUnitTree unit, Path root) {
        if (trees == null) trees = Trees.instance(task);
        if (types == null) types = task.getTypes();
        if (elements == null) elements = task.getElements();
        new TreePathScanner<Void,ExecutableElement>() {
            Value value(ExpressionTree tree) { return new Value(tree, new TreePath(getCurrentPath(), tree)); }
            Element element(Tree tree) { return trees.getElement(new TreePath(getCurrentPath(), tree)); }
            void guardAlias(Element target, ExpressionTree source) {
                if (!(target instanceof VariableElement tv) || !isBuilderType(tv.asType())) return;
                Element origin = trees.getElement(new TreePath(getCurrentPath(), source));
                if (origin instanceof VariableElement ov && isBuilderType(ov.asType()))
                    add(mutations, origin, new Value(null, getCurrentPath()));
            }
            @Override public Void visitMethod(MethodTree tree, ExecutableElement ignored) {
                return super.visitMethod(tree, (ExecutableElement) trees.getElement(getCurrentPath()));
            }
            @Override public Void visitVariable(VariableTree tree, ExecutableElement owner) {
                Element variable = trees.getElement(getCurrentPath());
                if (tree.getInitializer() != null) {
                    add(writes, variable, value(tree.getInitializer()));
                    guardAlias(variable, tree.getInitializer());
                }
                return super.visitVariable(tree, owner);
            }
            @Override public Void visitAssignment(AssignmentTree tree, ExecutableElement owner) {
                add(writes, element(tree.getVariable()), value(tree.getExpression()));
                guardAlias(element(tree.getVariable()), tree.getExpression());
                return super.visitAssignment(tree, owner);
            }
            @Override public Void visitCompoundAssignment(CompoundAssignmentTree tree, ExecutableElement owner) {
                // A mutated query accumulator is not a proven literal.
                add(writes, element(tree.getVariable()), new Value(null, getCurrentPath()));
                return super.visitCompoundAssignment(tree, owner);
            }
            @Override public Void visitReturn(ReturnTree tree, ExecutableElement owner) {
                if (tree.getExpression() != null) {
                    add(returns, owner, value(tree.getExpression()));
                    // Returning a builder reference lets callers mutate it out of view.
                    Element origin = element(tree.getExpression());
                    if (origin instanceof VariableElement ov && isBuilderType(ov.asType()))
                        add(mutations, origin, new Value(null, getCurrentPath()));
                }
                return super.visitReturn(tree, owner);
            }
            /**
             * Elements of String.split() are always substrings of the receiver, so a
             * proven-constant receiver yields proven-constant loop elements. The
             * delimiter is irrelevant to element provenance. List.of/Set.of/asList
             * over proven arguments likewise yields proven elements.
             */
            @Override public Void visitEnhancedForLoop(EnhancedForLoopTree tree, ExecutableElement owner) {
                if (tree.getExpression() instanceof MethodInvocationTree call
                        && trees.getElement(new TreePath(getCurrentPath(), call)) instanceof ExecutableElement method
                        && call.getMethodSelect() instanceof MemberSelectTree select) {
                    String type = owner(method);
                    String name = method.getSimpleName().toString();
                    Element variable = trees.getElement(new TreePath(getCurrentPath(), tree.getVariable()));
                    if (type.equals("java.lang.String") && name.equals("split")) {
                        addDerived(derived, variable, List.of(new Value(select.getExpression(),
                                new TreePath(new TreePath(getCurrentPath(), call), select.getExpression()))));
                    } else if ((type.equals("java.util.List") || type.equals("java.util.Set")) && name.equals("of")
                            || type.equals("java.util.Arrays") && name.equals("asList")) {
                        var args = call.getArguments();
                        if (!args.isEmpty()) addDerived(derived, variable, args.stream()
                                .map(arg -> new Value(arg,
                                        new TreePath(new TreePath(getCurrentPath(), call), arg))).toList());
                    }
                }
                return super.visitEnhancedForLoop(tree, owner);
            }
            @Override public Void visitMethodInvocation(MethodInvocationTree tree, ExecutableElement owner) {
                if (trees.getElement(getCurrentPath()) instanceof ExecutableElement method) {
                    var args = tree.getArguments();
                    for (int i = 0; i < Math.min(args.size(), method.getParameters().size()); i++)
                        add(actuals, method.getParameters().get(i), value(args.get(i)));
                    var types0 = task.getTypes();
                    var elements0 = task.getElements();
                    String name = method.getSimpleName().toString();
                    String ownerName = owner(method);
                    var receiver = method.getEnclosingElement().asType();
                    var connection = elements0.getTypeElement("java.sql.Connection").asType();
                    var statement = elements0.getTypeElement("java.sql.Statement").asType();
                    boolean jdbc = (types0.isSubtype(receiver, connection) && Set.of("prepareStatement", "prepareCall").contains(name))
                            || (types0.isSubtype(receiver, statement) && Set.of("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "addBatch").contains(name));
                    if (jdbc && !args.isEmpty()) {
                        long offset = trees.getSourcePositions().getStartPosition(unit, tree);
                        sinks.add(new Sink(value(args.getFirst()),
                                root.relativize(Path.of(unit.getSourceFile().toUri())).toString(),
                                unit.getLineMap().getLineNumber(offset)));
                    }
                    // Builder mutation tracking: every in-source append must be proven later.
                    if (BUILDERS.contains(ownerName) && tree.getMethodSelect() instanceof MemberSelectTree select) {
                        Element receiverElement = trees.getElement(new TreePath(getCurrentPath(), select.getExpression()));
                        if (receiverElement instanceof VariableElement receiverVariable) {
                            if (name.equals("append") || name.equals("insert")) {
                                int from = name.equals("insert") ? 1 : 0;
                                for (int i = from; i < args.size(); i++)
                                    add(mutations, receiverVariable, value(args.get(i)));
                            } else if (!BUILDER_READONLY.contains(name)) {
                                add(mutations, receiverVariable, new Value(null, getCurrentPath()));
                            }
                        }
                    }
                    // A builder passed as an argument may be mutated by the callee.
                    for (ExpressionTree arg : args) {
                        Element argElement = trees.getElement(new TreePath(getCurrentPath(), arg));
                        if (argElement instanceof VariableElement argVariable && isBuilderType(argVariable.asType()))
                            add(mutations, argVariable, new Value(null, getCurrentPath()));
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
                case NewClassTree created -> newClassProven(created, value, bindings, active, depth);
                case MethodInvocationTree call -> {
                    Element el = trees.getElement(value.path);
                    if (!(el instanceof ExecutableElement m)) yield false;
                    // 1) Pure numeric/boolean normalizers: output cannot carry SQL syntax.
                    if (SANITIZERS.contains(owner(m) + "." + m.getSimpleName())) yield true;
                    // 2) Constant format/join composition: every operand proven constant.
                    if (owner(m).equals("java.lang.String")
                            && (m.getSimpleName().contentEquals("format") || m.getSimpleName().contentEquals("join"))) {
                        yield call.getArguments().stream().allMatch(arg ->
                                proven(new Value(arg, new TreePath(value.path, arg)), bindings, active, depth + 1));
                    }
                    // 3) Local builder whose complete mutation history is proven.
                    if (BUILDERS.contains(owner(m)) && m.getSimpleName().contentEquals("toString")) {
                        yield builderProven(receiver(call, value.path), bindings, active, depth + 1);
                    }
                    if (!returns.containsKey(m)) yield false;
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

    Value receiver(MethodInvocationTree call, TreePath invocationPath) {
        if (!(call.getMethodSelect() instanceof MemberSelectTree select)) return new Value(null, invocationPath);
        return new Value(select.getExpression(), new TreePath(invocationPath, select.getExpression()));
    }

    boolean newClassProven(NewClassTree created, Value value, Map<Element,Value> bindings, Set<Tree> active, int depth) {
        Element element = trees.getElement(value.path);
        if (!(element instanceof ExecutableElement constructor)) return false;
        String typeName = owner(constructor);
        // Numeric constructors are normalizing: result is numeric or throws.
        if (NUMERIC_OWNERS.contains(typeName)) return true;
        if (BUILDERS.contains(typeName) || typeName.equals("java.lang.String"))
            return created.getArguments().stream().allMatch(arg ->
                    proven(new Value(arg, new TreePath(value.path, arg)), bindings, active, depth + 1));
        return false;
    }

    /** A builder value is proven only when init + every recorded append is proven and it never escaped. */
    boolean builderProven(Value value, Map<Element,Value> bindings, Set<Tree> active, int depth) {
        if (value.expression == null || depth > 48 || !active.add(value.expression)) return false;
        try {
            ExpressionTree tree = value.expression;
            if (tree instanceof MethodInvocationTree call) {
                Element el = trees.getElement(value.path);
                if (!(el instanceof ExecutableElement m)) return false;
                String builderOwner = owner(m);
                if (!BUILDERS.contains(builderOwner)) return false;
                String name = m.getSimpleName().toString();
                if (name.equals("toString"))
                    return builderProven(receiver(call, value.path), bindings, active, depth + 1);
                if (!name.equals("append") && !name.equals("insert")) return false;
                int from = name.equals("insert") ? 1 : 0;
                for (int i = from; i < call.getArguments().size(); i++)
                    if (!proven(new Value(call.getArguments().get(i),
                            new TreePath(value.path, call.getArguments().get(i))), bindings, active, depth + 1))
                        return false;
                return builderProven(receiver(call, value.path), bindings, active, depth + 1);
            }
            if (tree instanceof NewClassTree created) {
                Element el = trees.getElement(value.path);
                if (!(el instanceof ExecutableElement ctor) || !BUILDERS.contains(owner(ctor))) return false;
                return created.getArguments().stream().allMatch(arg ->
                        proven(new Value(arg, new TreePath(value.path, arg)), bindings, active, depth + 1));
            }
            if (tree instanceof IdentifierTree || tree instanceof MemberSelectTree) {
                Element el = trees.getElement(value.path);
                if (!(el instanceof VariableElement variable) || !isBuilderType(variable.asType())) return false;
                // Fields/arrays can be mutated through unseen aliases; only locals and
                // private-method parameters with complete in-source call sites qualify.
                if (variable.getKind().isField()) return false;
                List<Value> origins;
                if (variable.getKind() == ElementKind.PARAMETER) {
                    if (!(variable.getEnclosingElement() instanceof ExecutableElement m)
                            || !m.getModifiers().contains(Modifier.PRIVATE)) return false;
                    origins = new ArrayList<>(actuals.getOrDefault(el, List.of()));
                    origins.addAll(writes.getOrDefault(el, List.of()));
                } else {
                    origins = writes.get(el);
                }
                return origins != null && !origins.isEmpty()
                        && origins.stream().allMatch(v -> builderProven(v, bindings, active, depth + 1))
                        && mutations.getOrDefault(el, List.of()).stream()
                                .allMatch(v -> proven(v, bindings, active, depth + 1));
            }
            return false;
        } finally { active.remove(value.expression); }
    }

    boolean symbol(Value value, Map<Element,Value> bindings, Set<Tree> active, int depth) {
        Element el = trees.getElement(value.path);
        if (!(el instanceof VariableElement variable)) return false;
        if (variable.getConstantValue() != null) return true;
        if (derived.containsKey(el)) {
            List<Value> elements = derived.get(el);
            return elements != null && !elements.isEmpty()
                    && elements.stream().allMatch(v -> proven(v, bindings, active, depth + 1));
        }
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
            check.types = task.getTypes();
            check.elements = task.getElements();
            units.forEach(unit -> check.read(task, unit, root));
            long flagged = 0;
            for (Sink sink : check.sinks) {
                boolean proven = check.proven(sink.value, Map.of(),
                        Collections.newSetFromMap(new IdentityHashMap<>()), 0);
                System.out.println("SINK " + sink.file + ":" + sink.line + " " +
                        (proven ? "PROVEN" : "REVIEW"));
                if (!proven) {
                    flagged++;
                    System.out.println("REVIEW " + sink.file + ":" + sink.line +
                            " JDBC query text not proven constant");
                }
            }
            System.out.println("R7_SQL_COMPLETE " + files.size() + " " + check.sinks.size() + " " + flagged);
            if (flagged != 0) System.exit(2);
        }
    }
}
