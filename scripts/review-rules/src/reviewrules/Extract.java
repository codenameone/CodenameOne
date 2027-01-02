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
import com.sun.tools.javac.tree.TreeMaker;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Names;
import java.util.*;

/// Reads one attributed source file: what each method does. The groups say what is wrong with it.
final class Extract extends TreePathScanner<Void, Void> {
    final CompilationUnitTree unit;
    final SourcePositions places;
    final Types types;
    final String path;
    final Facts out;
    final boolean test;
    Facts.Method method;
    MethodTree methodTree;
    private final List<Group> groups;
    private final TreeMaker maker;
    private final Names names;
    private final com.sun.tools.javac.code.Symtab known;
    private final Contracts contracts;

    Extract(CompilationUnitTree unit, SourcePositions places, Types types, Context context, String path, Facts out) {
        this.unit = unit;
        this.places = places;
        this.types = types;
        this.maker = TreeMaker.instance(context);
        this.names = Names.instance(context);
        this.known = com.sun.tools.javac.code.Symtab.instance(context);
        this.path = path;
        this.out = out;
        this.test = path.contains("/test/") || path.endsWith("Test.java");
        this.contracts = new Contracts(this);
        this.groups = List.of(new Order(this), new Text(this), new Work(this), contracts);
    }

    void run() {
        scan(unit, null);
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
            // a type of a library that is not in the tree: what it declares is not known
        }
        if (!changes(t.getBody()).isEmpty()) {
            method.flags.add("WRITES");
        }
        for (Group g : groups) {
            g.method(t, s);
        }
        super.visitMethod(t, v);
        method = before;
        methodTree = treeBefore;
        return null;
    }

    /// Code of a class that is in none of its methods, read as if it were one: an initializer, and a function that
    /// a field starts with.
    private void asMethod(BlockTree body, List<? extends VariableTree> given) {
        if (!(symbol(owner()) instanceof Symbol.ClassSymbol c)) {
            return;
        }
        JCTree.JCBlock b = (JCTree.JCBlock) body;
        com.sun.tools.javac.util.List<JCTree.JCVariableDecl> params = com.sun.tools.javac.util.List.nil();
        com.sun.tools.javac.util.List<Type> types = com.sun.tools.javac.util.List.nil();
        for (VariableTree g : given) {
            JCTree.JCVariableDecl p = (JCTree.JCVariableDecl) g;
            params = params.append(p);
            types = types.append(p.type == null ? known.errType : p.type);
        }
        com.sun.tools.javac.util.Name name = names.fromString("init" + places.getStartPosition(unit, body));
        Type.MethodType type = new Type.MethodType(types, known.voidType, com.sun.tools.javac.util.List.nil(), known.methodClass);
        JCTree.JCMethodDecl m = maker.at(b.pos).MethodDef(maker.Modifiers(Flags.PRIVATE), name, maker.TypeIdent(com.sun.tools.javac.code.TypeTag.VOID),
                com.sun.tools.javac.util.List.nil(), params, com.sun.tools.javac.util.List.nil(), b, null);
        m.sym = new Symbol.MethodSymbol(Flags.PRIVATE, name, type, c);
        scan(m, null);
    }

    private Tree owner() {
        TreePath p = getCurrentPath();
        while (p != null && !(p.getLeaf() instanceof ClassTree)) {
            p = p.getParentPath();
        }
        return p == null ? null : p.getLeaf();
    }

    @Override
    public Void visitBlock(BlockTree t, Void v) {
        if (getCurrentPath().getParentPath().getLeaf() instanceof ClassTree) {
            asMethod(t, List.of());
            return null;
        }
        return super.visitBlock(t, v);
    }

    @Override
    public Void visitVariable(VariableTree t, Void v) {
        if (t.getInitializer() != null && getCurrentPath().getParentPath().getLeaf() instanceof ClassTree) {
            for (LambdaExpressionTree l : all(t.getInitializer(), LambdaExpressionTree.class, false)) {
                if (l.getBody() instanceof BlockTree b) {
                    asMethod(b, l.getParameters());
                }
            }
        }
        return super.visitVariable(t, v);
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

    @Override
    public Void visitNewClass(NewClassTree t, Void v) {
        call(symbol(t), null, t.getArguments());
        return super.visitNewClass(t, v);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
        Symbol s = symbol(t);
        ExpressionTree on = t.getMethodSelect() instanceof MemberSelectTree m ? m.getExpression() : null;
        call(s, on, t.getArguments());
        return super.visitMethodInvocation(t, v);
    }

    /// Records a call, and looks at the functions handed to it.
    private void call(Symbol s, ExpressionTree on, List<? extends ExpressionTree> args) {
        String k = key(s);
        if (method == null || k == null) {
            return;
        }
        method.calls.add(k);
        if (args.stream().anyMatch(a -> isAnyField(symbol(a)) && "java.lang.String".equals(typeName(a)))) {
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
}
