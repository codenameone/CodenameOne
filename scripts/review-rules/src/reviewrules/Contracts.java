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
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.tree.JCTree;
import java.util.*;

/// What one class promises and another relies on.
final class Contracts implements Group {
    private static final String CALLBACK = "(?i).*(callback|promise|AsyncResource|onComplete|completion)";
    private final Extract x;

    Contracts(Extract x) {
        this.x = x;
    }

    @Override
    public void method(MethodTree t, Symbol.MethodSymbol s) {
        device(t);
        if (x.test) {
            anythingElse(t);
            return;
        }
        firstOnly(t);
        neverNull(t);
        dropsProblems(t);
        modifying(t);
        readAgain(t);
        unsafeCache(t, s);
        capturedOnce(t);
        checkedOnce(t);
        silentFailure(t);
    }

    @Override
    public void type(ClassTree t, Symbol.ClassSymbol s) {
        offers(t, s);
        if (x.test) {
            sharedLatch(t, s);
            return;
        }
        answersNever(t, s);
        promisesValue(t, s);
        wraps(t, s);
        animates(t, s);
        Set<String> own = new HashSet<String>();
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f && x.key(Extract.symbol(f)) != null) {
                own.add(x.key(Extract.symbol(f)));
            }
        }
        for (String k : own) {
            if (k.contains(".<init>(")) {
                x.out.made.put(k, own);
            }
        }
    }

    /// assertEquals(expected, y instanceof T): false is also what every other failure gives.
    private void anythingElse(MethodTree t) {
        for (MethodInvocationTree i : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            if (Extract.name(Extract.symbol(i)).equals("assertEquals") && i.getArguments().size() >= 2 && !(i.getArguments().get(0) instanceof LiteralTree)
                    && (i.getArguments().get(1) instanceof InstanceOfTree || i.getArguments().get(1) instanceof ParenthesizedTree q && q.getExpression() instanceof InstanceOfTree)) {
                x.say("FalseIsAnything", i, "when false is expected, any other type passes too");
            }
        }
    }

    /// Notes each cause only while a flag is not set yet, so that all but the first are lost.
    private void firstOnly(MethodTree t) {
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
            boolean not = false;
            for (UnaryTree u : Extract.all(i.getCondition(), UnaryTree.class, false)) {
                not |= u.getKind() == Tree.Kind.LOGICAL_COMPLEMENT && Extract.symbol(u.getExpression()) instanceof Symbol.VarSymbol v && "boolean".equals(String.valueOf(v.type));
            }
            for (MethodInvocationTree m : not ? Extract.all(i.getThenStatement(), MethodInvocationTree.class, false) : List.<MethodInvocationTree>of()) {
                if (Extract.name(Extract.symbol(m)).matches("saw|seen|traced|noted|hinted") && !m.getArguments().isEmpty()) {
                    x.say("NotesOnlyFirst", m, "the second and every later cause is not noted");
                }
            }
        }
    }

    /// Notes a getter whose field is never null: it starts as a value, and a setter puts one in place of null.
    private void promisesValue(ClassTree t, Symbol.ClassSymbol s) {
        Map<Symbol, Boolean> safe = new HashMap<Symbol, Boolean>();
        for (Tree m : t.getMembers()) {
            if (m instanceof VariableTree v && Extract.symbol(v) != null && (Extract.symbol(v).flags() & Flags.STATIC) == 0 && v.getInitializer() instanceof MemberSelectTree i
                    && Extract.symbol(i) != null && (Extract.symbol(i).flags() & Flags.ENUM) != 0) {
                safe.put(Extract.symbol(v), Boolean.TRUE);
            }
        }
        if (safe.isEmpty()) {
            return;
        }
        for (AssignmentTree a : Extract.all(t, AssignmentTree.class, true)) {
            Symbol f = Extract.symbol(a.getVariable());
            if (safe.containsKey(f) && !(a.getExpression() instanceof ConditionalExpressionTree c && c.getCondition().toString().contains("null"))
                    && !(Extract.symbol(a.getExpression()) != null && (Extract.symbol(a.getExpression()).flags() & Flags.ENUM) != 0)) {
                safe.put(f, Boolean.FALSE);
            }
        }
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree g && g.getBody() != null && g.getBody().getStatements().size() == 1 && g.getBody().getStatements().get(0) instanceof ReturnTree r
                    && r.getExpression() != null && Boolean.TRUE.equals(safe.get(Extract.symbol(r.getExpression())))) {
                x.out.marks.add("NEVER_NULL:" + x.key(Extract.symbol(g)));
            }
        }
    }

    private void neverNull(MethodTree t) {
        for (BinaryTree b : Extract.all(t.getBody(), BinaryTree.class, true)) {
            if (b.getKind().name().matches("(NOT_)?EQUAL_TO") && b.getRightOperand().getKind() == Tree.Kind.NULL_LITERAL && b.getLeftOperand() instanceof MethodInvocationTree m
                    && x.key(Extract.symbol(m)) != null) {
                x.say("NeverNull", b, "never null: unset is a value of its own, so this is always the same answer", "NEVER_NULL:" + x.key(Extract.symbol(m)));
            }
        }
    }

    /// A list of errors that nobody looks at.
    private void dropsProblems(MethodTree t) {
        for (ExpressionStatementTree e : Extract.all(t.getBody(), ExpressionStatementTree.class, true)) {
            if (e.getExpression() instanceof MethodInvocationTree m && Extract.symbol(m) instanceof Symbol.MethodSymbol c && c.type != null
                    && String.valueOf(c.type.getReturnType()).matches("java\\.util\\.(List|Collection|Set)<.*(Mark|Error|Problem|Diagnostic|Issue|Violation|Conflict)s?>")) {
                x.say("DropsProblems", m, "answers with what went wrong, and nobody is told");
            }
        }
    }

    /// An update by query leaves what the session holds as it was.
    void modifying(MethodTree t) {
        for (AnnotationTree a : t.getModifiers().getAnnotations()) {
            if (a.getAnnotationType().toString().endsWith("Modifying") && !a.getArguments().toString().contains("clearAutomatically")) {
                x.say("KeepsOldRows", t, "what the session has already loaded keeps the old values; clearAutomatically = true, or say why not", "STALE_READ:" + x.key(Extract.symbol(t)));
            }
        }
    }

    /// Notes an update of a repository with the same object asked for before it and after it.
    private void readAgain(MethodTree t) {
        List<MethodInvocationTree> all = Extract.all(t.getBody(), MethodInvocationTree.class, true);
        for (MethodInvocationTree w : all) {
            Symbol r = w.getMethodSelect() instanceof MemberSelectTree o ? Extract.symbol(o.getExpression()) : null;
            if (!(r instanceof Symbol.VarSymbol) || !String.valueOf(r.type).endsWith("Repository") || !Extract.typeName(w).matches("int|void|long|boolean")
                    || x.key(Extract.symbol(w)) == null) {
                continue;
            }
            Set<String> before = new HashSet<String>();
            long at = x.places.getStartPosition(x.unit, w);
            for (MethodInvocationTree m : all) {
                if (x.places.getEndPosition(x.unit, m) < at && !Extract.typeName(m).matches("java\\.lang\\..*|[a-z]+|java\\.util\\..*|")) {
                    before.add(m.toString());
                }
            }
            for (MethodInvocationTree m : all) {
                if (x.places.getStartPosition(x.unit, m) > at && before.contains(m.toString())) {
                    x.out.marks.add("STALE_READ:" + x.key(Extract.symbol(w)));
                }
            }
        }
    }

    /// A cache filled on first use without a lock, in code that a server runs on many threads.
    private void unsafeCache(MethodTree t, Symbol.MethodSymbol s) {
        if (!shared(s) || (s.flags() & Flags.SYNCHRONIZED) != 0 || s.isConstructor() || t.getName().contentEquals("<clinit>")) {
            return;
        }
        for (AssignmentTree a : Extract.all(t.getBody(), AssignmentTree.class, false)) {
            Symbol f = Extract.symbol(a.getVariable());
            if (!(f instanceof Symbol.VarSymbol) || !(f.owner instanceof Symbol.ClassSymbol) || (f.flags() & Flags.STATIC) == 0 || (f.flags() & Flags.VOLATILE) != 0
                    || !(a.getVariable() instanceof ArrayAccessTree) && f.type.isPrimitive() || locked(t, a)) {
                continue;
            }
            String held = a.getVariable().toString();
            boolean asks = false;
            for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
                String c = i.getCondition().toString();
                asks |= c.endsWith(" == null)") && (c.contains(held) || held(t, c, held));
            }
            if (asks) {
                x.say("UnsafeCache", a, "another thread can see it before it is complete; publish it under a lock");
            }
        }
    }

    private static boolean held(MethodTree t, String condition, String what) {
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, false)) {
            if (v.getInitializer() != null && v.getInitializer().toString().equals(what) && condition.equals("(" + v.getName() + " == null)")) {
                return true;
            }
        }
        return false;
    }

    private boolean locked(MethodTree t, Tree at) {
        for (SynchronizedTree l : Extract.all(t.getBody(), SynchronizedTree.class, false)) {
            if (Extract.all(l, Tree.class, false).contains(at)) {
                return true;
            }
        }
        return false;
    }

    private boolean shared(Symbol s) {
        if (x.path.startsWith("vm/backend/src/") || x.path.startsWith("vm/backend/impl/parparvm/")) {
            return true;
        }
        try {
            return x.path.startsWith("CodenameOne/src/") && x.unit.getSourceFile().getCharContent(true).toString().contains("\n@com.codename1.impl.SharedWithBackend");
        } catch (java.io.IOException unreadable) {
            return false;
        }
    }

    /// A listener that is installed once keeps what was true of the first caller.
    private void capturedOnce(MethodTree t) {
        Map<Symbol, VariableTree> locals = new HashMap<Symbol, VariableTree>();
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, false)) {
            if (v.getInitializer() != null && usesParameter(t, v.getInitializer())) {
                locals.put(Extract.symbol(v), v);
            }
        }
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
            Symbol f = i.getCondition() instanceof ParenthesizedTree p && p.getExpression() instanceof BinaryTree b && b.getKind() == Tree.Kind.EQUAL_TO
                    && b.getRightOperand().getKind() == Tree.Kind.NULL_LITERAL ? Extract.symbol(b.getLeftOperand()) : null;
            if (!Extract.isField(f) || !x.changes(i.getThenStatement()).containsKey(f)) {
                continue;
            }
            for (MethodInvocationTree m : Extract.all(i.getThenStatement(), MethodInvocationTree.class, false)) {
                if (!Extract.name(Extract.symbol(m)).matches("(add|set|on).*(Listener|Handler|Callback)")) {
                    continue;
                }
                for (ExpressionTree a : m.getArguments()) {
                    Tree body = a instanceof LambdaExpressionTree l ? l.getBody() : a instanceof NewClassTree n ? n.getClassBody() : null;
                    Set<Symbol> told = new HashSet<Symbol>();
                    for (IdentifierTree u : body == null ? List.<IdentifierTree>of() : Extract.all(body, IdentifierTree.class, true)) {
                        if (locals.containsKey(Extract.symbol(u)) && told.add(Extract.symbol(u))) {
                            x.say("CapturedOnce", i, "installed once, and keeps the " + Extract.symbol(u) + " of the first call for all that follow");
                        }
                    }
                }
            }
        }
    }

    private static boolean usesParameter(MethodTree t, Tree in) {
        Set<Symbol> from = new HashSet<Symbol>();
        for (VariableTree p : t.getParameters()) {
            from.add(Extract.symbol(p));
        }
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, false)) {
            if (v.getInitializer() instanceof TypeCastTree c && from.contains(Extract.symbol(c.getExpression()))) {
                from.add(Extract.symbol(v));
            }
        }
        for (IdentifierTree i : Extract.all(in, IdentifierTree.class, false)) {
            if (from.contains(Extract.symbol(i))) {
                return true;
            }
        }
        return false;
    }

    /// An action is offered only while something may be edited, and does not ask again when it is used.
    private void checkedOnce(MethodTree t) {
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
            if (!i.getCondition().toString().matches("(?is).*(isEditable|isEnabled|readOnly|canEdit|isAllowed).*")) {
                continue;
            }
            for (NewClassTree n : Extract.all(i.getThenStatement(), NewClassTree.class, false)) {
                if (Extract.typeName(n).matches(".*(Handler|Action|Command|Listener)") && x.key(Extract.symbol(n)) != null) {
                    x.out.marks.add("OFFERED_IF:" + Extract.typeName(n));
                }
            }
        }
        Symbol s = Extract.symbol(t);
        if (t.getName().toString().matches("perform|actionPerformed|run|execute|invoke") && !t.getBody().toString().matches("(?is).*(isEditable|isEnabled|readOnly|canEdit|isAllowed).*")) {
            Map<Symbol, Tree> none = x.changes(t.getBody());
            boolean sets = none.isEmpty() && Extract.all(t.getBody(), MethodInvocationTree.class, false).stream().anyMatch(m -> Extract.name(Extract.symbol(m)).startsWith("set"));
            if (sets) {
                x.say("AllowedOnceAllowedAlways", t, "was offered while this could be edited; ask again before it is changed", "OFFERED_IF:" + s.owner.getQualifiedName());
            }
        }
    }

    /// A request that tells its callback about an answer and never about a failure.
    private void answersNever(ClassTree t, Symbol.ClassSymbol s) {
        if (!x.is(s.type, "com.codename1.io.ConnectionRequest") || s.getQualifiedName().contentEquals("com.codename1.io.ConnectionRequest")) {
            return;
        }
        boolean tells = false;
        boolean fails = false;
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f && f.getBody() != null) {
                boolean calls = false;
                for (MethodInvocationTree c : Extract.all(f.getBody(), MethodInvocationTree.class, true)) {
                    Symbol on = c.getMethodSelect() instanceof MemberSelectTree o ? Extract.symbol(o.getExpression()) : null;
                    calls |= on instanceof Symbol.VarSymbol && Extract.typeName(((MemberSelectTree) c.getMethodSelect()).getExpression()).matches(CALLBACK)
                            && Extract.name(Extract.symbol(c)).matches("onSucess|onSuccess|complete|onComplete|onResult");
                }
                tells |= calls && f.getName().toString().matches("postResponse|readResponse");
                fails |= f.getName().toString().matches("handleIOException|handleException|handleRuntimeException");
            }
        }
        if (tells && s.getInterfaces().stream().noneMatch(i -> i.tsym.name.contentEquals("HandlesSilentFailure"))) {
            x.out.marks.add("TELLS_CALLER:" + s.getQualifiedName());
        }
        if (tells && !fails) {
            x.say("NeverAnswers", t, "when the connection fails, whoever waits for the answer is never told");
        }
    }

    /// The network manager only logs the failure of a silent request: none of its handlers runs.
    private void silentFailure(MethodTree t) {
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            if (Extract.name(Extract.symbol(m)).equals("setFailSilently") && m.getArguments().toString().equals("true") && !t.getBody().toString().contains("setTimeout(")) {
                String of = m.getMethodSelect() instanceof MemberSelectTree o ? Extract.typeName(o.getExpression()) : Extract.symbol(t).owner.getQualifiedName().toString();
                x.say("SilentAndUnanswered", m, "a silent request that cannot connect runs none of its handlers, so its caller is never told", "TELLS_CALLER:" + of);
            }
        }
    }

    /// A class that passes every call on to another of its kind, but for one method that the base runs instead.
    private void wraps(ClassTree t, Symbol.ClassSymbol s) {
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f && f.getBody() != null && Extract.symbol(f) != null && (Extract.symbol(f).flags() & (Flags.PUBLIC | Flags.STATIC | Flags.FINAL)) == Flags.PUBLIC
                    && !Extract.symbol(f).isConstructor()) {
                int parts = 0;
                for (MethodInvocationTree c : Extract.all(f.getBody(), MethodInvocationTree.class, false)) {
                    Symbol p = Extract.symbol(c);
                    parts += c.getMethodSelect() instanceof IdentifierTree && p != null && p.owner == s && (p.flags() & Flags.PUBLIC) != 0 ? 1 : 0;
                }
                if (parts < 2) {
                    continue;
                }
                x.say("WrapperMissesThis", f, "a class that wraps this one passes its calls on one by one, and the steps of this one can be parted by another thread", "WRAPPER_MISSES:" + x.key(Extract.symbol(f)));
            }
        }
        Symbol.ClassSymbol up = s.getSuperclass() != null && s.getSuperclass().tsym instanceof Symbol.ClassSymbol c ? c : null;
        if (up == null || up.getQualifiedName().toString().startsWith("java.")) {
            return;
        }
        Set<Symbol> inner = new HashSet<Symbol>();
        for (Tree m : t.getMembers()) {
            if (m instanceof VariableTree v && Extract.symbol(v) != null && Extract.symbol(v).type != null && Extract.symbol(v).type.tsym == up) {
                inner.add(Extract.symbol(v));
            }
        }
        if (inner.size() != 1) {
            return;
        }
        Set<String> passed = new HashSet<String>();
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f && f.getBody() != null) {
                for (MethodInvocationTree c : Extract.all(f.getBody(), MethodInvocationTree.class, true)) {
                    if (c.getMethodSelect() instanceof MemberSelectTree o && inner.contains(Extract.symbol(o.getExpression())) && Extract.name(Extract.symbol(c)).contentEquals(f.getName())) {
                        passed.add(f.getName().toString());
                    }
                }
                if (!passed.contains(f.getName().toString()) && !Extract.symbol(f).isConstructor()) {
                    passed.add("=" + f.getName());
                }
            }
        }
        List<Symbol> missed = new ArrayList<Symbol>();
        int there = 0;
        for (Symbol o : up.members().getSymbols()) {
            if (o instanceof Symbol.MethodSymbol && !o.isConstructor() && (o.flags() & (Flags.PUBLIC | Flags.STATIC | Flags.FINAL)) == Flags.PUBLIC) {
                there++;
                if (!passed.contains(Extract.name(o)) && !passed.contains("=" + o.name)) {
                    missed.add(o);
                }
            }
        }
        long direct = passed.stream().filter(p -> !p.startsWith("=")).count();
        if (direct >= 4 && missed.size() <= Math.max(1, there / 3)) {
            for (Symbol o : missed) {
                x.out.marks.add("WRAPPER_MISSES:" + x.key(o));
            }
        }
    }

    /// Registered with the form, and taken off only by code that needs the form it may have left.
    private void animates(ClassTree t, Symbol.ClassSymbol s) {
        if (s.type == null || !x.is(s.type, "com.codename1.ui.Component") || x.is(s.type, "com.codename1.ui.Form")) {
            return;
        }
        List<MethodInvocationTree> at = new ArrayList<MethodInvocationTree>();
        Map<String, Set<String>> calls = new HashMap<String, Set<String>>();
        Set<String> takesOff = new HashSet<String>();
        boolean remembers = false;
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f && f.getBody() != null) {
                Set<String> own = calls.computeIfAbsent(f.getName().toString(), k -> new HashSet<String>());
                for (MethodInvocationTree i : Extract.all(f.getBody(), MethodInvocationTree.class, false)) {
                    String n = Extract.name(Extract.symbol(i));
                    own.add(n);
                    if (!n.matches("(de)?registerAnimated") || !i.getArguments().toString().equals("this")) {
                        continue;
                    }
                    if (n.startsWith("reg")) {
                        at.add(i);
                    } else {
                        takesOff.add(f.getName().toString());
                        // the form it was put on, and not the one it is in by now
                        Symbol from = i.getMethodSelect() instanceof MemberSelectTree o ? Extract.symbol(o.getExpression()) : null;
                        remembers |= Extract.isAnyField(from);
                        for (VariableTree v : Extract.all(f.getBody(), VariableTree.class, false)) {
                            remembers |= Extract.symbol(v) == from && Extract.all(v, ExpressionTree.class, false).stream().anyMatch(e -> Extract.isAnyField(Extract.symbol(e)));
                        }
                    }
                }
            }
        }
        List<String> left = new ArrayList<String>(calls.keySet().stream().filter(n -> n.matches("deinitialize|removed.*|stop.*|dispose|onRemove.*")).toList());
        boolean leaves = false;
        for (int i = 0; i < left.size(); i++) {
            leaves |= takesOff.contains(left.get(i));
            for (String n : calls.getOrDefault(left.get(i), Set.of())) {
                if (!left.contains(n)) {
                    left.add(n);
                }
            }
        }
        if (!leaves && !remembers) {
            for (MethodInvocationTree i : at) {
                x.say("AnimatesForever", i, "the form keeps it and animates it after it was removed; take it off in deinitialize");
            }
        }
    }

    /// Something that works once, in a field that all tests of the class share.
    private void sharedLatch(ClassTree t, Symbol.ClassSymbol s) {
        if (t.getModifiers().getAnnotations().toString().contains("PER_CLASS")) {
            x.out.marks.add("PER_CLASS:" + s.getQualifiedName());
        }
        List<String> kinds = new ArrayList<String>();
        for (Symbol.ClassSymbol c = s; c != null; c = c.getSuperclass() != null && c.getSuperclass().tsym instanceof Symbol.ClassSymbol up ? up : null) {
            kinds.add(c.getQualifiedName().toString());
        }
        int tests = 0;
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f) {
                tests += f.getModifiers().getAnnotations().toString().matches("(?s).*@(\\w+\\.)*(\\w*Test)\\b.*") ? 1 : 0;
            }
        }
        for (Tree m : tests > 1 ? t.getMembers() : List.<Tree>of()) {
            if (m instanceof VariableTree v && v.getInitializer() != null && Extract.symbol(v) != null && String.valueOf(Extract.symbol(v).type).matches(".*\\.(CountDownLatch|CompletableFuture|CyclicBarrier)")) {
                for (String k : kinds) {
                    x.say("LatchOfAllTests", v, "all tests of this class share it, and after the first it is open", "PER_CLASS:" + k);
                }
            }
        }
    }

    // ---- what the class library of a device has

    private static String library(String path) {
        return path.startsWith("Ports/CLDC11/src/") ? "CLDC" : path.startsWith("vm/JavaAPI/src/") ? "VM" : null;
    }

    private void offers(ClassTree t, Symbol.ClassSymbol s) {
        String l = library(x.path);
        if (l == null) {
            return;
        }
        x.out.marks.add(l + "_TYPE:" + s.getQualifiedName());
        if (!t.getTypeParameters().isEmpty()) {
            x.out.marks.add(l + "_GENERIC:" + s.getQualifiedName());
        }
        for (Tree m : t.getMembers()) {
            if (m instanceof MethodTree f) {
                x.out.marks.add(l + ":" + shape(Extract.symbol(f), s.getQualifiedName().toString()));
            }
        }
    }

    /// Name and number of parameters: enough to tell what is not there at all.
    private static String shape(Symbol m, String owner) {
        return m == null || m.type == null ? "?" : owner + "." + m.name + "/" + m.type.getParameterTypes().size();
    }

    private void device(MethodTree t) {
        if (!x.path.startsWith("CodenameOne/src/") && !x.path.startsWith("vm/ByteCodeTranslator/src/")) {
            return;
        }
        boolean core = x.path.startsWith("CodenameOne/src/");
        List<Tree> uses = new ArrayList<Tree>(Extract.all(t.getBody(), MethodInvocationTree.class, true));
        uses.addAll(Extract.all(t.getBody(), NewClassTree.class, true));
        for (Tree u : uses) {
            Symbol m = Extract.symbol(u);
            if (!(m instanceof Symbol.MethodSymbol) || m.owner == null || !m.owner.getQualifiedName().toString().startsWith("java.")) {
                continue;
            }
            for (String l : core ? List.of("CLDC", "VM") : List.of("VM")) {
                List<String> when = new ArrayList<String>();
                for (Type up : x.types.closure(m.owner.type)) {
                    when.add("!" + l + ":" + shape(m, up.tsym.getQualifiedName().toString()));
                }
                when.add(l + "_TYPE:" + m.owner.getQualifiedName());
                x.say("DeviceLacks", u, m.owner.name + "." + m.name + " is not in the class library of a device", when.toArray(new String[0]));
            }
        }
    }

    void typeArguments(ParameterizedTypeTree t) {
        Symbol s = Extract.symbol(t.getType());
        if (x.path.startsWith("CodenameOne/src/") && s instanceof Symbol.ClassSymbol c && c.getQualifiedName().toString().startsWith("java.")) {
            x.say("DeviceLacks", t, c.name + " takes no type argument in the class library of a device", "CLDC_TYPE:" + c.getQualifiedName(), "!CLDC_GENERIC:" + c.getQualifiedName());
        }
    }
}
