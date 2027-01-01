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

/// Code that reads source or markup character by character.
final class Text implements Group {
    private final Extract x;

    Text(Extract x) {
        this.x = x;
    }

    private static boolean is(ExpressionTree t, String chars) {
        return t instanceof LiteralTree l && l.getValue() instanceof Character c && chars.indexOf(c) >= 0;
    }

    @Override
    public void method(MethodTree t, Symbol.MethodSymbol s) {
        if (x.test) {
            return;
        }
        boolean quotes = false;
        boolean escapes = false;
        for (LiteralTree l : Extract.all(t.getBody(), LiteralTree.class, true)) {
            quotes |= is(l, "\"'`");
            escapes |= is(l, "\\");
        }
        boolean steps = false;
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            steps |= Extract.name(Extract.symbol(m)).equals("charAt");
        }
        if (steps) {
            boolean own = !escapes && toggles(t, quotes) | quoteByIndex(t, escapes);
            for (BinaryTree b : Extract.all(t.getBody(), BinaryTree.class, true)) {
                own |= b.getKind() == Tree.Kind.EQUAL_TO && is(b.getRightOperand(), "\"'");
            }
            if (own) {
                x.method.flags.add("SCANS_QUOTES");
            }
            brackets(t, quotes, escapes);
            words(t);
        }
        clipped(t);
        keywords(t);
        columns(t, s);
        grownAgain(t, s);
    }

    /// inText = !inText at every quote.
    private boolean toggles(MethodTree t, boolean quotes) {
        boolean found = false;
        for (IfTree i : Extract.all(t.getBody(), IfTree.class, true)) {
            boolean quote = false;
            for (BinaryTree b : Extract.all(i.getCondition(), BinaryTree.class, false)) {
                quote |= b.getKind() == Tree.Kind.EQUAL_TO && (is(b.getLeftOperand(), "\"'") || is(b.getRightOperand(), "\"'"));
            }
            for (AssignmentTree a : quote ? Extract.all(i.getThenStatement(), AssignmentTree.class, false) : List.<AssignmentTree>of()) {
                if (a.getExpression() instanceof UnaryTree n && n.getKind() == Tree.Kind.LOGICAL_COMPLEMENT && Extract.symbol(n.getExpression()) == Extract.symbol(a.getVariable())
                        && inThen(i, a)) {
                    x.say("QuotesByHand", a, "every quote ends or starts the text here, an escaped one too; use the lexer of the language");
                    found = true;
                }
            }
        }
        for (CompoundAssignmentTree a : quotes ? Extract.all(t.getBody(), CompoundAssignmentTree.class, true) : List.<CompoundAssignmentTree>of()) {
            if (a.getKind() == Tree.Kind.XOR_ASSIGNMENT && a.getExpression().toString().contains("'\"'")) {
                x.say("QuotesByHand", a, "every quote ends or starts the text here, an escaped one too; use the lexer of the language");
                found = true;
            }
        }
        return found;
    }

    private static boolean inThen(IfTree i, AssignmentTree a) {
        StatementTree s = i.getThenStatement();
        List<? extends StatementTree> ss = s instanceof BlockTree b ? b.getStatements() : List.of(s);
        for (StatementTree o : ss) {
            if (o instanceof ExpressionStatementTree e && e.getExpression() == a) {
                return true;
            }
        }
        return false;
    }

    /// The end of a quoted text looked up as the next quote, whatever is before or after it.
    private boolean quoteByIndex(MethodTree t, boolean escapes) {
        Set<Symbol> held = new HashSet<Symbol>();
        for (BinaryTree b : Extract.all(t.getBody(), BinaryTree.class, true)) {
            if (b.getKind() == Tree.Kind.EQUAL_TO && is(b.getRightOperand(), "\"'") && Extract.symbol(b.getLeftOperand()) != null) {
                held.add(Extract.symbol(b.getLeftOperand()));
            }
        }
        boolean found = false;
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            if (!Extract.name(Extract.symbol(m)).equals("indexOf") || m.getArguments().size() != 2 || escapes) {
                continue;
            }
            for (IdentifierTree i : Extract.all(m.getArguments().get(0), IdentifierTree.class, false)) {
                if (held.contains(Extract.symbol(i))) {
                    x.say("QuotesByHand", m, "a doubled or escaped quote ends the text early here");
                    found = true;
                    break;
                }
            }
        }
        return found;
    }

    /// Counts brackets, and has no case for the ones that are text.
    private void brackets(MethodTree t, boolean quotes, boolean escapes) {
        if (quotes || escapes) {
            return;
        }
        for (Tree loop : Extract.all(t.getBody(), Tree.class, true)) {
            if (!(loop instanceof ForLoopTree || loop instanceof WhileLoopTree)) {
                continue;
            }
            StatementTree body = loop instanceof ForLoopTree f ? f.getStatement() : ((WhileLoopTree) loop).getStatement();
            boolean opens = false;
            boolean closes = false;
            for (BinaryTree b : Extract.all(loop, BinaryTree.class, false)) {
                opens |= is(b.getRightOperand(), "({[") || is(b.getLeftOperand(), "({[");
                closes |= is(b.getRightOperand(), ")}]") || is(b.getLeftOperand(), ")}]");
            }
            for (CaseTree c : Extract.all(loop, CaseTree.class, false)) {
                for (ExpressionTree e : c.getExpressions()) {
                    opens |= is(e, "({[");
                    closes |= is(e, ")}]");
                }
            }
            boolean counts = false;
            for (UnaryTree u : Extract.all(body, UnaryTree.class, false)) {
                counts |= u.getKind().name().endsWith("DECREMENT") && String.valueOf(u.getExpression()).matches("(?i).*(depth|open|nest|level|closed|brace|paren|count).*");
            }
            for (CompoundAssignmentTree u : Extract.all(body, CompoundAssignmentTree.class, false)) {
                counts |= u.getExpression() instanceof ConditionalExpressionTree;
            }
            boolean skips = false;
            for (MethodInvocationTree m : Extract.all(body, MethodInvocationTree.class, false)) {
                skips |= Extract.name(Extract.symbol(m)).matches("skip([A-Z].*)?");
            }
            if (opens && closes && counts && !skips) {
                x.say("BracketsByHand", loop, "counts brackets and skips none that is quoted or escaped");
            }
        }
    }

    /// Looks for the start of a name as letters and digits alone.
    private void words(MethodTree t) {
        if (t.toString().contains("'_'")) {
            return;
        }
        for (WhileLoopTree w : Extract.all(t.getBody(), WhileLoopTree.class, true)) {
            for (MethodInvocationTree m : Extract.all(w.getCondition(), MethodInvocationTree.class, false)) {
                if (Extract.name(Extract.symbol(m)).equals("isLetterOrDigit")) {
                    x.say("NameWithoutUnderscore", w, "a name can hold an underscore, and is cut in two here");
                }
            }
        }
    }

    /// Cuts a window out of a text and hands it to code that counts quotes from the start.
    private void clipped(MethodTree t) {
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, true)) {
            for (ExpressionTree a : m.getArguments()) {
                if (a instanceof MethodInvocationTree c && Extract.name(Extract.symbol(c)).equals("substring") && c.getArguments().get(0).toString().contains("Math.max(0")
                        && x.key(Extract.symbol(m)) != null) {
                    x.say("ClippedBeforeQuotes", m, "the window can start inside a quoted text, which turns every quote around", "SCANS_QUOTES:" + x.key(Extract.symbol(m)));
                }
            }
        }
    }

    /// Looks for the keywords of a language in its text, comments and strings included.
    private void keywords(MethodTree t) {
        for (EnhancedForLoopTree f : Extract.all(t.getBody(), EnhancedForLoopTree.class, true)) {
            String over = f.getExpression().toString();
            if (!over.contains("\"class\"") && !over.contains("\"import\"") && !over.contains("\"function\"")) {
                continue;
            }
            for (MethodInvocationTree m : Extract.all(f.getStatement(), MethodInvocationTree.class, false)) {
                if (Extract.name(Extract.symbol(m)).matches("(?i).*(indexOf|find|search).*")
                        && m.getArguments().stream().anyMatch(a -> Extract.symbol(a) == Extract.symbol(f.getVariable()))) {
                    x.say("KeywordsByHand", m, "finds the word in a comment or a string as well");
                    break;
                }
            }
        }
    }

    /// Looks back to the start of the line, for every token.
    private void columns(MethodTree t, Symbol.MethodSymbol s) {
        for (MethodInvocationTree m : Extract.all(t.getBody(), MethodInvocationTree.class, false)) {
            if (Extract.name(Extract.symbol(m)).equals("lastIndexOf") && m.getArguments().size() == 2 && is(m.getArguments().get(0), "\n")
                    && Extract.symbol(m.getMethodSelect() instanceof MemberSelectTree o ? o.getExpression() : null) instanceof Symbol.VarSymbol v
                    && (v.flags() & Flags.PARAMETER) != 0) {
                x.say("LineStartEveryTime", m, "goes back to the start of the line in every round of a loop, and a line can be the whole text", "SAME_TEXT:" + x.key(s));
            }
        }
    }

    /// Puts a piece at the end of a stored text and works the whole out again, once for every piece.
    private void grownAgain(MethodTree t, Symbol.MethodSymbol s) {
        for (AssignmentTree a : Extract.all(t.getBody(), AssignmentTree.class, false)) {
            if (a.getExpression() instanceof BinaryTree b && b.getKind() == Tree.Kind.PLUS && "java.lang.String".equals(Extract.typeName(b))
                    && Extract.isAnyField(Extract.symbol(b.getLeftOperand())) && Extract.symbol(b.getRightOperand()) == Extract.symbol(a.getVariable())
                    && Extract.symbol(a.getVariable()) instanceof Symbol.VarSymbol v && (v.flags() & Flags.PARAMETER) != 0) {
                x.say("GrowsPieceByPiece", a, "copies and measures all that is there for every piece", "IN_LOOP:" + x.key(s));
            }
        }
    }
}
