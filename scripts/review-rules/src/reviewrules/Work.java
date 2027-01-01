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

/// How much is done or allocated, and who decides it.
final class Work implements Group {
    private final Extract x;

    Work(Extract x) {
        this.x = x;
    }

    @Override
    public void method(MethodTree t, Symbol.MethodSymbol s) {
        once(t);
        if (x.test) {
            return;
        }
        refuses(t);
        sum(t, s);
        declared(t);
        overshoots(t);
        again(t, s);
        skips(t);
        if (x.path.contains("/codename1/script/") && !x.path.matches(".*/(Lexer|\\w*Parser)\\.java")) {
            charged(t, s);
        }
    }

    /// Notes a method that refuses a parameter with an exception.
    private void refuses(MethodTree t) {
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
            for (ThrowTree w : Extract.all(i.getThenStatement(), ThrowTree.class, false)) {
                if (Extract.typeName(w.getExpression()).matches("java\\.lang\\.(IllegalArgumentException|(Array|String)?IndexOutOfBoundsException)") && usesParameter(i.getCondition())) {
                    x.method.flags.add("REFUSES");
                }
            }
        }
    }

    private static boolean usesParameter(Tree in) {
        for (IdentifierTree i : Extract.all(in, IdentifierTree.class, false)) {
            if (Extract.symbol(i) instanceof Symbol.VarSymbol v && (v.flags() & Flags.PARAMETER) != 0) {
                return true;
            }
        }
        return false;
    }

    /// index + count > size: the sum of two numbers from outside can turn negative.
    private void sum(MethodTree t, Symbol.MethodSymbol s) {
        if ((s.flags() & Flags.PRIVATE) != 0) {
            return;
        }
        Set<Symbol> params = new HashSet<Symbol>();
        for (VariableTree p : t.getParameters()) {
            params.add(Extract.symbol(p));
        }
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, false)) {
            if (Extract.all(i.getThenStatement(), ThrowTree.class, false).isEmpty() && Extract.all(i.getThenStatement(), ReturnTree.class, false).isEmpty()) {
                continue;
            }
            for (BinaryTree b : Extract.all(i.getCondition(), BinaryTree.class, false)) {
                if (b.getKind() != Tree.Kind.GREATER_THAN && b.getKind() != Tree.Kind.GREATER_THAN_EQUAL || !(b.getLeftOperand() instanceof BinaryTree p)) {
                    continue;
                }
                if (p.getKind() == Tree.Kind.PLUS && "int".equals(Extract.typeName(p)) && params.contains(Extract.symbol(p.getLeftOperand()))
                        && params.contains(Extract.symbol(p.getRightOperand())) && !i.getCondition().toString().contains(p + " < 0") && b.getRightOperand().toString().matches("(?s).*(length(\\(\\))?|size(\\(\\))?|Count)")) {
                    x.say("SumOverflows", b, "turns negative for a large number and passes; compare one with the size less the other");
                }
            }
        }
    }

    /// Allocates as much as the input says there is.
    private void declared(MethodTree t) {
        String text = t.toString();
        Set<Symbol> said = new HashSet<Symbol>();
        for (NewArrayTree a : Extract.all(t.getBody(), NewArrayTree.class, false)) {
            for (ExpressionTree d : a.getDimensions()) {
                for (VariableTree w : Extract.all(t.getBody(), VariableTree.class, false)) {
                    if (Extract.symbol(d) != null && Extract.symbol(w) == Extract.symbol(d) && w.getInitializer() != null
                            && w.getInitializer().toString().matches("(?s).*\\.(readInt|readLong|readUnsignedInt|readVInt)\\(.*")
                            && !text.matches("(?s).*\\b" + w.getName() + " (<|>).*") && said.add(Extract.symbol(w))) {
                        x.say("SizeFromInput", a, "allocates what the input declares, before it is known to be there");
                    }
                }
            }
        }
    }

    private static boolean used(Tree in, Symbol s) {
        return Extract.all(in, IdentifierTree.class, true).stream().anyMatch(i -> Extract.symbol(i) == s);
    }

    /// One read of a stream for what can arrive in parts.
    private void once(MethodTree t) {
        for (BlockTree b : Extract.all(t.getBody(), BlockTree.class, true)) {
            Map<Symbol, Integer> fresh = new HashMap<Symbol, Integer>();
            for (StatementTree s : b.getStatements()) {
                if (s instanceof VariableTree v && v.getInitializer() instanceof NewArrayTree && "byte[]".equals(String.valueOf(v.getType()))
                        && !v.getInitializer().toString().endsWith("[1]")) {
                    fresh.put(Extract.symbol(v), 0);
                }
                if (s instanceof VariableTree v && v.getInitializer() instanceof MethodInvocationTree m && Extract.name(Extract.symbol(m)).equals("read")
                        && "int".equals(Extract.typeName(m)) && m.getMethodSelect() instanceof MemberSelectTree) {
                    for (ExpressionTree a : m.getArguments()) {
                        if (fresh.containsKey(Extract.symbol(a)) && reads(b, Extract.symbol(a)) == 1 && !tested(b, Extract.symbol(v)) && used(b, Extract.symbol(v))) {
                            x.say("ReadsOnce", m, "one read can bring a part of it; read until all is there");
                        }
                    }
                }
            }
        }
    }

    /// Whether the number of bytes is held against something other than a small number.
    private static boolean tested(Tree in, Symbol n) {
        for (BinaryTree b : Extract.all(in, BinaryTree.class, false)) {
            if (Extract.symbol(b.getLeftOperand()) == n && b.getKind().name().matches("(NOT_)?EQUAL_TO|LESS_THAN") && !(b.getRightOperand() instanceof LiteralTree l && Integer.valueOf(0).equals(l.getValue()))
                    && !(b.getRightOperand() instanceof UnaryTree)) {
                return true;
            }
        }
        return false;
    }

    private static int reads(Tree in, Symbol buffer) {
        int n = 0;
        for (MethodInvocationTree m : Extract.all(in, MethodInvocationTree.class, true)) {
            if (Extract.name(Extract.symbol(m)).startsWith("read") && m.getArguments().stream().anyMatch(a -> Extract.symbol(a) == buffer)) {
                n++;
            }
        }
        return n;
    }

    /// Appends a whole text until there is enough, which can be far more than enough.
    private void overshoots(MethodTree t) {
        for (WhileLoopTree w : Extract.all(t.getBody(), WhileLoopTree.class, false)) {
            if (!w.getCondition().toString().matches("(?s)\\(\\w+\\.length\\(\\) < .*")) {
                continue;
            }
            for (MethodInvocationTree m : Extract.all(w.getStatement(), MethodInvocationTree.class, false)) {
                if (Extract.name(Extract.symbol(m)).equals("append") && m.getArguments().size() == 1 && "java.lang.String".equals(Extract.typeName(m.getArguments().get(0)))
                        && !(m.getArguments().get(0) instanceof LiteralTree) && !m.getArguments().toString().contains("substring(")) {
                    x.say("AppendsPastTheEnd", m, "copies the whole text although only a part is missing");
                }
            }
        }
    }

    /// Walks to everything a node leads to, and a second way to the same node walks it again.
    private void again(MethodTree t, Symbol.MethodSymbol s) {
        if (t.toString().matches("(?s).*\\b(visited|seen|done|depth|known|visiting|checked)\\b.*")) {
            return;
        }
        for (VariableTree p : t.getParameters()) {
            if (Extract.typeName(p).matches("java\\.util\\.\\w*(Set|Map|List|Collection)")) {
                return;
            }
        }
        for (EnhancedForLoopTree f : Extract.all(t.getBody(), EnhancedForLoopTree.class, false)) {
            if (f.getExpression().toString().matches("(?i).*(interfaces|depend|imports|extends|references).*")) {
                for (MethodInvocationTree i : Extract.all(f, MethodInvocationTree.class, false)) {
                    if (Extract.symbol(i) == s) {
                        x.say("VisitsAgain", i, "what is shared is visited once for every way to it");
                    }
                }
            }
        }
    }

    /// A file can be skipped past its end without a word.
    /// Whether a stream is made here over bytes that are all there, which skips no further than they go.
    private static boolean inMemory(MethodTree t, MethodInvocationTree m) {
        Symbol on = m.getMethodSelect() instanceof MemberSelectTree o ? Extract.symbol(o.getExpression()) : null;
        for (VariableTree v : Extract.all(t.getBody(), VariableTree.class, false)) {
            if (on != null && Extract.symbol(v) == on && v.getInitializer() instanceof NewClassTree n && n.getArguments().size() == 1
                    && n.getArguments().get(0) instanceof NewClassTree b && Extract.typeName(b).equals("java.io.ByteArrayInputStream")) {
                return true;
            }
        }
        return false;
    }

    private void skips(MethodTree t) {
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            String k = x.key(Extract.symbol(m));
            if (t.getName().toString().startsWith("skip") && t.getParameters().size() == 1) {
                return;
            }
            String on = m.getMethodSelect() instanceof MemberSelectTree o ? Extract.typeName(o.getExpression()) : "";
            if (!inMemory(t, m) && on.matches("java\\.io\\.(Data|File|Buffered)InputStream") && k != null && k.matches("java\\.io\\.\\w*InputStream\\.(skip\\(long,|skipBytes\\(int,)\\)")) {
                x.say("SkipsPastTheEnd", m, "a file input stream skips past its end and says it did; read a byte to know");
            }
        }
    }

    // ---- scripts: what grows with the data of a script is paid for

    private static final String PAYS = "charge.*|step|check.*|iterate|tick|call|limitSize|made|read|scan|paced|piece";

    private void charged(MethodTree t, Symbol.MethodSymbol s) {
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            Symbol c = Extract.symbol(m);
            if (c != null && c != s && !takesContext(c) && x.key(c) != null && x.key(c).contains(".script.") && takesContext(s) && !paid(m, t)) {
                x.out.marks.add("CALLED_UNPAID:" + x.key(c));
            }
        }
        String n = Extract.name(s);
        if (n.startsWith("charge")) {
            for (StatementTree i : t.getBody().getStatements()) {
                if (i instanceof IfTree f && f.getElseStatement() == null && f.getCondition().toString().contains(" > 0")) {
                    x.say("ChargesNothing", f, "the caller goes on and does the work that was not charged for");
                }
            }
            return;
        }
        for (Tree l : grows(t.getBody())) {
            boolean inside = Extract.all(l, MethodInvocationTree.class, false).stream().anyMatch(i -> Extract.name(Extract.symbol(i)).matches("charge|paced|once"));
            if (!paid(l, t) && !inside) {
                // what has no context to charge is paid for by whoever calls it
                String[] when = takesContext(s) ? new String[0] : new String[] {"CALLED_UNPAID:" + x.key(s)};
                x.say("NotCharged", l, "work or memory that grows with the data of a script, and nothing is charged for it", when);
            }
        }
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            Symbol c = Extract.symbol(m);
            if (!(c instanceof Symbol.MethodSymbol) || c.owner.members() == null || c == s || Extract.name(c).equals(n) || takesContext(c)) {
                continue;
            }
            for (Symbol o : c.owner.members().getSymbolsByName(c.name)) {
                if (o != c && o instanceof Symbol.MethodSymbol && takesContext(o)) {
                    x.say("UnpaidOverload", m, "there is one that takes the context and charges for the work");
                    break;
                }
            }
        }
    }

    private static boolean takesContext(Symbol m) {
        for (Type p : m.type.getParameterTypes()) {
            if (p.tsym != null && p.tsym.name.contentEquals("Ctx")) {
                return true;
            }
        }
        return false;
    }

    private static List<Tree> grows(Tree in) {
        List<Tree> r = new ArrayList<Tree>();
        List<Tree> looped = new ArrayList<Tree>();
        for (ForLoopTree f : Extract.all(in, ForLoopTree.class, false)) {
            looped.addAll(Extract.all(f, MethodInvocationTree.class, false));
            if (f.getCondition() != null && !f.getCondition().toString().matches("(?s).*(\\.length\\b(?!\\()| \\d+$|digits|width|prec).*")) {
                r.add(f);
            }
        }
        for (MethodInvocationTree i : Extract.all(in, MethodInvocationTree.class, false)) {
            if (Extract.name(Extract.symbol(i)).matches("addAll|replace|concat") || Extract.name(Extract.symbol(i)).equals("append") && looped.contains(i) && i.getArguments().get(0) instanceof MethodInvocationTree
                    && "java.lang.String".equals(Extract.typeName(i.getArguments().get(0)))) {
                r.add(i);
            }
        }
        for (NewClassTree n : Extract.all(in, NewClassTree.class, false)) {
            if (Extract.typeName(n).matches("java\\.util\\.\\w*(List|Set|Map)") && n.getArguments().size() == 1 && !"int".equals(Extract.typeName(n.getArguments().get(0)))) {
                r.add(n);
            }
        }
        return r;
    }

    /// Whether the smallest branch around it charges.
    private boolean paid(Tree at, MethodTree m) {
        long p = x.places.getStartPosition(x.unit, at);
        long e = x.places.getEndPosition(x.unit, at);
        List<Tree> around = new ArrayList<Tree>(List.of(m));
        for (Tree c : Extract.all(m.getBody(), Tree.class, false)) {
            if ((c instanceof CaseTree || c instanceof IfTree) && x.places.getStartPosition(x.unit, c) <= p && x.places.getEndPosition(x.unit, c) >= e) {
                around.add(c instanceof IfTree i ? i.getThenStatement() : c);
            }
        }
        Tree smallest = m;
        for (Tree a : around) {
            boolean named = a == m || a instanceof CaseTree || a instanceof BlockTree;
            if (named && x.places.getStartPosition(x.unit, a) <= p && x.places.getEndPosition(x.unit, a) >= e
                    && x.places.getEndPosition(x.unit, a) - x.places.getStartPosition(x.unit, a) > 0) {
                smallest = a;
            }
            for (MethodInvocationTree i : Extract.all(a, MethodInvocationTree.class, false)) {
                if (a == smallest && a != m && Extract.name(Extract.symbol(i)).matches(PAYS)) {
                    return true;
                }
            }
        }
        // what the method itself charges counts when it does so before it branches
        for (StatementTree s : m.getBody().getStatements()) {
            if (x.places.getEndPosition(x.unit, s) < p && s instanceof ExpressionStatementTree) {
                for (MethodInvocationTree i : Extract.all(s, MethodInvocationTree.class, false)) {
                    if (Extract.name(Extract.symbol(i)).matches(PAYS)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
