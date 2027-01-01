/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package reviewrules;

import com.sun.source.tree.*;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.TreeInfo;
import java.util.*;
import java.util.regex.Pattern;

/// Reads one attributed source file: what each method does, and what each rule would say about it.
final class Extract extends TreePathScanner<Void, Void> {
    private static final Pattern SYNTAX = Pattern.compile("[{}();=\"'<>$\\\\]|/\\*|//|^(public|class|def|import|abstract|return|function|private)\\b.*");
    private static final Pattern READS_INPUT = Pattern.compile("(?i).*(pars|lex|scan|read|json|xml|css|script|interp|decod|expr|node|compil|format|token|builtin|ops).*");
    final CompilationUnitTree unit;
    final SourcePositions places;
    final Types types;
    final String path;
    final Facts out;
    final boolean test;
    private final Map<Symbol, Set<Symbol>> writers = new HashMap<Symbol, Set<Symbol>>();
    private final Set<Symbol> lockedWrites = new HashSet<Symbol>();
    private final List<Object[]> bare = new ArrayList<Object[]>();
    Facts.Method method;
    MethodTree methodTree;
    private final Set<Tree> handScanned = new HashSet<Tree>();
    private final List<Group> groups;
    private final Contracts contracts;

    Extract(CompilationUnitTree unit, SourcePositions places, Types types, String path, Facts out) {
        this.unit = unit;
        this.places = places;
        this.types = types;
        this.path = path;
        this.out = out;
        this.test = path.contains("/test/") || path.endsWith("Test.java");
        this.contracts = new Contracts(this);
        this.groups = List.of(new Order(this), new Text(this), new Work(this), contracts);
    }

    void run() {
        new TreePathScanner<Void, Symbol>() {
            @Override
            public Void visitMethod(MethodTree t, Symbol in) {
                return super.visitMethod(t, symbol(t));
            }

            @Override
            public Void visitAssignment(AssignmentTree t, Symbol in) {
                wrote(symbol(t.getVariable()), in);
                return super.visitAssignment(t, in);
            }

            @Override
            public Void visitUnary(UnaryTree t, Symbol in) {
                wrote(symbol(t.getExpression()), in);
                return super.visitUnary(t, in);
            }

            @Override
            public Void visitCompoundAssignment(CompoundAssignmentTree t, Symbol in) {
                wrote(symbol(t.getVariable()), in);
                return super.visitCompoundAssignment(t, in);
            }

            private void wrote(Symbol field, Symbol in) {
                if (isField(field) && in != null) {
                    writers.computeIfAbsent(field, k -> new HashSet<Symbol>()).add(in);
                }
            }
        }.scan(unit, null);
        scan(unit, null);
        for (Object[] b : bare) {
            if (lockedWrites.contains(b[1])) {
                say("UnlockedAccess", (Tree) b[0], b[1] + " is written under a lock elsewhere, and used here without one");
            }
        }
    }

    // ---- symbols

    static Symbol symbol(Tree t) {
        if (t instanceof MethodInvocationTree m) {
            return TreeInfo.symbol((JCTree) m.getMethodSelect());
        }
        if (t instanceof NewClassTree) {
            return ((JCTree.JCNewClass) t).constructor;
        }
        if (t instanceof MethodTree) {
            return ((JCTree.JCMethodDecl) t).sym;
        }
        if (t instanceof ClassTree) {
            return ((JCTree.JCClassDecl) t).sym;
        }
        if (t instanceof VariableTree) {
            return ((JCTree.JCVariableDecl) t).sym;
        }
        if (t instanceof ParenthesizedTree p) {
            return symbol(p.getExpression());
        }
        if (t instanceof ArrayAccessTree a) {
            return symbol(a.getExpression());
        }
        return t instanceof IdentifierTree || t instanceof MemberSelectTree ? TreeInfo.symbol((JCTree) t) : null;
    }

    String key(Symbol s) {
        if (s != null && !(s instanceof Symbol.VarSymbol) && name(s).matches("addOn(Success|Failure|Complete)Listener")) {
            return "sdk." + name(s) + "()";
        }
        if (!(s instanceof Symbol.MethodSymbol) || s.owner == null || s.type == null) {
            return null;
        }
        StringBuilder b = new StringBuilder(s.owner.getQualifiedName()).append('.').append(s.name).append('(');
        if (s.owner.getQualifiedName().length() == 0) {
            b.insert(0, path + ":" + s.owner.flatName());
        }
        try {
            for (Type p : types.erasure(s.type).getParameterTypes()) {
                b.append(types.erasure(p).tsym.name).append(',');
            }
        } catch (RuntimeException unresolved) {
            b.append('?');
        }
        return b.append(')').toString();
    }

    static boolean isField(Symbol s) {
        return s instanceof Symbol.VarSymbol && s.owner instanceof Symbol.ClassSymbol && (s.flags() & Flags.FINAL) == 0;
    }

    static boolean isAnyField(Symbol s) {
        return s instanceof Symbol.VarSymbol && s.owner instanceof Symbol.ClassSymbol && !"length".equals(s.name.toString())
                && !"this".equals(s.name.toString()) && !"super".equals(s.name.toString());
    }

    static String typeName(Tree t) {
        Type y = t == null ? null : ((JCTree) t).type;
        return y == null || y.tsym == null ? "" : y.tsym.getQualifiedName().toString();
    }

    boolean is(Type t, String name) {
        for (Type a = t; a != null && a.tsym != null; a = a.tsym instanceof Symbol.ClassSymbol c ? c.getSuperclass() : null) {
            if (a.tsym.getQualifiedName().contentEquals(name)) {
                return true;
            }
            if (a.tsym.name.isEmpty() && !(a.tsym instanceof Symbol.ClassSymbol)) {
                return false;
            }
        }
        return false;
    }

    static String name(Symbol s) {
        return s == null ? "" : s.name.toString();
    }

    void say(String rule, Tree at, String what, String... when) {
        long p = places.getStartPosition(unit, at);
        if (p >= 0 && !Main.THIRD_PARTY.contains(path)) {
            out.candidates.add(new Facts.Candidate(rule, path, unit.getLineMap().getLineNumber(p), List.of(when), what));
        }
    }

    static <T extends Tree> List<T> all(Tree in, Class<T> c, boolean nested) {
        List<T> r = new ArrayList<T>();
        new TreeScanner<Void, Void>() {
            @Override
            public Void scan(Tree t, Void v) {
                if (t != null && c.isInstance(t)) {
                    r.add(c.cast(t));
                }
                return !nested && t != in && (t instanceof LambdaExpressionTree || t instanceof ClassTree) ? null : super.scan(t, v);
            }
        }.scan(in, null);
        return r;
    }

    /// The fields that a piece of code writes itself, collections among them, each with the place.
    Map<Symbol, Tree> changes(Tree in) {
        Map<Symbol, Tree> r = new LinkedHashMap<Symbol, Tree>();
        new TreeScanner<Void, Void>() {
            private void put(Tree what, Tree at) {
                Symbol s = symbol(what);
                if (isAnyField(s) || at instanceof MethodInvocationTree && s instanceof Symbol.VarSymbol && (s.flags() & Flags.PARAMETER) != 0) {
                    r.putIfAbsent(s, at);
                }
            }

            @Override
            public Void visitLambdaExpression(LambdaExpressionTree t, Void v) {
                return null;
            }

            @Override
            public Void visitClass(ClassTree t, Void v) {
                return null;
            }

            @Override
            public Void visitAssignment(AssignmentTree t, Void v) {
                put(t.getVariable(), t);
                return super.visitAssignment(t, v);
            }

            @Override
            public Void visitCompoundAssignment(CompoundAssignmentTree t, Void v) {
                put(t.getVariable(), t);
                return super.visitCompoundAssignment(t, v);
            }

            @Override
            public Void visitUnary(UnaryTree t, Void v) {
                if (t.getKind().name().contains("CREMENT")) {
                    put(t.getExpression(), t);
                }
                return super.visitUnary(t, v);
            }

            @Override
            public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
                if (t.getMethodSelect() instanceof MemberSelectTree m && Known.CHANGES.contains(m.getIdentifier().toString())
                        && typeName(m.getExpression()).startsWith("java.util.")) {
                    put(m.getExpression(), t);
                }
                return super.visitMethodInvocation(t, v);
            }
        }.scan(in, null);
        return r;
    }

    boolean writtenElsewhere(Symbol field, Symbol here) {
        for (Symbol w : writers.getOrDefault(field, Set.of())) {
            if (w != here && !w.isConstructor()) {
                return true;
            }
        }
        return false;
    }

    private boolean declaresChecked(Symbol s) {
        if (s instanceof Symbol.MethodSymbol m && m.type != null) {
            for (Type t : m.type.getThrownTypes()) {
                if (!is(t, "java.lang.RuntimeException") && !is(t, "java.lang.Error")) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- facts

    @Override
    public Void visitMethod(MethodTree t, Void v) {
        Facts.Method before = method;
        MethodTree treeBefore = methodTree;
        Symbol.MethodSymbol s = (Symbol.MethodSymbol) symbol(t);
        String k = s == null ? null : key(s);
        if (k != null && t.getBody() == null && !test) {
            contracts.modifying(t);
        }
        if (k == null || t.getBody() == null) {
            return null;
        }
        method = new Facts.Method(k);
        methodTree = t;
        out.methods.add(method);
        try {
            for (Type up : types.closure(s.owner.type)) {
                if (up.tsym != s.owner && up.tsym.members() != null) {
                    for (Symbol o : up.tsym.members().getSymbolsByName(s.name)) {
                        if (o instanceof Symbol.MethodSymbol && s.overrides(o, (Symbol.ClassSymbol) s.owner, types, false)) {
                            method.overrides.add(key(o));
                        }
                    }
                }
            }
        } catch (RuntimeException unresolved) {
            method.flags.add("UNRESOLVED");
        }
        if (!changes(t.getBody()).isEmpty()) {
            method.flags.add("WRITES");
        }
        for (VariableTree p : t.getParameters()) {
            if (p.getName().toString().matches("(?i).*(depth|nest|level|seen|visited|budget|limit|remaining).*")) {
                method.flags.add("COUNTS_DEPTH");
            }
        }
        methodRules(t, s);
        for (Group g : groups) {
            g.method(t, s);
        }
        super.visitMethod(t, v);
        method = before;
        methodTree = treeBefore;
        return null;
    }

    @Override
    public Void visitClass(ClassTree t, Void v) {
        Symbol s = symbol(t);
        if (s instanceof Symbol.ClassSymbol c) {
            for (Group g : groups) {
                g.type(t, c);
            }
        }
        return super.visitClass(t, v);
    }

    @Override
    public Void visitParameterizedType(ParameterizedTypeTree t, Void v) {
        contracts.typeArguments(t);
        return super.visitParameterizedType(t, v);
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree t, Void v) {
        Facts.Method before = method;
        if (before != null) {
            method = new Facts.Method(before.key + "$" + places.getStartPosition(unit, t));
            out.methods.add(method);
        }
        super.visitLambdaExpression(t, v);
        method = before;
        return null;
    }

    @Override
    public Void visitReturn(ReturnTree t, Void v) {
        if (method != null && t.getExpression() != null && t.getExpression().getKind() == Tree.Kind.NULL_LITERAL) {
            method.flags.add("RETURNS_NULL");
        }
        return super.visitReturn(t, v);
    }

    @Override
    public Void visitThrow(ThrowTree t, Void v) {
        if (method != null && typeName(t.getExpression()).matches("java\\.lang\\.(IllegalArgumentException|NumberFormatException|IllegalStateException)")) {
            method.flags.add("ILLEGAL");
        }
        return super.visitThrow(t, v);
    }

    @Override
    public Void visitNewClass(NewClassTree t, Void v) {
        call(t, symbol(t), null, t.getArguments());
        String type = typeName(t);
        if (type.matches("java\\.io\\.(FileOutputStream|FileWriter)") && !test && t.getArguments().size() == 1
                && !t.toString().matches("(?i).*(tmp|temp|part).*") && !methodTreeText().matches("(?is).*(renameTo|ATOMIC_MOVE|\\.move\\().*")
                && hasReader()) {
            say("WritesInPlace", t, "a reader can see the file half written; write beside it and move it there");
        }
        return super.visitNewClass(t, v);
    }

    private boolean whenPresent() {
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree); p = p.getParentPath()) {
            if (p.getLeaf() instanceof IfTree i && i.getCondition().toString().matches("\\(\\w+ != null\\)")) {
                return true;
            }
        }
        return false;
    }

    /// Whether the innermost loop around here hands on a text that it does not change.
    private boolean sameText(List<? extends ExpressionTree> args) {
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree); p = p.getParentPath()) {
            Tree l = p.getLeaf();
            if (!(l instanceof ForLoopTree || l instanceof WhileLoopTree || l instanceof DoWhileLoopTree || l instanceof EnhancedForLoopTree)) {
                continue;
            }
            for (ExpressionTree a : args) {
                Symbol s = symbol(a);
                if (s instanceof Symbol.VarSymbol && "java.lang.String".equals(typeName(a))
                        && all(l, VariableTree.class, true).stream().noneMatch(v -> symbol(v) == s)
                        && all(l, AssignmentTree.class, true).stream().noneMatch(v -> symbol(v.getVariable()) == s)) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    private boolean inLoopBody() {
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree) && !(p.getLeaf() instanceof LambdaExpressionTree); p = p.getParentPath()) {
            if (p.getLeaf() instanceof ThrowTree) {
                return false;
            }
            if (p.getLeaf() instanceof ForLoopTree || p.getLeaf() instanceof WhileLoopTree || p.getLeaf() instanceof DoWhileLoopTree || p.getLeaf() instanceof EnhancedForLoopTree) {
                return true;
            }
        }
        return false;
    }

    private boolean hasReader() {
        return path.startsWith("maven/") || path.startsWith("vm/backend") || path.startsWith("Ports/JavaSE");
    }

    private String methodTreeText() {
        return methodTree == null ? "" : methodTree.toString();
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
        Symbol s = symbol(t);
        ExpressionTree on = t.getMethodSelect() instanceof MemberSelectTree m ? m.getExpression() : null;
        call(t, s, on, t.getArguments());
        callRules(t, s, on);
        return super.visitMethodInvocation(t, v);
    }

    /// Records a call, and looks at the functions handed to it.
    private void call(Tree t, Symbol s, ExpressionTree on, List<? extends ExpressionTree> args) {
        String k = key(s);
        if (method == null || k == null) {
            return;
        }
        method.calls.add(k);
        if (!whenPresent()) {
            method.always.add(k);
        }
        if (Known.isBlocking(k)) {
            method.flags.add("BLOCKS");
        }
        String n = name(s);
        if (n.matches("repaint|revalidate|revalidateLater|revalidateWithAnimationSafety|setShouldCalcPreferredSize|layoutContainer") && !whenPresent()) {
            method.flags.add("REPAINTS");
        }
        if (method != null && args.stream().anyMatch(a -> isAnyField(symbol(a)) && "java.lang.String".equals(typeName(a)))) {
            method.fieldText.add(k);
        }
        if (inLoopBody()) {
            method.inLoop.add(k);
            if (sameText(args)) {
                method.sameText.add(k);
            }
        }
        if (on != null && tells(s, on) || k.matches("com\\.codename1\\.util\\.AsyncResource\\.(complete|error)\\(.*")) {
            method.flags.add("NOTIFIES");
        }
        for (int i = 0; i < args.size(); i++) {
            ExpressionTree a = args.get(i);
            Symbol handed = symbol(a);
            if (handed != null && methodTree != null) {
                int p = 0;
                for (VariableTree own : methodTree.getParameters()) {
                    if (symbol(own) == handed) {
                        method.passes.computeIfAbsent(p, x -> new HashSet<String>()).add(k + "#" + i);
                    }
                    p++;
                }
            }
            if (a instanceof LambdaExpressionTree || a instanceof NewClassTree c && c.getClassBody() != null) {
                usedLater(a, k + "#" + i);
            }
            List<? extends VariableTree> given = a instanceof LambdaExpressionTree l ? l.getParameters() : List.of();
            if (a instanceof NewClassTree c && c.getClassBody() != null) {
                for (Tree m : c.getClassBody().getMembers()) {
                    given = m instanceof MethodTree f && !name(symbol(f)).equals("<init>") ? f.getParameters() : given;
                }
            }
            for (MethodInvocationTree m : given.isEmpty() ? List.<MethodInvocationTree>of() : all(a, MethodInvocationTree.class, true)) {
                for (ExpressionTree x : m.getArguments()) {
                    for (VariableTree g : given) {
                        if (symbol(x) == symbol(g) && key(symbol(m)) != null) {
                            out.answers.computeIfAbsent(key(symbol(m)), q -> new HashSet<String>()).add(k + "#" + i);
                        }
                    }
                }
            }
            if (a instanceof LambdaExpressionTree l) {
                out.handed.put(method.key + "$" + places.getStartPosition(unit, l), k + "#" + i);
                later(l.getBody(), k + "#" + i, t, null);
            } else if (a instanceof NewClassTree c && c.getClassBody() != null) {
                for (Tree m : c.getClassBody().getMembers()) {
                    if (m instanceof MethodTree f && f.getBody() != null && !name(symbol(f)).equals("<init>")) {
                        out.handed.put(key(symbol(f)), k + "#" + i);
                        later(f.getBody(), k + "#" + i, t, symbol(c.getClassBody()));
                    }
                }
            }
        }
    }

    /// A parameter that is called by code handed on is handed on with it.
    private void usedLater(Tree code, String place) {
        int p = 0;
        for (VariableTree own : methodTree == null ? List.<VariableTree>of() : methodTree.getParameters()) {
            for (MethodInvocationTree m : all(code, MethodInvocationTree.class, true)) {
                if (m.getMethodSelect() instanceof MemberSelectTree s && symbol(s.getExpression()) == symbol(own)) {
                    method.passes.computeIfAbsent(p, x -> new HashSet<String>()).add(place);
                }
            }
            p++;
        }
    }

    /// Whether a call runs code that somebody else registered.
    private boolean tells(Symbol s, ExpressionTree on) {
        Type y = ((JCTree) on).type;
        if (y == null || y.tsym == null) {
            return false;
        }
        String type = y.tsym.name.toString();
        if ("EventDispatcher".equals(type) && name(s).startsWith("fire")) {
            return true;
        }
        Symbol r = symbol(on);
        boolean abstractCall = (s.flags() & Flags.ABSTRACT) != 0;
        return abstractCall && Known.LISTENER.matcher(type).matches() && r instanceof Symbol.VarSymbol
                && !type.matches("(Invocation|Exception)Handler");
    }

    // ---- code that runs later

    /// A result arrives later and changes what the object holds, without asking whether it is still wanted.
    private void later(Tree body, String place, Tree at, Symbol closure) {
        if (!(body instanceof BlockTree b)) {
            if (body instanceof AssignmentTree a && isShared(symbol(a.getVariable()), closure)) {
                say("LateWrite", a, "runs later and writes " + symbol(a.getVariable()) + " without checking that it is still wanted", "LATER:" + place);
            }
            return;
        }
        lateBlock(b.getStatements(), place, closure);
    }

    boolean isShared(Symbol f, Symbol closure) {
        return isField(f) && f.owner != closure && writtenElsewhere(f, methodTree == null ? null : symbol(methodTree));
    }

    private void lateBlock(List<? extends StatementTree> ss, String place, Symbol closure) {
        for (StatementTree s : ss) {
            if (s instanceof IfTree i) {
                for (MethodInvocationTree e : all(i.getCondition(), MethodInvocationTree.class, false)) {
                    if ("equals".equals(name(symbol(e))) && e.getArguments().size() == 1 && e.getMethodSelect() instanceof MemberSelectTree m
                            && (isShared(symbol(e.getArguments().get(0)), closure) && symbol(m.getExpression()) instanceof Symbol.VarSymbol v && !isAnyField(v)
                            || isShared(symbol(m.getExpression()), closure) && symbol(e.getArguments().get(0)) instanceof Symbol.VarSymbol w && !isAnyField(w))) {
                        say("ComparedByValue", e, "an equal value can belong to another session or object by now; hold on to the object itself", "LATER:" + place);
                    }
                }
                if (comparesWithNow(i.getCondition())) {
                    return;
                }
                if (i.getThenStatement() instanceof BlockTree t) {
                    lateBlock(t.getStatements(), place, closure);
                }
                continue;
            }
            if (s instanceof TryTree t) {
                lateBlock(t.getBlock().getStatements(), place, closure);
                continue;
            }
            for (Map.Entry<Symbol, Tree> c : changes(s).entrySet()) {
                if (isShared(c.getKey(), closure) && !(c.getValue() instanceof UnaryTree) && !isSwitch(c.getValue())) {
                    say("LateWrite", c.getValue(), "runs later and writes " + c.getKey() + " without checking that it is still wanted", "LATER:" + place);
                    return;
                }
            }
        }
    }

    static boolean isSwitch(Tree t) {
        return t instanceof AssignmentTree a && a.getExpression().getKind() == Tree.Kind.BOOLEAN_LITERAL;
    }

    /// A captured value held against the field it came from, or a question such as isCancelled().
    boolean comparesWithNow(ExpressionTree c) {
        for (BinaryTree b : all(c, BinaryTree.class, false)) {
            if (b.getKind() == Tree.Kind.EQUAL_TO || b.getKind() == Tree.Kind.NOT_EQUAL_TO) {
                Symbol l = symbol(b.getLeftOperand());
                Symbol r = symbol(b.getRightOperand());
                if (l != null && r != null && (isField(l) || isField(r) || l instanceof Symbol.MethodSymbol || r instanceof Symbol.MethodSymbol)) {
                    return true;
                }
            }
        }
        for (MethodInvocationTree m : all(c, MethodInvocationTree.class, false)) {
            if (name(symbol(m)).matches("(?i)is(Cancell?ed|Current|Done|Closed|Stale|On|Active|Disposed|Stopped|Live)|get|getAndSet|compareAndSet")) {
                return true;
            }
        }
        return false;
    }

    // ---- rules about a whole method

    private void methodRules(MethodTree t, Symbol.MethodSymbol s) {
        String n = t.getName().toString();
        for (BlockTree b : all(t.getBody(), BlockTree.class, false)) {
            order(b, s);
        }
        if (!test && path.substring(path.lastIndexOf('/') + 1).matches("(?i).*(pars|lex|json|xml|script|interp|ops|builtin|expr|decod|reader|query).*")
                && !path.startsWith("vm/ByteCodeTranslator") && !n.matches("(walk|collect|visit|scan|find).*")) {
            boolean open = false;
            for (VariableTree p : t.getParameters()) {
                open |= typeName(p).matches("java\\.util\\.(List|Map)|java\\.lang\\.Object");
            }
            for (MethodInvocationTree i : all(t.getBody(), MethodInvocationTree.class, false)) {
                if (symbol(i) == s && (open || t.getParameters().isEmpty())) {
                    say("RecursesUnbounded", i, n + " recurses as deep as its input; count the depth", "RECURSES:" + key(s));
                }
            }
        }
        if (n.matches("set[A-Z].*") && t.getParameters().size() == 1 && is(s.owner.type, "com.codename1.ui.Component") && !test) {
            Map<Symbol, Tree> c = changes(t.getBody());
            if (!c.isEmpty()) {
                Symbol f = c.keySet().iterator().next();
                if (isAnyField(f) && f.owner == s.owner && readByPaint(f)) {
                    say("SetterShowsNothing", c.values().iterator().next(), n + " changes what is drawn or laid out, and nothing repaints", "!REPAINTS:" + key(s));
                }
            }
        }
        if (n.matches("(?i).*(key|identity|signature|fingerprint)") && typeName(t.getReturnType()).equals("java.lang.String")) {
            for (ReturnTree r : all(t.getBody(), ReturnTree.class, false)) {
                int parts = 0;
                for (BinaryTree b : all(r, BinaryTree.class, false)) {
                    for (ExpressionTree o : List.of(b.getLeftOperand(), b.getRightOperand())) {
                        if (b.getKind() == Tree.Kind.PLUS && !(o instanceof LiteralTree) && !(o instanceof BinaryTree)
                                && "java.lang.String".equals(typeName(o))) {
                            parts++;
                        }
                    }
                }
                if (parts > 1 || parts == 1 && r.toString().matches("(?s).*\"[^\"]{1,2}\" \\+ .*")) {
                    say("JoinedKey", r, "two different pairs can join into the same key");
                }
            }
        }
        twice(t, s);
        deadline(t, s);
        consumed(t, s);
        if (n.matches("paint.*|drawBackground.*") && !test) {
            overpaint(t);
        }
        plainFlag(t);
        for (ReturnTree r : all(t.getBody(), ReturnTree.class, false)) {
            if (typeName(t.getReturnType()).equals("java.lang.String") && comparedHere(s) && joins(t, r)) {
                say("JoinedKey", r, "two different states can join into the same text; compare a list");
            }
        }
    }

    private boolean joins(MethodTree t, ReturnTree r) {
        int appended = 0;
        for (MethodInvocationTree m : all(t.getBody(), MethodInvocationTree.class, false)) {
            appended += "append".equals(name(symbol(m))) ? 1 : 0;
        }
        return appended > 3 && r.toString().contains("toString()");
    }

    /// Whether this file compares two answers of the method.
    private boolean comparedHere(Symbol.MethodSymbol s) {
        for (Tree d : unit.getTypeDecls()) {
            for (MethodInvocationTree e : all(d, MethodInvocationTree.class, true)) {
                if ("equals".equals(name(symbol(e))) && e.getArguments().size() == 1 && (symbol(e.getArguments().get(0)) == s
                        || e.getMethodSelect() instanceof MemberSelectTree m && symbol(m.getExpression()) == s)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Code that has until a moment, and calls something that waits without being told how long is left.
    private void deadline(MethodTree t, Symbol.MethodSymbol s) {
        if (test) {
            return;
        }
        Set<Symbol> times = new HashSet<Symbol>();
        for (VariableTree v : all(t, VariableTree.class, false)) {
            if (v.getName().toString().matches("(?i)(deadline|until|endtime|expires|timeoutAt).*|.*Deadline") && typeName(v).matches("long|java\\.time\\.Instant")) {
                times.add(symbol(v));
            }
        }
        if (times.isEmpty()) {
            return;
        }
        for (MethodInvocationTree i : all(t.getBody(), MethodInvocationTree.class, false)) {
            boolean told = i.getArguments().toString().matches("(?i).*(deadline|until|left|remaining|timeout|wait|end|budget|slice|millis|nanos|poll).*");
            if (!told && key(symbol(i)) != null) {
                say("WaitsPastDeadline", i, "can wait, and is not told how much time is left", "BLOCKS:" + key(symbol(i)));
            }
        }
    }

    /// After something that works only once was used up, nothing may fail and nothing may use it again.
    private void consumed(MethodTree t, Symbol.MethodSymbol s) {
        if (marked(t, "consumes")) {
            method.flags.add("CONSUMES");
        }
        List<MethodInvocationTree> calls = all(t.getBody(), MethodInvocationTree.class, false);
        for (int i = 0; i < calls.size(); i++) {
            String k = key(symbol(calls.get(i)));
            if (k == null) {
                continue;
            }
            long end = places.getEndPosition(unit, calls.get(i));
            for (ThrowTree w : all(t.getBody(), ThrowTree.class, false)) {
                if (places.getStartPosition(unit, w) > end) {
                    say("FailsAfterConsuming", w, "the credential is already used up when this fails; check first", "CONSUMES:" + k);
                }
            }
            for (int j = i + 1; j < calls.size(); j++) {
                if (symbol(calls.get(j)) == symbol(calls.get(i))) {
                    say("FailsAfterConsuming", calls.get(j), "used a second time", "CONSUMES:" + k);
                }
            }
        }
    }

    /// A comment "cn1-mark: word" on the lines above a declaration.
    private boolean marked(Tree t, String word) {
        try {
            long p = places.getStartPosition(unit, t);
            CharSequence c = unit.getSourceFile().getCharContent(true);
            String above = c.subSequence((int) Math.max(0, p - 400), (int) p).toString();
            int at = above.lastIndexOf("cn1-mark: " + word);
            return at >= 0 && above.substring(at).indexOf('}') < 0;
        } catch (java.io.IOException unreadable) {
            return false;
        }
    }

    /// A rectangle that is filled twice: the second hides the first unless it lets it through.
    private void overpaint(MethodTree t) {
        String source = t.getBody().toString();
        if (source.matches("(?is).*(alpha|opacity|clip).*")) {
            return;
        }
        Map<String, MethodInvocationTree> filled = new HashMap<String, MethodInvocationTree>();
        for (BlockTree b : all(t.getBody(), BlockTree.class, false)) {
            filled.clear();
            for (StatementTree x : b.getStatements()) {
                if (x instanceof ExpressionStatementTree e && e.getExpression() instanceof MethodInvocationTree m
                        && name(symbol(m)).matches("fillRect|fillRoundRect|drawImage") && m.getArguments().size() >= 4) {
                    String area = m.getArguments().subList(m.getArguments().size() == 4 ? 0 : name(symbol(m)).equals("drawImage") ? 1 : 0,
                            name(symbol(m)).equals("drawImage") ? m.getArguments().size() : 4).toString();
                    if (filled.put(area, m) != null) {
                        say("Overpaint", m, "covers what was just drawn on the same area");
                    }
                }
            }
        }
    }

    /// "Already done" kept in a plain array between callbacks of different threads: both can pass the test.
    private void plainFlag(MethodTree t) {
        for (VariableTree v : all(t.getBody(), VariableTree.class, false)) {
            if (!"boolean[]".equals(v.getType().toString()) || test) {
                continue;
            }
            Symbol flag = symbol(v);
            Set<Tree> users = new HashSet<Tree>();
            List<Tree> asks = new ArrayList<Tree>();
            new TreePathScanner<Void, Tree>() {
                @Override
                public Void visitMethod(MethodTree m, Tree in) {
                    return super.visitMethod(m, m);
                }

                @Override
                public Void visitLambdaExpression(LambdaExpressionTree l, Tree in) {
                    return super.visitLambdaExpression(l, l);
                }

                @Override
                public Void visitArrayAccess(ArrayAccessTree a, Tree in) {
                    if (symbol(a) == flag && in != null) {
                        users.add(in);
                        if (getCurrentPath().getParentPath().getLeaf() instanceof ParenthesizedTree) {
                            asks.add(a);
                        }
                    }
                    return super.visitArrayAccess(a, in);
                }
            }.scan(new TreePath(getCurrentPath(), t.getBody()), null);
            if (users.size() > 1) {
                for (Tree a : asks) {
                    say("PlainDoneFlag", a, "two callbacks can both find this unset; claim it in one step, with AtomicBoolean.getAndSet");
                }
            }
        }
    }

    private boolean readByPaint(Symbol f) {
        boolean[] r = new boolean[1];
        for (Tree d : unit.getTypeDecls()) {
            for (MethodTree m : all(d, MethodTree.class, true)) {
                if (m.getBody() != null && m.getName().toString().matches("paint.*|calcPreferredSize|layoutContainer|getPreferred.*|initComponent|laidOut|getStyle")) {
                    for (IdentifierTree i : all(m.getBody(), IdentifierTree.class, true)) {
                        r[0] |= symbol(i) == f;
                    }
                }
            }
        }
        return r[0];
    }

    /// The same question asked before and after a wait can get two answers.
    private void twice(MethodTree t, Symbol.MethodSymbol s) {
        if (test) {
            return;
        }
        Map<String, List<MethodInvocationTree>> asked = new HashMap<String, List<MethodInvocationTree>>();
        List<MethodInvocationTree> calls = all(t.getBody(), MethodInvocationTree.class, false);
        for (MethodInvocationTree i : calls) {
            Symbol c = symbol(i);
            if (i.getArguments().isEmpty() && c instanceof Symbol.MethodSymbol && c.owner == s.owner && name(c).length() > 2 && !name(c).matches("(get(Width|Height|X|Y|Style|Parent|ComponentForm|UIManager|Name|Instance|Class)|is|has|next|read|poll|pop|new).*|next|impl")
                    && !"void".equals(String.valueOf(c.type.getReturnType())) && (c.flags() & Flags.ABSTRACT) == 0) {
                asked.computeIfAbsent(i.toString(), k -> new ArrayList<MethodInvocationTree>()).add(i);
            }
        }
        for (List<MethodInvocationTree> a : asked.values()) {
            for (int i = 1; i < a.size(); i++) {
                for (MethodInvocationTree w : calls) {
                    long p = places.getEndPosition(unit, w);
                    if (p > places.getEndPosition(unit, a.get(i - 1)) && p < places.getEndPosition(unit, a.get(i)) + 1 && symbol(w) != symbol(a.get(i))
                            && key(symbol(w)) != null) {
                        say("AskedTwice", a.get(i), a.get(i) + " can answer differently after the wait; keep the first answer",
                                "BLOCKS:" + key(symbol(w)), "!BLOCKS:" + key(symbol(a.get(i))));
                    }
                }
            }
        }
    }

    /// The order of statements: telling others before the state is complete, and changing state before something can fail.
    private void order(BlockTree b, Symbol.MethodSymbol s) {
        List<? extends StatementTree> ss = b.getStatements();
        Map<String, StatementTree> told = new LinkedHashMap<String, StatementTree>();
        Map<Symbol, Tree> changed = new LinkedHashMap<Symbol, Tree>();
        for (StatementTree x : ss) {
            Map<Symbol, Tree> now = changes(x);
            if (!told.isEmpty() && !s.isConstructor()) {
                for (Map.Entry<Symbol, Tree> c : now.entrySet()) {
                    if (c.getKey().owner == s.owner && !test && writtenElsewhere(c.getKey(), s)) {
                        for (Map.Entry<String, StatementTree> k : told.entrySet()) {
                            if (!usesEarlier(c.getValue(), ss, k.getValue())) {
                                continue;
                            }
                            say("StateAfterCallback", c.getValue(), c.getKey() + " is written after listeners ran, which can have changed it", "NOTIFIES:" + k.getKey());
                        }
                    }
                }
            }
            if (x instanceof IfTree i && !changed.isEmpty() && !test && !s.isConstructor() && !isGuard(i, changed.keySet())) {
                for (ThrowTree w : all(i.getThenStatement(), ThrowTree.class, false)) {
                    if (changes(i.getThenStatement()).isEmpty() || i.getCondition().toString().matches("(?i).*(depth|max).*")) {
                        say("ChangedThenThrows", w, "throws after " + changed.keySet().iterator().next() + " was changed; check first");
                        break;
                    }
                }
            }
            if (x instanceof TryTree y && !changed.isEmpty() && !test && undoesNothing(y, changed.keySet())) {
                for (Tree c : changed.values()) {
                    say("ChangedThenThrows", c, "changed before a call that can fail, and the handler does not put it back");
                }
            }
            if (x instanceof TryTree y) {
                openedFirst(ss, y);
            }
            for (MethodInvocationTree i : all(x, MethodInvocationTree.class, false)) {
                String k = key(symbol(i));
                if (k != null && !(x instanceof BlockTree) && !(x instanceof ReturnTree)) {
                    told.putIfAbsent(k, x);
                }
            }
            if (x instanceof ExpressionStatementTree) {
                for (Map.Entry<Symbol, Tree> c : now.entrySet()) {
                    if (c.getValue() instanceof UnaryTree || c.getValue() instanceof MethodInvocationTree
                            || c.getValue() instanceof AssignmentTree a && a.getExpression().getKind() == Tree.Kind.BOOLEAN_LITERAL) {
                        changed.put(c.getKey(), c.getValue());
                    }
                }
            }
        }
    }

    /// Whether what is written was worked out before the call: a local variable of this block that is no fresh object.
    private boolean usesEarlier(Tree write, List<? extends StatementTree> ss, StatementTree call) {
        if (!(write instanceof AssignmentTree a)) {
            return false;
        }
        for (StatementTree s : ss) {
            if (s == call) {
                return false;
            }
            if (s instanceof VariableTree v && v.getInitializer() != null && !(v.getInitializer() instanceof NewClassTree)
                    && !(v.getInitializer() instanceof LiteralTree)) {
                for (IdentifierTree i : all(a.getExpression(), IdentifierTree.class, false)) {
                    if (symbol(i) == symbol(v)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isGuard(IfTree i, Set<Symbol> changed) {
        for (Symbol c : changed) {
            if (name(c).matches("at|pos|position|index|i|offset|cursor|next|line|col|column") || c.type.tsym.name.contentEquals("boolean")) {
                return true;
            }
        }
        return changes(i.getThenStatement()).keySet().stream().anyMatch(changed::contains) && !i.getCondition().toString().matches("(?i).*(depth|max).*");
    }

    private boolean undoesNothing(TryTree t, Set<Symbol> changed) {
        if (t.getFinallyBlock() != null || t.getCatches().isEmpty()) {
            return false;
        }
        for (CatchTree c : t.getCatches()) {
            List<? extends StatementTree> ss = c.getBlock().getStatements();
            boolean leaves = !ss.isEmpty() && (ss.get(ss.size() - 1) instanceof ReturnTree || ss.get(ss.size() - 1) instanceof ThrowTree);
            if (!leaves || changes(c.getBlock()).keySet().stream().anyMatch(changed::contains)) {
                return false;
            }
        }
        return true;
    }

    /// An output that is opened, and so emptied, before what goes into it has been worked out.
    private void openedFirst(List<? extends StatementTree> ss, TryTree t) {
        int at = ss.indexOf(t);
        if (at < 1 || !(ss.get(at - 1) instanceof VariableTree o) || !typeName(o).endsWith("OutputStream") || typeName(o).endsWith("ByteArrayOutputStream")) {
            return;
        }
        for (MethodInvocationTree i : all(t.getBlock(), MethodInvocationTree.class, false)) {
            if ("write".equals(name(symbol(i))) && !i.getArguments().isEmpty() && i.getArguments().get(0) instanceof MethodInvocationTree w
                    && (declaresChecked(symbol(w)) || symbol(w) != null && methodTree != null && symbol(w).owner == symbol(methodTree).owner)) {
                say("OpenedBeforeReady", o, w + " can fail after the output was emptied; work it out first");
            }
        }
    }

    // ---- rules about one place

    private void callRules(MethodInvocationTree t, Symbol s, ExpressionTree on) {
        String k = key(s);
        String n = name(s);
        if (k == null) {
            return;
        }
        List<? extends ExpressionTree> args = t.getArguments();
        TreePath up = getCurrentPath().getParentPath();
        if (up.getLeaf() instanceof ExpressionStatementTree && Known.OUTCOME.matcher(k).matches() && !test
                && (!n.equals("delete") || methodTree != null && methodTree.getName().toString().matches("(?i).*(forget|erase|delete|purge).*"))) {
            say("IgnoredOutcome", t, "nobody looks at whether " + n + " worked");
        }
        if (on != null && "java.lang.String".equals(typeName(on)) && !args.isEmpty() && !test) {
            String l = args.get(0) instanceof LiteralTree x ? String.valueOf(x.getValue()) : null;
            if (l != null && n.matches("indexOf|lastIndexOf|startsWith|contains|replace|replaceAll|replaceFirst|split|matches") && SYNTAX.matcher(l).find()
                    && symbol(on) instanceof Symbol.VarSymbol r && r.name.toString().matches("(?i)(s|t|p|q|src|.*source|.*code|text|line|.*script|content|.*css|.*html|json|statement|body)")
                    && !l.equals("\\") && handScanned.add(methodTree)) {
                say("SourceTextByHand", t, "text with quotes, comments or nesting is searched as plain text; use its lexer");
            }
            if (n.equals("indexOf") && args.size() == 2 && stepsAlong() && symbol(on) instanceof Symbol.VarSymbol && l != null && l.length() == 1) {
                say("RescansText", t, "looks through the rest of the text in every round; bound the search");
            }
        }
        if (k.matches("java\\.lang\\.String\\.to(Lower|Upper)Case\\(\\)") && !test && path.matches("(CodenameOne/src|Ports|vm/backend/(src|impl)).*")) {
            say("FoldsByLocale", t, "on a Turkish device I does not fold to i; compare without case, or fold ASCII by hand");
        }
        if (n.equals("hashCode") && args.isEmpty() && !test && !name(symbol(methodTree)).matches("hashCode|toString") && on != null
                && "java.lang.String".equals(typeName(on)) && !(up.getLeaf() instanceof BinaryTree)) {
            say("HashAsIdentity", t, "two different strings can have this number");
        }
        if (k.matches("com\\.codename1\\.ui\\.(Display|CN|CN1Constants)\\.(execute|canExecute)\\(String,.*")) {
            boolean literal = args.get(0) instanceof LiteralTree l && String.valueOf(l.getValue()).matches("https?:.*");
            if (n.equals("execute") && !literal && !methodTreeText().contains("canExecute")) {
                say("ExecuteUnchecked", t, "ask canExecute first: nothing may handle this address");
            }
            if (n.equals("canExecute") && up.getLeaf() instanceof ParenthesizedTree || n.equals("canExecute") && up.getLeaf() instanceof UnaryTree) {
                say("ExecuteUnchecked", t, "canExecute answers null when it cannot tell");
            }
        }
        if (test && k.startsWith("java.lang.Thread.sleep(")) {
            say("SleepInTest", t, "waits for time, not for what it tests");
        }
        if (test && k.matches("java\\.lang\\.(Integer\\.getInteger|Long\\.getLong)\\(.*")) {
            say("TestFromProperty", t, "zero or a negative number makes the test check nothing");
        }
        if (methodTree != null && !test && READS_INPUT.matcher(methodTree.getName()).matches() && throwsIo(methodTree) && !inTry("IllegalArgumentException")
                && s.owner == symbol(methodTree).owner && !declaresChecked(s)) {
            say("WrongExceptionEscapes", t, "can throw IllegalArgumentException for bad input, and the caller expects IOException", "ILLEGAL:" + k);
        }
        if (k.matches("java\\.lang\\.(Integer\\.parseInt|Long\\.parseLong|Double\\.parseDouble)\\(.*") && !test && !inTry("NumberFormatException")
                && methodTree != null && throwsIo(methodTree)) {
            say("WrongExceptionEscapes", t, "a number that is none throws NumberFormatException, and the caller expects IOException");
        }
        if (methodTree != null && n.matches("delete") && args.isEmpty() && methodTreeText().contains("listFiles") && writesFiles(methodTree)) {
            say("WritesAndDeletes", t, "deletes from a folder it also writes into");
        }
    }

    private boolean writesFiles(MethodTree t) {
        return t.toString().matches("(?s).*(OutputStream|Files\\.(write|copy|move)|Writer\\(|\\.?copy(File|Directory|To|Into)\\w*\\().*");
    }

    private static boolean throwsIo(MethodTree t) {
        for (ExpressionTree e : t.getThrows()) {
            if (e.toString().endsWith("IOException")) {
                return true;
            }
        }
        return false;
    }

    /// A loop that steps through a text by itself, so that a search in it starts again and again.
    private boolean stepsAlong() {
        Tree from = null;
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree); p = p.getParentPath()) {
            if (p.getLeaf() instanceof ForLoopTree f && !f.getUpdate().isEmpty() && !f.getUpdate().contains(from)
                    && f.getUpdate().toString().matches("(?s).*(\\+\\+|indexOf).*") && String.valueOf(f.getCondition()).matches("(?s).*(length\\(\\)|>= 0|!= -1|> -1).*")) {
                return true;
            }
            from = p.getLeaf();
        }
        return false;
    }

    private boolean inTry(String caught) {
        Tree from = null;
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree); p = p.getParentPath()) {
            if (p.getLeaf() instanceof TryTree t && t.getBlock() == from) {
                for (CatchTree c : t.getCatches()) {
                    if (c.getParameter().getType().toString().matches(".*\\b(" + caught + "|IllegalArgumentException|RuntimeException|Exception|Throwable)\\b.*")) {
                        return true;
                    }
                }
            }
            from = p.getLeaf();
        }
        return false;
    }

    private boolean inLock() {
        for (TreePath p = getCurrentPath(); p != null; p = p.getParentPath()) {
            if (p.getLeaf() instanceof SynchronizedTree || p.getLeaf() instanceof TryTree t && t.getFinallyBlock() != null
                    && t.getFinallyBlock().toString().contains(".unlock()")) {
                return true;
            }
            if (p.getLeaf() instanceof MethodTree m) {
                return (symbol(m).flags() & Flags.SYNCHRONIZED) != 0;
            }
        }
        return false;
    }

    @Override
    public Void visitIdentifier(IdentifierTree t, Void v) {
        access(t);
        return super.visitIdentifier(t, v);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree t, Void v) {
        access(t);
        return super.visitMemberSelect(t, v);
    }

    /// A field that one place guards with a lock, used in another without it. The framework itself has one thread.
    private void access(Tree t) {
        Symbol s = symbol(t);
        if (!isField(s) || (s.flags() & Flags.VOLATILE) != 0 || methodTree == null || test || !path.startsWith("vm/")
                || ((Symbol.VarSymbol) s).getConstValue() != null) {
            return;
        }
        Tree up = getCurrentPath().getParentPath().getLeaf();
        boolean writes = up instanceof AssignmentTree a && a.getVariable() == t || up instanceof CompoundAssignmentTree c && c.getVariable() == t
                || up instanceof UnaryTree u && u.getKind().name().contains("CREMENT");
        Symbol in = symbol(methodTree);
        if (inLock()) {
            if (writes) {
                lockedWrites.add(s);
            }
        } else if (!in.isConstructor() && !methodTree.getName().toString().matches(".*(Locked|locked)|<clinit>") && (in.flags() & Flags.PRIVATE) == 0
                && in.owner == s.owner) {
            bare.add(new Object[] {t, s});
        }
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree t, Void v) {
        Symbol s = symbol(t.getExpression());
        Type y = ((JCTree) t.getVariable()).type;
        if (isAnyField(s) && y != null && y.tsym != null && Known.LISTENER.matcher(y.tsym.name.toString()).matches()
                && !typeName(t.getExpression()).contains("CopyOnWrite") && !all(t.getStatement(), MethodInvocationTree.class, false).isEmpty()) {
            say("DirectListenerLoop", t, "a listener that adds, removes or changes something breaks this loop or the order others are told in");
        }
        return super.visitEnhancedForLoop(t, v);
    }

    @Override
    public Void visitForLoop(ForLoopTree t, Void v) {
        grows(t, t.getCondition(), t.getStatement());
        return super.visitForLoop(t, v);
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree t, Void v) {
        grows(t, t.getCondition(), t.getStatement());
        return super.visitWhileLoop(t, v);
    }

    /// A loop that fills memory up to a number, not up to the length of something that is there.
    private void grows(Tree loop, ExpressionTree condition, StatementTree body) {
        ExpressionTree c = condition instanceof ParenthesizedTree p ? p.getExpression() : condition;
        if (!(c instanceof BinaryTree b) || test || !(b.getRightOperand() instanceof IdentifierTree bound)) {
            return;
        }
        Symbol s = symbol(bound);
        if (!(s instanceof Symbol.VarSymbol) || ((Symbol.VarSymbol) s).getConstValue() != null || !READS_INPUT.matcher(path.substring(path.lastIndexOf('/') + 1)).matches()) {
            return;
        }
        List<MethodInvocationTree> calls = all(body, MethodInvocationTree.class, false);
        boolean adds = calls.stream().anyMatch(m -> name(symbol(m)).matches("append|add"));
        if (adds && calls.size() <= 2 && !isLength(s)) {
            say("GrowsToNumber", loop, "fills memory up to " + s + ", which the input chooses; check or charge it first");
        }
    }

    private boolean isLength(Symbol s) {
        for (VariableTree d : all(methodTree, VariableTree.class, true)) {
            if (symbol(d) == s && d.getInitializer() != null && d.getInitializer().toString().matches("(?s).*(\\blength(\\(\\))?|size\\(\\)|Count\\(\\))( [-+/*] \\d+)?")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Void visitIf(IfTree t, Void v) {
        String c = t.getCondition().toString();
        if (c.matches("(?s).*(?i)(depth|nest|level)[a-z]* >=? .*")) {
            if (method != null) {
                method.flags.add("COUNTS_DEPTH");
            }
            if (!test && all(t.getThenStatement(), ThrowTree.class, false).isEmpty() && !all(t.getThenStatement(), ReturnTree.class, false).isEmpty()
                    && READS_INPUT.matcher(path).matches()) {
                say("LimitSaysNothing", t, "input beyond the limit gets a wrong answer and no error");
            }
        }
        return super.visitIf(t, v);
    }

    @Override
    public Void visitTry(TryTree t, Void v) {
        BlockTree f = t.getFinallyBlock();
        if (f != null && !test) {
            List<? extends StatementTree> ss = f.getStatements();
            Map<Symbol, Set<Symbol>> put = new HashMap<Symbol, Set<Symbol>>();
            for (int i = 0; i < ss.size(); i++) {
                if (ss.get(i) instanceof ExpressionStatementTree e) {
                    if (i < ss.size() - 1 && e.getExpression() instanceof MethodInvocationTree m && key(symbol(m)) != null) {
                        say("FinallySkipsRest", m, "when this throws, the rest of the finally block never runs", declaresChecked(symbol(m)) ? new String[0]
                                : new String[] {"NOTIFIES:" + key(symbol(m))});
                    }
                    if (e.getExpression() instanceof AssignmentTree a && a.getVariable() instanceof MemberSelectTree m && a.getExpression() instanceof IdentifierTree
                            && isField(symbol(m)) && symbol(a.getExpression()) != null && !isAnyField(symbol(a.getExpression()))) {
                        put.computeIfAbsent(symbol(m.getExpression()), k -> new HashSet<Symbol>()).add(symbol(m));
                    }
                }
            }
            for (Map.Entry<Symbol, Set<Symbol>> p : put.entrySet()) {
                if (p.getValue().size() < 2) {
                    continue;
                }
                List<String> left = new ArrayList<String>();
                for (Symbol o : p.getValue().iterator().next().owner.members().getSymbols()) {
                    if (isField(o) && (o.flags() & Flags.STATIC) == 0 && o.type.isPrimitive() && !p.getValue().contains(o)) {
                        left.add(name(o));
                    }
                }
                if (!left.isEmpty()) {
                    say("RestoresSomeState", f.getStatements().get(0), "puts back " + p.getValue() + " and not " + left);
                }
            }
        }
        for (CatchTree c : t.getCatches()) {
            String ty = c.getParameter().getType().toString();
            if (test && ty.matches("RuntimeException|Exception|Throwable") && !c.getBlock().toString().contains(c.getParameter().getName())
                    && !c.getBlock().toString().matches("(?s).*(fail|throw|assert).*")) {
                say("TestCatchesAnything", c, "any failure passes as the expected one");
            }
            if ("Error".equals(ty)) {
                say("CatchesOnlyError", c, "a RuntimeException leaves here without the handling");
            }
        }
        return super.visitTry(t, v);
    }

    @Override
    public Void visitTypeCast(TypeCastTree t, Void v) {
        if (!test && "int".equals(typeName(t.getType())) && t.getExpression() instanceof MethodInvocationTree m
                && key(symbol(m)) != null && key(symbol(m)).matches("java\\.io\\.File\\.length\\(\\)|.*\\.(getContentLengthLong|getCompressedSize|getSize)\\(\\)")
                && "long".equals(typeName(m))) {
            say("NarrowsLength", t, "a length over two gigabytes turns negative");
        }
        return super.visitTypeCast(t, v);
    }

    @Override
    public Void visitBinary(BinaryTree t, Void v) {
        if (t.getKind() == Tree.Kind.EQUAL_TO && !test && inLoop2() && typeName(t.getLeftOperand()).matches(".*(MethodInfo|FieldInfo|AnnotatedClass|MethodSymbol)")
                && t.getRightOperand().getKind() != Tree.Kind.NULL_LITERAL) {
            say("SameObjectAsked", t, "the same declaration can be two objects; compare its name and descriptor");
        }
        return super.visitBinary(t, v);
    }

    private boolean inLoop2() {
        for (TreePath p = getCurrentPath(); p != null && !(p.getLeaf() instanceof MethodTree); p = p.getParentPath()) {
            if (p.getLeaf() instanceof EnhancedForLoopTree) {
                return true;
            }
        }
        return false;
    }
}
