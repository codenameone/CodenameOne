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

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import net.sourceforge.pmd.lang.java.ast.ASTAssignableExpr.ASTNamedReferenceExpr;
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTConstructorDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTThisExpression;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTUnaryExpression;
import net.sourceforge.pmd.lang.java.ast.JavaNode;

/** What several rules ask of a syntax tree. */
final class Trees {
    private Trees() {
    }

    static int start(JavaNode n) {
        return n.getTextRegion().getStartOffset();
    }

    static int end(JavaNode n) {
        return n.getTextRegion().getEndOffset();
    }

    static String text(JavaNode n) {
        return n.getText().toString();
    }

    /** The code alone: a comment that names a thing does not do it. */
    static String code(JavaNode n) {
        return text(n).replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", " ");
    }

    static boolean isField(ASTExpression e) {
        return e instanceof ASTNamedReferenceExpr && ((ASTNamedReferenceExpr) e).getReferencedSym() != null
                && ((ASTNamedReferenceExpr) e).getReferencedSym().isField();
    }

    /** The name of the field an assignment, ++ or -- writes, or null. */
    static String writtenField(JavaNode n) {
        ASTExpression target = null;
        if (n instanceof ASTAssignmentExpression) {
            target = ((ASTAssignmentExpression) n).getLeftOperand();
        } else if (n instanceof ASTUnaryExpression && !((ASTUnaryExpression) n).getOperator().isPure()) {
            target = ((ASTUnaryExpression) n).getOperand();
        }
        return target != null && isField(target) ? ((ASTNamedReferenceExpr) target).getName() : null;
    }

    static ASTExecutableDeclaration method(JavaNode n) {
        return n.ancestors(ASTExecutableDeclaration.class).first();
    }

    /** The methods of the same type that this call can mean, as resolved, or else by name and number of arguments. */
    static Set<ASTMethodDeclaration> sameClass(ASTMethodCall call) {
        Set<ASTMethodDeclaration> out = new LinkedHashSet<>();
        if (call.getQualifier() != null && !(call.getQualifier() instanceof ASTThisExpression)) {
            return out;
        }
        if (call.getMethodType().getSymbol() != null
                && call.getMethodType().getSymbol().tryGetNode() instanceof ASTMethodDeclaration) {
            out.add((ASTMethodDeclaration) call.getMethodType().getSymbol().tryGetNode());
            return out;
        }
        for (ASTTypeDeclaration type : call.ancestors(ASTTypeDeclaration.class)) {
            for (ASTMethodDeclaration m : type.getDeclarations(ASTMethodDeclaration.class)) {
                if (m.getName().equals(call.getMethodName()) && m.getArity() == call.getArguments().size()) {
                    out.add(m);
                }
            }
            if (!out.isEmpty()) {
                return out;
            }
        }
        return out;
    }

    /** The methods of the same type a piece of code reaches, itself not among them. */
    static Set<ASTMethodDeclaration> reached(JavaNode from) {
        Set<ASTMethodDeclaration> seen = new HashSet<>();
        Set<ASTMethodDeclaration> order = new LinkedHashSet<>();
        java.util.ArrayDeque<JavaNode> todo = new java.util.ArrayDeque<>();
        todo.add(from);
        while (!todo.isEmpty()) {
            for (ASTMethodCall c : todo.poll().descendants(ASTMethodCall.class).crossFindBoundaries(false)) {
                for (ASTMethodDeclaration m : sameClass(c)) {
                    if (seen.add(m) && m.getBody() != null) {
                        order.add(m);
                        todo.add(m.getBody());
                    }
                }
            }
        }
        return order;
    }

    static boolean isConstructor(ASTExecutableDeclaration m) {
        return m instanceof ASTConstructorDeclaration;
    }
}
