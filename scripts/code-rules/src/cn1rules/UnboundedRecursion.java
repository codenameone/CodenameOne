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

import java.util.Set;
import java.util.regex.Pattern;
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTInfixExpression;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.JavaNode;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** A parser calls itself for each level of its input, and nothing counts the levels. */
public class UnboundedRecursion extends AbstractJavaRulechainRule {
    private static final Pattern READS_INPUT = Pattern.compile(
            "\\w*(Parser|Reader|Decoder|Lexer|Tokenizer|Scanner|Json|Xml|Yaml|Toml|Cbor|Bson|Ber|Der|Asn1|Rlp)\\w*");
    private static final Pattern COUNTS = Pattern.compile("(?i).*\\b\\w*(depth|nest(ing|ed)?|levels?|recursion)\\w*\\b.*",
            Pattern.DOTALL);

    private static final Pattern ADDS = Pattern.compile("[+-]=");
    private static final Pattern TAKES = Pattern.compile("(read|next|take|expect|consume|advance|skip|eat|accept|peek)([A-Z]\\w*)?");

    public UnboundedRecursion() {
        super(ASTMethodDeclaration.class);
    }

    @Override
    public Object visit(ASTMethodDeclaration m, Object data) {
        ASTTypeDeclaration type = m.ancestors(ASTTypeDeclaration.class).first();
        if (m.getBody() == null || type == null || !READS_INPUT.matcher(type.getSimpleName()).matches()) {
            return null;
        }
        Set<ASTMethodDeclaration> reached = Trees.reached(m.getBody());
        if (!reached.contains(m)) {
            return null;
        }
        // A walk over a tree that is already in memory is as deep as the parser let it get.
        if (!consumes(m) && reached.stream().noneMatch(o -> consumes(o) && Trees.reached(o.getBody()).contains(m))) {
            return null;
        }
        for (ASTMethodDeclaration other : reached) {
            boolean circle = Trees.reached(other.getBody()).contains(m);
            if (circle && (limits(other) || other.getBody().descendants(ASTMethodCall.class).crossFindBoundaries()
                    .any(UnboundedRecursion::entersLimited))) {
                return null;
            }
            // One report for each circle, at its first method.
            if (circle && Trees.start(other) < Trees.start(m)) {
                return null;
            }
        }
        asCtx(data).addViolation(m, m.getName());
        return null;
    }

    /** "enter();" at the top, with the limit in there. When that is a method of a superclass, its name has to do. */
    private static boolean entersLimited(ASTMethodCall call) {
        Set<ASTMethodDeclaration> called = Trees.sameClass(call);
        return called.isEmpty() ? call.getQualifier() == null && call.getMethodName().startsWith("enter")
                : called.stream().anyMatch(m -> m.getBody() != null && limits(m));
    }

    /** Counting the depth is not enough: something has to compare it. */
    private static boolean limits(ASTMethodDeclaration m) {
        return m.getBody().descendants(ASTInfixExpression.class).crossFindBoundaries().any(i ->
                i.getOperator().getToken().matches("[<>]=?|[!=]=") && !Trees.text(i.getRightOperand()).equals("0")
                        && COUNTS.matcher(Trees.code(i)).matches())
                || m.getBody().descendants(ASTMethodCall.class).crossFindBoundaries()
                        .any(c -> COUNTS.matcher(c.getMethodName()).matches());
    }

    /** Moves through the input: advances a position held in a field, or takes from a reader. */
    private static boolean consumes(ASTMethodDeclaration m) {
        return m.getBody().descendants().any(n -> {
            if (n instanceof ASTMethodCall) {
                ASTMethodCall call = (ASTMethodCall) n;
                // iterator.next() walks what is in memory.
                return TAKES.matcher(call.getMethodName()).matches() && !(call.getMethodName().equals("next")
                        && call.getQualifier() != null && Trees.text(call.getQualifier()).matches("(?i)it|i|iter\\w*|e|.*iterator.*"));
            }
            return Trees.writtenField((JavaNode) n) != null && !(n instanceof ASTAssignmentExpression
                    && !ADDS.matcher(((ASTAssignmentExpression) n).getOperator().getToken()).matches());
        });
    }
}
