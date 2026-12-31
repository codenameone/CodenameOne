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
import net.sourceforge.pmd.lang.java.ast.ASTArrayAllocation;
import net.sourceforge.pmd.lang.java.ast.ASTArrayDimExpr;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTInfixExpression;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTVariableAccess;
import net.sourceforge.pmd.lang.java.ast.ASTVariableId;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/**
 * "new byte[in.readInt()]", or the same through a local. A comparison of that local, or a call it is
 * handed to before, counts as a check: this does not judge how good the check is.
 */
public class InputSizedArray extends AbstractJavaRulechainRule {
    /** Two bytes can ask for 65535 elements at most, so a short is no danger. */
    private static final Pattern READS = Pattern.compile("(read|next|get)?(Unsigned)?(Var|Raw)?(Int|Integer|Long|Varint\\w*|Vlq|Int32|UInt32"
            + "|Int64|I32|U32|U4|Fixed32)(BE|LE|Le|Be)?|[ui](32|64|4)(le|be|LE|BE|Le|Be)?|leb\\w*");

    public InputSizedArray() {
        super(ASTArrayAllocation.class);
    }

    @Override
    public Object visit(ASTArrayAllocation array, Object data) {
        for (ASTArrayDimExpr dim : array.descendants(ASTArrayDimExpr.class)) {
            ASTExpression size = dim.getLengthExpression();
            if (size == null || size.descendantsOrSelf().filterIs(ASTMethodCall.class).any(c -> c.getMethodName().equals("min"))) {
                continue;
            }
            for (ASTMethodCall c : size.descendantsOrSelf().filterIs(ASTMethodCall.class)) {
                if (reads(c)) {
                    asCtx(data).addViolation(array, "it");
                    return null;
                }
            }
            for (ASTVariableAccess v : size.descendantsOrSelf().filterIs(ASTVariableAccess.class)) {
                ASTVariableId id = v.getReferencedSym() == null ? null : v.getReferencedSym().tryGetNode();
                if (id != null && id.isLocalVariable() && id.getInitializer() != null
                        && id.getInitializer().descendantsOrSelf().filterIs(ASTMethodCall.class).any(InputSizedArray::reads)
                        && !isChecked(array, id)) {
                    asCtx(data).addViolation(array, id.getName());
                    return null;
                }
            }
        }
        return null;
    }

    /** From a stream or a reader: a call with no arguments, or on something. "Integer.getInteger" is none. */
    private static boolean reads(ASTMethodCall c) {
        return READS.matcher(c.getMethodName()).matches() && (c.getArguments().size() == 0
                || !c.getMethodName().startsWith("get") && !c.getMethodName().startsWith("next"));
    }

    private static boolean isChecked(ASTArrayAllocation array, ASTVariableId size) {
        ASTExecutableDeclaration m = Trees.method(array);
        if (m == null || m.getBody() == null) {
            return false;
        }
        return m.getBody().descendants(ASTInfixExpression.class).crossFindBoundaries()
                .any(i -> Trees.start(i) < Trees.start(array) && i.getOperator().getToken().matches("[<>]=?|[!=]=")
                        && !Trees.text(i.getRightOperand()).matches("-?\\d|null") && !Trees.text(i.getLeftOperand()).equals("0")
                        && i.descendants(ASTVariableAccess.class).any(v -> isIt(v, size)))
                || m.getBody().descendants(ASTMethodCall.class).crossFindBoundaries()
                        .any(c -> Trees.start(c) < Trees.start(array)
                                && c.getMethodName().matches("(?i)\\w*(check|ensure|require|min|limit|bound|valid|need|holds|fits)\\w*")
                                && c.getArguments().descendants(ASTVariableAccess.class).any(v -> isIt(v, size)));
    }

    private static boolean isIt(ASTVariableAccess v, ASTVariableId size) {
        return v.getReferencedSym() != null && v.getReferencedSym().tryGetNode() == size;
    }
}
