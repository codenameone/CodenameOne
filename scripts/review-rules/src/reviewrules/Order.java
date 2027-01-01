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

/// What happens before what: others are told too early, a step is taken before the next one is known to work,
/// and a result that arrives late replaces a newer one.
final class Order implements Group {
    private final Extract x;

    Order(Extract x) {
        this.x = x;
    }

    @Override
    public void method(MethodTree t, Symbol.MethodSymbol s) {
        if (x.test) {
            return;
        }
        askedBeforeTelling(t, s);
        joinsAfterTelling(t, s);
        lateSequence(t, s);
        lateResult(t, s);
        timer(t);
        for (BlockTree b : Extract.all(t.getBody(), BlockTree.class, true)) {
            removesFirst(b);
            changedBeforeTry(b);
            reservedFirst(t, b, s);
        }
    }

    private long at(Tree t) {
        return x.places.getStartPosition(x.unit, t);
    }

    /// What a collection answered before listeners ran is acted on after they ran.
    private void askedBeforeTelling(MethodTree t, Symbol.MethodSymbol s) {
        if (s.isConstructor()) {
            return;
        }
        List<MethodInvocationTree> calls = Extract.all(t.getBody(), MethodInvocationTree.class, false);
        for (MethodInvocationTree w : calls) {
            Symbol f = on(w);
            if (!Extract.isAnyField(f) || f.owner != s.owner || w.getArguments().isEmpty() || !Extract.name(Extract.symbol(w)).matches("put|remove")) {
                continue;
            }
            if (w.getArguments().size() == 1 && String.valueOf(x.key(Extract.symbol(w))).matches("java\\.util\\.\\w*(List|Set|Collection|Deque|Queue)\\.remove\\(java\\.lang\\.Object,\\)")) {
                // gone already is as good
                continue;
            }
            String same = w.getArguments().get(0).toString();
            Symbol which = Extract.symbol(w.getArguments().get(0));
            long asked = -1;
            for (MethodInvocationTree r : calls) {
                if (on(r) == f && Extract.name(Extract.symbol(r)).matches("get|containsKey|contains") && r.getArguments().get(0).toString().equals(same)
                        && Extract.symbol(r.getArguments().get(0)) == which && at(r) < at(w)) {
                    asked = Math.max(asked, at(r));
                }
            }
            if (asked < 0 || fills(t.getBody(), w)) {
                continue;
            }
            for (MethodInvocationTree c : calls) {
                String k = x.key(Extract.symbol(c));
                if (k != null && !k.startsWith("java.") && answersNothing(c) && at(c) > asked && at(c) < at(w) && !inside(c, w) && reaches(t.getBody(), c, w)) {
                    x.say("ActsOnOldAnswer", w, f + " was asked before listeners ran and is changed after; they can have changed it", "NOTIFIES:" + k);
                }
            }
        }
    }

    /// A value put where there was none: whoever put one there first put the same.
    private boolean fills(Tree body, MethodInvocationTree w) {
        if (!Extract.name(Extract.symbol(w)).equals("put")) {
            return false;
        }
        for (IfTree i : Extract.all(body, IfTree.class, false)) {
            String asks = i.getCondition().toString();
            boolean none = asks.endsWith(" == null)") || asks.matches("\\(!\\w+\\.containsKey\\(.*\\)\\)");
            boolean some = asks.endsWith(" != null)") || asks.matches("\\(\\w+\\.containsKey\\(.*\\)\\)");
            if (none && inside(w, i.getThenStatement())) {
                return true;
            }
            if (some && (i.getElseStatement() != null ? inside(w, i.getElseStatement())
                    : at(i) < at(w) && !inside(w, i) && !Extract.all(i.getThenStatement(), ReturnTree.class, false).isEmpty())) {
                return true;
            }
        }
        return false;
    }

    /// Nothing but yes or no: a call that is made for what it does. One that makes a value is a cache being filled.
    private static boolean answersNothing(MethodInvocationTree c) {
        return Extract.typeName(c).matches("void|boolean|");
    }

    /// Whether the code after a call is run when the call was: no return or throw ends its block first.
    private boolean reaches(Tree body, Tree call, Tree later) {
        for (BlockTree b : Extract.all(body, BlockTree.class, false)) {
            StatementTree last = b.getStatements().isEmpty() ? null : b.getStatements().get(b.getStatements().size() - 1);
            if (inside(call, b) && !inside(later, b) && (last instanceof ReturnTree || last instanceof ThrowTree || last instanceof BreakTree || last instanceof ContinueTree)) {
                return false;
            }
        }
        return true;
    }

    private boolean inside(Tree a, Tree b) {
        return at(a) >= at(b) && x.places.getEndPosition(x.unit, a) <= x.places.getEndPosition(x.unit, b);
    }

    private static Symbol on(MethodInvocationTree m) {
        return m.getMethodSelect() instanceof MemberSelectTree s ? Extract.symbol(s.getExpression()) : null;
    }

    /// An object that takes its place in a queue or chain only after somebody else's code ran.
    private void joinsAfterTelling(MethodTree t, Symbol.MethodSymbol s) {
        for (AssignmentTree a : Extract.all(t.getBody(), AssignmentTree.class, false)) {
            if (!(a.getVariable() instanceof IdentifierTree) || !(a.getExpression() instanceof IdentifierTree i) || !i.getName().contentEquals("this") || !Extract.isField(Extract.symbol(a.getVariable()))) {
                continue;
            }
            for (MethodInvocationTree c : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
                String k = x.key(Extract.symbol(c));
                if (k != null && answersNothing(c) && at(c) < at(a) && reaches(t.getBody(), c, a)) {
                    x.say("JoinsAfterTelling", c, "others run here before this object has taken its place in " + Extract.symbol(a.getVariable()), "NOTIFIES:" + k);
                }
            }
        }
    }

    /// Takes something away, and then a step that can refuse its argument.
    private void removesFirst(BlockTree b) {
        List<? extends StatementTree> ss = b.getStatements();
        for (int i = 1; i < ss.size(); i++) {
            MethodInvocationTree one = own(ss.get(i - 1));
            MethodInvocationTree two = own(ss.get(i));
            if (one == null || two == null || !Extract.name(Extract.symbol(one)).matches("(remove|delete|clear|reset|detach|drop|take|pop|close|release).*")) {
                continue;
            }
            for (ExpressionTree a : two.getArguments()) {
                if (Extract.symbol(a) instanceof Symbol.VarSymbol p && (p.flags() & Flags.PARAMETER) != 0 && x.key(Extract.symbol(two)) != null
                        && one.getArguments().stream().noneMatch(o -> Extract.symbol(o) == p)) {
                    x.say("RemovesThenRefuses", one, "gone already when " + Extract.name(Extract.symbol(two)) + " refuses " + p + "; check it first",
                            "REFUSES:" + x.key(Extract.symbol(two)));
                    break;
                }
            }
        }
    }

    private static MethodInvocationTree own(StatementTree s) {
        return s instanceof ExpressionStatementTree e && e.getExpression() instanceof MethodInvocationTree m
                && (m.getMethodSelect() instanceof IdentifierTree || m.getMethodSelect().toString().startsWith("this.")) ? m : null;
    }

    /// State that a finally puts back is changed before the try, with something between that can fail.
    private void changedBeforeTry(BlockTree b) {
        List<? extends StatementTree> ss = b.getStatements();
        for (int i = 2; i < ss.size(); i++) {
            if (!(ss.get(i) instanceof TryTree t) || t.getFinallyBlock() == null) {
                continue;
            }
            Set<Symbol> back = new HashSet<Symbol>();
            for (AssignmentTree a : Extract.all(t.getFinallyBlock(), AssignmentTree.class, false)) {
                if (Extract.isField(Extract.symbol(a.getVariable())) && Extract.symbol(a.getExpression()) instanceof Symbol.VarSymbol w && !Extract.isAnyField(w)) {
                    back.add(Extract.symbol(a.getVariable()));
                }
            }
            Tree last = null;
            int first = -1;
            for (int k = 0; k < i; k++) {
                if (last != null && k > first && !Extract.all(ss.get(k), MethodInvocationTree.class, false).isEmpty()) {
                    x.say("ChangedBeforeTry", last, "stays changed when what runs before the try fails; move it into the try");
                    break;
                }
                for (Map.Entry<Symbol, Tree> c : x.changes(ss.get(k)).entrySet()) {
                    if (back.contains(c.getKey()) && !putsBack(ss.get(k), c.getKey()) && (last == null || first == k && at(c.getValue()) > at(last))) {
                        last = c.getValue();
                        first = k;
                    }
                }
            }
        }
    }

    /// Whether the statement has a try of its own that does.
    private static boolean putsBack(Tree s, Symbol what) {
        for (TryTree t : Extract.all(s, TryTree.class, false)) {
            for (AssignmentTree a : t.getFinallyBlock() == null ? List.<AssignmentTree>of() : Extract.all(t.getFinallyBlock(), AssignmentTree.class, false)) {
                if (Extract.symbol(a.getVariable()) == what) {
                    return true;
                }
            }
        }
        return false;
    }

    /// A name is taken before the work it is taken for, and is still taken when that fails.
    private void reservedFirst(MethodTree m, BlockTree b, Symbol.MethodSymbol s) {
        List<? extends StatementTree> ss = b.getStatements();
        for (int i = 0; i < ss.size(); i++) {
            if (!(ss.get(i) instanceof ExpressionStatementTree e) || !(e.getExpression() instanceof MethodInvocationTree a)
                    || !Extract.name(Extract.symbol(a)).equals("add") || !Extract.isAnyField(on(a)) || on(a).owner != s.owner
                    || !Extract.typeName(((MemberSelectTree) a.getMethodSelect()).getExpression()).matches("java\\.util\\.\\w*Set")) {
                continue;
            }
            for (int k = i + 1; k < ss.size(); k++) {
                if (ss.get(k) instanceof TryTree t && !t.getCatches().isEmpty()
                        && !m.getBody().toString().contains(Extract.name(on(a)) + ".remove(")) {
                    x.say("ReservedThenFails", a, "stays in " + on(a) + " when the work below fails");
                    break;
                }
            }
        }
    }

    /// A number that says which request is the newest is taken when an answer arrives, not when it is asked for.
    private void lateSequence(MethodTree t, Symbol.MethodSymbol s) {
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, true)) {
            if (v.getInitializer() instanceof UnaryTree u && u.getKind().name().endsWith("INCREMENT") && Extract.isField(Extract.symbol(u.getExpression()))) {
                Symbol f = Extract.symbol(u.getExpression());
                for (BinaryTree c : Extract.all(t.getBody(), BinaryTree.class, true)) {
                    if (c.getKind().name().matches("(NOT_)?EQUAL_TO") && (Extract.symbol(c.getLeftOperand()) == f && Extract.symbol(c.getRightOperand()) == Extract.symbol(v)
                            || Extract.symbol(c.getRightOperand()) == f && Extract.symbol(c.getLeftOperand()) == Extract.symbol(v))) {
                        x.say("NumberedOnArrival", v, "counts answers, not requests: a late answer to an old request becomes the newest", "GETS_ANSWER:" + x.key(s));
                        return;
                    }
                }
            }
        }
    }

    /// A value worked out on this thread is stored by code that runs later, with nothing to say which is newer.
    private void lateResult(MethodTree t, Symbol.MethodSymbol s) {
        Set<Symbol> got = new HashSet<Symbol>();
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, true)) {
            ExpressionTree i = v.getInitializer();
            if (i instanceof MethodInvocationTree || i instanceof NewArrayTree) {
                got.add(Extract.symbol(v));
            }
        }
        for (MethodInvocationTree c : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            String k = x.key(Extract.symbol(c));
            if (k == null || !k.matches("com\\.codename1\\.ui\\.(Display|CN|CN1Constants)\\.callSerially(AndWait)?\\(.*")
                    || c.getArguments().isEmpty() || !(c.getArguments().get(0) instanceof LambdaExpressionTree l)) {
                continue;
            }
            boolean asks = false;
            for (IfTree i : Extract.all(l.getBody(), IfTree.class, true)) {
                asks |= x.comparesWithNow(i.getCondition());
            }
            if (asks || c != l && !beside(t, c, s)) {
                continue;
            }
            for (AssignmentTree a : Extract.all(l.getBody(), AssignmentTree.class, false)) {
                Symbol f = Extract.symbol(a.getVariable());
                if (Extract.isField(f) && f.owner == s.owner && !Extract.isSwitch(a) && uses(a.getExpression(), got)) {
                    x.say("OlderReplacesNewer", a, "two of these can run at once, and the slower one is stored last");
                    return;
                }
            }
            for (MethodInvocationTree i : Extract.all(l.getBody(), MethodInvocationTree.class, false)) {
                Symbol to = Extract.symbol(i);
                if (x.key(to) != null && to.owner == s.owner && (to.flags() & Flags.STATIC) == 0 && uses(i, got)) {
                    x.say("OlderReplacesNewer", i, "a slow answer to an old request is shown over a newer one; compare the request first", "WRITES:" + x.key(to));
                    return;
                }
            }
        }
    }

    /// Whether the call is made beside the event thread: in a thread started here, or by a method that waits for it.
    private boolean beside(MethodTree t, MethodInvocationTree c, Symbol.MethodSymbol s) {
        if (Extract.name(Extract.symbol(c)).endsWith("AndWait")) {
            return true;
        }
        for (MethodInvocationTree o : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            if (Extract.name(Extract.symbol(o)).matches("startThread|scheduleBackgroundTask|submit|execute") && o != c && inside(c, o)) {
                return true;
            }
        }
        return false;
    }

    private static boolean uses(Tree in, Set<Symbol> which) {
        for (IdentifierTree i : Extract.all(in, IdentifierTree.class, true)) {
            if (which.contains(Extract.symbol(i))) {
                return true;
            }
        }
        return false;
    }

    /// A fixed wait started by something that itself has only so long.
    private void timer(MethodTree t) {
        Set<Symbol> deadlines = new HashSet<Symbol>();
        for (VariableTree v : Extract.all(t, VariableTree.class, true)) {
            if (v.getName().toString().matches("(?i)(deadline|until|endtime|expires|timeoutAt).*|.*Deadline") && Extract.typeName(v).matches("long|java\\.time\\.Instant")) {
                x.method.flags.add("HAS_DEADLINE");
                deadlines.add(Extract.symbol(v));
            }
        }
        for (MethodInvocationTree c : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            if (String.valueOf(x.key(Extract.symbol(c))).matches("com\\.codename1\\.ui\\.(CN|CN1Constants|Display)\\.setTimeout\\(.*") && !x.path.matches(".*/ui/(CN|Display)\\.java") && c.getArguments().size() == 2
                    && (c.getArguments().get(0) instanceof LiteralTree || c.getArguments().get(0).toString().matches("(?s).*[A-Z][A-Z0-9]*_?[A-Z0-9_]+.*"))
                    && !uses(c, deadlines)) {
                x.say("TimerPastDeadline", c, "waits a fixed time, and whoever asked has a deadline", "UNDER_DEADLINE:" + x.key(Extract.symbol(t)));
            }
        }
    }
}
