/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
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
package cn1rules;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import net.sourceforge.pmd.lang.java.ast.ASTAnonymousClassDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTArgumentList;
import net.sourceforge.pmd.lang.java.ast.ASTAssignableExpr.ASTNamedReferenceExpr;
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTBlock;
import net.sourceforge.pmd.lang.java.ast.ASTBooleanLiteral;
import net.sourceforge.pmd.lang.java.ast.ASTBreakStatement;
import net.sourceforge.pmd.lang.java.ast.ASTContinueStatement;
import net.sourceforge.pmd.lang.java.ast.ASTReturnStatement;
import net.sourceforge.pmd.lang.java.ast.ASTThrowStatement;
import net.sourceforge.pmd.lang.java.ast.ASTConditionalExpression;
import net.sourceforge.pmd.lang.java.ast.ASTConstructorCall;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTFieldAccess;
import net.sourceforge.pmd.lang.java.ast.ASTIfStatement;
import net.sourceforge.pmd.lang.java.ast.ASTInfixExpression;
import net.sourceforge.pmd.lang.java.ast.ASTLambdaExpression;
import net.sourceforge.pmd.lang.java.ast.ASTLiteral;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTUnaryExpression;
import net.sourceforge.pmd.lang.java.ast.ASTVariableAccess;
import net.sourceforge.pmd.lang.java.ast.ASTVariableId;
import net.sourceforge.pmd.lang.java.ast.JavaNode;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/**
 * Follows the paths that start at an asynchronous entry point: a lambda or an anonymous class
 * handed to one of the calls below, and the methods of the same class it calls. Reports a
 * field that such a path writes and another method writes as well, when nothing on the way asks
 * whether the callback is still wanted. That holds on one thread too: the order is what is not
 * certain.
 */
public class LateCallback extends AbstractJavaRulechainRule {
    private static final Pattern LATER = Pattern.compile("callSerially|callSeriallyAndWait|callSeriallyOnIdle|off|ready|except|onResult|onComplete"
            + "|thenAccept|thenApply|whenComplete|addResponseListener|addResponseCodeListener|addExceptionListener"
            + "|fetchAs\\w+|getAs\\w+Async|\\w*Async|timer|schedule|scheduleAtFixedRate|setTimeout|scheduleBackgroundTask"
            + "|execute|submit|startThread|run\\w*Later|post|postDelayed");

    private static final Pattern ORDERED = Pattern.compile("callSerially|post|runLater|run\\w*Later");
    private static final Pattern ENDED = Pattern.compile("(?i)(is|was|m)?(current|stale|cancell?ed|disposed|closed|stopped|destroyed"
            + "|removed|released|abandoned|finished|settled|superseded)");

    public LateCallback() {
        super(ASTLambdaExpression.class, ASTAnonymousClassDeclaration.class);
    }

    @Override
    public Object visit(ASTLambdaExpression callback, Object data) {
        return judge(callback, callback, data);
    }

    @Override
    public Object visit(ASTAnonymousClassDeclaration callback, Object data) {
        return judge(callback, callback.getParent(), data);
    }

    private Object judge(JavaNode callback, JavaNode argument, Object data) {
        String entry = entry(argument);
        ASTExecutableDeclaration owner = Trees.method(argument);
        if (entry == null || owner == null) {
            return null;
        }
        Map<String, JavaNode> writes = new LinkedHashMap<>();
        collect(callback, callback, writes);
        java.util.Set<JavaNode> own = new java.util.HashSet<>(writes.values());
        boolean asks = asks(callback);
        for (ASTMethodDeclaration m : callback.descendants(ASTMethodCall.class).crossFindBoundaries().toStream()
                .flatMap(c -> Trees.sameClass(c).stream()).filter(m -> m.ancestors().none(a -> a == callback))
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new))) {
            if (m.getBody() != null) {
                asks |= asks(m.getBody());
                collect(m.getBody(), callback, writes);
                for (ASTMethodDeclaration deeper : Trees.reached(m.getBody())) {
                    asks |= asks(deeper.getBody());
                    collect(deeper.getBody(), callback, writes);
                }
            }
        }
        if (asks) {
            writes.values().retainAll(own);
        }
        ASTTypeDeclaration type = owner.ancestors(ASTTypeDeclaration.class).first();
        // "startThread(() -> { ...; callSerially(() -> ...); })" comes in the order in which the work is done.
        boolean ordered = ORDERED.matcher(entry).matches() && !startedLate(argument);
        for (Map.Entry<String, JavaNode> w : writes.entrySet()) {
            if (ordered && (Trees.method(w.getValue()) == owner && !isInside(w.getValue(), callback)
                    || !carriesOldData(w.getValue(), callback))) {
                // The first: "if (!isEdt()) { callSerially(() -> setX(x)); return; }" is setX, in order.
                continue;
            }
            JavaNode other = isLatch(w.getValue(), owner, w.getKey()) ? null
                    : otherWriter(type, w.getKey(), callback, w.getValue(), ordered ? entry : null);
            if (other == null && !ordered && overtakesItself(w.getValue(), callback, owner)) {
                other = w.getValue();
            }
            if (other != null) {
                // At the write, so that an exception speaks of one field and not of the callback.
                asCtx(data).addViolation(w.getValue(), w.getKey(), entry, String.valueOf(argument.getBeginLine()),
                        Trees.method(other).getName(), String.valueOf(other.getBeginLine()));
            }
        }
        return null;
    }

    /** The call or constructor this is handed to, when that runs it later. */
    private static String entry(JavaNode argument) {
        if (!(argument.getParent() instanceof ASTArgumentList)) {
            return null;
        }
        JavaNode to = argument.getParent().getParent();
        if (to instanceof ASTMethodCall && LATER.matcher(((ASTMethodCall) to).getMethodName()).matches()) {
            return ((ASTMethodCall) to).getMethodName();
        }
        return to instanceof ASTConstructorCall && ((ASTConstructorCall) to).getTypeNode().getSimpleName().equals("Thread")
                ? "new Thread" : null;
    }

    /**
     * "void search(text) { fetchAsync(text, r -> results = r); }" called twice: the first answer can come last.
     * Only where the method was asked for something in particular, and stores what came of it.
     */
    private static boolean overtakesItself(JavaNode write, JavaNode callback, ASTExecutableDeclaration owner) {
        return owner instanceof ASTMethodDeclaration && owner.getArity() > 0 && isInside(write, callback)
                && write instanceof ASTAssignmentExpression
                && ((ASTAssignmentExpression) write).getRightOperand().descendantsOrSelf().filterIs(ASTVariableAccess.class)
                        .any(v -> v.getReferencedSym() != null && !v.getReferencedSym().isField());
    }

    /** Whether this is written inside another callback, of a kind that keeps no order. */
    private static boolean startedLate(JavaNode n) {
        for (JavaNode a : n.ancestors()) {
            String entry = a instanceof ASTLambdaExpression ? entry(a)
                    : a instanceof ASTAnonymousClassDeclaration ? entry(a.getParent()) : null;
            if (entry != null && !ORDERED.matcher(entry).matches()) {
                return true;
            }
        }
        return false;
    }

    /** Adds the fields this code writes. */
    private static void collect(JavaNode code, JavaNode callback, Map<String, JavaNode> writes) {
        for (JavaNode n : code.descendants().crossFindBoundaries()) {
            String field = Trees.writtenField(n);
            if (field != null && !declaredIn(callback, field) && !ofNewObject(n)
                    // Where the callback itself writes, the question has to stand before that very write.
                    && !(isInside(n, callback) && isGuarded(n))) {
                writes.putIfAbsent(field, n);
            }
        }
    }

    /** Whether this code asks about anything that lives longer than itself. */
    private static boolean asks(JavaNode code) {
        return code.descendants(ASTIfStatement.class).crossFindBoundaries().any(i -> isGuard(i.getCondition()))
                || code.descendants(ASTConditionalExpression.class).crossFindBoundaries().any(i -> isGuard(i.getCondition()));
    }

    /** Inside an "if" that asks, or after one in the same or an outer block that leaves when it is too late. */
    private static boolean isGuarded(JavaNode write) {
        JavaNode below = write;
        for (JavaNode a : write.ancestors()) {
            if (a instanceof ASTIfStatement && below != ((ASTIfStatement) a).getCondition()
                    && isGuard(((ASTIfStatement) a).getCondition())) {
                return true;
            }
            if (a instanceof ASTBlock) {
                for (JavaNode before : a.children()) {
                    if (before == below) {
                        break;
                    }
                    if (before instanceof ASTIfStatement && isGuard(((ASTIfStatement) before).getCondition())
                            && leaves(((ASTIfStatement) before).getThenBranch())) {
                        return true;
                    }
                }
            }
            if (a instanceof ASTLambdaExpression || a instanceof ASTExecutableDeclaration) {
                return false;
            }
            below = a;
        }
        return false;
    }

    private static boolean leaves(JavaNode branch) {
        JavaNode last = branch instanceof ASTBlock ? branch.getLastChild() : branch;
        return last instanceof ASTReturnStatement || last instanceof ASTThrowStatement
                || last instanceof ASTContinueStatement || last instanceof ASTBreakStatement;
    }

    private static boolean isGuard(ASTExpression condition) {
        // "boolean wanted = asked == mine;" and then "if (wanted)".
        for (ASTVariableAccess v : condition.descendantsOrSelf().filterIs(ASTVariableAccess.class)) {
            ASTVariableId id = v.getReferencedSym() == null ? null : v.getReferencedSym().tryGetNode();
            if (id != null && id.isLocalVariable() && id.getInitializer() != null
                    && !(id.getInitializer() instanceof ASTVariableAccess) && isGuard(id.getInitializer())) {
                return true;
            }
        }
        return condition.descendantsOrSelf().filterIs(ASTInfixExpression.class).any(i -> comparesState(i))
                || condition.descendantsOrSelf().filterIs(ASTNamedReferenceExpr.class)
                        .any(r -> ENDED.matcher(r.getName()).matches())
                || condition.descendantsOrSelf().filterIs(ASTMethodCall.class)
                        .any(c -> ENDED.matcher(c.getMethodName()).matches() || c.getMethodName().equals("equals")
                                && c.getArguments().size() == 1 && (Trees.isField(c.getArguments().get(0))
                                || c.getQualifier() != null && Trees.isField(c.getQualifier())));
    }

    /** A field held against something the callback brought along: a generation, a request, an owner. */
    private static boolean comparesState(ASTInfixExpression i) {
        String op = i.getOperator().getToken();
        if (op.matches("[<>]=?")) {
            // "mine < shown": a number the callback brought along. A size or an index is none.
            ASTExpression own = Trees.isField(i.getLeftOperand()) ? i.getRightOperand() : i.getLeftOperand();
            return (Trees.isField(i.getLeftOperand()) || Trees.isField(i.getRightOperand()))
                    && own instanceof ASTVariableAccess && !Trees.isField(own) && isFromOutside((ASTVariableAccess) own);
        }
        return (op.equals("==") || op.equals("!="))
                && (Trees.isField(i.getLeftOperand()) && !(i.getRightOperand() instanceof ASTLiteral)
                || Trees.isField(i.getRightOperand()) && !(i.getLeftOperand() instanceof ASTLiteral));
    }

    /** A local of the method that started this, and not of the callback itself. */
    private static boolean isFromOutside(ASTVariableAccess v) {
        ASTVariableId id = v.getReferencedSym() == null ? null : v.getReferencedSym().tryGetNode();
        return id != null && id.isLocalVariable() && Trees.method(id) != null
                && v.ancestors().takeWhile(a -> a != Trees.method(id))
                        .any(a -> a instanceof ASTLambdaExpression || a instanceof ASTAnonymousClassDeclaration);
    }

    /**
     * "pending = true; callSerially(() -> { pending = false; ... })" lets one callback be on its
     * way at a time. And a counter that counts up loses nothing by a late turn.
     */
    private static boolean isLatch(JavaNode write, ASTExecutableDeclaration owner, String field) {
        if (write instanceof ASTUnaryExpression || ((ASTAssignmentExpression) write).isCompound()) {
            return true;
        }
        ASTExpression value = ((ASTAssignmentExpression) write).getRightOperand();
        return value instanceof ASTBooleanLiteral && owner.descendants(ASTAssignmentExpression.class).any(a ->
                field.equals(Trees.writtenField(a)) && a.getRightOperand() instanceof ASTBooleanLiteral
                && ((ASTBooleanLiteral) a.getRightOperand()).isTrue() != ((ASTBooleanLiteral) value).isTrue());
    }

    /** A member of an object this method has just made: nobody else has it yet. */
    private static boolean ofNewObject(JavaNode write) {
        if (!(write instanceof ASTAssignmentExpression)
                || !(((ASTAssignmentExpression) write).getLeftOperand() instanceof ASTFieldAccess)) {
            return false;
        }
        ASTExpression owner = ((ASTFieldAccess) ((ASTAssignmentExpression) write).getLeftOperand()).getQualifier();
        if (!(owner instanceof ASTVariableAccess) || ((ASTVariableAccess) owner).getReferencedSym() == null) {
            return false;
        }
        ASTVariableId id = ((ASTVariableAccess) owner).getReferencedSym().tryGetNode();
        return id != null && id.isLocalVariable() && id.getInitializer() instanceof ASTConstructorCall
                && Trees.method(id) == Trees.method(write);
    }

    private static boolean declaredIn(JavaNode callback, String field) {
        return callback.descendants(net.sourceforge.pmd.lang.java.ast.ASTVariableId.class).crossFindBoundaries()
                .any(v -> v.isField() && v.getName().equals(field));
    }

    private static JavaNode otherWriter(ASTTypeDeclaration type, String field, JavaNode callback, JavaNode write,
            String entry) {
        for (JavaNode n : type.descendants().crossFindBoundaries()) {
            if (n != write && field.equals(Trees.writtenField(n)) && n.ancestors().none(a -> a == callback)) {
                ASTExecutableDeclaration m = Trees.method(n);
                if (m != null && !Trees.isConstructor(m) && m != Trees.method(write) && !sameConstant(n, write)
                        && !(entry != null && entry.equals(entryAround(n)) && !startedLate(n))) {
                    return n;
                }
            }
        }
        return null;
    }

    private static boolean isInside(JavaNode n, JavaNode callback) {
        return n.ancestors().any(a -> a == callback);
    }

    /**
     * A queue that keeps its order is a turn away, no more. What the callback calls then works on
     * the state of that turn; only what was captured when it was queued can be old.
     */
    private static boolean carriesOldData(JavaNode write, JavaNode callback) {
        if (isInside(write, callback)) {
            return true;
        }
        ASTExecutableDeclaration m = Trees.method(write);
        return write instanceof ASTAssignmentExpression && m != null
                && ((ASTAssignmentExpression) write).getRightOperand().descendantsOrSelf()
                        .filterIs(ASTVariableAccess.class).any(v -> m.getFormalParameters().toStream()
                                .any(f -> f.getVarId().getName().equals(v.getName())));
    }

    /** Whichever comes last, the field ends up the same. */
    private static boolean sameConstant(JavaNode a, JavaNode b) {
        return a instanceof ASTAssignmentExpression && b instanceof ASTAssignmentExpression
                && ((ASTAssignmentExpression) a).getRightOperand() instanceof ASTLiteral
                && Trees.text(((ASTAssignmentExpression) a).getRightOperand())
                        .equals(Trees.text(((ASTAssignmentExpression) b).getRightOperand()));
    }

    /** How the callback this is written in is started; callSerially keeps its order. */
    private static String entryAround(JavaNode n) {
        for (JavaNode a : n.ancestors()) {
            String entry = a instanceof ASTLambdaExpression ? entry(a)
                    : a instanceof ASTAnonymousClassDeclaration ? entry(a.getParent()) : null;
            if (entry != null) {
                return entry;
            }
        }
        return null;
    }
}
