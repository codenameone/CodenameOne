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

import java.util.regex.Pattern;
import net.sourceforge.pmd.lang.java.ast.ASTAssignableExpr.ASTNamedReferenceExpr;
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTExpressionStatement;
import net.sourceforge.pmd.lang.java.ast.ASTInfixExpression;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTVariableId;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** A local copy of a field is used after listeners ran, which can have changed the field. */
public class StaleAfterCallback extends AbstractJavaRulechainRule {
    private static final Pattern FIRES = Pattern.compile("(fire|notify|dispatch)([A-Z]\\w*)?|\\w*(Listeners?|Callback)Fired"
            + "|actionPerformed|dataChanged|selectionChanged|focusGained|focusLost|setFocused|requestFocus");

    public StaleAfterCallback() {
        super(ASTMethodCall.class);
    }

    @Override
    public Object visit(ASTMethodCall call, Object data) {
        if (!(call.getParent() instanceof ASTExpressionStatement) || !FIRES.matcher(call.getMethodName()).matches()
                || call.getMethodName().equals("notify") || call.getMethodName().equals("notifyAll")) {
            return null;
        }
        ASTExecutableDeclaration method = Trees.method(call);
        if (method == null || method.getBody() == null) {
            return null;
        }
        for (ASTVariableId local : method.getBody().descendants(ASTVariableId.class)) {
            ASTExpression source = local.isLocalVariable() ? local.getInitializer() : null;
            if (source == null || local.isFinal() || !Trees.isField(source) || isFinalField(source)
                    || Trees.start(local) > Trees.start(call) || !rewritten(source, method)) {
                continue;
            }
            boolean fresh = false;
            for (ASTNamedReferenceExpr use : local.getLocalUsages()) {
                if (Trees.start(use) <= Trees.end(call) || fresh) {
                    continue;
                }
                if (use.getParent() instanceof ASTAssignmentExpression
                        && ((ASTAssignmentExpression) use.getParent()).getLeftOperand() == use) {
                    fresh = true;
                } else if (!(use.getParent() instanceof ASTInfixExpression)
                        && shareBlock(call, use)) {
                    asCtx(data).addViolation(use, local.getName(), Trees.text(source), call.getMethodName(),
                            call.getBeginLine());
                    fresh = true;
                }
            }
        }
        return null;
    }

    /** The use can follow the call: the statement of the call and the use have a block in common that contains both. */
    private static boolean shareBlock(ASTMethodCall call, ASTNamedReferenceExpr use) {
        net.sourceforge.pmd.lang.java.ast.JavaNode block = call.getParent().getParent();
        return use.ancestors().any(a -> a == block);
    }

    private static boolean isFinalField(ASTExpression e) {
        net.sourceforge.pmd.lang.java.symbols.JVariableSymbol s = ((ASTNamedReferenceExpr) e).getReferencedSym();
        return s.isFinal();
    }

    /** Something other than this method and the constructors writes the field. */
    private static boolean rewritten(ASTExpression field, ASTExecutableDeclaration here) {
        String name = ((ASTNamedReferenceExpr) field).getName();
        return here.getRoot().descendants(ASTAssignmentExpression.class).crossFindBoundaries().any(a -> {
            ASTExecutableDeclaration m = Trees.method(a);
            return name.equals(Trees.writtenField(a)) && m != null && m != here && !Trees.isConstructor(m);
        });
    }
}
